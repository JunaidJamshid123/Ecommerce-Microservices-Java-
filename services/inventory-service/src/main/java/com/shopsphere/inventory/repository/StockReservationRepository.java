package com.shopsphere.inventory.repository;

import com.shopsphere.inventory.entity.StockReservation;
import com.shopsphere.inventory.enums.ReservationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Data access for reservations, including locking lookups and the expiry query. */
public interface StockReservationRepository extends JpaRepository<StockReservation, Long> {

    Optional<StockReservation> findByOrderId(String orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from StockReservation r where r.orderId = :orderId")
    Optional<StockReservation> findByOrderIdForUpdate(@Param("orderId") String orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from StockReservation r where r.id = :id")
    Optional<StockReservation> findByIdForUpdate(@Param("id") Long id);

    @Query("select r.id from StockReservation r where r.status = com.shopsphere.inventory.enums.ReservationStatus.RESERVED "
            + "and r.expiresAt < :now order by r.expiresAt")
    List<Long> findExpiredIds(@Param("now") LocalDateTime now, Pageable pageable);

    Page<StockReservation> findByStatus(ReservationStatus status, Pageable pageable);
}
