# SampattuPay Java 17 + Spring Boot 3 Starter Kit

Official **Java 17 + Spring Boot 3.4 (Maven)** full-stack e-commerce starter kit for **SampattuPay** (Zero-Fee UPI Payment Gateway).

## Features Included

- **Spring Boot 3 REST APIs (`CheckoutController`)**: Server-authoritative `BigDecimal` pricing, Jakarta Validation DTOs, Order Bump & promo code validation (`PAYLOOM10`, `WELCOME200`, `FREESHIP`), and typed `CheckoutSession` creation.
- **Raw `byte[]` HMAC-SHA256 Webhook Controller (`WebhookController`)**: Accepts `@RequestBody byte[]` at `POST /api/webhooks/sampattupay` and `POST /api/webhooks/payloom` so JSON deserialization never modifies signed bytes. Verifies `X-PayLoom-Signature-V2` + `X-PayLoom-Timestamp` replay window (with `X-PayLoom-Signature` V1 fallback) via constant-time `MessageDigest.isEqual()`.
- **Thread-Safe Atomic Idempotency (`OrderStoreService`)**: Deduplicates webhook retries atomically by `event_id` and records full delivery audit logs.
- **Embedded Storefront & Webhook Inspector (`src/main/resources/static/index.html`)**: ₹1 Live UPI Test Pass, `payment.js` modal integration, `Cache-Control: no-store` live status polling, printable Verified Receipts, and one-click **Simulate Signed V2 Webhook**.
- **JUnit 5 + MockMvc Test Suite (`HmacAndCheckoutTests`)**: End-to-end tests covering checkout creation, signature rejection (`401`), V2 verification (`200`), idempotent replay handling, and status polling.

## Quick Start

Requirements: Java 17+ and Maven 3.9+.

```bash
export SAMPATTUPAY_API_KEY=pk_test_replace_with_your_gateway_key
export SAMPATTUPAY_WEBHOOK_SECRET=whsec_replace_with_your_webhook_secret
mvn spring-boot:run
```

Open port `8080` in your browser.

## Run Tests & Build JAR

```bash
mvn test
mvn clean package
```

## Webhook Configuration

In SampattuPay Merchant Dashboard → **Webhooks**, append either route to your deployed origin:

```text
/api/webhooks/sampattupay
```

Compatibility alias:

```text
/api/webhooks/payloom
```
