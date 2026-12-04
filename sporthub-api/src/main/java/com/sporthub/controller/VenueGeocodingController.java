package com.sporthub.controller;

import com.sporthub.constant.Roles;
import com.sporthub.dto.request.VenueGeocodeRequest;
import com.sporthub.dto.response.ErrorResponse;
import com.sporthub.dto.response.VenueGeocodeResponse;
import com.sporthub.entity.User;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.VenueGeocoderBusyException;
import com.sporthub.exception.VenueGeocoderUnavailableException;
import com.sporthub.repository.UserRepository;
import com.sporthub.service.VenueGeocodingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/owner/venues/geocode")
@RequiredArgsConstructor
public class VenueGeocodingController {
    private final VenueGeocodingService geocoder;
    private final UserRepository userRepository;

    @PostMapping
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_VENUES)")
    public ResponseEntity<?> search(
            @Valid @RequestBody VenueGeocodeRequest request, Authentication authentication) {
        User user =
                userRepository
                        .findWithRolesByUsername(authentication.getName())
                        .orElseThrow(() -> new ForbiddenException("Tài khoản không hợp lệ."));
        if (user.getId() == null
                || user.getStatus() != UserStatus.ACTIVE
                || user.getUserRoles().stream()
                        .noneMatch(
                                link ->
                                        Roles.ADMIN.equals(link.getRole().getName())
                                                || Roles.OWNER.equals(link.getRole().getName()))) {
            throw new ForbiddenException("Chỉ chủ cơ sở hoặc quản trị viên mới được tìm vị trí.");
        }
        try {
            return ResponseEntity.ok(new VenueGeocodeResponse(geocoder.search(request.query())));
        } catch (VenueGeocoderBusyException failure) {
            return ResponseEntity.status(429)
                    .header(HttpHeaders.RETRY_AFTER, "2")
                    .body(
                            new ErrorResponse(
                                    429,
                                    "Dịch vụ tìm địa chỉ đang bận. Vui lòng thử lại sau vài giây."));
        } catch (VenueGeocoderUnavailableException failure) {
            return ResponseEntity.status(503)
                    .body(
                            new ErrorResponse(
                                    503,
                                    "Không thể tìm địa chỉ lúc này. Bạn vẫn có thể chọn vị trí trên bản đồ."));
        }
    }
}
