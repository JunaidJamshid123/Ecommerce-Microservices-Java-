package com.shopsphere.inventory.service;

import com.shopsphere.inventory.config.InventoryProperties;
import com.shopsphere.inventory.dto.request.ReserveStockRequest;
import com.shopsphere.inventory.dto.response.PageResponse;
import com.shopsphere.inventory.dto.response.ReservationResponse;
import com.shopsphere.inventory.dto.response.StockShortage;
import com.shopsphere.inventory.entity.InventoryItem;
import com.shopsphere.inventory.entity.StockMovement;
import com.shopsphere.inventory.entity.StockReservation;
import com.shopsphere.inventory.entity.StockReservationItem;
import com.shopsphere.inventory.enums.MovementType;
import com.shopsphere.inventory.enums.ReservationStatus;
import com.shopsphere.inventory.exception.ConflictException;
import com.shopsphere.inventory.exception.InsufficientStockException;
import com.shopsphere.inventory.exception.ResourceNotFoundException;
import com.shopsphere.inventory.mapper.InventoryMapper;
import com.shopsphere.inventory.repository.InventoryItemRepository;
import com.shopsphere.inventory.repository.StockMovementRepository;
import com.shopsphere.inventory.repository.StockReservationRepository;
import com.shopsphere.inventory.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Reserves, confirms and releases stock for orders: all-or-nothing, idempotent per order id,
 * and rows are locked in product-id order so concurrent orders never oversell.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReservationService {

    private final StockReservationRepository reservationRepository;
    private final InventoryItemRepository inventoryRepository;
    private final StockMovementRepository movementRepository;
    private final InventoryMapper mapper;
    private final InventoryProperties properties;

    public record ReserveResult(ReservationResponse reservation, boolean created) {
    }

    @Transactional
    public ReserveResult reserve(ReserveStockRequest request) {
        String orderId = request.orderId().trim();
        Map<String, Integer> requested = mergeLines(request.items());

        var existing = reservationRepository.findByOrderId(orderId);
        if (existing.isPresent()) {
            return new ReserveResult(handleRepeatedReserve(existing.get(), requested), false);
        }

        Map<String, InventoryItem> items = inventoryRepository.findAllByProductIdForUpdate(requested.keySet()).stream()
                .collect(Collectors.toMap(InventoryItem::getProductId, Function.identity()));
        List<StockShortage> shortages = new ArrayList<>();
        requested.forEach((productId, quantity) -> {
            InventoryItem item = items.get(productId);
            int available = item == null ? 0 : item.getQuantityAvailable();
            if (available < quantity) {
                shortages.add(new StockShortage(productId, quantity, available));
            }
        });
        if (!shortages.isEmpty()) {
            throw new InsufficientStockException(shortages);
        }

        StockReservation reservation = new StockReservation(orderId, CurrentUser.id(),
                LocalDateTime.now().plus(properties.reservationTtl()));
        requested.forEach((productId, quantity) -> {
            InventoryItem item = items.get(productId);
            item.reserve(quantity);
            reservation.addItem(productId, quantity);
            record(item, MovementType.RESERVED, quantity, "Reserved for order", orderId);
        });
        StockReservation saved = reservationRepository.saveAndFlush(reservation);
        log.info("Reserved stock for order {}: {}", orderId, requested);
        return new ReserveResult(mapper.toResponse(saved), true);
    }

    @Transactional
    public ReservationResponse confirm(String orderId) {
        StockReservation reservation = findForUpdate(orderId);
        switch (reservation.getStatus()) {
            case CONFIRMED -> {
                return mapper.toResponse(reservation);
            }
            case RELEASED, EXPIRED, RETURNED -> throw new ConflictException(
                    "Reservation for order " + orderId + " is " + reservation.getStatus() + " and cannot be confirmed.");
            case RESERVED -> {
                forEachLockedItem(reservation, (item, line) -> {
                    item.commitReserved(line.getQuantity());
                    record(item, MovementType.SOLD, -line.getQuantity(), "Order confirmed", orderId);
                });
                reservation.setStatus(ReservationStatus.CONFIRMED);
                log.info("Confirmed reservation for order {}", orderId);
            }
        }
        return mapper.toResponse(reservationRepository.saveAndFlush(reservation));
    }

    @Transactional
    public ReservationResponse release(String orderId) {
        StockReservation reservation = findForUpdate(orderId);
        switch (reservation.getStatus()) {
            case RELEASED, EXPIRED -> {
                return mapper.toResponse(reservation);
            }
            case CONFIRMED, RETURNED -> throw new ConflictException(
                    "Reservation for order " + orderId + " is " + reservation.getStatus() + "; use return for refunded orders.");
            case RESERVED -> {
                releaseItems(reservation, "Order cancelled");
                reservation.setStatus(ReservationStatus.RELEASED);
                log.info("Released reservation for order {}", orderId);
            }
        }
        return mapper.toResponse(reservationRepository.saveAndFlush(reservation));
    }

    /** Refunded order: the sold units go back on hand. Only CONFIRMED reservations; repeating is a no-op. */
    @Transactional
    public ReservationResponse returnStock(String orderId) {
        StockReservation reservation = findForUpdate(orderId);
        switch (reservation.getStatus()) {
            case RETURNED -> {
                return mapper.toResponse(reservation);
            }
            case RESERVED, RELEASED, EXPIRED -> throw new ConflictException(
                    "Reservation for order " + orderId + " is " + reservation.getStatus() + "; only confirmed stock can be returned.");
            case CONFIRMED -> {
                forEachLockedItem(reservation, (item, line) -> {
                    item.changeOnHand(line.getQuantity());
                    record(item, MovementType.RETURNED, line.getQuantity(), "Order refunded", orderId);
                });
                reservation.setStatus(ReservationStatus.RETURNED);
                log.info("Returned stock for order {}", orderId);
            }
        }
        return mapper.toResponse(reservationRepository.saveAndFlush(reservation));
    }

    @Transactional(readOnly = true)
    public ReservationResponse getReservation(String orderId) {
        return mapper.toResponse(reservationRepository.findByOrderId(orderId)
                .orElseThrow(() -> ResourceNotFoundException.of("Reservation for order", orderId)));
    }

    @Transactional(readOnly = true)
    public PageResponse<ReservationResponse> listReservations(ReservationStatus status, int page, int size) {
        PageRequest pageRequest = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        Page<StockReservation> reservations = status == null
                ? reservationRepository.findAll(pageRequest)
                : reservationRepository.findByStatus(status, pageRequest);
        return PageResponse.from(reservations.map(mapper::toResponse));
    }

    @Transactional(readOnly = true)
    public List<Long> findExpiredReservationIds(int limit) {
        return reservationRepository.findExpiredIds(LocalDateTime.now(), PageRequest.of(0, limit));
    }

    @Transactional
    public boolean expireReservation(Long reservationId) {
        StockReservation reservation = reservationRepository.findByIdForUpdate(reservationId).orElse(null);
        if (reservation == null || reservation.getStatus() != ReservationStatus.RESERVED
                || !reservation.getExpiresAt().isBefore(LocalDateTime.now())) {
            return false;
        }
        releaseItems(reservation, "Reservation expired");
        reservation.setStatus(ReservationStatus.EXPIRED);
        reservationRepository.saveAndFlush(reservation);
        log.info("Expired reservation for order {}", reservation.getOrderId());
        return true;
    }

    private ReservationResponse handleRepeatedReserve(StockReservation existing, Map<String, Integer> requested) {
        Map<String, Integer> reserved = existing.getItems().stream()
                .collect(Collectors.toMap(StockReservationItem::getProductId, StockReservationItem::getQuantity,
                        Integer::sum, TreeMap::new));
        if (existing.getStatus() == ReservationStatus.RESERVED && reserved.equals(requested)) {
            return mapper.toResponse(existing);
        }
        throw new ConflictException("Order " + existing.getOrderId() + " already has a "
                + existing.getStatus() + " reservation" + (reserved.equals(requested) ? "." : " with different items."));
    }

    private void releaseItems(StockReservation reservation, String reason) {
        forEachLockedItem(reservation, (item, line) -> {
            item.release(line.getQuantity());
            record(item, MovementType.RELEASED, -line.getQuantity(), reason, reservation.getOrderId());
        });
    }

    private void forEachLockedItem(StockReservation reservation,
                                   java.util.function.BiConsumer<InventoryItem, StockReservationItem> action) {
        Map<String, StockReservationItem> lines = reservation.getItems().stream()
                .collect(Collectors.toMap(StockReservationItem::getProductId, Function.identity()));
        List<InventoryItem> items = inventoryRepository.findAllByProductIdForUpdate(lines.keySet());
        if (items.size() != lines.size()) {
            throw new IllegalStateException("Inventory missing for a product of order " + reservation.getOrderId());
        }
        items.forEach(item -> action.accept(item, lines.get(item.getProductId())));
    }

    private StockReservation findForUpdate(String orderId) {
        return reservationRepository.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> ResourceNotFoundException.of("Reservation for order", orderId));
    }

    private static Map<String, Integer> mergeLines(List<ReserveStockRequest.Item> lines) {
        Map<String, Integer> merged = new TreeMap<>();
        lines.forEach(line -> merged.merge(line.productId().trim(), line.quantity(), Integer::sum));
        return merged;
    }

    private void record(InventoryItem item, MovementType type, int quantity, String reason, String orderId) {
        movementRepository.save(new StockMovement(item, type, quantity, reason, orderId, CurrentUser.id()));
    }
}
