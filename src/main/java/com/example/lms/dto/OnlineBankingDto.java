package com.example.lms.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.*;

/** Request / response bodies of /api/payments/online-banking. Secrets are excluded from toString(). */
public class OnlineBankingDto {

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Bank {
        private String code;
        private String name;
        private String shortName;
        /** true = shown before "View all banks". */
        private boolean featured;
    }

    @Data
    @NoArgsConstructor
    public static class LoginRequest {
        @NotNull(message = "Please select a package")
        @Positive(message = "Please select a package")
        private Long packageId;

        @NotBlank(message = "Please select a bank")
        @Size(max = 20, message = "Please select a bank")
        private String bankCode;

        @NotBlank(message = "Enter a valid User ID.")
        @Size(max = 50, message = "User ID must not exceed 50 characters.")
        private String userId;

        @ToString.Exclude
        @NotBlank(message = "Enter your password.")
        @Size(max = 50, message = "Password must not exceed 50 characters.")
        private String password;
    }

    @Data
    @NoArgsConstructor
    public static class ResendRequest {
        @NotBlank(message = "Please log in to your bank again.")
        private String challengeId;
    }

    @Data
    @NoArgsConstructor
    public static class VerifyRequest {
        @NotBlank(message = "Please log in to your bank again.")
        private String challengeId;

        @ToString.Exclude
        @NotBlank(message = "Enter a valid OTP.")
        @Pattern(regexp = "^[0-9]{6}$", message = "Enter a valid OTP.")
        private String otp;

        @NotNull(message = "Billing details are required")
        @Valid
        private PackageDto.BillingRequest billing;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Challenge {
        private String challengeId;
        private long expiresInSeconds;
        private long resendAfterSeconds;
    }
}
