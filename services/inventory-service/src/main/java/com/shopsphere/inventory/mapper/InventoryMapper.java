package com.shopsphere.inventory.mapper;

import com.shopsphere.inventory.dto.response.InventoryResponse;
import com.shopsphere.inventory.dto.response.ReservationResponse;
import com.shopsphere.inventory.dto.response.StockMovementResponse;
import com.shopsphere.inventory.entity.InventoryItem;
import com.shopsphere.inventory.entity.StockMovement;
import com.shopsphere.inventory.entity.StockReservation;
import org.springframework.stereotype.Component;

/** Converts inventory entities to response DTOs. */
@Component
public class InventoryMapper {

    public InventoryResponse toResponse(InventoryItem item) {
        return new InventoryResponse(
                item.getProductId(),
                item.getSku(),
                item.getQuantityOnHand(),
                item.getQuantityReserved(),
                item.getQuantityAvailable(),
                item.getLowStockThreshold(),
                item.isLowStock(),
                item.getCreatedAt(),
                item.getUpdatedAt());
    }

    public ReservationResponse toResponse(StockReservation reservation) {
        return new ReservationResponse(
                reservation.getOrderId(),
                reservation.getStatus(),
                reservation.getReservedBy(),
                reservation.getExpiresAt(),
                reservation.getItems().stream()
                        .map(i -> new ReservationResponse.Item(i.getProductId(), i.getQuantity()))
                        .toList(),
                reservation.getCreatedAt(),
                reservation.getUpdatedAt());
    }

    public StockMovementResponse toResponse(StockMovement movement) {
        return new StockMovementResponse(
                movement.getId(),
                movement.getProductId(),
                movement.getType(),
                movement.getQuantity(),
                movement.getQuantityOnHandAfter(),
                movement.getQuantityReservedAfter(),
                movement.getReason(),
                movement.getReferenceId(),
                movement.getPerformedBy(),
                movement.getCreatedAt());
    }
}
