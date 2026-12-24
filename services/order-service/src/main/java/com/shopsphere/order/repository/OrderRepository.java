package com.shopsphere.order.repository;

import com.shopsphere.order.entity.CustomerOrder;
import com.shopsphere.order.enums.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Orders by owner or status, row-locked lookups for status changes, and the overdue PENDING orders. */
public interface OrderRepository extends JpaRepository<CustomerOrder, UUID> {

    Page<CustomerOrder> findByUserId(String userId, Pageable pageable);

    Optional<CustomerOrder> findByIdAndUserId(UUID id, String userId);

    Page<CustomerOrder> findByStatus(OrderStatus status, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CustomerOrder o where o.id = :id")
    Optional<CustomerOrder> findByIdForUpdate(@Param("id") UUID id);

    @Query("select o.id from CustomerOrder o where o.status = com.shopsphere.order.enums.OrderStatus.PENDING"
            + " and o.expiresAt <= :now order by o.expiresAt")
    List<UUID> findExpiredPendingIds(@Param("now") Instant now, Limit limit);
}
