package com.sampattupay.starter.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sampattupay.starter.config.SampattuPayProperties;
import com.sampattupay.starter.model.Models.OrderRecord;
import com.sampattupay.starter.model.Models.WebhookLogEntry;
import com.sampattupay.starter.service.HmacWebhookVerifier;
import com.sampattupay.starter.service.OrderStoreService;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Raw-body HMAC-SHA256 webhook controller.
 * Accepts `@RequestBody byte[] rawBody` so JSON deserialization never alters the signed bytes.
 */
@RestController
public class WebhookController {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Set<String> PAID_EVENTS = Set.of("payment.approved", "payment.paid", "payment.succeeded");
    private static final Set<String> FAILED_EVENTS = Set.of("payment.failed", "payment.expired", "payment.rejected");

    private final HmacWebhookVerifier verifier;
    private final OrderStoreService orderStore;
    private final SampattuPayProperties props;
    private final ObjectMapper objectMapper;

    public WebhookController(
            HmacWebhookVerifier verifier,
            OrderStoreService orderStore,
            SampattuPayProperties props,
            ObjectMapper objectMapper
    ) {
        this.verifier = verifier;
        this.orderStore = orderStore;
        this.props = props;
        this.objectMapper = objectMapper;
    }

    @PostMapping({"/api/webhooks/sampattupay", "/api/webhooks/payloom"})
    public ResponseEntity<Map<String, Object>> handleWebhook(
            @RequestBody(required = false) byte[] bodyBytes,
            @RequestHeader(value = "X-PayLoom-Signature-V2", required = false, defaultValue = "") String sigV2,
            @RequestHeader(value = "X-PayLoom-Signature", required = false, defaultValue = "") String sigV1,
            @RequestHeader(value = "X-PayLoom-Timestamp", required = false, defaultValue = "") String timestamp,
            @RequestHeader(value = "X-PayLoom-Event", required = false, defaultValue = "") String headerEvent,
            @RequestHeader(value = "X-PayLoom-Event-Id", required = false, defaultValue = "") String headerEventId
    ) {
        byte[] rawBody = bodyBytes == null ? new byte[0] : bodyBytes;
        var check = verifier.verifyNow(
                rawBody,
                props.getWebhookSecret(),
                sigV2,
                timestamp,
                sigV1,
                props.getWebhookToleranceSeconds()
        );

        JsonNode root = parseJsonQuietly(rawBody);
        JsonNode dataNode = root.path("data");

        String eventName = firstNonBlank(root.path("event").asText(""), headerEvent, "unknown");
        String eventId = firstNonBlank(root.path("event_id").asText(""), headerEventId, "evt_" + sha256Prefix(rawBody));
        String orderId = firstNonBlank(root.path("order_id").asText(""), dataNode.path("order_id").asText(""), "unknown");

        if (!check.valid()) {
            orderStore.appendWebhookLog(new WebhookLogEntry(
                    randomHex(6),
                    eventId,
                    eventName,
                    orderId,
                    false,
                    check.version(),
                    401,
                    check.reason(),
                    Instant.now().toString()
            ));
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("ok", false, "error", check.reason()));
        }

        if (!orderStore.tryClaimEventId(eventId)) {
            orderStore.appendWebhookLog(new WebhookLogEntry(
                    randomHex(6),
                    eventId,
                    eventName,
                    orderId,
                    true,
                    check.version(),
                    200,
                    "Duplicate event_id ignored idempotently.",
                    Instant.now().toString()
            ));
            return ResponseEntity.ok(Map.of("ok", true, "duplicate", true, "eventId", eventId));
        }

        Optional<OrderRecord> orderOpt = "unknown".equals(orderId) ? Optional.empty() : orderStore.getOrder(orderId);
        String note = "Verified webhook received (no matching local order).";

        if (orderOpt.isPresent()) {
            OrderRecord order = orderOpt.get();
            String evLower = eventName.toLowerCase();
            if (PAID_EVENTS.contains(evLower)) {
                String ref = firstNonBlank(root.path("reference_code").asText(""), dataNode.path("reference_code").asText(""), order.payloomReference());
                String utr = firstNonBlank(root.path("utr").asText(""), dataNode.path("utr").asText(""), order.utr());
                String payer = firstNonBlank(root.path("payer_name").asText(""), dataNode.path("payer_name").asText(""), order.payerName());
                String upiApp = firstNonBlank(root.path("upi_app").asText(""), dataNode.path("upi_app").asText(""), order.upiApp());

                OrderRecord updated = order.withPaymentUpdate("PAID", ref, utr, payer, upiApp, "", Instant.now().toString());
                orderStore.saveOrder(updated);
                note = "Order " + orderId + " marked PAID (UTR " + utr + ").";
            } else if (FAILED_EVENTS.contains(evLower)) {
                if (!"PAID".equals(order.paymentStatus())) {
                    OrderRecord updated = order.withPaymentUpdate("FAILED", "", "", "", "", "", Instant.now().toString());
                    orderStore.saveOrder(updated);
                }
                note = "Order " + orderId + " marked FAILED (" + eventName + ").";
            }
        }

        orderStore.appendWebhookLog(new WebhookLogEntry(
                randomHex(6),
                eventId,
                eventName,
                orderId,
                true,
                check.version(),
                200,
                note,
                Instant.now().toString()
        ));

        return ResponseEntity.ok(Map.of(
                "ok", true,
                "eventId", eventId,
                "orderId", orderId,
                "signatureVersion", check.version(),
                "note", note
        ));
    }

    private JsonNode parseJsonQuietly(byte[] rawBody) {
        try {
            return rawBody.length == 0 ? objectMapper.createObjectNode() : objectMapper.readTree(rawBody);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return "";
    }

    private static String sha256Prefix(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            return HexFormat.of().formatHex(digest).substring(0, 12);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String randomHex(int numBytes) {
        byte[] buf = new byte[numBytes];
        RANDOM.nextBytes(buf);
        return HexFormat.of().formatHex(buf);
    }
}
