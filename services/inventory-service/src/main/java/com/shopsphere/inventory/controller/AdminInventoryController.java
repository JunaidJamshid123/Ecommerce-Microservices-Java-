package com.shopsphere.inventory.controller;

import com.shopsphere.inventory.dto.request.AdjustStockRequest;
import com.shopsphere.inventory.dto.request.CreateInventoryRequest;
import com.shopsphere.inventory.dto.request.RestockRequest;
import com.shopsphere.inventory.dto.request.UpdateThresholdRequest;
import com.shopsphere.inventory.dto.response.InventoryResponse;
import com.shopsphere.inventory.dto.response.PageResponse;
import com.shopsphere.inventory.dto.response.StockMovementResponse;
import com.shopsphere.inventory.service.InventoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Admin endpoints under /api/admin/inventory: create, restock, adjust, threshold, history, delete. */
@Tag(name = "Stock management", description = "ADMIN or MANAGER; delete is ADMIN only")
@RestController
@RequestMapping("/api/admin/inventory")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
public class AdminInventoryController {

    private final InventoryService inventoryService;

    @Operation(summary = "List inventory", description = "Set lowStock=true to see only low-stock items.")
    @GetMapping
    public PageResponse<InventoryResponse> listInventory(@RequestParam(defaultValue = "false") boolean lowStock,
                                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return inventoryService.listInventory(lowStock, page, size);
    }

    @Operation(summary = "Get an inventory record")
    @GetMapping("/{productId}")
    public InventoryResponse getInventory(@PathVariable String productId) {
        return inventoryService.getInventory(productId);
    }

    @Operation(summary = "Create an inventory record", description = "Checks the product exists in product-service and copies its SKU.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryResponse createInventory(@Valid @RequestBody CreateInventoryRequest request) {
        return inventoryService.createInventory(request);
    }

    @Operation(summary = "Restock", description = "Adds received units to stock.")
    @PostMapping("/{productId}/restock")
    public InventoryResponse restock(@PathVariable String productId, @Valid @RequestBody RestockRequest request) {
        return inventoryService.restock(productId, request);
    }

    @Operation(summary = "Adjust stock", description = "Manual correction; delta may be negative and a reason is required.")
    @PostMapping("/{productId}/adjust")
    public InventoryResponse adjust(@PathVariable String productId, @Valid @RequestBody AdjustStockRequest request) {
        return inventoryService.adjust(productId, request);
    }

    @Operation(summary = "Change the low-stock threshold")
    @PatchMapping("/{productId}/threshold")
    public InventoryResponse updateThreshold(@PathVariable String productId,
                                             @Valid @RequestBody UpdateThresholdRequest request) {
        return inventoryService.updateThreshold(productId, request.lowStockThreshold());
    }

    @Operation(summary = "Get stock movement history", description = "Newest first.")
    @GetMapping("/{productId}/movements")
    public PageResponse<StockMovementResponse> getMovements(@PathVariable String productId,
                                                            @RequestParam(defaultValue = "0") @Min(0) int page,
                                                            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return inventoryService.getMovements(productId, page, size);
    }

    @Operation(summary = "Delete an inventory record", description = "ADMIN only. Refused while units are reserved.")
    @DeleteMapping("/{productId}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteInventory(@PathVariable String productId) {
        inventoryService.deleteInventory(productId);
    }
}
