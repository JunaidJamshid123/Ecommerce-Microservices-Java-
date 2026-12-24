package com.shopsphere.notification.service;

import com.shopsphere.notification.dto.response.NotificationResponse;
import com.shopsphere.notification.dto.response.PageResponse;
import com.shopsphere.notification.enums.NotificationStatus;
import com.shopsphere.notification.exception.ResourceNotFoundException;
import com.shopsphere.notification.mapper.NotificationMapper;
import com.shopsphere.notification.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Read side of the notification log: the caller's own notifications and the admin view. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt");

    private final NotificationRepository notificationRepository;

    public PageResponse<NotificationResponse> listMine(String userId, int page, int size) {
        return PageResponse.from(notificationRepository.findByUserId(userId, PageRequest.of(page, size, NEWEST_FIRST))
                .map(NotificationMapper::toResponse));
    }

    public NotificationResponse getMine(String userId, UUID id) {
        return notificationRepository.findByIdAndUserId(id, userId)
                .map(NotificationMapper::toResponse)
                .orElseThrow(() -> ResourceNotFoundException.of("Notification", id));
    }

    public PageResponse<NotificationResponse> search(NotificationStatus status, String eventType, String userId, int page, int size) {
        return PageResponse.from(notificationRepository.search(status, eventType, userId, PageRequest.of(page, size, NEWEST_FIRST))
                .map(NotificationMapper::toResponse));
    }

    public NotificationResponse get(UUID id) {
        return notificationRepository.findById(id)
                .map(NotificationMapper::toResponse)
                .orElseThrow(() -> ResourceNotFoundException.of("Notification", id));
    }
}
