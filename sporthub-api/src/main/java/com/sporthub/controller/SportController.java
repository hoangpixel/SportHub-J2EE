package com.sporthub.controller;

import com.sporthub.dto.response.SportResponse;
import com.sporthub.service.SportService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/sports")
@RequiredArgsConstructor
public class SportController {

    private final SportService sportService;

    // Lấy danh sách môn thể thao công khai (tìm kiếm và phân trang)
    @GetMapping
    public ResponseEntity<Page<SportResponse>> getAllSports(
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok(sportService.getAllSports(keyword, page, size));
    }

    // Lấy thông tin chi tiết môn thể thao theo ID
    @GetMapping("/{id}")
    public ResponseEntity<SportResponse> getSportById(@PathVariable Long id) {
        SportResponse response = sportService.getSportById(id);
        return ResponseEntity.ok(response);
    }
}