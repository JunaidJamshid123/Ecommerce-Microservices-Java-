package com.shopsphere.order.service;

import com.shopsphere.order.client.InventoryClient;
import com.shopsphere.order.dto.response.OrderResponse;
import com.shopsphere.order.dto.response.OrderSummaryResponse;
import com.shopsphere.order.dto.response.PageResponse;
import com.shopsphere.order.entity.CustomerOrder;
import com.shopsphere.order.enums.OrderStatus;
import com.shopsphere.order.exception.ConflictException;
import com.shopsphere.order.exception.ResourceNotFoundException;
import com.shopsphere.order.mapper.OrderMapper;
import com.shopsphere.order.repository.OrderRepository;
import com.shopsphere.order.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Order history and lifecycle. Status changes row-lock the order; confirming confirms the stock
 * reservation in inventory, cancelling or expiring releases it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt");

    private final OrderRepository orderRepository;
    private final InventoryClient inventoryClient;
    private final OrderEvents orderEvents;

    @Transactional(readOnly = true)
    public PageResponse<OrderSummaryResponse> listMyOrders(String userId, int page, int size) {
        return PageResponse.from(orderRepository.findByUserId(userId, pageOf(page, size)).map(OrderMapper::toSummary));
    }

    @Transactional(readOnly = true)
    public OrderResponse getMyOrder(String userId, UUID orderId) {
        return orderRepository.findByIdAndUserId(orderId, userId)
                .map(OrderMapper::toResponse)
                .orElseThrow(() -> ResourceNotFoundException.of("Order", orderId));
    }

    @Transactional
    public OrderResponse cancelMyOrder(String userId, UUID orderId) {
        CustomerOrder order = orderRepository.findByIdForUpdate(orderId)
                .filter(o -> o.getUserId().equals(userId))
                .orElseThrow(() -> ResourceNotFoundException.of("Order", orderId));
        if (order.getStatus() != OrderStatus.PENDING) {
            throw new ConflictException("Only PENDING orders can be cancelled; this order is " + order.getStatus() + ".");
        }
        inventoryClient.release(orderId);
        order.changeStatus(OrderStatus.CANCELLED, userId, "Cancelled by customer");
        orderEvents.statusChanged(order, "Cancelled by customer");
        return save(order);
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderSummaryResponse> listOrders(OrderStatus status, int page, int size) {
        Pageable pageable = pageOf(page, size);
        return PageResponse.from((status == null
                ? orderRepository.findAll(pageable)
                : orderRepository.findByStatus(status, pageable)).map(OrderMapper::toSummary));
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(UUID orderId) {
        return orderRepository.findById(orderId)
                .map(OrderMapper::toResponse)
                .orElseThrow(() -> ResourceNotFoundException.of("Order", orderId));
    }

    @Transactional
    public OrderResponse updateStatus(UUID orderId, OrderStatus target, String note, String changedBy) {
        CustomerOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> ResourceNotFoundException.of("Order", orderId));
        if (!order.getStatus().canMoveTo(target)) {
            throw new ConflictException("Cannot change order status from " + order.getStatus() + " to " + target + ".");
        }
        if (target == OrderStatus.CONFIRMED) {
            if (order.isExpiredAt(Instant.now())) {
                throw new ConflictException("This order has expired and can no longer be confirmed.");
            }
            inventoryClient.confirm(orderId);
        } else if (target == OrderStatus.CANCELLED) {
            inventoryClient.release(orderId);
        }
        order.changeStatus(target, changedBy, note);
        orderEvents.statusChanged(order, note);
        log.info("Order {} moved to {} by {}", order.getOrderNumber(), target, changedBy);
        return save(order);
    }

    /** Called by payment-service after a successful charge. Repeating it for an already confirmed order is a no-op. */
    @Transactional
    public OrderResponse markPaid(UUID orderId, UUID paymentId) {
        CustomerOrder order = lockOrThrow(orderId);
        switch (order.getStatus()) {
            case CONFIRMED, SHIPPED, DELIVERED -> {
                return OrderMapper.toResponse(order);
            }
            case PENDING -> {
                if (order.isExpiredAt(Instant.now())) {
                    throw new ConflictException("This order has expired and can no longer be paid.");
                }
                inventoryClient.confirm(orderId);
                order.changeStatus(OrderStatus.CONFIRMED, CurrentUser.id(), "Paid (payment " + paymentId + ")");
                log.info("Order {} paid with payment {}", order.getOrderNumber(), paymentId);
                return save(order);
            }
            default -> throw new ConflictException("Order is " + order.getStatus() + " and cannot be paid.");
        }
    }

    /** Called by payment-service before refunding: only paid orders that have not shipped; the stock goes back on hand. */
    @Transactional
    public OrderResponse refund(UUID orderId, UUID paymentId, String reason) {
        CustomerOrder order = lockOrThrow(orderId);
        switch (order.getStatus()) {
            case REFUNDED -> {
                return OrderMapper.toResponse(order);
            }
            case CONFIRMED -> {
                inventoryClient.returnStock(orderId);
                String note = "Refunded (payment " + paymentId + ")" + (reason == null || reason.isBlank() ? "" : ": " + reason);
                order.changeStatus(OrderStatus.REFUNDED, CurrentUser.id(), note.length() > 255 ? note.substring(0, 255) : note);
                log.info("Order {} refunded (payment {})", order.getOrderNumber(), paymentId);
                return save(order);
            }
            default -> throw new ConflictException(
                    "Only paid orders that have not shipped can be refunded; this order is " + order.getStatus() + ".");
        }
    }

    @Transactional(readOnly = true)
    public List<UUID> findExpiredOrderIds(int limit) {
        return orderRepository.findExpiredPendingIds(Instant.now(), Limit.of(limit));
    }

    /** Expires one overdue PENDING order and releases its stock; false if it changed in the meantime. */
    @Transactional
    public boolean expireOrder(UUID orderId) {
        CustomerOrder order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        if (order == null || !order.isExpiredAt(Instant.now())) {
            return false;
        }
        inventoryClient.release(orderId);
        order.changeStatus(OrderStatus.EXPIRED, CurrentUser.SYSTEM, "Not confirmed in time");
        orderEvents.statusChanged(order, "Not paid in time");
        orderRepository.flush();
        return true;
    }

    private CustomerOrder lockOrThrow(UUID orderId) {
        return orderRepository.findByIdForUpdate(orderId).orElseThrow(() -> ResourceNotFoundException.of("Order", orderId));
    }

    private OrderResponse save(CustomerOrder order) {
        orderRepository.flush();
        return OrderMapper.toResponse(order);
    }

    private static Pageable pageOf(int page, int size) {
        return PageRequest.of(page, size, NEWEST_FIRST);
    }
}
