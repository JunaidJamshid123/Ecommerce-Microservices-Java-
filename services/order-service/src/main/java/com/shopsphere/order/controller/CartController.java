package com.shopsphere.order.controller;

import com.shopsphere.order.dto.request.SetCartItemRequest;
import com.shopsphere.order.dto.response.CartResponse;
import com.shopsphere.order.security.CurrentUser;
import com.shopsphere.order.service.CartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The caller's shopping cart. */
@Tag(name = "Cart", description = "The signed-in user's shopping cart")
@RestController
@RequestMapping("/api/cart")
@RequiredArgsConstructor
public class CartController {

    private final CartService cartService;

    @Operation(summary = "Get my cart")
    @GetMapping
    public CartResponse getCart() {
        return cartService.getCart(CurrentUser.id());
    }

    @Operation(summary = "Add a product or set its quantity", description = "The product must be ACTIVE; all lines share one currency.")
    @PutMapping("/items/{productId}")
    public CartResponse setItem(@PathVariable String productId, @Valid @RequestBody SetCartItemRequest request) {
        return cartService.setItem(CurrentUser.id(), productId, request.quantity());
    }

    @Operation(summary = "Remove a product from my cart")
    @DeleteMapping("/items/{productId}")
    public CartResponse removeItem(@PathVariable String productId) {
        return cartService.removeItem(CurrentUser.id(), productId);
    }

    @Operation(summary = "Empty my cart")
    @DeleteMapping
    public ResponseEntity<Void> clear() {
        cartService.clear(CurrentUser.id());
        return ResponseEntity.noContent().build();
    }
}
