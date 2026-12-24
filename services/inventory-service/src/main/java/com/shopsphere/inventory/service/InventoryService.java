package com.shopsphere.inventory.service;

import com.shopsphere.inventory.client.ProductClient;
import com.shopsphere.inventory.client.ProductInfo;
import com.shopsphere.inventory.config.InventoryProperties;
import com.shopsphere.inventory.dto.request.AdjustStockRequest;
import com.shopsphere.inventory.dto.request.CreateInventoryRequest;
import com.shopsphere.inventory.dto.request.RestockRequest;
import com.shopsphere.inventory.dto.response.AvailabilityResponse;
import com.shopsphere.inventory.dto.response.InventoryResponse;
import com.shopsphere.inventory.dto.response.PageResponse;
import com.shopsphere.inventory.dto.response.StockMovementResponse;
import com.shopsphere.inventory.entity.InventoryItem;
import com.shopsphere.inventory.entity.StockMovement;
import com.shopsphere.inventory.enums.MovementType;
import com.shopsphere.inventory.exception.BadRequestException;
import com.shopsphere.inventory.exception.ConflictException;
import com.shopsphere.inventory.exception.ResourceNotFoundException;
import com.shopsphere.inventory.mapper.InventoryMapper;
import com.shopsphere.inventory.repository.InventoryItemRepository;
import com.shopsphere.inventory.repository.StockMovementRepository;
import com.shopsphere.inventory.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Business logic for inventory records: availability, create, restock, adjust, threshold, delete. */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryService {

    private final InventoryItemRepository inventoryRepository;
    private final StockMovementRepository movementRepository;
    private final ProductClient productClient;
    private final InventoryMapper mapper;
    private final InventoryProperties properties;

    @Transactional(readOnly = true)
    public AvailabilityResponse getAvailability(String productId) {
        return inventoryRepository.findByProductId(productId)
                .map(item -> AvailabilityResponse.of(productId, item.getQuantityAvailable()))
                .orElseGet(() -> AvailabilityResponse.of(productId, 0));
    }

    @Transactional(readOnly = true)
    public List<AvailabilityResponse> getAvailability(Collection<String> productIds) {
        LinkedHashSet<String> unique = new LinkedHashSet<>(productIds);
        Map<String, InventoryItem> items = inventoryRepository.findByProductIdIn(unique).stream()
                .collect(Collectors.toMap(InventoryItem::getProductId, Function.identity()));
        return unique.stream()
                .map(id -> AvailabilityResponse.of(id, items.containsKey(id) ? items.get(id).getQuantityAvailable() : 0))
                .toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<InventoryResponse> listInventory(boolean lowStockOnly, int page, int size) {
        PageRequest pageRequest = PageRequest.of(page, size, Sort.by("productId"));
        Page<InventoryItem> items = lowStockOnly
                ? inventoryRepository.findLowStock(pageRequest)
                : inventoryRepository.findAll(pageRequest);
        return PageResponse.from(items.map(mapper::toResponse));
    }

    @Transactional(readOnly = true)
    public InventoryResponse getInventory(String productId) {
        return mapper.toResponse(findItem(productId));
    }

    @Transactional
    public InventoryResponse createInventory(CreateInventoryRequest request) {
        String productId = request.productId().trim();
        if (inventoryRepository.existsByProductId(productId)) {
            throw new ConflictException("Inventory already exists for product " + productId + ".");
        }
        ProductInfo product = productClient.getProduct(productId);

        int threshold = request.lowStockThreshold() != null
                ? request.lowStockThreshold() : properties.defaultLowStockThreshold();
        InventoryItem item = inventoryRepository.saveAndFlush(
                new InventoryItem(productId, product.sku(), request.initialQuantity(), threshold));
        record(item, MovementType.INITIAL, request.initialQuantity(), "Inventory created", null);

        log.info("Created inventory for product {} (sku {}) with {} units", productId, product.sku(),
                request.initialQuantity());
        return mapper.toResponse(item);
    }

    @Transactional
    public InventoryResponse restock(String productId, RestockRequest request) {
        InventoryItem item = findItemForUpdate(productId);
        item.changeOnHand(request.quantity());
        record(item, MovementType.RESTOCK, request.quantity(), request.reason(), null);
        return mapper.toResponse(inventoryRepository.saveAndFlush(item));
    }

    @Transactional
    public InventoryResponse adjust(String productId, AdjustStockRequest request) {
        if (request.delta() == 0) {
            throw new BadRequestException("delta must not be 0.");
        }
        InventoryItem item = findItemForUpdate(productId);
        int newOnHand = item.getQuantityOnHand() + request.delta();
        if (newOnHand < item.getQuantityReserved()) {
            throw new BadRequestException("Adjustment would leave " + newOnHand + " on hand, but "
                    + item.getQuantityReserved() + " are reserved for orders.");
        }
        item.changeOnHand(request.delta());
        record(item, MovementType.ADJUSTMENT, request.delta(), request.reason(), null);
        return mapper.toResponse(inventoryRepository.saveAndFlush(item));
    }

    @Transactional
    public InventoryResponse updateThreshold(String productId, int lowStockThreshold) {
        InventoryItem item = findItem(productId);
        item.setLowStockThreshold(lowStockThreshold);
        return mapper.toResponse(inventoryRepository.saveAndFlush(item));
    }

    @Transactional
    public void deleteInventory(String productId) {
        InventoryItem item = findItemForUpdate(productId);
        if (item.getQuantityReserved() > 0) {
            throw new ConflictException(item.getQuantityReserved()
                    + " units are reserved for orders. Release or confirm those reservations first.");
        }
        inventoryRepository.delete(item);
        log.info("Deleted inventory for product {}", productId);
    }

    @Transactional(readOnly = true)
    public PageResponse<StockMovementResponse> getMovements(String productId, int page, int size) {
        return PageResponse.from(movementRepository
                .findByProductIdOrderByCreatedAtDescIdDesc(productId, PageRequest.of(page, size))
                .map(mapper::toResponse));
    }

    private InventoryItem findItem(String productId) {
        return inventoryRepository.findByProductId(productId)
                .orElseThrow(() -> ResourceNotFoundException.of("Inventory for product", productId));
    }

    private InventoryItem findItemForUpdate(String productId) {
        return inventoryRepository.findByProductIdForUpdate(productId)
                .orElseThrow(() -> ResourceNotFoundException.of("Inventory for product", productId));
    }

    private void record(InventoryItem item, MovementType type, int quantity, String reason, String referenceId) {
        movementRepository.save(new StockMovement(item, type, quantity,
                reason == null || reason.isBlank() ? null : reason.trim(), referenceId, CurrentUser.id()));
    }
}
