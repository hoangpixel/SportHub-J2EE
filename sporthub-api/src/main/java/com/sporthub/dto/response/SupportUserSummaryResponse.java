package com.sporthub.dto.response;

import lombok.AllArgsConstructor;
import lombok.Getter;
import java.util.List;

@Getter
@AllArgsConstructor
public class SupportUserSummaryResponse {
    private Long id;
    private String username;
    private String fullName;
    private String phone;
    private String avatarUrl;
    private List<String> roles;
}
