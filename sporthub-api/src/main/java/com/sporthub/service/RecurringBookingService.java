package com.sporthub.service;

import com.sporthub.dto.response.AvailableSlotResponse;
import com.sporthub.dto.response.BookingResponse;
import com.sporthub.entity.*;
import com.sporthub.enums.BookingStatus;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import com.sporthub.security.AuthHelper;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RecurringBookingService {
    private final BookingGroupRepository groups;
    private final BookingRepository bookingRepository;
    private final BookingCourtRepository courts;
    private final TimeSlotRepository slots;
    private final UserRepository users;
    private final PaymentRepository payments;
    private final BookingAvailabilityService availability;
    private final BookingService bookings;
    private final BookingTime time;
    private final AuthHelper auth;
    private final ContractScope contracts;

    public record Policy(
            @NotNull Boolean enabled,
            @Min(0) @Max(100) int discountOne,
            @Min(0) @Max(100) int discountTwo,
            @Min(0) @Max(100) int discountThree,
            @Min(2) @Max(92) int minSessions) {}

    public record Selection(
            @NotNull @Positive Long courtId,
            @NotNull LocalDate startDate,
            @Min(1) @Max(3) int months,
            @NotEmpty @Size(max = 7) Set<@NotNull @Min(1) @Max(7) Integer> weekdays,
            @NotEmpty @Size(max = 48) List<@NotNull @Positive Long> timeSlotIds,
            @Size(max = 92) Set<@NotNull LocalDate> excludedDates,
            @Size(max = 92)
                    Map<LocalDate, @NotEmpty @Size(max = 48) List<@NotNull @Positive Long>>
                            replacements) {}

    public record Session(
            LocalDate date,
            List<Long> timeSlotIds,
            LocalTime start,
            LocalTime end,
            int minutes,
            BigDecimal subtotal,
            BigDecimal discount,
            BigDecimal total,
            String conflict) {
        Session withDiscount(BigDecimal amount) {
            return new Session(
                    date,
                    timeSlotIds,
                    start,
                    end,
                    minutes,
                    subtotal,
                    amount,
                    subtotal.subtract(amount),
                    conflict);
        }
    }

    public record Quote(
            String revision,
            LocalDate endDate,
            List<Session> sessions,
            int totalMinutes,
            BigDecimal subtotal,
            int discountPercent,
            BigDecimal discountAmount,
            BigDecimal totalAmount,
            int minSessions,
            boolean meetsMinimum,
            boolean canConfirm) {}

    public record Summary(
            Long id,
            Long courtId,
            String courtName,
            String venueName,
            String customer,
            LocalDate startDate,
            LocalDate endDate,
            int months,
            BookingStatus status,
            int totalMinutes,
            BigDecimal subtotal,
            int discountPercent,
            BigDecimal discountAmount,
            BigDecimal totalAmount,
            LocalDateTime expiresAt) {}

    public record Detail(Summary group, List<BookingResponse> sessions) {}

    private record PricedSession(Session summary, List<AvailableSlotResponse> slots) {}

    private record Pricing(Quote quote, List<PricedSession> sessions) {}

    @Transactional(readOnly = true)
    public Policy policy(Long courtId) {
        return policy(
                courts.findById(courtId)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sân")));
    }

    @Transactional(readOnly = true)
    public Policy ownedPolicy(Long courtId) {
        Court court =
                courts.findById(courtId)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sân"));
        requireOwner(court, auth.getCurrentUserId());
        return policy(court);
    }

    @Transactional
    public Policy configure(Long courtId, Policy policy) {
        Court court = lockCourt(courtId);
        Long actor = auth.getCurrentUserId();
        requireOwner(court, actor);
        contracts.requireOwner(actor);
        court.setRecurringEnabled(policy.enabled());
        court.setRecurringDiscountOne(policy.discountOne());
        court.setRecurringDiscountTwo(policy.discountTwo());
        court.setRecurringDiscountThree(policy.discountThree());
        court.setRecurringMinSessions(policy.minSessions());
        return policy(court);
    }

    private Policy policy(Court court) {
        return new Policy(
                court.isRecurringEnabled(),
                court.getRecurringDiscountOne(),
                court.getRecurringDiscountTwo(),
                court.getRecurringDiscountThree(),
                court.getRecurringMinSessions());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Quote quote(Selection selection) {
        Court court =
                courts.findById(selection.courtId())
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sân"));
        SportService.requireActive(court.getSport());
        return price(court, selection, null).quote();
    }

    Quote offerQuote(Court court, Selection selection, int discountPercent) {
        return price(court, selection, discountPercent).quote();
    }

    int suggestedDiscount(Court court, int months) {
        return Math.min(99, policyDiscount(policy(court), months));
    }

    BookingGroup accept(Selection selection, UUID requestId, Quote offered) {
        Long actor = auth.getCurrentUserId();
        User user =
                users.findLockedById(actor)
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy tài khoản"));
        if (user.getStatus() != UserStatus.ACTIVE)
            throw new ForbiddenException("Tài khoản chưa hoạt động");

        Court court = lockCourt(selection.courtId());
        contracts.requireOwner(court.getVenue().getOwner().getId());
        Pricing pricing = price(court, selection, offered.discountPercent());
        Quote quote = pricing.quote();
        if (!quote.canConfirm() || !quote.revision().equals(offered.revision()))
            throw new ConflictException(
                    "Lịch sân, giá hoặc điều kiện đã thay đổi. Hãy liên hệ chủ sân để nhận đề nghị mới.");

        LocalDateTime now = time.now();
        Session first = pricing.sessions().getFirst().summary();
        LocalDateTime expiresAt =
                time.expiresAt(now, first.date().atTime(first.start()))
                        .truncatedTo(ChronoUnit.SECONDS);
        if (!now.isBefore(expiresAt))
            throw new ConflictException("Buổi đầu đã đến giờ, vui lòng chọn lại");

        BookingGroup group = new BookingGroup();
        group.setUser(user);
        group.setCourt(court);
        group.setRequestId(requestId.toString());
        group.setRequestFingerprint(quote.revision());
        group.setStartDate(selection.startDate());
        group.setEndDate(quote.endDate());
        group.setMonths(selection.months());
        group.setWeekdays(
                selection.weekdays().stream()
                        .sorted()
                        .map(String::valueOf)
                        .collect(Collectors.joining(",")));
        group.setFixedSlotIds(
                selection.timeSlotIds().stream()
                        .sorted()
                        .map(String::valueOf)
                        .collect(Collectors.joining(",")));
        group.setSubtotal(quote.subtotal());
        group.setDiscountPercent(quote.discountPercent());
        group.setDiscountAmount(quote.discountAmount());
        group.setTotalAmount(quote.totalAmount());
        group.setTotalMinutes(quote.totalMinutes());
        group.setExpiresAt(expiresAt);
        group.setCreatedAt(now);
        groups.save(group);

        bookingRepository.saveAll(
                pricing.sessions().stream().map(session -> child(group, session, now)).toList());
        if (!time.now().isBefore(expiresAt))
            throw new ConflictException("Đã hết thời gian giữ chỗ, vui lòng thử lại");
        return group;
    }

    private Booking child(BookingGroup group, PricedSession priced, LocalDateTime now) {
        Session session = priced.summary();
        Booking booking = new Booking();
        booking.setBookingGroup(group);
        booking.setUser(group.getUser());
        booking.setBookingCode("BK-" + UUID.randomUUID());
        booking.setBookingDate(session.date());
        booking.setSubtotal(session.subtotal());
        booking.setDiscountAmount(session.discount());
        booking.setTotalAmount(session.total());
        booking.setCreatedAt(now);
        booking.setUpdatedAt(now);
        Map<Long, TimeSlot> timeSlots =
                slots.findAllById(session.timeSlotIds()).stream()
                        .collect(Collectors.toMap(TimeSlot::getId, slot -> slot));
        for (AvailableSlotResponse slot : priced.slots()) {
            TimeSlot timeSlot = timeSlots.get(slot.getTimeSlotId());
            if (timeSlot == null) throw new ConflictException("Khung giờ đã thay đổi");
            bookings.addPricedSlot(booking, group.getCourt(), timeSlot, slot.getPrice(), now);
        }
        return booking;
    }

    private static List<?> selectionKey(Selection input) {
        return List.of(
                input.courtId(),
                input.startDate(),
                input.months(),
                new TreeSet<>(input.weekdays()),
                input.timeSlotIds().stream().sorted().toList(),
                new TreeSet<>(excluded(input)),
                replacements(input).entrySet().stream()
                        .sorted(Map.Entry.comparingByKey())
                        .map(
                                entry ->
                                        List.of(
                                                entry.getKey(),
                                                entry.getValue().stream().sorted().toList()))
                        .toList());
    }

    private static Set<LocalDate> excluded(Selection input) {
        return input.excludedDates() == null ? Set.of() : input.excludedDates();
    }

    private static Map<LocalDate, List<Long>> replacements(Selection input) {
        return input.replacements() == null ? Map.of() : input.replacements();
    }

    private Pricing price(Court court, Selection input, Integer negotiatedDiscount) {
        Policy policy = policy(court);
        if (!policy.enabled()) throw new ConflictException("Sân chưa mở đặt cố định");
        if (input.startDate().isBefore(time.now().toLocalDate())
                || input.startDate().getYear() > 9998)
            throw new IllegalArgumentException("Ngày bắt đầu không hợp lệ");

        LocalDate end = input.startDate().plusMonths(input.months());
        List<LocalDate> dates =
                input.startDate()
                        .datesUntil(end)
                        .filter(date -> input.weekdays().contains(date.getDayOfWeek().getValue()))
                        .toList();
        var excluded = excluded(input);
        var replacements = replacements(input);
        if (!dates.containsAll(excluded)
                || !dates.containsAll(replacements.keySet())
                || !Collections.disjoint(excluded, replacements.keySet()))
            throw new IllegalArgumentException("Ngày bỏ hoặc đổi giờ nằm ngoài lịch đặt");

        List<PricedSession> candidates =
                dates.stream()
                        .filter(date -> !excluded.contains(date))
                        .map(
                                date ->
                                        priceSession(
                                                court,
                                                date,
                                                replacements.getOrDefault(
                                                        date, input.timeSlotIds())))
                        .toList();
        int validCount =
                (int) candidates.stream().filter(day -> day.summary().conflict() == null).count();
        int minSessions = policy.minSessions() * input.months();
        boolean meetsMinimum = meetsMonthlyMinimum(input, candidates, policy.minSessions());
        int percent =
                meetsMinimum
                        ? (negotiatedDiscount == null
                                ? policyDiscount(policy, input.months())
                                : negotiatedDiscount)
                        : 0;
        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal discount = BigDecimal.ZERO;
        int minutes = 0;
        List<PricedSession> allocated = new ArrayList<>();
        for (var day : candidates) {
            Session session = day.summary();
            if (session.conflict() == null) {
                subtotal = subtotal.add(session.subtotal());

                BigDecimal cumulative = discountFor(subtotal, percent);
                session = session.withDiscount(cumulative.subtract(discount));
                minutes += session.minutes();
                discount = cumulative;
            }
            allocated.add(new PricedSession(session, day.slots()));
        }
        BigDecimal total = subtotal.subtract(discount);
        var views = allocated.stream().map(PricedSession::summary).toList();
        String revision =
                BookingRequestIdentity.hash(
                        List.of(
                                selectionKey(input),
                                minSessions,
                                percent,
                                allocated.stream()
                                        .map(
                                                day ->
                                                        Arrays.asList(
                                                                day.summary().date(),
                                                                day.summary().conflict(),
                                                                day.slots().stream()
                                                                        .map(
                                                                                slot ->
                                                                                        Arrays
                                                                                                .asList(
                                                                                                        slot
                                                                                                                .getTimeSlotId(),
                                                                                                        slot
                                                                                                                .getStartTime(),
                                                                                                        slot
                                                                                                                .getEndTime(),
                                                                                                        slot
                                                                                                                .getPrice()))
                                                                        .toList()))
                                        .toList()));
        boolean canConfirm =
                meetsMinimum
                        && validCount >= 2
                        && validCount == candidates.size()
                        && total.compareTo(BigDecimal.valueOf(1000)) >= 0
                        && total.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) <= 0;
        return new Pricing(
                new Quote(
                        revision,
                        end.minusDays(1),
                        views,
                        minutes,
                        subtotal,
                        percent,
                        discount,
                        total,
                        minSessions,
                        meetsMinimum,
                        canConfirm),
                allocated);
    }

    static BigDecimal discountFor(BigDecimal subtotal, int percent) {
        return subtotal.multiply(BigDecimal.valueOf(percent))
                .movePointLeft(2)
                .setScale(0, RoundingMode.HALF_UP);
    }

    private static boolean meetsMonthlyMinimum(
            Selection input, List<PricedSession> candidates, int minimum) {
        for (int month = 0; month < input.months(); month++) {
            LocalDate start = input.startDate().plusMonths(month);
            LocalDate end = input.startDate().plusMonths(month + 1);
            long count =
                    candidates.stream()
                            .map(PricedSession::summary)
                            .filter(session -> session.conflict() == null)
                            .filter(
                                    session ->
                                            !session.date().isBefore(start)
                                                    && session.date().isBefore(end))
                            .count();
            if (count < minimum) return false;
        }
        return true;
    }

    private static int policyDiscount(Policy policy, int months) {
        return switch (months) {
            case 1 -> policy.discountOne();
            case 2 -> policy.discountTwo();
            case 3 -> policy.discountThree();
            default -> throw new IllegalArgumentException("Chọn gói từ 1 đến 3 tháng");
        };
    }

    private PricedSession priceSession(Court court, LocalDate date, List<Long> ids) {
        Set<Long> wanted = new HashSet<>(ids);
        if (wanted.size() != ids.size()) throw new IllegalArgumentException("Khung giờ bị lặp");
        var chosen = availability.availableSlots(court, date, wanted);
        boolean valid =
                !chosen.isEmpty()
                        && chosen.size() == wanted.size()
                        && chosen.stream().allMatch(AvailableSlotResponse::isAvailable);
        for (int index = 1; index < chosen.size(); index++) {
            if (!chosen.get(index - 1).getEndTime().equals(chosen.get(index).getStartTime()))
                valid = false;
        }
        if (!valid)
            return new PricedSession(
                    new Session(
                            date,
                            ids,
                            null,
                            null,
                            0,
                            BigDecimal.ZERO,
                            BigDecimal.ZERO,
                            BigDecimal.ZERO,
                            "Khung giờ bị trùng, bị đóng hoặc chưa có giá"),
                    chosen);

        LocalTime start = chosen.getFirst().getStartTime();
        LocalTime end = chosen.getLast().getEndTime();
        BigDecimal subtotal =
                chosen.stream()
                        .map(AvailableSlotResponse::getPrice)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                        .setScale(0, RoundingMode.HALF_UP);
        return new PricedSession(
                new Session(
                        date,
                        ids,
                        start,
                        end,
                        (int) ChronoUnit.MINUTES.between(start, end),
                        subtotal,
                        BigDecimal.ZERO,
                        subtotal,
                        null),
                chosen);
    }

    @Transactional(readOnly = true)
    public Detail ownDetail(Long id) {
        BookingGroup group =
                groups.findById(id)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy lịch đặt cố định"));
        requireBooker(group);
        return detail(group);
    }

    @Transactional(readOnly = true)
    public Page<Summary> mine(int page, int size, String keyword) {
        return groups.searchMine(
                        auth.getCurrentUserId(),
                        searchKeyword(keyword),
                        BookingService.pageRequest(page, size))
                .map(this::summary);
    }

    static String searchKeyword(String keyword) {
        String value = keyword.strip();
        if (value.length() > 100)
            throw new IllegalArgumentException("Từ khóa tìm kiếm tối đa 100 ký tự.");
        return value.replaceFirst("^#(?=\\d+$)", "").toLowerCase(Locale.ROOT);
    }

    @Transactional(readOnly = true)
    public Page<Summary> owned(Long courtId, int page, int size) {
        Long actor = auth.getCurrentUserId();
        requireOwner(
                courts.findById(courtId)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sân")),
                actor);
        return groups.findByCourtIdAndCourtVenueOwnerId(
                        courtId, actor, BookingService.pageRequest(page, size))
                .map(this::summary);
    }

    @Transactional(readOnly = true)
    public Detail ownerDetail(Long courtId, Long id) {
        BookingGroup group =
                groups.findById(id)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy lịch đặt cố định"));
        if (!group.getCourt().getId().equals(courtId))
            throw new ResourceNotFoundException("Không tìm thấy lịch đặt cố định");
        requireOwner(group.getCourt(), auth.getCurrentUserId());
        return detail(group);
    }

    @Transactional(readOnly = true)
    public Page<Summary> all(int page, int size) {
        return groups.findAll(BookingService.pageRequest(page, size)).map(this::summary);
    }

    @Transactional(readOnly = true)
    public Detail adminDetail(Long id) {
        return detail(
                groups.findById(id)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy lịch đặt cố định")));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Detail cancel(Long id) {
        BookingGroup group = lock(id);
        requireBooker(group);
        if (group.getStatus() == BookingStatus.CANCELLED) return detail(group);
        if (group.getStatus() != BookingStatus.PENDING
                || !time.now().isBefore(group.getExpiresAt()))
            throw new ConflictException(
                    "Chỉ hủy nhóm đang giữ chỗ. Nếu đã thanh toán, vui lòng liên hệ chủ sân");
        Payment payment = payments.findByBookingGroupId(id).orElse(null);
        if (payment != null
                && (payment.getReceivedAmount().signum() > 0
                        || payment.getReconciliationReason() != null))
            throw new ConflictException("Giao dịch cần đối soát. Vui lòng liên hệ chủ sân");
        close(group, BookingStatus.CANCELLED);
        return detail(group);
    }

    List<Long> due() {
        return groups.findDueIds(BookingStatus.PENDING, time.now(), Pageable.ofSize(50));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void expire(Long id) {
        BookingGroup group = lock(id);
        if (group.getStatus() == BookingStatus.PENDING
                && !time.now().isBefore(group.getExpiresAt())) close(group, BookingStatus.EXPIRED);
    }

    private void close(BookingGroup group, BookingStatus status) {
        group.setStatus(status);
        LocalDateTime now = time.now();
        sessions(group)
                .forEach(
                        booking -> {
                            booking.setStatus(status);
                            booking.setUpdatedAt(now);
                            if (status == BookingStatus.CANCELLED) {
                                booking.setCancelledAt(now);
                                booking.setCancelledBy(group.getUser().getId());
                                booking.setCancellationSource(
                                        com.sporthub.enums.CancellationSource.CUSTOMER);
                            }
                        });
    }

    BookingGroup lock(Long id) {
        return groups.lockById(id)
                .orElseThrow(
                        () -> new ResourceNotFoundException("Không tìm thấy lịch đặt cố định"));
    }

    List<Booking> sessions(BookingGroup group) {
        return bookingRepository.findByBookingGroupIdOrderByBookingDateAsc(group.getId());
    }

    Court lockCourt(Long id) {
        return courts.lockById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sân"));
    }

    void requireBooker(BookingGroup group) {
        if (!group.getUser().getId().equals(auth.getCurrentUserId()))
            throw new ForbiddenException("Bạn không có quyền truy cập nhóm đặt sân này");
    }

    void requireOwner(Court court, Long actor) {
        if (!court.getVenue().getOwner().getId().equals(actor))
            throw new ForbiddenException("Bạn không có quyền quản lý sân này");
    }

    private Detail detail(BookingGroup group) {
        return new Detail(
                summary(group), sessions(group).stream().map(bookings::toResponse).toList());
    }

    Summary summary(BookingGroup group) {
        BookingStatus status = group.getStatus();
        if (status == BookingStatus.PENDING && !time.now().isBefore(group.getExpiresAt()))
            status = BookingStatus.EXPIRED;
        if (status == BookingStatus.CONFIRMED
                && bookingRepository.existsByBookingGroupIdAndStatus(
                        group.getId(), BookingStatus.COMPLETED)
                && !bookingRepository.existsByBookingGroupIdAndStatusNot(
                        group.getId(), BookingStatus.COMPLETED)) status = BookingStatus.COMPLETED;
        return new Summary(
                group.getId(),
                group.getCourt().getId(),
                group.getCourt().getName(),
                group.getCourt().getVenue().getName(),
                group.getUser().getUsername(),
                group.getStartDate(),
                group.getEndDate(),
                group.getMonths(),
                status,
                group.getTotalMinutes(),
                group.getSubtotal(),
                group.getDiscountPercent(),
                group.getDiscountAmount(),
                group.getTotalAmount(),
                group.getExpiresAt());
    }
}
