package com.shopsphere.inventory.controller;

import com.shopsphere.inventory.dto.request.ReserveStockRequest;
import com.shopsphere.inventory.dto.response.ReservationResponse;
import com.shopsphere.inventory.service.ReservationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service-to-service endpoints for order-service: reserve, confirm, release and return stock.
 * Under /internal, which the gateway does not route.
 */
@Tag(name = "Internal reservations", description = "For order-service; not routed by the gateway (call port 8084 directly)")
@RestController
@RequestMapping("/internal/inventory/reservations")
@RequiredArgsConstructor
public class InternalReservationController {

    private final ReservationService reservationService;

    @Operation(summary = "Reserve stock for an order", description = "All-or-nothing. 201 when created, 200 when the identical request was already applied, 409 if stock is short.")
    @PostMapping
    public ResponseEntity<ReservationResponse> reserve(@Valid @RequestBody ReserveStockRequest request) {
        ReservationService.ReserveResult result = reservationService.reserve(request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.reservation());
    }

    @Operation(summary = "Get a reservation")
    @GetMapping("/{orderId}")
    public ReservationResponse getReservation(@PathVariable String orderId) {
        return reservationService.getReservation(orderId);
    }

    @Operation(summary = "Confirm a reservation", description = "Payment succeeded: reserved units leave stock.")
    @PostMapping("/{orderId}/confirm")
    public ReservationResponse confirm(@PathVariable String orderId) {
        return reservationService.confirm(orderId);
    }

    @Operation(summary = "Release a reservation", description = "Order cancelled: reserved units become available again.")
    @PostMapping("/{orderId}/release")
    public ReservationResponse release(@PathVariable String orderId) {
        return reservationService.release(orderId);
    }

    @Operation(summary = "Return confirmed stock", description = "Order refunded: the sold units go back on hand.")
    @PostMapping("/{orderId}/return")
    public ReservationResponse returnStock(@PathVariable String orderId) {
        return reservationService.returnStock(orderId);
    }
}
