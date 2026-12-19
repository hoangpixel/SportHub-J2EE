package com.sporthub.dto.response;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class LoginResponse {

    private String accessToken;

    private String tokenType;

    private Long userId;

    private String username;

    private List<String> roles;

    private List<String> permissions;

    private String fullName;
    private String avatarUrl;

    public LoginResponse(
            String accessToken,
            String tokenType,
            Long userId,
            String username,
            List<String> roles,
            List<String> permissions,
            String fullName) {
        this(accessToken, tokenType, userId, username, roles, permissions, fullName, null);
    }

    public LoginResponse(
            String accessToken,
            String tokenType,
            Long userId,
            String username,
            List<String> roles,
            List<String> permissions) {
        this(accessToken, tokenType, userId, username, roles, permissions, null);
    }
}
