package com.shopsphere.order.service;

import com.shopsphere.order.entity.CustomerOrder;
import com.shopsphere.order.enums.OrderStatus;
import com.shopsphere.order.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/** Turns order changes into outbox events: OrderPlaced, OrderCancelled, OrderExpired, OrderShipped, OrderDelivered. */
@Component
@RequiredArgsConstructor
public class OrderEvents {

    private static final Map<OrderStatus, String[]> STATUS_EVENTS = Map.of(
            OrderStatus.CANCELLED, new String[]{"OrderCancelled", "order.cancelled"},
            OrderStatus.EXPIRED, new String[]{"OrderExpired", "order.expired"},
            OrderStatus.SHIPPED, new String[]{"OrderShipped", "order.shipped"},
            OrderStatus.DELIVERED, new String[]{"OrderDelivered", "order.delivered"});

    private final OutboxService outboxService;

    public void placed(CustomerOrder order) {
        Map<String, Object> data = base(order);
        data.put("expiresAt", order.getExpiresAt());
        data.put("items", order.getItems().stream()
                .map(item -> Map.<String, Object>of("productId", item.getProductId(), "productName", item.getProductName(),
                        "quantity", item.getQuantity(), "unitPrice", item.getUnitPrice(), "lineTotal", item.getLineTotal()))
                .toList());
        record("OrderPlaced", "order.placed", order, data);
    }

    /** Records an event for statuses customers are told about; other statuses produce none. */
    public void statusChanged(CustomerOrder order, String note) {
        String[] event = STATUS_EVENTS.get(order.getStatus());
        if (event != null) {
            Map<String, Object> data = base(order);
            data.put("note", note);
            record(event[0], event[1], order, data);
        }
    }

    private void record(String type, String routingKey, CustomerOrder order, Map<String, Object> data) {
        outboxService.record(type, routingKey, order.getId().toString(), order.getUserId(), order.getUserEmail(), data);
    }

    private static Map<String, Object> base(CustomerOrder order) {
        Map<String, Object> data = new HashMap<>();
        data.put("orderId", order.getId());
        data.put("orderNumber", order.getOrderNumber());
        data.put("status", order.getStatus());
        data.put("totalAmount", order.getTotalAmount());
        data.put("currency", order.getCurrency());
        data.put("itemCount", order.itemCount());
        return data;
    }
}
