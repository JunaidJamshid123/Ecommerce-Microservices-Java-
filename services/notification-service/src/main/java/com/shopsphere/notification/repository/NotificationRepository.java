package com.shopsphere.notification.repository;

import com.shopsphere.notification.entity.Notification;
import com.shopsphere.notification.enums.NotificationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/** Notifications by event id (idempotency), by owner, or filtered for admins. */
public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    Optional<Notification> findByEventId(UUID eventId);

    Page<Notification> findByUserId(String userId, Pageable pageable);

    Optional<Notification> findByIdAndUserId(UUID id, String userId);

    @Query("select n from Notification n where (:status is null or n.status = :status)"
            + " and (:eventType is null or n.eventType = :eventType) and (:userId is null or n.userId = :userId)")
    Page<Notification> search(@Param("status") NotificationStatus status, @Param("eventType") String eventType,
                              @Param("userId") String userId, Pageable pageable);
}
