package com.sampattupay.starter.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

/**
 * Constant-time HMAC-SHA256 webhook signer and verifier using MessageDigest.isEqual().
 */
@Service
public class HmacWebhookVerifier {

    public record SignedHeaders(String timestamp, String signatureV1, String signatureV2) {}

    public record VerificationResult(boolean valid, String version, String reason) {}

    public SignedHeaders signPayload(byte[] rawBody, String secret, long timestampSeconds) {
        String ts = String.valueOf(timestampSeconds);
        String sigV1 = hmacSha256Hex(secret, rawBody);
        byte[] prefix = (ts + ".").getBytes(StandardCharsets.UTF_8);
        byte[] v2Input = new byte[prefix.length + rawBody.length];
        System.arraycopy(prefix, 0, v2Input, 0, prefix.length);
        System.arraycopy(rawBody, 0, v2Input, prefix.length, rawBody.length);
        String sigV2 = hmacSha256Hex(secret, v2Input);
        return new SignedHeaders(ts, sigV1, sigV2);
    }

    public VerificationResult verify(
            byte[] rawBody,
            String secret,
            String signatureV2,
            String timestamp,
            String signatureV1,
            long toleranceSeconds,
            long nowSeconds
    ) {
        if (secret == null || secret.isBlank()) {
            return new VerificationResult(false, "none", "SAMPATTUPAY_WEBHOOK_SECRET is not configured.");
        }

        String cleanV2 = signatureV2 == null ? "" : signatureV2.trim().toLowerCase();
        String cleanTs = timestamp == null ? "" : timestamp.trim();
        String cleanV1 = signatureV1 == null ? "" : signatureV1.trim().toLowerCase();

        if (!cleanV2.isEmpty() && !cleanTs.isEmpty()) {
            long tsVal;
            try {
                tsVal = Long.parseLong(cleanTs);
            } catch (NumberFormatException ex) {
                return new VerificationResult(false, "v2", "Invalid X-PayLoom-Timestamp header.");
            }

            if (Math.abs(nowSeconds - tsVal) > toleranceSeconds) {
                return new VerificationResult(false, "v2", "Webhook timestamp is outside the allowed replay window.");
            }

            byte[] prefix = (cleanTs + ".").getBytes(StandardCharsets.UTF_8);
            byte[] v2Input = new byte[prefix.length + rawBody.length];
            System.arraycopy(prefix, 0, v2Input, 0, prefix.length);
            System.arraycopy(rawBody, 0, v2Input, prefix.length, rawBody.length);

            String expectedV2 = hmacSha256Hex(secret, v2Input);
            if (constantTimeEquals(expectedV2, cleanV2)) {
                return new VerificationResult(true, "v2", "Verified via X-PayLoom-Signature-V2.");
            }
            return new VerificationResult(false, "v2", "X-PayLoom-Signature-V2 mismatch.");
        }

        if (!cleanV1.isEmpty()) {
            String expectedV1 = hmacSha256Hex(secret, rawBody);
            if (constantTimeEquals(expectedV1, cleanV1)) {
                return new VerificationResult(true, "v1", "Verified via X-PayLoom-Signature (V1 fallback).");
            }
            return new VerificationResult(false, "v1", "X-PayLoom-Signature mismatch.");
        }

        return new VerificationResult(false, "none", "Missing X-PayLoom-Signature-V2 / X-PayLoom-Signature headers.");
    }

    public VerificationResult verifyNow(
            byte[] rawBody,
            String secret,
            String signatureV2,
            String timestamp,
            String signatureV1,
            long toleranceSeconds
    ) {
        return verify(rawBody, secret, signatureV2, timestamp, signatureV1, toleranceSeconds, Instant.now().getEpochSecond());
    }

    private static boolean constantTimeEquals(String expected, String provided) {
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8)
        );
    }

    private static String hmacSha256Hex(String secret, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 unavailable", ex);
        }
    }
}
