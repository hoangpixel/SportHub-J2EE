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

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"user", "user.profile"})
    Page<Review> findByCourtIdAndStatus(Long courtId, String status, Pageable pageable);

    Page<Review> findByUserId(Long userId, Pageable pageable);

    Page<Review> findByCourtVenueOwnerId(Long ownerId, Pageable pageable);

    @org.springframework.data.jpa.repository.EntityGraph(
            attributePaths = {"user", "booking", "court", "court.venue"})
    Page<Review> findByCourtVenueIdAndCourtVenueOwnerId(
            Long venueId, Long ownerId, Pageable pageable);

    @org.springframework.data.jpa.repository.EntityGraph(
            attributePaths = {"user", "booking", "court", "court.venue"})
    Page<Review> findByCourtVenueId(Long venueId, Pageable pageable);

    @Query(
            """
            select new com.sporthub.dto.response.CommunityReviewResponse(
                r.id, coalesce(nullif(trim(profile.fullName), ''), author.username),
                r.rating, r.comment, r.court.name, r.court.venue.name, profile.avatarUrl)
            from Review r join r.user author left join author.profile profile
            where r.status = 'VISIBLE' and r.court.status <> 'INACTIVE'
                  and r.court.venue.status = 'ACTIVE'
            order by r.createdAt desc, r.id desc
            """)
    java.util.List<com.sporthub.dto.response.CommunityReviewResponse> findCommunityReviews(
            Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select review from Review review where review.id = :id")
    Optional<Review> lockById(@Param("id") Long id);

    @Query("select avg(r.rating) from Review r where r.court.id = :courtId")
    Double averageRating(@Param("courtId") Long courtId);

    @Query(
            """
            select new com.sporthub.dto.response.VenueRatingResponse(
                :venueId, count(r), avg(r.rating), count(case when r.status = 'VISIBLE' then 1 else null end))
            from Review r where r.court.venue.id = :venueId
            """)
    com.sporthub.dto.response.VenueRatingResponse venueRating(@Param("venueId") Long venueId);

    @Query(
            """
            select new com.sporthub.dto.response.VenueRatingResponse(
                r.court.venue.id, count(r), avg(r.rating), count(case when r.status = 'VISIBLE' then 1 else null end))
            from Review r where r.court.venue.id in :venueIds
            group by r.court.venue.id
            """)
    java.util.List<com.sporthub.dto.response.VenueRatingResponse> venueRatings(
            @Param("venueIds") java.util.Collection<Long> venueIds);

    @Query(
            """
            select count(review) from Review review
            where (:ownerId is null or review.court.venue.owner.id = :ownerId)
            """)
    long countForDashboard(@Param("ownerId") Long ownerId);

    @Query(
            """
            select avg(review.rating) from Review review
            where (:ownerId is null or review.court.venue.owner.id = :ownerId)
            """)
    Double ratingForDashboard(@Param("ownerId") Long ownerId);
}
