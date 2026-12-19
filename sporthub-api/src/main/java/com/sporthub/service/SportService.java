package com.sporthub.service;

import com.sporthub.dto.request.SportRequest;
import com.sporthub.dto.response.SportResponse;
import com.sporthub.entity.Sport;
import com.sporthub.enums.SportStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.SportRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class SportService {

    private final SportRepository sportRepository;
    private final AzureBlobStorageService azureBlobStorageService;

    @Transactional(readOnly = true)
    public Page<SportResponse> getAllSports(String keyword, int page, int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("id").ascending());

        Page<Sport> sports =
                (keyword == null || keyword.isBlank())
                        ? sportRepository.findAll(pageable)
                        : sportRepository.findByNameContainingIgnoreCase(keyword, pageable);

        return sports.map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<SportResponse> getActiveSports(String keyword, int page, int size) {
        var pageable = PageRequest.of(page, size, Sort.by("id").ascending());
        return sportRepository.findByStatusAndNameContainingIgnoreCase(
                SportStatus.ACTIVE, keyword == null ? "" : keyword, pageable).map(this::toResponse);
    }

    static void requireActive(Sport sport) {
        if (sport.getStatus() != SportStatus.ACTIVE) throw new ConflictException("SPORT_INACTIVE");
    }

    @Transactional(readOnly = true)
    public SportResponse getSportById(Long id) {
        Sport sport = findSportById(id);
        return toResponse(sport);
    }

    @Transactional
    public SportResponse createSport(SportRequest request) {
        String name = request.getName().trim();

        if (sportRepository.existsByNameIgnoreCase(name)) {
            throw new ConflictException("Môn thể thao đã tồn tại");
        }

        Sport sport = new Sport();
        sport.setName(name);
        sport.setDescription(request.getDescription());
        sport.setIconUrl(request.getIconUrl());
        sport.setDefaultMatchDurationMinutes(request.getDefaultMatchDurationMinutes());
        sport.setStatus(SportStatus.ACTIVE);

        sportRepository.save(sport);
        return toResponse(sport);
    }

    @Transactional
    public SportResponse updateSport(Long id, SportRequest request) {
        Sport sport = sportRepository.findLockedById(id).orElseThrow(
                () -> new ResourceNotFoundException("Không tìm thấy môn thể thao có id = " + id));
        String newName = request.getName().trim();

        Sport existingSport = sportRepository.findByNameIgnoreCase(newName).orElse(null);
        if (existingSport != null && !existingSport.getId().equals(id)) {
            throw new ConflictException("Tên môn thể thao đã tồn tại");
        }

        sport.setName(newName);
        sport.setDescription(request.getDescription());
        sport.setIconUrl(request.getIconUrl());
        sport.setDefaultMatchDurationMinutes(request.getDefaultMatchDurationMinutes());

        if (request.getStatus() != null) sport.setStatus(request.getStatus());

        Sport updatedSport = sportRepository.saveAndFlush(sport);
        return toResponse(updatedSport);
    }

    @Transactional
    public void deleteSport(Long id) {
        Sport sport = findSportById(id);
        sportRepository.delete(sport);
    }

    @Transactional
    public SportResponse updateIcon(Long id, MultipartFile file) {
        Sport sport = findSportById(id);
        String iconUrl = azureBlobStorageService.uploadImage(file, "sports");

        sport.setIconUrl(iconUrl);
        Sport updatedSport = sportRepository.saveAndFlush(sport);

        return toResponse(updatedSport);
    }

    private Sport findSportById(Long id) {
        return sportRepository
                .findById(id)
                .orElseThrow(
                        () ->
                                new ResourceNotFoundException(
                                        "Không tìm thấy môn thể thao có id = " + id));
    }

    private SportResponse toResponse(Sport sport) {
        return new SportResponse(
                sport.getId(),
                sport.getName(),
                sport.getDescription(),
                sport.getIconUrl(),
                sport.getDefaultMatchDurationMinutes(),
                sport.getStatus(),
                sport.getCreatedAt(),
                sport.getUpdatedAt());
    }
}
