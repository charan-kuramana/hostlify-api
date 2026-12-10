package com.hostlify.module.auth.service;

import com.hostlify.module.auth.dto.AuthResponse;
import com.hostlify.module.auth.dto.LoginRequest;
import com.hostlify.module.auth.dto.RegisterHostellerRequest;
import com.hostlify.module.auth.entity.AuthUser;
import com.hostlify.module.auth.entity.OtpToken;
import com.hostlify.module.auth.entity.RefreshToken;
import com.hostlify.module.auth.repository.AuthUserRepository;
import com.hostlify.module.auth.repository.OtpTokenRepository;
import com.hostlify.module.auth.repository.RefreshTokenRepository;
import com.hostlify.module.booking.repository.BookingCheckinRepository;
import com.hostlify.module.hostel.repository.StaffAssignmentRepository;
import com.hostlify.module.hosteller.entity.HostellerProfile;
import com.hostlify.module.hosteller.repository.HostellerProfileRepository;
import com.hostlify.shared.exception.AppException;
import com.hostlify.shared.security.JwtService;
import com.hostlify.shared.security.UserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

@Service
public class AuthUserService {

    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final int LOCKOUT_MINUTES = 30;
    private static final int OTP_EXPIRY_MINUTES = 15;
    private static final int MAX_OTP_ATTEMPTS = 5;

    /** Wrong-guess counter per OTP id (in-memory; an OTP lives 15 minutes at most). */
    private final Map<Long, Integer> otpFailures = new java.util.concurrent.ConcurrentHashMap<>();

    private static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase();
    }

    /** Residents added by staff without an email get an internal address here; nothing is ever emailed to it. */
    public static final String NO_EMAIL_DOMAIN = "@no-email.hostlify.local";

    public static boolean isPlaceholderEmail(String email) {
        return email != null && email.toLowerCase().endsWith(NO_EMAIL_DOMAIN);
    }

    /** Last 10 digits of an Indian mobile number, or null if it doesn't look like one. */
    public static String mobile10(String s) {
        if (s == null) return null;
        String d = s.replaceAll("[^0-9]", "");
        if (d.length() < 10) return null;
        d = d.substring(d.length() - 10);
        return d.matches("[6-9][0-9]{9}") ? d : null;
    }

    /**
     * Login id → the account's email. Accepts an email, or a mobile number when exactly one account
     * (of that role) has it. Returns null when nothing (or more than one account) matches.
     */
    private String resolveLoginEmail(String identifier, String role) {
        if (identifier == null || identifier.isBlank()) return null;
        if (identifier.contains("@")) return normalizeEmail(identifier);
        String m = mobile10(identifier);
        if (m == null) return null;
        List<AuthUser> found = userRepository.findByMobile10(m, role);
        return found.size() == 1 ? found.get(0).getEmail() : null;
    }

    private static String lockedMessage(LocalDateTime until) {
        return "Too many failed login attempts. Your account is locked until "
                + until.format(java.time.format.DateTimeFormatter.ofPattern("d MMM, h:mm a", java.util.Locale.ENGLISH))
                + ". Try again later or reset your password.";
    }

    private final AuthUserRepository userRepository;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;
    private final HostellerProfileRepository hostellerProfileRepository;
    private final BookingCheckinRepository bookingCheckinRepository;
    private final StaffAssignmentRepository staffAssignmentRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final OtpTokenRepository otpTokenRepository;
    private final com.hostlify.module.notification.service.EmailService emailService;

    public AuthUserService(AuthUserRepository userRepository,
                           JwtService jwtService,
                           PasswordEncoder passwordEncoder,
                           HostellerProfileRepository hostellerProfileRepository,
                           BookingCheckinRepository bookingCheckinRepository,
                           StaffAssignmentRepository staffAssignmentRepository,
                           RefreshTokenRepository refreshTokenRepository,
                           OtpTokenRepository otpTokenRepository,
                           com.hostlify.module.notification.service.EmailService emailService) {
        this.emailService = emailService;
        this.userRepository = userRepository;
        this.jwtService = jwtService;
        this.passwordEncoder = passwordEncoder;
        this.hostellerProfileRepository = hostellerProfileRepository;
        this.bookingCheckinRepository = bookingCheckinRepository;
        this.staffAssignmentRepository = staffAssignmentRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.otpTokenRepository = otpTokenRepository;
    }

    @Transactional
    public AuthResponse registerHosteller(RegisterHostellerRequest request) {
        request.setEmail(normalizeEmail(request.getEmail()));
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new AppException("Email already registered", HttpStatus.CONFLICT);
        }

        AuthUser user = new AuthUser();
        user.setUuid(java.util.UUID.randomUUID().toString());
        user.setEmail(request.getEmail());
        user.setMobile(request.getMobile());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setRole("HOSTELLER");
        user.setStatus("PENDING");  // PENDING until staff allocates a bed
        user = userRepository.save(user);

        HostellerProfile profile = new HostellerProfile();
        profile.setAuthUserId(user.getId());
        profile.setFirstName(request.getFirstName());
        profile.setLastName(request.getLastName());
        profile.setEmail(request.getEmail());
        profile.setMobile(request.getMobile());
        if (request.getResidentType() != null) profile.setUserType(request.getResidentType());
        if (request.getCompanyOrCollege() != null) profile.setCompanyCollege(request.getCompanyOrCollege());
        hostellerProfileRepository.save(profile);

        // Return minimal response; access token will work but hostelId will be null until allocated
        return buildAuthResponse(user);
    }

    // noRollbackFor: the failed-attempt counter / lock must be persisted even though we throw
    @Transactional(noRollbackFor = AppException.class)
    public AuthResponse login(LoginRequest request, String expectedRole) {
        String loginEmail = resolveLoginEmail(request.getEmail(), expectedRole);
        if (loginEmail == null && request.getEmail() != null && !request.getEmail().contains("@")
                && mobile10(request.getEmail()) != null && userRepository.findByMobile10(mobile10(request.getEmail()), expectedRole).size() > 1) {
            throw new AppException("More than one account uses this mobile number. Please log in with your email.", HttpStatus.UNAUTHORIZED);
        }
        AuthUser user = (loginEmail == null ? java.util.Optional.<AuthUser>empty() : userRepository.findByEmail(loginEmail))
                .orElseThrow(() -> new AppException("Invalid credentials", HttpStatus.UNAUTHORIZED));

        if (!expectedRole.equals(user.getRole())) {
            throw new AppException("Invalid credentials", HttpStatus.UNAUTHORIZED);
        }

        // Check account lock
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(LocalDateTime.now())) {
            throw new AppException(lockedMessage(user.getLockedUntil()), HttpStatus.FORBIDDEN);
        }

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            int attempts = user.getFailedAttempts() + 1;
            user.setFailedAttempts(attempts);
            if (attempts >= MAX_FAILED_ATTEMPTS) {
                user.setLockedUntil(LocalDateTime.now().plusMinutes(LOCKOUT_MINUTES));
                user.setFailedAttempts(0);
                userRepository.save(user);
                throw new AppException(lockedMessage(user.getLockedUntil()), HttpStatus.FORBIDDEN);
            }
            userRepository.save(user);
            int left = MAX_FAILED_ATTEMPTS - attempts;
            throw new AppException(left <= 2
                    ? "Invalid credentials. " + left + " attempt" + (left == 1 ? "" : "s") + " left before your account is locked."
                    : "Invalid credentials", HttpStatus.UNAUTHORIZED);
        }

        // PENDING hostellers may log in: they need access to Discover / Book / Booking Status
        // to request a bed. Their token simply carries no hostelId until a bed is allocated.
        if ("PENDING".equals(user.getStatus()) && !"HOSTELLER".equals(expectedRole)) {
            throw new AppException("Account pending approval", HttpStatus.FORBIDDEN);
        }
        if ("SUSPENDED".equals(user.getStatus())) {
            throw new AppException("Your account has been suspended. Please contact Hostlify support.", HttpStatus.FORBIDDEN);
        }
        if ("INACTIVE".equals(user.getStatus())) {
            throw new AppException("Your account is inactive. Please contact your hostel or Hostlify support.", HttpStatus.FORBIDDEN);
        }

        // Reset failed attempts on success
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(LocalDateTime.now());
        userRepository.save(user);

        return buildAuthResponse(user);
    }

    @Transactional
    public void forgotPassword(String email) {
        email = resolveLoginEmail(email, null);
        // Unknown email: respond exactly like a known one so accounts can't be enumerated.
        // No real email (added by staff): the hostel resets the password instead.
        if (email == null || isPlaceholderEmail(email)) return;
        AuthUser user = userRepository.findByEmail(email).orElse(null);
        if (user == null) return;

        String otp = String.format("%06d", new java.security.SecureRandom().nextInt(1000000));
        OtpToken token = new OtpToken();
        token.setUserId(user.getId());
        token.setOtpCode(otp);
        token.setPurpose("PASSWORD_RESET");
        token.setExpiresAt(LocalDateTime.now().plusMinutes(OTP_EXPIRY_MINUTES));
        otpTokenRepository.save(token);

        if (emailService.isEnabled()) {
            try {
                emailService.sendEmail(email, "Your Hostlify password reset code: " + otp,
                        "Your code to reset your Hostlify password is " + otp + ".\n\nIt expires in " + OTP_EXPIRY_MINUTES
                                + " minutes. If you didn't ask for this, you can ignore this email.");
            } catch (Exception e) {
                org.slf4j.LoggerFactory.getLogger(AuthUserService.class).error("Password reset email failed: {}", e.getMessage());
            }
        } else {
            // Dev only (email not configured): the code is in the server log
            System.out.println("[DEV] OTP for " + email + ": " + otp);
        }
    }

    // noRollbackFor: burning an OTP after too many wrong guesses must be persisted
    @Transactional(noRollbackFor = AppException.class)
    public void resetPassword(String email, String otpCode, String newPassword) {
        if (newPassword.length() < 8) {
            throw new AppException("Password must be at least 8 characters", HttpStatus.BAD_REQUEST);
        }
        String resolved = resolveLoginEmail(email, null);
        AuthUser user = (resolved == null ? java.util.Optional.<AuthUser>empty() : userRepository.findByEmail(resolved))
                .orElseThrow(() -> new AppException("Invalid or expired OTP", HttpStatus.BAD_REQUEST));

        OtpToken otp = otpTokenRepository
                .findTopByUserIdAndPurposeAndIsUsedFalseOrderByCreatedAtDesc(user.getId(), "PASSWORD_RESET")
                .orElseThrow(() -> new AppException("OTP not found or already used. Please request a new OTP.", HttpStatus.BAD_REQUEST));

        if (otp.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new AppException("OTP has expired. Please request a new OTP.", HttpStatus.BAD_REQUEST);
        }
        if (!otp.getOtpCode().equals(otpCode == null ? null : otpCode.trim())) {
            // Limit guesses per OTP so the 6-digit code can't be brute-forced
            int wrong = otpFailures.merge(otp.getId(), 1, Integer::sum);
            if (wrong >= MAX_OTP_ATTEMPTS) {
                otpFailures.remove(otp.getId());
                otp.setUsed(true);
                otpTokenRepository.save(otp);
                throw new AppException("Too many invalid attempts. Please request a new OTP.", HttpStatus.BAD_REQUEST);
            }
            throw new AppException("Invalid OTP", HttpStatus.BAD_REQUEST);
        }

        otpFailures.remove(otp.getId());
        otp.setUsed(true);
        otpTokenRepository.save(otp);

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setLockedUntil(null);
        user.setFailedAttempts(0);
        user.setSessionsRevokedAt(LocalDateTime.now()); // sign out every existing session
        userRepository.save(user);
        refreshTokenRepository.revokeAllByUserId(user.getId());
    }

    /** Readable one-time password staff can read out or WhatsApp, e.g. "Mint-4827". */
    public static String tempPassword() {
        String[] words = {"Mint", "Lime", "Rose", "Sky", "Teal", "Sun", "Leaf", "Wave", "Star", "Moon", "Rain", "Pine"};
        java.security.SecureRandom r = new java.security.SecureRandom();
        return words[r.nextInt(words.length)] + "-" + (1000 + r.nextInt(9000)) + (char) ('a' + r.nextInt(26));
    }

    /**
     * Staff "Add resident": creates a resident login (PENDING until a bed is allocated) for someone who
     * walked in or already lives in the hostel. Email is optional; they log in with their mobile number.
     */
    @Transactional
    public Map<String, Object> createResidentAccount(String firstName, String lastName, String mobile, String email,
                                                     String gender, String residentType) {
        String m = mobile10(mobile);
        if (m == null) throw new AppException("Enter a valid 10-digit mobile number", HttpStatus.BAD_REQUEST);
        if (firstName == null || firstName.isBlank()) throw new AppException("First name is required", HttpStatus.BAD_REQUEST);
        if (!userRepository.findByMobile10(m, "HOSTELLER").isEmpty()) {
            throw new AppException("A resident account with this mobile number already exists. Use \"Find applicant\" to allocate them a bed.",
                    HttpStatus.CONFLICT);
        }
        String mail = email == null || email.isBlank() ? null : normalizeEmail(email);
        if (mail != null && !mail.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw new AppException("Invalid email", HttpStatus.BAD_REQUEST);
        if (mail != null && userRepository.existsByEmail(mail)) {
            throw new AppException("This email is already registered. Use \"Find applicant\" to allocate them a bed.", HttpStatus.CONFLICT);
        }
        if (mail == null) mail = "m" + m + "-" + java.util.UUID.randomUUID().toString().substring(0, 6) + NO_EMAIL_DOMAIN;
        String password = tempPassword();

        AuthUser user = new AuthUser();
        user.setUuid(java.util.UUID.randomUUID().toString());
        user.setEmail(mail);
        user.setMobile(m);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRole("HOSTELLER");
        user.setStatus("PENDING");
        user = userRepository.save(user);

        HostellerProfile profile = new HostellerProfile();
        profile.setAuthUserId(user.getId());
        profile.setFirstName(firstName.trim());
        profile.setLastName(lastName == null || lastName.isBlank() ? null : lastName.trim());
        profile.setEmail(mail);
        profile.setMobile(m);
        if (gender != null && !gender.isBlank()) profile.setGender(gender.trim().toUpperCase());
        if (residentType != null && !residentType.isBlank()) profile.setUserType(residentType.trim().toUpperCase());
        profile = hostellerProfileRepository.save(profile);

        Map<String, Object> out = new HashMap<>();
        out.put("authUserId", user.getId());
        out.put("profileId", profile.getId());
        out.put("loginId", m);
        out.put("tempPassword", password);
        out.put("hasEmail", !isPlaceholderEmail(mail));
        return out;
    }

    /** Signed-in user changes their own password. Signs out other sessions (their refresh tokens). */
    @Transactional
    public AuthResponse changePassword(Long userId, String current, String next) {
        AuthUser user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException("Account not found", HttpStatus.NOT_FOUND));
        if (current == null || !passwordEncoder.matches(current, user.getPasswordHash())) {
            throw new AppException("Current password is wrong", HttpStatus.BAD_REQUEST);
        }
        if (next == null || next.length() < 8) throw new AppException("New password must be at least 8 characters", HttpStatus.BAD_REQUEST);
        if (next.equals(current)) throw new AppException("New password must be different", HttpStatus.BAD_REQUEST);
        user.setPasswordHash(passwordEncoder.encode(next));
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        userRepository.save(user);
        refreshTokenRepository.revokeAllByUserId(user.getId());
        return buildAuthResponse(user); // fresh tokens for this device; other devices must log in again
    }

    /** Staff: give a resident a new one-time password (e.g. they have no email for the reset code). */
    @Transactional
    public String resetResidentPassword(Long authUserId) {
        AuthUser user = userRepository.findById(authUserId)
                .orElseThrow(() -> new AppException("Resident not found", HttpStatus.NOT_FOUND));
        if (!"HOSTELLER".equals(user.getRole())) throw new AppException("Only resident passwords can be reset here", HttpStatus.FORBIDDEN);
        String password = tempPassword();
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setLockedUntil(null);
        user.setFailedAttempts(0);
        user.setSessionsRevokedAt(LocalDateTime.now());
        userRepository.save(user);
        refreshTokenRepository.revokeAllByUserId(user.getId());
        return password;
    }

    @Transactional
    public AuthResponse refresh(String rawRefreshToken) {
        io.jsonwebtoken.Claims claims;
        try {
            claims = jwtService.validateToken(rawRefreshToken);
        } catch (Exception e) {
            throw new AppException("Invalid or expired refresh token", HttpStatus.UNAUTHORIZED);
        }
        // Only genuine refresh tokens (not access tokens) that were issued by us and not revoked by logout
        if (!"refresh".equals(claims.get("typ", String.class))
                || refreshTokenRepository.findByTokenHashAndIsRevokedFalse(JwtService.hash(rawRefreshToken)).isEmpty()) {
            throw new AppException("Invalid or expired refresh token", HttpStatus.UNAUTHORIZED);
        }
        String uuid = claims.getSubject();
        AuthUser user = userRepository.findByUuid(uuid)
                .orElseThrow(() -> new AppException("Invalid refresh token", HttpStatus.UNAUTHORIZED));
        if ("SUSPENDED".equals(user.getStatus()) || "INACTIVE".equals(user.getStatus())) {
            throw new AppException("Account " + user.getStatus().toLowerCase(), HttpStatus.UNAUTHORIZED);
        }
        return buildAuthResponse(user);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        try {
            io.jsonwebtoken.Claims claims = jwtService.validateToken(rawRefreshToken);
            String uuid = claims.getSubject();
            userRepository.findByUuid(uuid).ifPresent(user -> {
                refreshTokenRepository.revokeAllByUserId(user.getId());
                // Also kill access tokens already handed out (checked in JwtFilter)
                user.setSessionsRevokedAt(LocalDateTime.now());
                userRepository.save(user);
            });
        } catch (Exception ignored) {
            // If token is already invalid, logout is a no-op
        }
    }

    private AuthResponse buildAuthResponse(AuthUser user) {
        Map<String, Object> claims = new HashMap<>();
        AuthResponse response = new AuthResponse(null, null, user.getRole(), user.getSubRole(), user.getEmail());

        if ("HOSTELLER".equals(user.getRole())) {
            HostellerProfile profile = hostellerProfileRepository.findByAuthUserId(user.getId()).orElse(null);
            if (profile != null) {
                Long bookingId = bookingCheckinRepository
                        .findFirstByHostellerIdAndStatus(profile.getId(), "ACTIVE")
                        .map(b -> b.getId())
                        .orElse(null);
                // Hostel access (notices, menu, services …) only while actually staying there; a resident
                // who checked out keeps their login for receipts and the next booking, not the old hostel's data.
                Long stayHostelId = bookingId != null ? profile.getHostelId() : null;
                claims.put("hostelId", stayHostelId);
                claims.put("hostellerProfileId", profile.getId());
                claims.put("bookingId", bookingId);
                response.setHostelId(stayHostelId);
                response.setHostellerProfileId(profile.getId());
                response.setBookingId(bookingId);
            }
        } else if ("HOSTEL_STAFF".equals(user.getRole())) {
            var assignments = staffAssignmentRepository.findByStaffUserIdAndIsActiveTrue(user.getId());
            List<Long> hostelIds = assignments.stream()
                    .map(com.hostlify.module.hostel.entity.StaffAssignment::getHostelId)
                    .collect(Collectors.toList());
            Long ownerId = assignments.isEmpty() ? null : assignments.get(0).getOwnerId();
            claims.put("hostel_ids", hostelIds);
            claims.put("owner_id", ownerId);
            claims.put("sub_role", user.getSubRole());
            response.setHostelIds(hostelIds);
            response.setOwnerId(ownerId);
        }

        String accessToken = jwtService.generateAccessToken(user, claims);
        String refreshToken = jwtService.generateRefreshToken(user);
        response.setAccessToken(accessToken);
        response.setRefreshToken(refreshToken);

        RefreshToken rtEntity = new RefreshToken();
        rtEntity.setUserId(user.getId());
        rtEntity.setTokenHash(JwtService.hash(refreshToken));
        rtEntity.setExpiresAt(LocalDateTime.now().plusDays(30));
        rtEntity.setRevoked(false);
        refreshTokenRepository.save(rtEntity);

        return response;
    }
}
