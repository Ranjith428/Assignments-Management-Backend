package com.example.lms.controller;

import com.example.lms.config.AuthPrincipal;
import com.example.lms.dto.OnlineBankingDto;
import com.example.lms.dto.PackageDto;
import com.example.lms.service.OnlineBankingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Company admin pays for a package by online banking. The buyer always comes from the JWT. */
@RestController
@RequestMapping("/api/payments/online-banking")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class OnlineBankingController {

    private final OnlineBankingService onlineBankingService;

    @GetMapping("/banks")
    public ResponseEntity<List<OnlineBankingDto.Bank>> banks(@RequestParam(required = false) String search) {
        return ResponseEntity.ok(onlineBankingService.banks(search));
    }

    @PostMapping("/login")
    public ResponseEntity<OnlineBankingDto.Challenge> login(
            @Valid @RequestBody OnlineBankingDto.LoginRequest request, Authentication authentication) {
        return ResponseEntity.ok(onlineBankingService.login(userIdOf(authentication), request));
    }

    @PostMapping("/resend-otp")
    public ResponseEntity<OnlineBankingDto.Challenge> resend(
            @Valid @RequestBody OnlineBankingDto.ResendRequest request, Authentication authentication) {
        return ResponseEntity.ok(onlineBankingService.resend(userIdOf(authentication), request.getChallengeId()));
    }

    @PostMapping("/verify-otp")
    public ResponseEntity<PackageDto.MySubscription> verify(
            @Valid @RequestBody OnlineBankingDto.VerifyRequest request, Authentication authentication) {
        return ResponseEntity.ok(onlineBankingService.verify(userIdOf(authentication), request));
    }

    private static Long userIdOf(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
            return principal.getId();
        }
        return null;
    }
}
