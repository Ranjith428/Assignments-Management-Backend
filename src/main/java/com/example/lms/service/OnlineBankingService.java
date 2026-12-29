package com.example.lms.service;

import com.example.lms.dto.OnlineBankingDto;
import com.example.lms.dto.PackageDto;
import com.example.lms.exception.ApiException;
import com.example.lms.exception.RateLimitExceededException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Online banking: bank login -> OTP -> package purchase.
 * SANDBOX ONLY: no bank is contacted and no SMS is sent. It works only when payment.test-mode=true and
 * accepts only the test sign-in below. Bank credentials are never stored or logged.
 * A real integration must redirect to a payment gateway / bank page and must not collect bank passwords here.
 * State is in memory, so it assumes a single server instance (like the card failure counter).
 */
@Service
@RequiredArgsConstructor
public class OnlineBankingService {

    private static final String TEST_USER_ID = "testuser";
    private static final String TEST_PASSWORD = "Test@123";
    private static final String TEST_OTP = "111111";

    private static final Duration OTP_VALIDITY = Duration.ofMinutes(5);
    private static final Duration RESEND_COOLDOWN = Duration.ofSeconds(30);
    private static final Duration FAILURE_WINDOW = Duration.ofMinutes(10);
    private static final int MAX_FAILURES = 5;

    private static final List<OnlineBankingDto.Bank> BANKS = List.of(
            bank("SBI", "State Bank of India", "SBI", true),
            bank("HDFC", "HDFC Bank", "HDFC", true),
            bank("ICICI", "ICICI Bank", "ICICI", true),
            bank("AXIS", "Axis Bank", "Axis", true),
            bank("CANARA", "Canara Bank", "Canara", true),
            bank("INDIAN", "Indian Bank", "Indian Bank", true),
            bank("KOTAK", "Kotak Mahindra Bank", "Kotak", false),
            bank("PNB", "Punjab National Bank", "PNB", false),
            bank("BOB", "Bank of Baroda", "BoB", false),
            bank("UNION", "Union Bank of India", "Union", false),
            bank("IDFC", "IDFC FIRST Bank", "IDFC", false),
            bank("YES", "Yes Bank", "Yes Bank", false),
            bank("INDUSIND", "IndusInd Bank", "IndusInd", false));

    private final PackageService packageService;

    @Value("${payment.test-mode:false}")
    private boolean paymentTestMode;

    /** One open payment per admin: a new bank login replaces the previous one. */
    private final ConcurrentHashMap<Long, Session> sessions = new ConcurrentHashMap<>();
    /** userId -> {failed bank logins, window start}. */
    private final ConcurrentHashMap<Long, long[]> failedLogins = new ConcurrentHashMap<>();

    private static final class Session {
        final String id = UUID.randomUUID().toString();
        final Long packageId;
        Instant otpExpiresAt;
        Instant resendAt;
        int wrongOtps;
        /** Set once paid, so a retry after a lost response never buys twice. */
        PackageDto.MySubscription result;

        Session(Long packageId) {
            this.packageId = packageId;
        }
    }

    public List<OnlineBankingDto.Bank> banks(String search) {
        String query = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        if (query.length() > 100) {
            throw new ApiException("Search text cannot exceed 100 characters.", HttpStatus.BAD_REQUEST);
        }
        return BANKS.stream()
                .filter(b -> b.getName().toLowerCase(Locale.ROOT).contains(query)
                        || b.getShortName().toLowerCase(Locale.ROOT).contains(query))
                .toList();
    }

    public OnlineBankingDto.Challenge login(Long userId, OnlineBankingDto.LoginRequest request) {
        requireUser(userId);
        requireTestMode();
        if (BANKS.stream().noneMatch(b -> b.getCode().equals(request.getBankCode()))) {
            throw new ApiException("Please select a bank", HttpStatus.BAD_REQUEST);
        }
        packageService.requirePurchasablePackage(userId, request.getPackageId());

        long now = System.currentTimeMillis();
        long[] failures = failedLogins.compute(userId, (k, v) ->
                (v == null || now - v[1] > FAILURE_WINDOW.toMillis()) ? new long[]{0, now} : v);
        if (failures[0] >= MAX_FAILURES) {
            throw new RateLimitExceededException("Too many failed login attempts. Please try again later.");
        }
        // 400, not 401: a 401 would log the admin out of the LMS.
        if (!(matches(request.getUserId(), TEST_USER_ID) & matches(request.getPassword(), TEST_PASSWORD))) {
            failures[0]++;
            throw new ApiException("Invalid User ID or password.", HttpStatus.BAD_REQUEST);
        }
        failedLogins.remove(userId);

        Session session = new Session(request.getPackageId());
        startOtp(session);
        sessions.put(userId, session);
        return challenge(session);
    }

    public OnlineBankingDto.Challenge resend(Long userId, String challengeId) {
        requireTestMode();
        Session session = session(userId, challengeId);
        synchronized (session) {
            long waitMs = Duration.between(Instant.now(), session.resendAt).toMillis();
            if (waitMs > 0) {
                throw new RateLimitExceededException(
                        "Please wait " + ((waitMs + 999) / 1000) + " seconds before requesting another OTP.");
            }
            startOtp(session);
            return challenge(session);
        }
    }

    public PackageDto.MySubscription verify(Long userId, OnlineBankingDto.VerifyRequest request) {
        requireTestMode();
        Session session = session(userId, request.getChallengeId());
        synchronized (session) {
            if (sessions.get(userId) != session) {
                throw sessionEnded();
            }
            boolean otpOk = matches(request.getOtp(), TEST_OTP);
            if (session.result != null && otpOk) {
                return session.result;
            }
            if (Instant.now().isAfter(session.otpExpiresAt)) {
                throw new ApiException("This OTP has expired. Select Resend OTP and try again.", HttpStatus.BAD_REQUEST);
            }
            if (!otpOk) {
                if (++session.wrongOtps >= MAX_FAILURES) {
                    sessions.remove(userId, session);
                    throw new ApiException("Too many incorrect OTP attempts. Please log in to your bank again.",
                            HttpStatus.GONE);
                }
                throw new ApiException("Invalid OTP. Please enter a valid OTP.", HttpStatus.BAD_REQUEST);
            }
            // If this throws, the transaction rolls back and the admin can retry.
            session.result = packageService.purchaseAfterBankPayment(userId, session.packageId, request.getBilling());
            return session.result;
        }
    }

    private Session session(Long userId, String challengeId) {
        requireUser(userId);
        Session session = sessions.get(userId);
        if (session == null || !session.id.equals(challengeId)) {
            throw sessionEnded();
        }
        return session;
    }

    private void startOtp(Session session) {
        Instant now = Instant.now();
        session.otpExpiresAt = now.plus(OTP_VALIDITY);
        session.resendAt = now.plus(RESEND_COOLDOWN);
    }

    private static OnlineBankingDto.Challenge challenge(Session session) {
        return new OnlineBankingDto.Challenge(session.id, OTP_VALIDITY.toSeconds(), RESEND_COOLDOWN.toSeconds());
    }

    private void requireTestMode() {
        if (!paymentTestMode) {
            throw new ApiException("Online payment is not available right now.", HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private static void requireUser(Long userId) {
        if (userId == null) {
            throw new ApiException("Authentication is required to access this resource.", HttpStatus.UNAUTHORIZED);
        }
    }

    private static ApiException sessionEnded() {
        return new ApiException("This bank session has ended. Please log in to your bank again.", HttpStatus.GONE);
    }

    private static boolean matches(String actual, String expected) {
        return MessageDigest.isEqual(actual.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8));
    }

    private static OnlineBankingDto.Bank bank(String code, String name, String shortName, boolean featured) {
        return new OnlineBankingDto.Bank(code, name, shortName, featured);
    }
}
