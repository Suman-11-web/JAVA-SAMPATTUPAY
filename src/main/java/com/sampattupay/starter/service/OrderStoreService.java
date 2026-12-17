package com.sampattupay.starter.service;

import com.sampattupay.starter.model.Models.OrderRecord;
import com.sampattupay.starter.model.Models.WebhookLogEntry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import org.springframework.stereotype.Service;

/**
 * Thread-safe in-memory store for Orders, atomic event_id idempotency, and Webhook Logs.
 * Swap with Spring Data JPA / PostgreSQL in production without changing controller contracts.
 */
@Service
public class OrderStoreService {

    private final ConcurrentHashMap<String, OrderRecord> orders = new ConcurrentHashMap<>();
    private final Set<String> processedEventIds = ConcurrentHashMap.newKeySet();
    private final ConcurrentLinkedDeque<WebhookLogEntry> webhookLogs = new ConcurrentLinkedDeque<>();

    public void saveOrder(OrderRecord order) {
        orders.put(order.orderId(), order);
    }

    public Optional<OrderRecord> getOrder(String orderId) {
        return Optional.ofNullable(orders.get(orderId));
    }

    public List<OrderRecord> listOrders() {
        return orders.values().stream()
                .sorted(Comparator.comparing(OrderRecord::createdAt).reversed())
                .limit(30)
                .toList();
    }

    /**
     * Atomically marks an event ID as processed.
     *
     * @return true if this is the first time seeing eventId, false if it is a duplicate.
     */
    public boolean tryClaimEventId(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            return true;
        }
        return processedEventIds.add(eventId);
    }

    public void appendWebhookLog(WebhookLogEntry entry) {
        webhookLogs.addFirst(entry);
        while (webhookLogs.size() > 50) {
            webhookLogs.pollLast();
        }
    }

    public List<WebhookLogEntry> listWebhookLogs() {
        return new ArrayList<>(webhookLogs);
    }
}
