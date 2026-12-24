package com.shopsphere.order.mapper;

import com.shopsphere.order.dto.response.CartResponse;
import com.shopsphere.order.dto.response.OrderResponse;
import com.shopsphere.order.dto.response.OrderSummaryResponse;
import com.shopsphere.order.entity.Cart;
import com.shopsphere.order.entity.CartItem;
import com.shopsphere.order.entity.CustomerOrder;
import com.shopsphere.order.entity.ShippingAddress;

import java.math.BigDecimal;
import java.util.List;

/** Maps carts and orders to API responses. */
public final class OrderMapper {

    private OrderMapper() {
    }

    public static CartResponse toResponse(Cart cart) {
        List<CartResponse.Item> items = cart.getItems().stream()
                .map(item -> new CartResponse.Item(item.getProductId(), item.getSku(), item.getProductName(),
                        item.getUnitPrice(), item.getQuantity(), item.lineTotal()))
                .toList();
        int totalQuantity = cart.getItems().stream().mapToInt(CartItem::getQuantity).sum();
        BigDecimal subtotal = cart.getItems().stream().map(CartItem::lineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CartResponse(items, cart.getCurrency(), totalQuantity, subtotal, cart.getUpdatedAt());
    }

    public static OrderResponse toResponse(CustomerOrder order) {
        ShippingAddress address = order.getShippingAddress();
        return new OrderResponse(
                order.getId(),
                order.getOrderNumber(),
                order.getUserId(),
                order.getUserEmail(),
                order.getStatus(),
                order.getCurrency(),
                order.getTotalAmount(),
                order.getItems().stream()
                        .map(item -> new OrderResponse.Item(item.getProductId(), item.getSku(), item.getProductName(),
                                item.getUnitPrice(), item.getQuantity(), item.getLineTotal()))
                        .toList(),
                new OrderResponse.ShippingAddress(address.getAddressLine(), address.getCity(), address.getState(),
                        address.getCountry(), address.getPostalCode()),
                order.getExpiresAt(),
                order.getHistory().stream()
                        .map(change -> new OrderResponse.StatusChange(change.getFromStatus(), change.getToStatus(),
                                change.getChangedBy(), change.getNote(), change.getCreatedAt()))
                        .toList(),
                order.getCreatedAt(),
                order.getUpdatedAt());
    }

    public static OrderSummaryResponse toSummary(CustomerOrder order) {
        return new OrderSummaryResponse(order.getId(), order.getOrderNumber(), order.getUserId(), order.getStatus(),
                order.getCurrency(), order.getTotalAmount(), order.itemCount(), order.getCreatedAt());
    }
}
