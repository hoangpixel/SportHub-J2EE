package com.sporthub.service;

import com.sporthub.dto.request.UpdateUserStatusRequest;
import com.sporthub.dto.response.UserResponse;
import com.sporthub.entity.User;
import com.sporthub.entity.UserRole;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public Page<UserResponse> getUsers(
            String keyword,
            int page,
            int size) {

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by("id").descending()
        );

        Page<User> users;

        if (keyword == null || keyword.isBlank()) {

            users = userRepository.findAll(pageable);

        } else {

            users =
                    userRepository
                            .findByUsernameContainingIgnoreCaseOrEmailContainingIgnoreCase(
                                    keyword,
                                    keyword,
                                    pageable
                            );
        }

        return users.map(this::toUserResponse);
    }

    @Transactional(readOnly = true)
    public UserResponse getUserById(Long id) {

        User user = userRepository
                .findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy user có id = " + id
                        )
                );

        return toUserResponse(user);
    }

    @Transactional
    public UserResponse updateStatus(
            Long id,
            UpdateUserStatusRequest request) {

        User user = userRepository
                .findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy user có id = " + id
                        )
                );

        user.setStatus(request.getStatus());

        userRepository.save(user);

        return toUserResponse(user);
    }

    private UserResponse toUserResponse(User user) {

        List<String> roles =
                user.getUserRoles()
                        .stream()
                        .map(UserRole::getRole)
                        .map(role -> role.getName())
                        .toList();

        String fullName = null;

        if (user.getProfile() != null) {
            fullName = user.getProfile().getFullName();
        }

        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                fullName,
                user.getStatus(),
                roles
        );
    }
}