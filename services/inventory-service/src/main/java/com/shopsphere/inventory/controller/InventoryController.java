package com.shopsphere.inventory.controller;

import com.shopsphere.inventory.dto.response.AvailabilityResponse;
import com.shopsphere.inventory.service.InventoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Public endpoints for product stock availability. */
@Tag(name = "Availability", description = "Public stock availability")
@SecurityRequirements
@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryService inventoryService;

    @Operation(summary = "Get availability of a product", description = "A product without an inventory record is reported as out of stock.")
    @GetMapping("/products/{productId}")
    public AvailabilityResponse getAvailability(@PathVariable String productId) {
        return inventoryService.getAvailability(productId);
    }

    @Operation(summary = "Get availability of several products", description = "Up to 100 comma-separated ids, returned in request order.")
    @GetMapping("/availability")
    public List<AvailabilityResponse> getAvailability(@RequestParam @NotEmpty @Size(max = 100) List<String> productIds) {
        return inventoryService.getAvailability(productIds);
    }
}
