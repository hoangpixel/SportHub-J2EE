package com.sporthub.repository;

import com.sporthub.dto.request.CourtSearchRequest;
import com.sporthub.entity.Court;
import com.sporthub.entity.CourtPrice;
import com.sporthub.entity.CourtSchedule;
import com.sporthub.entity.TimeSlot;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Repository
@RequiredArgsConstructor
public class CourtCatalogRepository {
    private final EntityManager entityManager;

    public record Entry(Court court, BigDecimal minPrice) {}

    public Page<Entry> search(CourtSearchRequest filter, LocalDate date, Pageable pageable) {
        CriteriaBuilder builder = entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> query = builder.createTupleQuery();
        Root<Court> court = query.from(Court.class);
        court.fetch("venue");
        court.fetch("sport");
        Subquery<BigDecimal> minimum = minimum(query, builder, court, filter, date);
        query.multiselect(court, minimum);
        query.where(predicates(builder, court, filter, minimum));
        String field = filter.getSortBy();
        Expression<?> order = "price".equals(field) ? minimum : court.get(field);
        List<Order> orders = new ArrayList<>();
        if ("price".equals(field)) {
            orders.add(
                    builder.asc(
                            builder.<Integer>selectCase()
                                    .when(builder.isNull(minimum), 1)
                                    .otherwise(0)));
        }
        orders.add(
                "asc".equalsIgnoreCase(filter.getDirection())
                        ? builder.asc(order)
                        : builder.desc(order));
        orders.add(builder.asc(court.get("id")));
        query.orderBy(orders);
        List<Entry> content =
                entityManager
                        .createQuery(query)
                        .setFirstResult(Math.toIntExact(pageable.getOffset()))
                        .setMaxResults(pageable.getPageSize())
                        .getResultList()
                        .stream()
                        .map(
                                row ->
                                        new Entry(
                                                row.get(0, Court.class),
                                                row.get(1, BigDecimal.class)))
                        .toList();

        CriteriaQuery<Long> count = builder.createQuery(Long.class);
        Root<Court> counted = count.from(Court.class);
        count.select(builder.count(counted));
        count.where(
                predicates(
                        builder, counted, filter, minimum(count, builder, counted, filter, date)));
        return new PageImpl<>(
                content, pageable, entityManager.createQuery(count).getSingleResult());
    }

    private Predicate[] predicates(
            CriteriaBuilder builder,
            Root<Court> court,
            CourtSearchRequest filter,
            Expression<BigDecimal> minimum) {
        List<Predicate> conditions = new ArrayList<>();
        conditions.add(builder.equal(court.get("status"), "AVAILABLE"));
        conditions.add(builder.equal(court.get("venue").get("status"), "ACTIVE"));
        if (filter.getSportId() != null)
            conditions.add(builder.equal(court.get("sport").get("id"), filter.getSportId()));
        if (filter.getVenueId() != null)
            conditions.add(builder.equal(court.get("venue").get("id"), filter.getVenueId()));
        location(builder, conditions, court, "city", filter.getCity());
        location(builder, conditions, court, "district", filter.getDistrict());
        location(builder, conditions, court, "ward", filter.getWard());
        if (filter.getMinCapacity() != null)
            conditions.add(builder.ge(court.get("capacity"), filter.getMinCapacity()));
        if (filter.getCourtType() != null && !filter.getCourtType().isBlank()) {
            conditions.add(
                    builder.like(
                            builder.lower(court.get("courtType")),
                            contains(filter.getCourtType()),
                            '\\'));
        }
        if (filter.getKeyword() != null && !filter.getKeyword().isBlank()) {
            String keyword = contains(filter.getKeyword());
            conditions.add(
                    builder.or(
                            builder.like(builder.lower(court.get("name")), keyword, '\\'),
                            builder.like(
                                    builder.lower(court.get("venue").get("name")), keyword, '\\'),
                            builder.like(
                                    builder.lower(court.get("venue").get("address")),
                                    keyword,
                                    '\\')));
        }
        if (filter.getDate() != null
                || filter.getStartTime() != null
                || filter.getMinPrice() != null
                || filter.getMaxPrice() != null) {
            conditions.add(builder.isNotNull(minimum));
        }
        return conditions.toArray(Predicate[]::new);
    }

    private void location(
            CriteriaBuilder builder,
            List<Predicate> conditions,
            Root<Court> court,
            String field,
            String value) {
        if (value != null && !value.isBlank()) {
            conditions.add(
                    builder.equal(
                            builder.lower(court.get("venue").get(field)),
                            value.trim().toLowerCase(Locale.ROOT)));
        }
    }

    private String contains(String value) {
        return "%"
                + value.trim()
                        .toLowerCase(Locale.ROOT)
                        .replace("\\", "\\\\")
                        .replace("%", "\\%")
                        .replace("_", "\\_")
                + "%";
    }

    private Subquery<BigDecimal> minimum(
            AbstractQuery<?> query,
            CriteriaBuilder builder,
            Root<Court> court,
            CourtSearchRequest filter,
            LocalDate date) {
        Subquery<BigDecimal> minimum = query.subquery(BigDecimal.class);
        Root<CourtPrice> price = minimum.from(CourtPrice.class);
        Join<CourtPrice, TimeSlot> slot = price.join("timeSlot");
        List<Predicate> conditions = new ArrayList<>(effective(builder, price, date));
        conditions.add(builder.equal(price.get("court"), court));
        conditions.add(builder.equal(slot.get("status"), "ACTIVE"));
        conditions.add(
                builder.or(
                        builder.isNull(court.get("venue").get("openTime")),
                        builder.greaterThanOrEqualTo(
                                slot.get("startTime"), court.get("venue").get("openTime"))));
        conditions.add(
                builder.or(
                        builder.isNull(court.get("venue").get("closeTime")),
                        builder.lessThanOrEqualTo(
                                slot.get("endTime"), court.get("venue").get("closeTime"))));
        if (filter.getStartTime() != null) {
            conditions.add(
                    builder.greaterThanOrEqualTo(slot.get("startTime"), filter.getStartTime()));
            conditions.add(builder.lessThanOrEqualTo(slot.get("endTime"), filter.getEndTime()));
        }
        if (filter.getMinPrice() != null)
            conditions.add(builder.ge(price.get("price"), filter.getMinPrice()));
        if (filter.getMaxPrice() != null)
            conditions.add(builder.le(price.get("price"), filter.getMaxPrice()));

        Subquery<Long> scheduleQuery = minimum.subquery(Long.class);
        Root<CourtSchedule> schedule = scheduleQuery.from(CourtSchedule.class);
        scheduleQuery
                .select(schedule.get("id"))
                .where(
                        builder.equal(schedule.get("court"), court),
                        builder.equal(schedule.get("dayOfWeek"), date.getDayOfWeek().getValue()),
                        builder.isTrue(schedule.get("isActive")),
                        builder.greaterThanOrEqualTo(
                                slot.get("startTime"), schedule.get("openTime")),
                        builder.lessThanOrEqualTo(slot.get("endTime"), schedule.get("closeTime")));
        conditions.add(builder.exists(scheduleQuery));

        Subquery<Long> preferredQuery = minimum.subquery(Long.class);
        Root<CourtPrice> preferred = preferredQuery.from(CourtPrice.class);
        List<Predicate> preferredConditions = new ArrayList<>(effective(builder, preferred, date));
        preferredConditions.add(builder.equal(preferred.get("court"), court));
        preferredConditions.add(builder.equal(preferred.get("timeSlot"), slot));
        Predicate sameDay =
                builder.or(
                        builder.equal(preferred.get("dayOfWeek"), price.get("dayOfWeek")),
                        builder.and(
                                builder.isNull(preferred.get("dayOfWeek")),
                                builder.isNull(price.get("dayOfWeek"))));
        Predicate laterStart =
                builder.and(
                        builder.isNotNull(preferred.get("effectiveFrom")),
                        builder.or(
                                builder.isNull(price.get("effectiveFrom")),
                                builder.greaterThan(
                                        preferred.<LocalDate>get("effectiveFrom"),
                                        price.get("effectiveFrom"))));
        Predicate sameStart =
                builder.or(
                        builder.equal(preferred.get("effectiveFrom"), price.get("effectiveFrom")),
                        builder.and(
                                builder.isNull(preferred.get("effectiveFrom")),
                                builder.isNull(price.get("effectiveFrom"))));
        preferredConditions.add(
                builder.or(
                        builder.and(
                                builder.isNull(price.get("dayOfWeek")),
                                builder.isNotNull(preferred.get("dayOfWeek"))),
                        builder.and(
                                sameDay,
                                builder.or(
                                        laterStart,
                                        builder.and(
                                                sameStart,
                                                builder.greaterThan(
                                                        preferred.<Long>get("id"),
                                                        price.get("id")))))));
        preferredQuery
                .select(preferred.get("id"))
                .where(preferredConditions.toArray(Predicate[]::new));
        conditions.add(builder.not(builder.exists(preferredQuery)));
        minimum.select(builder.min(price.<BigDecimal>get("price")))
                .where(conditions.toArray(Predicate[]::new));
        return minimum;
    }

    private List<Predicate> effective(
            CriteriaBuilder builder, Root<CourtPrice> price, LocalDate date) {
        return List.of(
                builder.equal(price.get("status"), "ACTIVE"),
                builder.or(
                        builder.isNull(price.get("dayOfWeek")),
                        builder.equal(price.get("dayOfWeek"), date.getDayOfWeek().getValue())),
                builder.or(
                        builder.isNull(price.get("effectiveFrom")),
                        builder.lessThanOrEqualTo(price.get("effectiveFrom"), date)),
                builder.or(
                        builder.isNull(price.get("effectiveTo")),
                        builder.greaterThanOrEqualTo(price.get("effectiveTo"), date)));
    }
}
