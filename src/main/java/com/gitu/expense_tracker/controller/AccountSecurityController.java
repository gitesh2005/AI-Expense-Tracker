package com.gitu.expense_tracker.controller;

import com.gitu.expense_tracker.dto.JsonText;
import com.gitu.expense_tracker.security.ApiRateLimits;
import com.gitu.expense_tracker.security.UserPrincipal;
import com.gitu.expense_tracker.service.AccountSecurityService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.annotation.JsonDeserialize;

@RestController
@RequestMapping("/api/auth")
public class AccountSecurityController {
    private final AccountSecurityService accounts;
    private final ApiRateLimits limits;

    AccountSecurityController(AccountSecurityService accounts, ApiRateLimits limits) {
        this.accounts = accounts;
        this.limits = limits;
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<Void> forgot(@Valid @RequestBody Address request) {
        accounts.request(request.email(), AccountSecurityService.Purpose.RESET);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/request-email-verification")
    public ResponseEntity<Void> requestVerification(@AuthenticationPrincipal UserPrincipal user) {
        limits.passwordAccount(user.id());
        accounts.request(user.email(), AccountSecurityService.Purpose.VERIFY);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/reset-password")
    public ResponseEntity<Void> reset(@Valid @RequestBody Reset request) {
        accounts.reset(request.token(), request.newPassword());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/verify-email")
    public ResponseEntity<Void> verify(@Valid @RequestBody Proof request) {
        accounts.verify(request.token());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/change-password")
    public ResponseEntity<Void> change(@AuthenticationPrincipal UserPrincipal user, @Valid @RequestBody Change request) {
        limits.passwordAccount(user.id());
        accounts.change(user.id(), request.currentPassword(), request.newPassword());
        return ResponseEntity.noContent().build();
    }

    record Address(@NotBlank @Email @Size(max = 254) @JsonDeserialize(using = JsonText.class) String email) {
        @Override public String toString() { return "Account address request"; }
    }

    record Proof(@NotBlank @Size(max = 43) @JsonDeserialize(using = JsonText.class) String token) {
        @Override public String toString() { return "Email proof request"; }
    }

    record Reset(@NotBlank @Size(max = 43) @JsonDeserialize(using = JsonText.class) String token,
                 @NotBlank @Size(max = 72) @JsonDeserialize(using = JsonText.class) String newPassword) {
        @Override public String toString() { return "Password reset request"; }
    }

    record Change(@NotBlank @Size(max = 72) @JsonDeserialize(using = JsonText.class) String currentPassword,
                  @NotBlank @Size(max = 72) @JsonDeserialize(using = JsonText.class) String newPassword) {
        @Override public String toString() { return "Password change request"; }
    }
}
