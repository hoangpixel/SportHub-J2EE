package com.sporthub.service;

import com.sporthub.dto.request.VenueRequest;
import com.sporthub.dto.response.VenueResponse;
import com.sporthub.entity.User;
import com.sporthub.entity.Venue;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.UserRepository;
import com.sporthub.repository.VenueRepository;
import com.sporthub.security.VenueManagementAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class VenueService {
    @org.springframework.beans.factory.annotation.Autowired(required=false) private RankDemoCourtGate demoGate;
    private void arbitrateDemo(){if(demoGate!=null)demoGate.metadata();}


    private static final Set<String> SORT_FIELDS = Set.of("id", "name", "city", "district", "ward", "status", "createdAt", "updatedAt");

    private final VenueRepository venueRepository;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public Page<VenueResponse> searchVenues(
            String keyword, String city, String district, String ward, Long sportId,
            String status, int page, int size,
            String sortBy, String direction) {

        Pageable pageable = CatalogPageRequest.of(page, size, sortBy, direction, SORT_FIELDS);

        return venueRepository
                .search(keyword, city, district, ward, sportId, status, pageable)
                .map(this::toVenueResponse);
    }

    @Transactional(readOnly = true)
    public VenueResponse getVenueById(Long id) {

        Venue venue = venueRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy venue có id = " + id
                        )
                );

        return toVenueResponse(venue);
    }

    @Transactional(readOnly = true)
    public Page<VenueResponse> getVenuesByOwner(
            Long ownerId, int page, int size) {

        Pageable pageable = CatalogPageRequest.of(page, size, "id", "desc", SORT_FIELDS);

        return venueRepository.findByOwnerId(ownerId, pageable)
                .map(this::toVenueResponse);
    }

    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public VenueResponse createVenue(
            Long ownerId, VenueRequest request) {
        arbitrateDemo();

        validateHours(request);
        User owner = userRepository.findById(ownerId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy user có id = " + ownerId
                        )
                );

        Venue venue = new Venue();

        venue.setOwner(owner);
        venue.setName(request.getName());
        venue.setDescription(request.getDescription());
        venue.setImageUrl(request.getImageUrl());
        venue.setAddress(request.getAddress());
        venue.setWard(request.getWard());
        venue.setDistrict(request.getDistrict());
        venue.setCity(request.getCity());
        venue.setLatitude(request.getLatitude());
        venue.setLongitude(request.getLongitude());
        venue.setPhone(request.getPhone());
        venue.setOpenTime(request.getOpenTime());
        venue.setCloseTime(request.getCloseTime());

        venue = venueRepository.save(venue);

        return toVenueResponse(venue);
    }

    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public VenueResponse updateVenue(
            Long ownerId, Long venueId, VenueRequest request) {
        arbitrateDemo();

        validateHours(request);
        Venue venue = venueRepository.findById(venueId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy venue có id = " + venueId
                        )
                );

        if (!VenueManagementAccess.canManage(ownerId, venue.getOwner().getId())) {
            throw new ForbiddenException(
                    "Bạn không có quyền sửa venue này"
            );
        }

        venue.setName(request.getName());
        venue.setDescription(request.getDescription());
        venue.setImageUrl(request.getImageUrl());
        venue.setAddress(request.getAddress());
        venue.setWard(request.getWard());
        venue.setDistrict(request.getDistrict());
        venue.setCity(request.getCity());
        venue.setLatitude(request.getLatitude());
        venue.setLongitude(request.getLongitude());
        venue.setPhone(request.getPhone());
        venue.setOpenTime(request.getOpenTime());
        venue.setCloseTime(request.getCloseTime());

        venue = venueRepository.save(venue);

        return toVenueResponse(venue);
    }

    @Transactional
    public void deleteVenue(Long ownerId, Long venueId) {
        Venue venue = venueRepository.findById(venueId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cơ sở có id = " + venueId));

        if (!VenueManagementAccess.canManage(ownerId, venue.getOwner().getId())) {
            throw new ForbiddenException("Bạn không có quyền xóa cơ sở này");
        }
        if (venueRepository.countCourts(venueId) > 0) {
            throw new ConflictException("Không thể xóa cơ sở đang có sân. Hãy xử lý các sân trước.");
        }
        if (venueRepository.countTournaments(venueId) > 0) {
            throw new ConflictException("Không thể xóa cơ sở đang được sử dụng trong giải đấu.");
        }

        venueRepository.delete(venue);
        venueRepository.flush();
    }

    @Transactional
    public VenueResponse updateStatus(Long ownerId, Long id, String status) {
        if (status == null || !Set.of("ACTIVE", "INACTIVE").contains(status)) {
            throw new IllegalArgumentException("Venue status must be ACTIVE or INACTIVE");
        }
        Venue venue = venueRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Venue not found: " + id));
        if (!VenueManagementAccess.canManage(ownerId, venue.getOwner().getId())) {
            throw new ForbiddenException("Only the venue owner can change its status");
        }
        venue.setStatus(status);
        return toVenueResponse(venueRepository.save(venue));
    }

    private void validateHours(VenueRequest request) {
        if ((request.getOpenTime() == null) != (request.getCloseTime() == null)
                || (request.getOpenTime() != null
                && !request.getOpenTime().isBefore(request.getCloseTime()))) {
            throw new IllegalArgumentException("Opening and closing times must be provided together and opening must precede closing");
        }
    }

    private VenueResponse toVenueResponse(Venue venue) {

        return new VenueResponse(
                venue.getId(),
                venue.getOwner().getId(),
                venue.getOwner().getUsername(),
                venue.getName(),
                venue.getDescription(),
                venue.getImageUrl(),
                venue.getAddress(),
                venue.getWard(),
                venue.getDistrict(),
                venue.getCity(),
                venue.getLatitude(),
                venue.getLongitude(),
                venue.getPhone(),
                venue.getOpenTime(),
                venue.getCloseTime(),
                venue.getStatus(),
                venue.getCreatedAt(),
                venue.getUpdatedAt()
        );
    }
}
