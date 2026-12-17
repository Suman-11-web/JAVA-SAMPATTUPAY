package com.sampattupay.starter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sampattupay.starter.service.CatalogService;
import com.sampattupay.starter.service.CatalogService.PricedLine;
import com.sampattupay.starter.service.HmacWebhookVerifier;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "sampattupay.webhook-secret=whsec_springboot_junit_secret",
        "sampattupay.webhook-tolerance-seconds=300"
})
class HmacAndCheckoutTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private HmacWebhookVerifier verifier;

    @Autowired
    private CatalogService catalogService;

    @Test
    void verifiesV2SignatureAndRejectsTamperingOrReplay() {
        String secret = "whsec_springboot_junit_secret";
        byte[] raw = "{\"event_id\":\"evt_1\",\"event\":\"payment.approved\"}".getBytes(StandardCharsets.UTF_8);
        long now = 1766000000L;
        var signed = verifier.signPayload(raw, secret, now);

        var ok = verifier.verify(raw, secret, signed.signatureV2(), signed.timestamp(), signed.signatureV1(), 300, now + 10);
        assertThat(ok.valid()).isTrue();
        assertThat(ok.version()).isEqualTo("v2");

        var tampered = verifier.verify("{\"tampered\":true}".getBytes(StandardCharsets.UTF_8), secret, signed.signatureV2(), signed.timestamp(), "", 300, now + 10);
        assertThat(tampered.valid()).isFalse();

        var stale = verifier.verify(raw, secret, signed.signatureV2(), signed.timestamp(), "", 300, now + 601);
        assertThat(stale.valid()).isFalse();

        var v1 = verifier.verify(raw, secret, "", "", signed.signatureV1(), 300, now + 10);
        assertThat(v1.valid()).isTrue();
        assertThat(v1.version()).isEqualTo("v1");
    }

    @Test
    void calculatesBigDecimalTotalsAccurately() {
        var digitalPass = catalogService.findBySlug("sampattupay-live-test-pass").orElseThrow();
        var digitalTotals = catalogService.calculateTotals(List.of(new PricedLine(digitalPass, 1)), false, "");
        assertThat(digitalTotals.shipping()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(digitalTotals.total()).isEqualByComparingTo(new BigDecimal("1.00"));

        var charger = catalogService.findBySlug("nova-65w-gan-charger").orElseThrow();
        var promoTotals = catalogService.calculateTotals(List.of(new PricedLine(charger, 1)), true, "PAYLOOM10");
        assertThat(promoTotals.subtotal()).isEqualByComparingTo(new BigDecimal("1598.00"));
        assertThat(promoTotals.discount()).isEqualByComparingTo(new BigDecimal("159.80"));
        assertThat(promoTotals.total()).isEqualByComparingTo(new BigDecimal("1438.20"));
    }

    @Test
    void fullCheckoutWebhookIdempotencyAndPollingFlow() throws Exception {
        String createPayload = """
                {
                  "items": [{"slug": "sampattupay-live-test-pass", "quantity": 1}],
                  "customerName": "Aarav Sharma",
                  "customerEmail": "aarav@example.com"
                }
                """;

        MvcResult createRes = mockMvc.perform(post("/api/checkout/sessions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.order.totals.total").value(1.0))
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(createRes.getResponse().getContentAsString());
        String orderId = createdJson.path("order").path("orderId").asText();

        // Reject invalid signature
        mockMvc.perform(post("/api/webhooks/sampattupay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-PayLoom-Signature", "deadbeef")
                        .content("{\"event\":\"payment.approved\",\"order_id\":\"" + orderId + "\"}"))
                .andExpect(status().isUnauthorized());

        // Accept valid V2 webhook
        String webhookBody = "{\"event_id\":\"evt_sb_001\",\"event\":\"payment.approved\",\"order_id\":\""
                + orderId + "\",\"reference_code\":\"PLM-SB-99\",\"utr\":\"435299990001\",\"upi_app\":\"PhonePe\"}";
        byte[] raw = webhookBody.getBytes(StandardCharsets.UTF_8);
        var signed = verifier.signPayload(raw, "whsec_springboot_junit_secret", Instant.now().getEpochSecond());

        mockMvc.perform(post("/api/webhooks/sampattupay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-PayLoom-Signature-V2", signed.signatureV2())
                        .header("X-PayLoom-Timestamp", signed.timestamp())
                        .header("X-PayLoom-Event", "payment.approved")
                        .header("X-PayLoom-Event-Id", "evt_sb_001")
                        .content(raw))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signatureVersion").value("v2"));

        // Duplicate event_id ignored idempotently
        mockMvc.perform(post("/api/webhooks/sampattupay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-PayLoom-Signature-V2", signed.signatureV2())
                        .header("X-PayLoom-Timestamp", signed.timestamp())
                        .content(raw))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));

        // Polling reflects PAID + UTR
        mockMvc.perform(get("/api/orders/" + orderId + "/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("PAID"))
                .andExpect(jsonPath("$.utr").value("435299990001"));
    }
}
