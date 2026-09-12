package com.sporthub.dto.response;

import com.sporthub.enums.UserStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;

@Getter
@AllArgsConstructor
public class UserResponse {

    private Long id;
    private String username;
    private String email;
    private String fullName;
    private UserStatus status;

    private List<String> roles;
}