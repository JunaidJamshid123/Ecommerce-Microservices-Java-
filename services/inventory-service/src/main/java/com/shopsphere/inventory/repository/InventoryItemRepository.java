package com.shopsphere.inventory.repository;

import com.shopsphere.inventory.entity.InventoryItem;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Data access for inventory records, including the row-locking queries used to change stock. */
public interface InventoryItemRepository extends JpaRepository<InventoryItem, Long> {

    Optional<InventoryItem> findByProductId(String productId);

    boolean existsByProductId(String productId);

    List<InventoryItem> findByProductIdIn(Collection<String> productIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from InventoryItem i where i.productId = :productId")
    Optional<InventoryItem> findByProductIdForUpdate(@Param("productId") String productId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from InventoryItem i where i.productId in :productIds order by i.productId")
    List<InventoryItem> findAllByProductIdForUpdate(@Param("productIds") Collection<String> productIds);

    @Query("select i from InventoryItem i where (i.quantityOnHand - i.quantityReserved) <= i.lowStockThreshold")
    Page<InventoryItem> findLowStock(Pageable pageable);
}
