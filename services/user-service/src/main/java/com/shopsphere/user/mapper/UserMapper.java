package com.shopsphere.user.mapper;

import com.shopsphere.user.dto.response.UserResponse;
import com.shopsphere.user.entity.Role;
import com.shopsphere.user.entity.User;
import org.springframework.stereotype.Component;

/** Converts user entities to response DTOs. */
@Component
public class UserMapper {

    public UserResponse toResponse(User user) {
        return new UserResponse(
                user.getId(),
                user.getFirstName(),
                user.getLastName(),
                user.getEmail(),
                user.getPhoneNumber(),
                user.isEnabled(),
                user.isEmailVerified(),
                user.getRoles().stream().map(Role::getName).sorted().toList(),
                user.getCreatedAt(),
                user.getUpdatedAt());
    }
}
