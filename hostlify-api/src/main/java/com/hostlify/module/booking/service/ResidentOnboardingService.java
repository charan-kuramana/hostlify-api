package com.hostlify.module.booking.service;

import com.hostlify.module.auth.service.AuthUserService;
import com.hostlify.module.booking.entity.BookingCheckin;
import com.hostlify.module.hosteller.entity.HostellerProfile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/** Staff-side onboarding of residents who don't sign up themselves (walk-ins, people already living there). */
@Service
public class ResidentOnboardingService {

    private final AuthUserService auth;
    private final BookingService bookings;

    public ResidentOnboardingService(AuthUserService auth, BookingService bookings) {
        this.auth = auth;
        this.bookings = bookings;
    }

    /** Account + bed in one transaction: if the bed is taken meanwhile, no orphan account is left behind. */
    @Transactional
    public Map<String, Object> addResident(String firstName, String lastName, String mobile, String email,
                                           String gender, String residentType,
                                           Long bedId, LocalDate checkIn, BigDecimal rent, BigDecimal advance,
                                           String advanceMode, String billingStart) {
        Map<String, Object> account = auth.createResidentAccount(firstName, lastName, mobile, email, gender, residentType);
        BookingCheckin booking = bookings.allocateBed((Long) account.get("authUserId"), bedId, checkIn, rent,
                advance, advanceMode == null ? "CASH" : advanceMode, null, billingStart);
        Map<String, Object> out = new HashMap<>(account);
        out.put("booking", booking);
        out.put("message", "Log in at the Hostlify app with mobile " + account.get("loginId")
                + " and password " + account.get("tempPassword") + ". Please change the password after logging in.");
        return out;
    }

    public Map<String, Object> resetPassword(HostellerProfile profile) {
        String password = auth.resetResidentPassword(profile.getAuthUserId());
        Map<String, Object> out = new HashMap<>();
        out.put("loginId", profile.getMobile());
        out.put("tempPassword", password);
        return out;
    }
}
