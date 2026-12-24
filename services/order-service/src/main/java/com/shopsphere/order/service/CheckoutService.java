package com.shopsphere.order.service;

import com.shopsphere.order.client.AddressSnapshot;
import com.shopsphere.order.client.InventoryClient;
import com.shopsphere.order.client.ProductClient;
import com.shopsphere.order.client.ProductSnapshot;
import com.shopsphere.order.client.ReservationLine;
import com.shopsphere.order.client.UserClient;
import com.shopsphere.order.config.OrderProperties;
import com.shopsphere.order.dto.response.OrderResponse;
import com.shopsphere.order.entity.Cart;
import com.shopsphere.order.entity.CartItem;
import com.shopsphere.order.entity.CustomerOrder;
import com.shopsphere.order.entity.ShippingAddress;
import com.shopsphere.order.exception.BadRequestException;
import com.shopsphere.order.mapper.OrderMapper;
import com.shopsphere.order.repository.CartRepository;
import com.shopsphere.order.repository.OrderRepository;
import com.shopsphere.order.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * Turns the cart into a PENDING order: re-reads current prices, copies the shipping address,
 * reserves all stock in inventory (all-or-nothing) and empties the cart. A failed save releases the reservation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CheckoutService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);
    private static final String NUMBER_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CartRepository cartRepository;
    private final OrderRepository orderRepository;
    private final ProductClient productClient;
    private final UserClient userClient;
    private final InventoryClient inventoryClient;
    private final OrderProperties properties;
    private final OrderEvents orderEvents;

    @Transactional
    public OrderResponse checkout(AuthenticatedUser user, UUID addressId) {
        Cart cart = cartRepository.findByUserIdForUpdate(user.id())
                .filter(c -> !c.getItems().isEmpty())
                .orElseThrow(() -> new BadRequestException("Your cart is empty."));
        AddressSnapshot address = userClient.getAddress(addressId);

        List<PricedLine> lines = cart.getItems().stream()
                .map(item -> new PricedLine(item, productClient.getActiveProduct(item.getProductId())))
                .toList();
        String currency = lines.getFirst().product().currency();
        if (lines.stream().anyMatch(line -> !line.product().currency().equals(currency))) {
            throw new BadRequestException("Products in your cart are now priced in different currencies.");
        }

        Instant now = Instant.now();
        CustomerOrder order = new CustomerOrder(UUID.randomUUID(), newOrderNumber(now), user.id(), user.email(),
                currency, toShippingAddress(address), now.plus(properties.pendingTtl()));
        lines.forEach(line -> order.addItem(line.item().getProductId(), line.product().sku(), line.product().name(),
                line.product().price(), line.item().getQuantity()));

        inventoryClient.reserve(order.getId(), lines.stream()
                .map(line -> new ReservationLine(line.item().getProductId(), line.item().getQuantity()))
                .toList());
        releaseReservationOnRollback(order.getId());

        orderRepository.saveAndFlush(order);
        orderEvents.placed(order);
        cart.clear();
        log.info("Order {} placed by user {} ({} {})", order.getOrderNumber(), user.id(),
                order.getTotalAmount(), currency);
        return OrderMapper.toResponse(order);
    }

    private void releaseReservationOnRollback(UUID orderId) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    inventoryClient.releaseQuietly(orderId);
                }
            }
        });
    }

    private static ShippingAddress toShippingAddress(AddressSnapshot address) {
        return new ShippingAddress(address.addressLine(), address.city(), address.state(),
                address.country(), address.postalCode());
    }

    /** e.g. SS-20261224-7KQ2MX: the UTC date plus six characters without look-alikes (0/O, 1/I). */
    private static String newOrderNumber(Instant now) {
        StringBuilder suffix = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            suffix.append(NUMBER_CHARS.charAt(RANDOM.nextInt(NUMBER_CHARS.length())));
        }
        return "SS-" + DAY.format(now) + "-" + suffix;
    }

    private record PricedLine(CartItem item, ProductSnapshot product) {
    }
}
