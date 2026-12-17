package com.sampattupay.starter.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sampattupay.starter.config.SampattuPayProperties;
import com.sampattupay.starter.model.Models.CaptureRequest;
import com.sampattupay.starter.model.Models.CheckoutItemInput;
import com.sampattupay.starter.model.Models.CheckoutRequest;
import com.sampattupay.starter.model.Models.CheckoutTotals;
import com.sampattupay.starter.model.Models.ModalConfig;
import com.sampattupay.starter.model.Models.OrderItem;
import com.sampattupay.starter.model.Models.OrderRecord;
import com.sampattupay.starter.model.Models.Product;
import com.sampattupay.starter.model.Models.WebhookLogEntry;
import com.sampattupay.starter.service.CatalogService;
import com.sampattupay.starter.service.CatalogService.PricedLine;
import com.sampattupay.starter.service.HmacWebhookVerifier;
import com.sampattupay.starter.service.OrderStoreService;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class CheckoutController {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DateTimeFormatter ORDER_DATE_FMT =
            DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);

    private final CatalogService catalogService;
    private final OrderStoreService orderStore;
    private final HmacWebhookVerifier verifier;
    private final SampattuPayProperties props;
    private final ObjectMapper objectMapper;

    public CheckoutController(
            CatalogService catalogService,
            OrderStoreService orderStore,
            HmacWebhookVerifier verifier,
            SampattuPayProperties props,
            ObjectMapper objectMapper
    ) {
        this.catalogService = catalogService;
        this.orderStore = orderStore;
        this.verifier = verifier;
        this.props = props;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/config")
    public ResponseEntity<Map<String, Object>> getConfig() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("storeName", props.getStoreName());
        body.put("isLiveKey", props.isLiveKeyConfigured());
        body.put("products", catalogService.getProducts());
        body.put("promoCodes", catalogService.getPromoCodes());
        body.put("orderBump", catalogService.getOrderBump());
        body.put("orders", orderStore.listOrders());
        body.put("webhookLogs", orderStore.listWebhookLogs());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    @PostMapping("/checkout/sessions")
    public ResponseEntity<Map<String, Object>> createCheckoutSession(@Valid @RequestBody CheckoutRequest req) {
        List<PricedLine> lines = new ArrayList<>();
        List<OrderItem> resolvedItems = new ArrayList<>();

        for (CheckoutItemInput input : req.items()) {
            Optional<Product> productOpt = catalogService.findBySlug(input.slug());
            if (productOpt.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("ok", false, "error", "Unknown product: " + input.slug()));
            }
            Product p = productOpt.get();
            lines.add(new PricedLine(p, input.quantity()));
            resolvedItems.add(new OrderItem(p.slug(), p.name(), p.price(), input.quantity()));
        }

        String promoCode = req.promoCode() == null ? "" : req.promoCode().trim().toUpperCase();
        CheckoutTotals totals = catalogService.calculateTotals(lines, req.includeOrderBump(), promoCode);

        String nowIso = Instant.now().toString();
        String orderId = generateOrderId();
        String customerName = safeText(req.customerName(), "Guest Customer", 120);
        String customerEmail = safeText(req.customerEmail(), "customer@example.com", 160);
        String customerPhone = safeText(req.customerPhone(), "9876543210", 32);
        String shippingAddress = safeText(req.shippingAddress(), "Bengaluru, India", 300);

        OrderRecord order = new OrderRecord(
                orderId,
                customerName,
                customerEmail,
                customerPhone,
                shippingAddress,
                resolvedItems,
                req.includeOrderBump(),
                promoCode,
                totals,
                "PENDING",
                "",
                "",
                "",
                "",
                "",
                nowIso,
                nowIso
        );
        orderStore.saveOrder(order);

        ModalConfig modalConfig = new ModalConfig(
                props.getApiKey(),
                props.getSdkUrl(),
                totals.total(),
                props.getStoreName() + " · " + orderId,
                orderId,
                customerName
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "ok", true,
                "order", order,
                "modalConfig", modalConfig
        ));
    }

    @GetMapping("/orders/{orderId}/status")
    public ResponseEntity<Map<String, Object>> getOrderStatus(@PathVariable String orderId) {
        Optional<OrderRecord> orderOpt = orderStore.getOrder(orderId);
        if (orderOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("ok", false, "error", "Order not found."));
        }
        OrderRecord order = orderOpt.get();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("orderId", order.orderId());
        body.put("paymentStatus", order.paymentStatus());
        body.put("total", order.totals().total());
        body.put("payloomReference", order.payloomReference());
        body.put("utr", order.utr());
        body.put("upiApp", order.upiApp());
        body.put("updatedAt", order.updatedAt());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    @PostMapping("/orders/{orderId}/capture")
    public ResponseEntity<Map<String, Object>> captureBrowserPayment(
            @PathVariable String orderId,
            @RequestBody CaptureRequest req
    ) {
        Optional<OrderRecord> orderOpt = orderStore.getOrder(orderId);
        if (orderOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("ok", false, "error", "Order not found."));
        }
        OrderRecord existing = orderOpt.get();
        String stLow = req.status() == null ? "" : req.status().trim().toLowerCase();
        String nextStatus = ("PAID".equals(existing.paymentStatus()) || "approved".equals(stLow) || "paid".equals(stLow))
                ? "PAID"
                : "UNDER_REVIEW";

        OrderRecord updated = existing.withPaymentUpdate(
                nextStatus,
                req.referenceCode(),
                req.utr(),
                req.payerName(),
                req.upiApp(),
                req.receiptUrl(),
                Instant.now().toString()
        );
        orderStore.saveOrder(updated);
        return ResponseEntity.ok(Map.of("ok", true, "order", updated));
    }

    @GetMapping("/orders")
    public ResponseEntity<Map<String, Object>> listOrdersAndLogs() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of(
                "ok", true,
                "orders", orderStore.listOrders(),
                "webhookLogs", orderStore.listWebhookLogs()
        ));
    }

    @PostMapping("/orders/{orderId}/simulate-webhook")
    public ResponseEntity<Map<String, Object>> simulateSignedWebhook(@PathVariable String orderId) throws Exception {
        Optional<OrderRecord> orderOpt = orderStore.getOrder(orderId);
        if (orderOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("ok", false, "error", "Order not found."));
        }
        OrderRecord order = orderOpt.get();
        String secret = props.getWebhookSecret().isBlank() ? "whsec_local_springboot_sandbox_secret" : props.getWebhookSecret();
        String eventId = "evt_sim_" + randomHex(5);
        String utr = "4352" + (10000000 + RANDOM.nextInt(89999999));
        String ref = "PLM-SB-" + orderId.substring(Math.max(0, orderId.length() - 6));

        Map<String, Object> payload = Map.of(
                "event_id", eventId,
                "event", "payment.approved",
                "order_id", orderId,
                "reference_code", ref,
                "utr", utr,
                "payer_name", order.customerName(),
                "upi_app", "PhonePe (HMAC-V2 Simulated)"
        );
        byte[] rawBody = objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
        long nowSec = Instant.now().getEpochSecond();
        var signed = verifier.signPayload(rawBody, secret, nowSec);
        var check = verifier.verify(rawBody, secret, signed.signatureV2(), signed.timestamp(), signed.signatureV1(), props.getWebhookToleranceSeconds(), nowSec);

        if (!check.valid() || !orderStore.tryClaimEventId(eventId)) {
            return ResponseEntity.badRequest().body(Map.of("ok", false, "error", check.reason()));
        }

        OrderRecord updated = order.withPaymentUpdate(
                "PAID",
                ref,
                utr,
                order.customerName(),
                "PhonePe (HMAC-V2 Simulated)",
                "",
                Instant.now().toString()
        );
        orderStore.saveOrder(updated);

        WebhookLogEntry log = new WebhookLogEntry(
                randomHex(6),
                eventId,
                "payment.approved",
                orderId,
                true,
                check.version(),
                200,
                "Order " + orderId + " marked PAID via Spring Boot HMAC-V2 simulation",
                Instant.now().toString()
        );
        orderStore.appendWebhookLog(log);

        return ResponseEntity.ok(Map.of("ok", true, "order", updated, "log", log));
    }

    private static String generateOrderId() {
        return "ORD-" + ORDER_DATE_FMT.format(Instant.now()) + "-" + randomHex(3).toUpperCase();
    }

    private static String randomHex(int numBytes) {
        byte[] buf = new byte[numBytes];
        RANDOM.nextBytes(buf);
        return HexFormat.of().formatHex(buf);
    }

    private static String safeText(String val, String fallback, int maxLen) {
        String s = (val == null || val.isBlank()) ? fallback : val.trim();
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }
}
