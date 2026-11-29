package com.sporthub.controller;

import com.sporthub.security.AuthHelper;
import com.sporthub.service.AzureBlobStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/api/owner/venues/images")
@RequiredArgsConstructor
public class OwnerVenueImageController {

    private final AzureBlobStorageService storageService;
    private final AuthHelper authHelper;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyAuthority(T(com.sporthub.constant.Permissions).CREATE_VENUE, "
            + "T(com.sporthub.constant.Permissions).UPDATE_OWN_VENUE)")
    public ResponseEntity<Map<String, String>> uploadImage(@RequestPart("file") MultipartFile file) {
        String imageUrl = storageService.uploadImage(file, "venues/" + authHelper.getCurrentUserId());
        return ResponseEntity.ok(Map.of("imageUrl", imageUrl));
    }
}
