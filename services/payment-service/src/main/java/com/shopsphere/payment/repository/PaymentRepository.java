package com.shopsphere.payment.repository;

import com.shopsphere.payment.entity.Payment;
import com.shopsphere.payment.enums.PaymentStatus;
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

/** Payments by owner, order, status or idempotency key; row-locked lookups and the reconciliation work queues. */
public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findByUserIdAndIdempotencyKey(String userId, String idempotencyKey);

    Optional<Payment> findByIdAndUserId(UUID id, String userId);

    Page<Payment> findByUserId(String userId, Pageable pageable);

    Page<Payment> findByUserIdAndOrderId(String userId, UUID orderId, Pageable pageable);

    @Query("select p from Payment p where (:status is null or p.status = :status) and (:orderId is null or p.orderId = :orderId)")
    Page<Payment> search(@Param("status") PaymentStatus status, @Param("orderId") UUID orderId, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id")
    Optional<Payment> findByIdForUpdate(@Param("id") UUID id);

    @Query("select p.id from Payment p where p.status = com.shopsphere.payment.enums.PaymentStatus.SUCCEEDED"
            + " and p.orderConfirmed = false order by p.updatedAt")
    List<UUID> findUnconfirmedIds(Limit limit);

    @Query("select p.id from Payment p where p.status = com.shopsphere.payment.enums.PaymentStatus.PROCESSING"
            + " and p.createdAt < :before order by p.createdAt")
    List<UUID> findStuckProcessingIds(@Param("before") Instant before, Limit limit);
}
