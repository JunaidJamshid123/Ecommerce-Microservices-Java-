package com.shopsphere.user.repository;

import com.shopsphere.user.entity.UserAddress;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Data access for user addresses, always scoped to their owner. */
public interface AddressRepository extends JpaRepository<UserAddress, UUID> {

    List<UserAddress> findByUserIdOrderByDefaultAddressDesc(UUID userId);

    Optional<UserAddress> findByIdAndUserId(UUID id, UUID userId);
}
