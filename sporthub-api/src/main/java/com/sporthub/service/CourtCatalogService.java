package com.sporthub.service;

import com.sporthub.dto.request.CourtSearchRequest;
import com.sporthub.dto.response.CourtCatalogResponse;
import com.sporthub.repository.CourtCatalogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class CourtCatalogService {
    private final CourtCatalogRepository repository;

    @Transactional(readOnly = true)
    public Page<CourtCatalogResponse> search(CourtSearchRequest filter) {
        var page =
                CatalogPageRequest.of(
                        filter.getPage(),
                        filter.getSize(),
                        filter.getSortBy(),
                        filter.getDirection(),
                        Set.of("id", "name", "capacity", "createdAt", "price"));
        if ((filter.getStartTime() == null) != (filter.getEndTime() == null)
                || (filter.getStartTime() != null
                        && (filter.getDate() == null
                                || !filter.getStartTime().isBefore(filter.getEndTime())))
                || (filter.getMinCapacity() != null && filter.getMinCapacity() < 1)
                || (filter.getMinPrice() != null && filter.getMinPrice().signum() < 0)
                || (filter.getMaxPrice() != null && filter.getMaxPrice().signum() < 0)
                || (filter.getMinPrice() != null
                        && filter.getMaxPrice() != null
                        && filter.getMinPrice().compareTo(filter.getMaxPrice()) > 0)) {
            throw new IllegalArgumentException("Invalid date/time, capacity or price range");
        }
        LocalDate date =
                filter.getDate() != null
                        ? filter.getDate()
                        : LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        return repository
                .search(filter, date, page)
                .map(
                        entry -> {
                            var court = entry.court();
                            var venue = court.getVenue();
                            return new CourtCatalogResponse(
                                    court.getId(),
                                    venue.getId(),
                                    venue.getName(),
                                    venue.getAddress(),
                                    venue.getCity(),
                                    venue.getDistrict(),
                                    venue.getWard(),
                                    court.getSport().getId(),
                                    court.getSport().getName(),
                                    court.getName(),
                                    court.getDescription(),
                                    court.getImageUrl() != null
                                            ? court.getImageUrl()
                                            : venue.getImageUrl(),
                                    court.getCourtType(),
                                    court.getCapacity(),
                                    court.getStatus(),
                                    entry.minPrice());
                        });
    }
}
