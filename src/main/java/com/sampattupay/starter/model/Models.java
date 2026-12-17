package com.sampattupay.starter.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.math.BigDecimal;
import java.util.List;

public final class Models {

    private Models() {}

    public record Product(
            String id,
            String slug,
            String name,
            String category,
            BigDecimal price,
            BigDecimal mrp,
            double rating,
            String badge,
            String accent,
            String icon,
            boolean isDigital,
            String description
    ) {}

    public record OrderBump(
            String id,
            String title,
            String subtitle,
            BigDecimal price,
            BigDecimal originalPrice,
            String badge
    ) {}

    public record PromoCode(
            String code,
            String type,
            BigDecimal value,
            BigDecimal minOrder,
            String label
    ) {}

    public record CheckoutTotals(
            BigDecimal itemsSubtotal,
            BigDecimal bumpSubtotal,
            BigDecimal subtotal,
            BigDecimal discount,
            BigDecimal shipping,
            BigDecimal total
    ) {}

    public record OrderItem(
            String slug,
            String name,
            BigDecimal price,
            int quantity
    ) {}

    public record OrderRecord(
            String orderId,
            String customerName,
            String customerEmail,
            String customerPhone,
            String shippingAddress,
            List<OrderItem> items,
            boolean includeOrderBump,
            String promoCode,
            CheckoutTotals totals,
            String paymentStatus,
            String payloomReference,
            String utr,
            String payerName,
            String upiApp,
            String receiptUrl,
            String createdAt,
            String updatedAt
    ) {
        public OrderRecord withPaymentUpdate(
                String nextStatus,
                String nextRef,
                String nextUtr,
                String nextPayer,
                String nextApp,
                String nextReceipt,
                String nextUpdatedAt
        ) {
            return new OrderRecord(
                    orderId,
                    customerName,
                    customerEmail,
                    customerPhone,
                    shippingAddress,
                    items,
                    includeOrderBump,
                    promoCode,
                    totals,
                    nextStatus,
                    nextRef != null && !nextRef.isBlank() ? nextRef : payloomReference,
                    nextUtr != null && !nextUtr.isBlank() ? nextUtr : utr,
                    nextPayer != null && !nextPayer.isBlank() ? nextPayer : payerName,
                    nextApp != null && !nextApp.isBlank() ? nextApp : upiApp,
                    nextReceipt != null && !nextReceipt.isBlank() ? nextReceipt : receiptUrl,
                    createdAt,
                    nextUpdatedAt
            );
        }
    }

    public record WebhookLogEntry(
            String id,
            String eventId,
            String eventName,
            String orderId,
            boolean signatureValid,
            String signatureVersion,
            int httpStatus,
            String note,
            String createdAt
    ) {}

    public record ModalConfig(
            String apiKey,
            String sdkUrl,
            BigDecimal amount,
            String title,
            String orderId,
            String customerName
    ) {}

    public record CheckoutItemInput(
            @NotBlank String slug,
            @Min(1) @Max(20) int quantity
    ) {}

    public record CheckoutRequest(
            @NotEmpty @Valid List<CheckoutItemInput> items,
            String customerName,
            String customerEmail,
            String customerPhone,
            String shippingAddress,
            boolean includeOrderBump,
            String promoCode
    ) {}

    public record CaptureRequest(
            String referenceCode,
            String utr,
            String payerName,
            String upiApp,
            String receiptUrl,
            String status
    ) {}
}
