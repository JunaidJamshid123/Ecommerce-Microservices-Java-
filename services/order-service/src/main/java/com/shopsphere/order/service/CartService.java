package com.shopsphere.order.service;

import com.shopsphere.order.client.ProductClient;
import com.shopsphere.order.client.ProductSnapshot;
import com.shopsphere.order.config.OrderProperties;
import com.shopsphere.order.dto.response.CartResponse;
import com.shopsphere.order.entity.Cart;
import com.shopsphere.order.exception.BadRequestException;
import com.shopsphere.order.exception.ResourceNotFoundException;
import com.shopsphere.order.mapper.OrderMapper;
import com.shopsphere.order.repository.CartRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cart rules: only ACTIVE products, one currency per cart, limited lines and quantity per line. */
@Service
@RequiredArgsConstructor
public class CartService {

    private final CartRepository cartRepository;
    private final ProductClient productClient;
    private final OrderProperties properties;

    @Transactional(readOnly = true)
    public CartResponse getCart(String userId) {
        return cartRepository.findByUserId(userId).map(OrderMapper::toResponse).orElseGet(CartResponse::empty);
    }

    @Transactional
    public CartResponse setItem(String userId, String productId, int quantity) {
        if (quantity > properties.maxItemQuantity()) {
            throw new BadRequestException("Quantity cannot be more than " + properties.maxItemQuantity() + ".");
        }
        ProductSnapshot product = productClient.getActiveProduct(productId);
        Cart cart = cartRepository.findByUserIdForUpdate(userId)
                .orElseGet(() -> cartRepository.save(new Cart(userId)));

        boolean newLine = cart.findItem(productId).isEmpty();
        if (newLine && cart.getItems().size() >= properties.maxCartLines()) {
            throw new BadRequestException("A cart can hold at most " + properties.maxCartLines() + " different products.");
        }
        boolean hasOtherLines = cart.getItems().stream().anyMatch(item -> !item.getProductId().equals(productId));
        if (hasOtherLines && !product.currency().equals(cart.getCurrency())) {
            throw new BadRequestException("Your cart is in " + cart.getCurrency() + " but product " + productId
                    + " is priced in " + product.currency() + ".");
        }

        cart.putItem(productId, product.sku(), product.name(), product.price(), product.currency(), quantity);
        return OrderMapper.toResponse(cartRepository.saveAndFlush(cart));
    }

    @Transactional
    public CartResponse removeItem(String userId, String productId) {
        Cart cart = cartRepository.findByUserIdForUpdate(userId)
                .filter(c -> c.removeItem(productId))
                .orElseThrow(() -> new ResourceNotFoundException("Product " + productId + " is not in your cart."));
        return OrderMapper.toResponse(cartRepository.saveAndFlush(cart));
    }

    @Transactional
    public void clear(String userId) {
        cartRepository.findByUserIdForUpdate(userId).ifPresent(Cart::clear);
    }
}
