package com.sampattupay.starter.service;

import com.sampattupay.starter.model.Models.CheckoutTotals;
import com.sampattupay.starter.model.Models.OrderBump;
import com.sampattupay.starter.model.Models.Product;
import com.sampattupay.starter.model.Models.PromoCode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class CatalogService {

    private static final BigDecimal FREE_SHIPPING_THRESHOLD = new BigDecimal("999.00");
    private static final BigDecimal STANDARD_SHIPPING_FEE = new BigDecimal("49.00");

    private final List<Product> products = List.of(
            new Product(
                    "prod-live-test",
                    "sampattupay-live-test-pass",
                    "SampattuPay ₹1 Live UPI Test Pass",
                    "Developer",
                    new BigDecimal("1.00"),
                    new BigDecimal("10.00"),
                    5.0,
                    "₹1 Live Test",
                    "linear-gradient(135deg, #4f46e5 0%, #7c3aed 100%)",
                    "⚡",
                    true,
                    "Test Spring Boot 3 checkout APIs, payment.js modal, and raw-body HMAC-SHA256 webhooks live for ₹1."
            ),
            new Product(
                    "prod-keyboard",
                    "aero-75-keyboard",
                    "Aero 75% Aluminum Mechanical Keyboard",
                    "Workspace",
                    new BigDecimal("3499.00"),
                    new BigDecimal("4999.00"),
                    4.9,
                    "Bestseller",
                    "linear-gradient(135deg, #0f172a 0%, #334155 100%)",
                    "⌨️",
                    false,
                    "Tri-mode wireless gasket-mount mechanical keyboard with hot-swappable tactile switches and 4000mAh battery."
            ),
            new Product(
                    "prod-anc",
                    "pulse-anc-headphones",
                    "Pulse Studio Adaptive ANC Headphones",
                    "Audio",
                    new BigDecimal("2799.00"),
                    new BigDecimal("3999.00"),
                    4.8,
                    "30% OFF",
                    "linear-gradient(135deg, #1e1b4b 0%, #4338ca 100%)",
                    "🎧",
                    false,
                    "45dB hybrid active noise cancellation, 40mm titanium drivers, and 48-hour USB-C battery life."
            ),
            new Product(
                    "prod-watch",
                    "chrono-amoled-watch",
                    "Chrono Ultra AMOLED Smart Watch",
                    "Wearables",
                    new BigDecimal("2499.00"),
                    new BigDecimal("3699.00"),
                    4.7,
                    "New",
                    "linear-gradient(135deg, #064e3b 0%, #059669 100%)",
                    "⌚",
                    false,
                    "1.43-inch 60Hz always-on AMOLED sapphire display with dual-band GPS and 5 ATM water resistance."
            ),
            new Product(
                    "prod-gan",
                    "nova-65w-gan-charger",
                    "Nova 65W 3-Port GaN Fast Charger",
                    "Power",
                    new BigDecimal("1499.00"),
                    new BigDecimal("2199.00"),
                    4.9,
                    "Top Rated",
                    "linear-gradient(135deg, #7c2d12 0%, #ea580c 100%)",
                    "🔌",
                    false,
                    "Pocket-sized 65W Gallium Nitride PD 3.0 charger for laptops, tablets, and smartphones."
            ),
            new Product(
                    "prod-lamp",
                    "lumina-desk-lamp",
                    "Lumina CRI 95+ Architect Desk Lamp",
                    "Workspace",
                    new BigDecimal("1699.00"),
                    new BigDecimal("2499.00"),
                    4.8,
                    "Studio Pick",
                    "linear-gradient(135deg, #3b0764 0%, #9333ea 100%)",
                    "💡",
                    false,
                    "Flicker-free asymmetric studio desk bar with 5 color temperatures and integrated USB-C output."
            )
    );

    private final Map<String, Product> productsBySlug = products.stream()
            .collect(Collectors.toUnmodifiableMap(Product::slug, Function.identity()));

    private final OrderBump orderBump = new OrderBump(
            "priority-shield",
            "Priority Express Dispatch + 1-Year Accidental Shield",
            "Same-day insured shipping with instant 1-tap replacement protection",
            new BigDecimal("99.00"),
            new BigDecimal("249.00"),
            "60% OFF"
    );

    private final List<PromoCode> promoCodes = List.of(
            new PromoCode("PAYLOOM10", "percent", new BigDecimal("10"), new BigDecimal("500.00"), "10% off orders ₹500+"),
            new PromoCode("WELCOME200", "flat", new BigDecimal("200"), new BigDecimal("1000.00"), "₹200 off orders ₹1,000+"),
            new PromoCode("FREESHIP", "freeship", BigDecimal.ZERO, new BigDecimal("1.00"), "Free express shipping")
    );

    public List<Product> getProducts() {
        return products;
    }

    public Optional<Product> findBySlug(String slug) {
        return Optional.ofNullable(productsBySlug.get(slug));
    }

    public OrderBump getOrderBump() {
        return orderBump;
    }

    public List<PromoCode> getPromoCodes() {
        return promoCodes;
    }

    public record PricedLine(Product product, int quantity) {}

    public CheckoutTotals calculateTotals(List<PricedLine> lines, boolean includeOrderBump, String promoCode) {
        if (lines == null || lines.isEmpty()) {
            BigDecimal z = scale(BigDecimal.ZERO);
            return new CheckoutTotals(z, z, z, z, z, z);
        }

        BigDecimal itemsSubtotal = BigDecimal.ZERO;
        boolean digitalOnly = !includeOrderBump;
        for (PricedLine line : lines) {
            itemsSubtotal = itemsSubtotal.add(line.product().price().multiply(BigDecimal.valueOf(line.quantity())));
            if (!line.product().isDigital()) {
                digitalOnly = false;
            }
        }
        itemsSubtotal = scale(itemsSubtotal);
        BigDecimal bumpSubtotal = includeOrderBump ? scale(orderBump.price()) : scale(BigDecimal.ZERO);
        BigDecimal subtotal = scale(itemsSubtotal.add(bumpSubtotal));

        String cleanCode = promoCode == null ? "" : promoCode.trim().toUpperCase();
        Optional<PromoCode> promoOpt = promoCodes.stream()
                .filter(p -> p.code().equals(cleanCode))
                .findFirst();

        BigDecimal discount = scale(BigDecimal.ZERO);
        boolean freeShipByPromo = false;

        if (promoOpt.isPresent() && subtotal.compareTo(promoOpt.get().minOrder()) >= 0) {
            PromoCode promo = promoOpt.get();
            switch (promo.type()) {
                case "percent" -> discount = scale(
                        subtotal.multiply(promo.value()).divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP)
                );
                case "flat" -> discount = scale(subtotal.min(promo.value()));
                case "freeship" -> freeShipByPromo = true;
                default -> {}
            }
        }

        BigDecimal afterDiscount = scale(subtotal.subtract(discount).max(BigDecimal.ZERO));
        BigDecimal shipping = (digitalOnly || freeShipByPromo || afterDiscount.compareTo(FREE_SHIPPING_THRESHOLD) >= 0)
                ? scale(BigDecimal.ZERO)
                : scale(STANDARD_SHIPPING_FEE);
        BigDecimal total = scale(afterDiscount.add(shipping).max(BigDecimal.ONE));

        return new CheckoutTotals(itemsSubtotal, bumpSubtotal, subtotal, discount, shipping, total);
    }

    private static BigDecimal scale(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
