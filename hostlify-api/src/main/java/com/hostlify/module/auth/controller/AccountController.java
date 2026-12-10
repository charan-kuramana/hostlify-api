package com.hostlify.module.auth.controller;

import com.hostlify.module.auth.service.AuthUserService;
import com.hostlify.shared.dto.ApiResponse;
import com.hostlify.shared.exception.AppException;
import com.hostlify.shared.security.HostelAccess;
import com.hostlify.shared.security.SimpleRateLimiter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** The signed-in user's own account (any role). */
@RestController
@RequestMapping("/api/v1/account")
@Tag(name = "Account")
public class AccountController {

    private final AuthUserService auth;
    private final SimpleRateLimiter limiter;

    public AccountController(AuthUserService auth, SimpleRateLimiter limiter) {
        this.auth = auth;
        this.limiter = limiter;
    }

    @PostMapping("/change-password")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Change my password (needs the current one)")
    public ApiResponse<com.hostlify.module.auth.dto.AuthResponse> changePassword(@RequestBody Map<String, String> body) {
        Long userId = HostelAccess.principal().getUserId();
        if (!limiter.allow("account:pw:" + userId, 10, 900)) {
            throw new AppException("Too many attempts. Please wait a few minutes.", HttpStatus.TOO_MANY_REQUESTS);
        }
        return ApiResponse.ok(auth.changePassword(userId, body.get("currentPassword"), body.get("newPassword")),
                "Password changed. Other devices have been signed out.");
    }
}
