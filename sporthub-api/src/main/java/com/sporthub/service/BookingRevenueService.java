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

/** Recorded booking revenue, not an owner bank balance. Never includes test/mock receipts. */
@Service @RequiredArgsConstructor
public class BookingRevenueService {
    private final EntityManager em;
    private final AuthHelper auth;
    private final VenueStaffAssignmentRepository assignments;

    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public DashboardResponse summary(String scope, LocalDate from, LocalDate to, Long venueId) {
        if (from != null && to != null && from.isAfter(to) || to != null && to.getYear() >= 9999)
            throw new IllegalArgumentException("Khoảng ngày không hợp lệ");
        Long actor = auth.getCurrentUserId();
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        String role = "ROLE_" + scope.toUpperCase(Locale.ROOT);
        if (!Set.of("admin","owner","staff").contains(scope) || authentication == null
                || authentication.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals(role)))
            throw new ForbiddenException("Dashboard scope is not permitted");
        List<Long> staffVenues = scope.equals("staff") ? assignments.findActiveVenueIdsByUserId(actor) : List.of();
        if (scope.equals("staff") && (staffVenues.isEmpty() || venueId != null && !staffVenues.contains(venueId)))
            throw new ForbiddenException("Staff has no active assignment for this venue");
        if (scope.equals("owner") && venueId != null) {
            Long owned = em.createQuery("select count(v) from Venue v where v.id=:venue and v.owner.id=:actor",Long.class)
                    .setParameter("venue",venueId).setParameter("actor",actor).getSingleResult();
            // A previous owner may still read their own frozen payment revenue after transfer.
            Long historical = em.createQuery("select count(p) from Payment p where p.revenueVenueId=:venue and p.revenueOwnerId=:actor",Long.class)
                    .setParameter("venue",venueId).setParameter("actor",actor).getSingleResult();
            if (owned == 0 && historical == 0) throw new ForbiddenException("Venue is outside owner scope");
        }
        var params = new HashMap<String,Object>();
        String pWhere = " where p.orderCode is not null and p.paidAt is not null and p.status in ('COMPLETED','PARTIALLY_REFUNDED','REFUNDED')";
        String bWhere = " where exists (select d.id from BookingDetail d where d.booking=b";
        String rWhere = " where r.status='VISIBLE'";
        if (scope.equals("owner")) {
            params.put("actor",actor); pWhere += " and p.revenueOwnerId=:actor";
            bWhere += " and d.court.venue.owner.id=:actor"; rWhere += " and r.court.venue.owner.id=:actor";
        } else if (scope.equals("staff")) {
            params.put("venues",staffVenues); pWhere += " and p.revenueVenueId in :venues";
            bWhere += " and d.court.venue.id in :venues"; rWhere += " and r.court.venue.id in :venues";
        }
        if (venueId != null) {
            params.put("venue",venueId); pWhere += " and p.revenueVenueId=:venue";
            bWhere += " and d.court.venue.id=:venue"; rWhere += " and r.court.venue.id=:venue";
        }
        bWhere += ")";
        if (from != null) {
            params.put("fromDate",from); params.put("fromTime",from.atStartOfDay());
            pWhere += " and p.paidAt>=:fromTime"; bWhere += " and b.bookingDate>=:fromDate"; rWhere += " and r.createdAt>=:fromTime";
        }
        if (to != null) {
            params.put("toDate",to); params.put("toTime",to.plusDays(1).atStartOfDay());
            pWhere += " and p.paidAt<:toTime"; bWhere += " and b.bookingDate<=:toDate"; rWhere += " and r.createdAt<:toTime";
        }
        Object[] sums = query("select sum(p.amount),sum(p.refundedAmount) from Payment p"+pWhere,Object[].class,params).getSingleResult();
        BigDecimal gross = sums[0] == null ? BigDecimal.ZERO : (BigDecimal)sums[0];
        BigDecimal refunds = sums[1] == null ? BigDecimal.ZERO : (BigDecimal)sums[1];
        List<MonthlyRevenueResponse> monthly = query("select new com.sporthub.dto.response.MonthlyRevenueResponse(year(p.paidAt),month(p.paidAt),sum(p.amount-p.refundedAmount),count(p),sum(p.amount),sum(p.refundedAmount)) from Payment p"+pWhere+" group by year(p.paidAt),month(p.paidAt) order by year(p.paidAt) desc,month(p.paidAt) desc",MonthlyRevenueResponse.class,params).setMaxResults(12).getResultList();
        return new DashboardResponse(query("select count(b) from Booking b"+bWhere,Long.class,params).getSingleResult(),
                query("select count(b) from Booking b"+bWhere+" and b.status='COMPLETED'",Long.class,params).getSingleResult(),gross.subtract(refunds),
                query("select count(r) from Review r"+rWhere,Long.class,params).getSingleResult(),
                query("select avg(r.rating) from Review r"+rWhere,Double.class,params).getSingleResult(),monthly,gross,refunds);
    }
    private <T> TypedQuery<T> query(String jpql, Class<T> type, Map<String,Object> params) {
        var query = em.createQuery(jpql,type);
        query.getParameters().forEach(p -> query.setParameter(p.getName(),params.get(p.getName())));
        return query;
    }

    @Transactional(readOnly=true)
    public List<TopCourtResponse> top(String scope,LocalDate from,LocalDate to,Long venueId,int limit) {
        if(limit<1||limit>100) throw new IllegalArgumentException("Limit must be 1–100");
        summary(scope,from,to,venueId); // Identical role, assignment and historical venue authorization.
        var params=new HashMap<String,Object>();
        String where=" where p.booking=d.booking and p.orderCode is not null and p.paidAt is not null and d.booking.status='COMPLETED' and p.status in ('COMPLETED','PARTIALLY_REFUNDED','REFUNDED')";
        if(scope.equals("owner")){where+=" and p.revenueOwnerId=:actor";params.put("actor",auth.getCurrentUserId());}
        if(scope.equals("staff")){where+=" and p.revenueVenueId in :venues";params.put("venues",assignments.findActiveVenueIdsByUserId(auth.getCurrentUserId()));}
        if(venueId!=null){where+=" and p.revenueVenueId=:venue";params.put("venue",venueId);}
        if(from!=null){where+=" and p.paidAt>=:fromTime";params.put("fromTime",from.atStartOfDay());}
        if(to!=null){where+=" and p.paidAt<:toTime";params.put("toTime",to.plusDays(1).atStartOfDay());}
        return query("select new com.sporthub.dto.response.TopCourtResponse(d.court.id,d.court.name,d.court.venue.id,d.court.venue.name,count(distinct d.booking.id)) from BookingDetail d, Payment p"+where+" group by d.court.id,d.court.name,d.court.venue.id,d.court.venue.name order by count(distinct d.booking.id) desc,d.court.id",TopCourtResponse.class,params).setMaxResults(limit).getResultList();
    }
}
