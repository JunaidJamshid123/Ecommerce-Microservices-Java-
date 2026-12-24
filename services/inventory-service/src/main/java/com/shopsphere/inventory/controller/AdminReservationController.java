package com.shopsphere.inventory.controller;

import com.shopsphere.inventory.dto.response.PageResponse;
import com.shopsphere.inventory.dto.response.ReservationResponse;
import com.shopsphere.inventory.enums.ReservationStatus;
import com.shopsphere.inventory.service.ReservationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin endpoints to list, view and manually release reservations. */
@Tag(name = "Reservation administration", description = "ADMIN or MANAGER")
@RestController
@RequestMapping("/api/admin/inventory/reservations")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
public class AdminReservationController {

    private final ReservationService reservationService;

    @Operation(summary = "List reservations", description = "Optionally filter by status.")
    @GetMapping
    public PageResponse<ReservationResponse> listReservations(@RequestParam(required = false) ReservationStatus status,
                                                              @RequestParam(defaultValue = "0") @Min(0) int page,
                                                              @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return reservationService.listReservations(status, page, size);
    }

    @Operation(summary = "Get a reservation by order id")
    @GetMapping("/{orderId}")
    public ReservationResponse getReservation(@PathVariable String orderId) {
        return reservationService.getReservation(orderId);
    }

    @Operation(summary = "Release a reservation", description = "Manually frees the stock of a stuck order.")
    @PostMapping("/{orderId}/release")
    public ReservationResponse release(@PathVariable String orderId) {
        return reservationService.release(orderId);
    }
}
