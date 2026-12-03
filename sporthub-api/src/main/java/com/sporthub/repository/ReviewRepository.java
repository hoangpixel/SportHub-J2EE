package com.sporthub.repository;

import com.sporthub.entity.Review;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import java.util.Optional;

public interface ReviewRepository extends JpaRepository<Review, Long> {
    boolean existsByBookingId(Long bookingId);
    Page<Review> findByCourtIdAndStatus(Long courtId, String status, Pageable pageable);
    Page<Review> findByUserId(Long userId, Pageable pageable);
    Page<Review> findByCourtVenueOwnerId(Long ownerId, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select review from Review review where review.id = :id")
    Optional<Review> lockById(@Param("id") Long id);

    @Query("select avg(r.rating) from Review r where r.court.id = :courtId and r.status = 'VISIBLE'")
    Double averageRating(@Param("courtId") Long courtId);

    @Query("select new com.sporthub.dto.response.VenueRatingResponse(:venueId, count(r), avg(r.rating)) from Review r where r.court.venue.id=:venueId and r.status='VISIBLE'")
    com.sporthub.dto.response.VenueRatingResponse venueRating(@Param("venueId") Long venueId);

    @Query("""
            select count(review) from Review review where review.status = 'VISIBLE'
            and (:ownerId is null or review.court.venue.owner.id = :ownerId)
            """)
    long countForDashboard(@Param("ownerId") Long ownerId);

    @Query("""
            select avg(review.rating) from Review review where review.status = 'VISIBLE'
            and (:ownerId is null or review.court.venue.owner.id = :ownerId)
            """)
    Double ratingForDashboard(@Param("ownerId") Long ownerId);
}
