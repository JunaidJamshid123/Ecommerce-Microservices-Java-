package com.shopsphere.user.service;

import com.shopsphere.user.dto.request.ChangePasswordRequest;
import com.shopsphere.user.dto.request.UpdateProfileRequest;
import com.shopsphere.user.dto.request.UpdateUserRolesRequest;
import com.shopsphere.user.dto.request.UpdateUserStatusRequest;
import com.shopsphere.user.dto.response.PageResponse;
import com.shopsphere.user.dto.response.UserResponse;
import com.shopsphere.user.entity.Role;
import com.shopsphere.user.entity.User;
import com.shopsphere.user.exception.BadRequestException;
import com.shopsphere.user.exception.ResourceNotFoundException;
import com.shopsphere.user.mapper.UserMapper;
import com.shopsphere.user.repository.RoleRepository;
import com.shopsphere.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/** Business logic for profiles, password changes and user administration. */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    private static final String ROLE_PREFIX = "ROLE_";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final UserMapper userMapper;

    @Transactional(readOnly = true)
    public UserResponse getUser(UUID userId) {
        return userMapper.toResponse(findUser(userId));
    }

    @Transactional
    public UserResponse updateProfile(UUID userId, UpdateProfileRequest request) {
        User user = findUser(userId);
        user.setFirstName(request.firstName().trim());
        user.setLastName(request.lastName().trim());
        user.setPhoneNumber(AuthService.blankToNull(request.phoneNumber()));
        return userMapper.toResponse(userRepository.saveAndFlush(user));
    }

    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest request) {
        User user = findUser(userId);
        if (!passwordEncoder.matches(request.currentPassword(), user.getPassword())) {
            throw new BadRequestException("Current password is incorrect.");
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPassword())) {
            throw new BadRequestException("New password must be different from the current password.");
        }
        user.setPassword(passwordEncoder.encode(request.newPassword()));
        log.info("User {} changed their password", userId);
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> listUsers(int page, int size) {
        PageRequest pageRequest = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        return PageResponse.from(userRepository.findAll(pageRequest).map(userMapper::toResponse));
    }

    @Transactional
    public UserResponse updateStatus(UUID adminId, UUID userId, UpdateUserStatusRequest request) {
        rejectSelfModification(adminId, userId, "change your own account status");
        User user = findUser(userId);
        user.setEnabled(request.enabled());
        log.info("Admin {} set enabled={} for user {}", adminId, request.enabled(), userId);
        return userMapper.toResponse(userRepository.saveAndFlush(user));
    }

    @Transactional
    public UserResponse updateRoles(UUID adminId, UUID userId, UpdateUserRolesRequest request) {
        rejectSelfModification(adminId, userId, "change your own roles");
        User user = findUser(userId);

        Set<String> requested = request.roles().stream()
                .map(UserService::normalizeRoleName)
                .collect(Collectors.toCollection(TreeSet::new));
        List<Role> roles = roleRepository.findByNameIn(requested);
        if (roles.size() != requested.size()) {
            Set<String> found = roles.stream().map(Role::getName).collect(Collectors.toSet());
            requested.removeAll(found);
            throw new BadRequestException("Unknown role(s): " + String.join(", ", requested));
        }

        Set.copyOf(user.getRoles()).forEach(user::removeRole);
        roles.forEach(user::addRole);
        log.info("Admin {} set roles {} for user {}", adminId, requested, userId);
        return userMapper.toResponse(userRepository.saveAndFlush(user));
    }

    @Transactional
    public void deleteUser(UUID adminId, UUID userId) {
        rejectSelfModification(adminId, userId, "delete your own account");
        User user = findUser(userId);
        userRepository.delete(user);
        log.info("Admin {} deleted user {}", adminId, userId);
    }

    private User findUser(UUID userId) {
        return userRepository.findWithRolesById(userId)
                .orElseThrow(() -> ResourceNotFoundException.of("User", userId));
    }

    private static void rejectSelfModification(UUID adminId, UUID userId, String action) {
        if (adminId.equals(userId)) {
            throw new BadRequestException("You cannot " + action + ".");
        }
    }

    private static String normalizeRoleName(String role) {
        String upper = role.trim().toUpperCase(Locale.ROOT);
        return upper.startsWith(ROLE_PREFIX) ? upper : ROLE_PREFIX + upper;
    }
}
