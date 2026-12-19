package com.sporthub.integration;

import com.sporthub.entity.*;
import com.sporthub.enums.BookingStatus;
import com.sporthub.enums.PaymentMethod;
import com.sporthub.enums.PaymentStatus;
import com.sporthub.security.CustomUserDetailsService;
import com.sporthub.security.JwtService;
import jakarta.persistence.EntityManager;
import org.springframework.context.ApplicationContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public final class J2eeBookingFixtures {
    public record Fixture(
            Long bookerId,
            Long ownerId,
            Long strangerId,
            Long courtId,
            Long secondCourtId,
            Long slotId,
            Long sportId,
            Long venueId,
            LocalDate date,
            String bookerToken,
            String ownerToken,
            String strangerToken,
            String adminToken) {}

    public static long completedReviewBooking(
            ApplicationContext context, Fixture fixture, LocalDateTime now) {
        return new TransactionTemplate(context.getBean(PlatformTransactionManager.class))
                .execute(
                        status -> {
                            EntityManager manager = context.getBean(EntityManager.class);
                            Booking booking = new Booking();
                            booking.setBookingCode("TEST-DONE-" + UUID.randomUUID());
                            booking.setUser(manager.find(User.class, fixture.bookerId()));
                            booking.setBookingDate(now.toLocalDate().minusDays(1));
                            booking.setCreatedAt(now.minusDays(1).withHour(10));
                            booking.setSubtotal(new BigDecimal("100000.00"));
                            booking.setTotalAmount(booking.getSubtotal());
                            booking.setStatus(BookingStatus.COMPLETED);
                            BookingDetail detail = new BookingDetail();
                            detail.setBooking(booking);
                            detail.setCourt(manager.find(Court.class, fixture.courtId()));
                            detail.setTimeSlot(manager.find(TimeSlot.class, fixture.slotId()));
                            detail.setBookingDate(booking.getBookingDate());
                            detail.setUnitPrice(booking.getSubtotal());
                            detail.setCreatedAt(booking.getCreatedAt());
                            booking.getDetails().add(detail);
                            manager.persist(booking);
                            Payment payment = new Payment();
                            payment.setBooking(booking);
                            payment.setUser(booking.getUser());
                            payment.setPaymentMethod(PaymentMethod.BANK_TRANSFER);
                            payment.setStatus(PaymentStatus.COMPLETED);
                            payment.setAmount(booking.getTotalAmount());
                            payment.setTransactionCode("MOCK-TEST-" + UUID.randomUUID());
                            payment.setPaidAt(booking.getCreatedAt());
                            payment.setCreatedAt(booking.getCreatedAt());
                            manager.persist(payment);
                            return booking.getId();
                        });
    }

    public static Fixture create(ApplicationContext context, LocalDateTime now) {
        var transaction =
                new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        return transaction.execute(
                status -> {
                    EntityManager manager = context.getBean(EntityManager.class);
                    String suffix = UUID.randomUUID().toString().substring(0, 8);
                    var encoder = context.getBean(PasswordEncoder.class);
                    Role customerRole =
                            role(
                                    manager,
                                    "USER",
                                    List.of(
                                            "CREATE_BOOKING",
                                            "VIEW_OWN_BOOKINGS",
                                            "CREATE_REVIEW",
                                            "VIEW_VOUCHERS"));
                    Role ownerRole =
                            role(
                                    manager,
                                    "OWNER",
                                    List.of(
                                            "MANAGE_BOOKINGS",
                                            "VIEW_OWNER_BOOKINGS",
                                            "VIEW_PAYMENTS",
                                            "VIEW_OWNER_DASHBOARD",
                                            "MODERATE_REVIEWS"));
                    Role adminRole = role(manager, "ADMIN", List.of());
                    User booker = user(manager, encoder, "booker-" + suffix, customerRole);
                    User owner = user(manager, encoder, "owner-" + suffix, ownerRole);
                    User stranger = user(manager, encoder, "other-" + suffix, customerRole);
                    User admin = user(manager, encoder, "admin-" + suffix, adminRole);
                    Sport sport = new Sport();
                    sport.setName("Isolated test sport " + suffix);
                    sport.setDefaultMatchDurationMinutes(60);
                    manager.persist(sport);
                    Venue venue = new Venue();
                    venue.setName("Isolated test venue " + suffix);
                    venue.setAddress("Synthetic address for tests only");
                    venue.setOwner(owner);
                    manager.persist(venue);
                    var slots =
                            manager.createQuery(
                                            "select s from TimeSlot s where s.startTime = :start and s.endTime = :end",
                                            TimeSlot.class)
                                    .setParameter("start", LocalTime.of(18, 0))
                                    .setParameter("end", LocalTime.of(19, 0))
                                    .getResultList();
                    TimeSlot slot;
                    if (slots.isEmpty()) {
                        slot = new TimeSlot();
                        slot.setStartTime(LocalTime.of(18, 0));
                        slot.setEndTime(LocalTime.of(19, 0));
                        manager.persist(slot);
                    } else {
                        slot = slots.getFirst();
                    }
                    LocalDate date = now.toLocalDate().plusDays(1);
                    Court court =
                            court(
                                    manager,
                                    venue,
                                    sport,
                                    slot,
                                    date,
                                    "Isolated test court " + suffix);
                    Court second =
                            court(manager, venue, sport, slot, date, "Second test court " + suffix);
                    manager.flush();
                    var users = context.getBean(CustomUserDetailsService.class);
                    var jwt = context.getBean(JwtService.class);
                    return new Fixture(
                            booker.getId(),
                            owner.getId(),
                            stranger.getId(),
                            court.getId(),
                            second.getId(),
                            slot.getId(),
                            sport.getId(),
                            venue.getId(),
                            date,
                            jwt.generateToken(
                                    users.loadUserByUsername(booker.getUsername()),
                                    booker.getId(),
                                    booker.getEmail()),
                            jwt.generateToken(
                                    users.loadUserByUsername(owner.getUsername()),
                                    owner.getId(),
                                    owner.getEmail()),
                            jwt.generateToken(
                                    users.loadUserByUsername(stranger.getUsername()),
                                    stranger.getId(),
                                    stranger.getEmail()),
                            jwt.generateToken(
                                    users.loadUserByUsername(admin.getUsername()),
                                    admin.getId(),
                                    admin.getEmail()));
                });
    }

    private static Role role(EntityManager manager, String name, List<String> codes) {
        var existing =
                manager.createQuery("select r from Role r where r.name = :name", Role.class)
                        .setParameter("name", name)
                        .getResultList();
        if (!existing.isEmpty()) return existing.getFirst();
        Role role = new Role();
        role.setName(name);
        manager.persist(role);
        for (String code : codes) {
            var matches =
                    manager.createQuery(
                                    "select p from Permission p where p.code = :code",
                                    Permission.class)
                            .setParameter("code", code)
                            .getResultList();
            Permission permission;
            if (matches.isEmpty()) {
                permission = new Permission();
                permission.setCode(code);
                manager.persist(permission);
            } else {
                permission = matches.getFirst();
            }
            RolePermission link = new RolePermission();
            link.setRole(role);
            link.setPermission(permission);
            link.setId(new RolePermissionId(role.getId(), permission.getId()));
            manager.persist(link);
        }
        return role;
    }

    private static User user(
            EntityManager manager, PasswordEncoder encoder, String name, Role role) {
        User user = new User();
        user.setUsername(name);
        user.setEmail(name + "@example.invalid");
        user.setPasswordHash(encoder.encode(UUID.randomUUID().toString()));
        manager.persist(user);
        UserRole link = new UserRole();
        link.setUser(user);
        link.setRole(role);
        link.setId(new UserRoleId(user.getId(), role.getId()));
        user.getUserRoles().add(link);
        manager.persist(link);
        return user;
    }

    private static Court court(
            EntityManager manager,
            Venue venue,
            Sport sport,
            TimeSlot slot,
            LocalDate date,
            String name) {
        Court court = new Court();
        court.setName(name);
        court.setSport(sport);
        court.setVenue(venue);
        manager.persist(court);
        CourtSchedule schedule = new CourtSchedule();
        schedule.setCourt(court);
        schedule.setDayOfWeek(date.getDayOfWeek().getValue());
        schedule.setOpenTime(LocalTime.of(6, 0));
        schedule.setCloseTime(LocalTime.of(23, 0));
        manager.persist(schedule);
        CourtPrice price = new CourtPrice();
        price.setCourt(court);
        price.setTimeSlot(slot);
        price.setPrice(new BigDecimal("100000.00"));
        manager.persist(price);
        return court;
    }
}
