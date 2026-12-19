package com.sporthub.service;

import com.sporthub.dto.response.*;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.VenueStaffAssignmentRepository;
import com.sporthub.security.AuthHelper;
import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
public class BookingRevenueService {
    private final EntityManager em;
    private final AuthHelper auth;
    private final VenueStaffAssignmentRepository assignments;

    @Transactional(
            readOnly = true,
            isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public DashboardResponse summary(String scope, LocalDate from, LocalDate to, Long venueId) {
        if (from != null && to != null && from.isAfter(to) || to != null && to.getYear() >= 9999)
            throw new IllegalArgumentException("Khoảng ngày không hợp lệ");
        Long actor = auth.getCurrentUserId();
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        String role = "ROLE_" + scope.toUpperCase(Locale.ROOT);
        if (!Set.of("admin", "owner", "staff").contains(scope)
                || authentication == null
                || authentication.getAuthorities().stream()
                        .noneMatch(a -> a.getAuthority().equals(role)))
            throw new ForbiddenException("Dashboard scope is not permitted");
        List<Long> staffVenues =
                scope.equals("staff") ? assignments.findActiveVenueIdsByUserId(actor) : List.of();
        if (scope.equals("staff")
                && (staffVenues.isEmpty() || venueId != null && !staffVenues.contains(venueId)))
            throw new ForbiddenException("Staff has no active assignment for this venue");
        if (scope.equals("owner") && venueId != null) {
            Long owned =
                    em.createQuery(
                                    "select count(v) from Venue v where v.id=:venue and v.owner.id=:actor",
                                    Long.class)
                            .setParameter("venue", venueId)
                            .setParameter("actor", actor)
                            .getSingleResult();

            Long historical =
                    em.createQuery(
                                    "select count(p) from Payment p where p.revenueVenueId=:venue and p.revenueOwnerId=:actor",
                                    Long.class)
                            .setParameter("venue", venueId)
                            .setParameter("actor", actor)
                            .getSingleResult();
            if (owned == 0 && historical == 0)
                throw new ForbiddenException("Venue is outside owner scope");
        }
        var params = new HashMap<String, Object>();
        String pWhere =
                " where p.orderCode is not null and p.paidAt is not null and p.status in ('COMPLETED','PARTIALLY_REFUNDED','REFUNDED')";
        String bWhere = " where exists (select d.id from BookingDetail d where d.booking=b";
        String rWhere = " where 1=1";
        if (scope.equals("owner")) {
            params.put("actor", actor);
            pWhere += " and p.revenueOwnerId=:actor";
            bWhere += " and d.court.venue.owner.id=:actor";
            rWhere += " and r.court.venue.owner.id=:actor";
        } else if (scope.equals("staff")) {
            params.put("venues", staffVenues);
            pWhere += " and p.revenueVenueId in :venues";
            bWhere += " and d.court.venue.id in :venues";
            rWhere += " and r.court.venue.id in :venues";
        }
        if (venueId != null) {
            params.put("venue", venueId);
            pWhere += " and p.revenueVenueId=:venue";
            bWhere += " and d.court.venue.id=:venue";
            rWhere += " and r.court.venue.id=:venue";
        }
        bWhere += ")";
        if (from != null) {
            params.put("fromDate", from);
            params.put("fromTime", from.atStartOfDay());
            pWhere += " and p.paidAt>=:fromTime";
            bWhere += " and b.bookingDate>=:fromDate";
            rWhere += " and r.createdAt>=:fromTime";
        }
        if (to != null) {
            params.put("toDate", to);
            params.put("toTime", to.plusDays(1).atStartOfDay());
            pWhere += " and p.paidAt<:toTime";
            bWhere += " and b.bookingDate<=:toDate";
            rWhere += " and r.createdAt<:toTime";
        }
        Object[] sums =
                query(
                                "select sum(p.amount),sum(p.refundedAmount) from Payment p"
                                        + pWhere,
                                Object[].class,
                                params)
                        .getSingleResult();
        BigDecimal gross = sums[0] == null ? BigDecimal.ZERO : (BigDecimal) sums[0];
        BigDecimal refunds = sums[1] == null ? BigDecimal.ZERO : (BigDecimal) sums[1];
        List<MonthlyRevenueResponse> monthly =
                query(
                                "select new com.sporthub.dto.response.MonthlyRevenueResponse(year(p.paidAt),month(p.paidAt),sum(p.amount-p.refundedAmount),count(p),sum(p.amount),sum(p.refundedAmount)) from Payment p"
                                        + pWhere
                                        + " group by year(p.paidAt),month(p.paidAt) order by year(p.paidAt) desc,month(p.paidAt) desc",
                                MonthlyRevenueResponse.class,
                                params)
                        .setMaxResults(12)
                        .getResultList();
        return new DashboardResponse(
                query("select count(b) from Booking b" + bWhere, Long.class, params)
                        .getSingleResult(),
                query(
                                "select count(b) from Booking b"
                                        + bWhere
                                        + " and b.status='COMPLETED'",
                                Long.class,
                                params)
                        .getSingleResult(),
                gross.subtract(refunds),
                query("select count(r) from Review r" + rWhere, Long.class, params)
                        .getSingleResult(),
                query("select avg(r.rating) from Review r" + rWhere, Double.class, params)
                        .getSingleResult(),
                monthly,
                gross,
                refunds);
    }

    private <T> TypedQuery<T> query(String jpql, Class<T> type, Map<String, Object> params) {
        var query = em.createQuery(jpql, type);
        query.getParameters()
                .forEach(p -> query.setParameter(p.getName(), params.get(p.getName())));
        return query;
    }

    @Transactional(
            readOnly = true,
            isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public List<CourtRevenueResponse> courts(
            String scope, LocalDate from, LocalDate to, Long venueId, int limit) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("Limit must be 1–100");
        summary(scope, from, to, venueId);
        var params = new HashMap<String, Object>();
        String where =
                " WHERE p.order_code IS NOT NULL AND p.paid_at IS NOT NULL AND p.status IN ('COMPLETED','PARTIALLY_REFUNDED','REFUNDED')";
        if (scope.equals("owner")) {
            where += " AND p.revenue_owner_id=:actor";
            params.put("actor", auth.getCurrentUserId());
        }
        if (scope.equals("staff")) {
            where += " AND p.revenue_venue_id IN (:venues)";
            params.put("venues", assignments.findActiveVenueIdsByUserId(auth.getCurrentUserId()));
        }
        if (venueId != null) {
            where += " AND p.revenue_venue_id=:venue";
            params.put("venue", venueId);
        }
        if (from != null) {
            where += " AND p.paid_at>=:fromTime";
            params.put("fromTime", from.atStartOfDay());
        }
        if (to != null) {
            where += " AND p.paid_at<:toTime";
            params.put("toTime", to.plusDays(1).atStartOfDay());
        }

        String sql =
                """
                SELECT c.id,c.name,p.revenue_venue_id,v.name,
                    SUM(CASE WHEN g.id IS NULL THEN 1 ELSE allocated.sessions END),
                    SUM(CASE WHEN g.id IS NULL THEN p.amount ELSE allocated.amount END),
                    SUM(p.refunded_amount)
                FROM payments p
                LEFT JOIN (SELECT booking_id,CASE WHEN COUNT(DISTINCT court_id)=1 THEN MIN(court_id) ELSE NULL END AS court_id
                           FROM booking_details GROUP BY booking_id) b ON b.booking_id=p.booking_id
                LEFT JOIN booking_groups g ON g.id=p.booking_group_id
                LEFT JOIN (SELECT booking_group_id,COUNT(*) AS sessions,SUM(total_amount) AS amount
                           FROM bookings WHERE booking_group_id IS NOT NULL GROUP BY booking_group_id) allocated ON allocated.booking_group_id=g.id
                LEFT JOIN courts c ON c.id=COALESCE(b.court_id,g.court_id)
                LEFT JOIN venues v ON v.id=p.revenue_venue_id
                """
                        + where
                        + " GROUP BY c.id,c.name,p.revenue_venue_id,v.name ORDER BY SUM(p.amount-p.refunded_amount) DESC,p.revenue_venue_id,c.id";
        var query = em.createNativeQuery(sql);
        params.forEach(query::setParameter);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.setMaxResults(limit).getResultList();
        return rows.stream()
                .map(
                        r -> {
                            var gross = (BigDecimal) r[5];
                            var refunded = (BigDecimal) r[6];
                            return new CourtRevenueResponse(
                                    r[0] == null ? null : ((Number) r[0]).longValue(),
                                    (String) r[1],
                                    r[2] == null ? null : ((Number) r[2]).longValue(),
                                    (String) r[3],
                                    ((Number) r[4]).longValue(),
                                    gross,
                                    refunded,
                                    gross.subtract(refunded));
                        })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TopCourtResponse> top(
            String scope, LocalDate from, LocalDate to, Long venueId, int limit) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("Limit must be 1–100");
        summary(scope, from, to, venueId);
        var params = new HashMap<String, Object>();
        String where =
                " where (p.booking=d.booking or (p.bookingGroup.id is not null and p.bookingGroup.id=d.booking.bookingGroup.id)) and snapshotVenue.id=p.revenueVenueId and p.orderCode is not null and p.paidAt is not null and d.booking.status='COMPLETED' and p.status in ('COMPLETED','PARTIALLY_REFUNDED','REFUNDED')";
        if (scope.equals("owner")) {
            where += " and p.revenueOwnerId=:actor";
            params.put("actor", auth.getCurrentUserId());
        }
        if (scope.equals("staff")) {
            where += " and p.revenueVenueId in :venues";
            params.put("venues", assignments.findActiveVenueIdsByUserId(auth.getCurrentUserId()));
        }
        if (venueId != null) {
            where += " and p.revenueVenueId=:venue";
            params.put("venue", venueId);
        }
        if (from != null) {
            where += " and p.paidAt>=:fromTime";
            params.put("fromTime", from.atStartOfDay());
        }
        if (to != null) {
            where += " and p.paidAt<:toTime";
            params.put("toTime", to.plusDays(1).atStartOfDay());
        }
        return query(
                        "select new com.sporthub.dto.response.TopCourtResponse(d.court.id,d.court.name,snapshotVenue.id,snapshotVenue.name,count(distinct d.booking.id)) from BookingDetail d, Payment p, Venue snapshotVenue"
                                + where
                                + " group by d.court.id,d.court.name,snapshotVenue.id,snapshotVenue.name order by count(distinct d.booking.id) desc,d.court.id",
                        TopCourtResponse.class,
                        params)
                .setMaxResults(limit)
                .getResultList();
    }
}
