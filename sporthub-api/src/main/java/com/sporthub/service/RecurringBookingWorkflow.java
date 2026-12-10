package com.sporthub.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.entity.Court;
import com.sporthub.entity.RecurringBookingRequest;
import com.sporthub.entity.RecurringBookingRequest.Status;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.BookingCourtRepository;
import com.sporthub.repository.RecurringBookingRequestRepository;
import com.sporthub.repository.UserRepository;
import com.sporthub.security.AuthHelper;
import com.sporthub.service.RecurringBookingService.Quote;
import com.sporthub.service.RecurringBookingService.Selection;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RecurringBookingWorkflow {
    private final RecurringBookingRequestRepository requests;
    private final RecurringBookingService groups;
    private final BookingCourtRepository courts;
    private final UserRepository users;
    private final AuthHelper auth;
    private final ContractScope contracts;
    private final BookingTime time;
    private final ObjectMapper json;
    private final RecurringBookingNotifications notifications;

    public record Submit(
            @Valid @NotNull Selection selection,
            @NotBlank @Pattern(regexp = "[+0-9() .-]{7,60}") String contact,
            @Size(max = 1000) String note) {}

    public record Terms(
            @Valid @NotNull Selection selection, @Min(0) @Max(99) int discountPercent) {}

    public record Offer(
            @Valid @NotNull Terms terms,
            @Min(0) int version,
            @NotBlank @Pattern(regexp = "[a-f0-9]{64}") String revision,
            @NotNull LocalDateTime expiresAt,
            @Size(max = 1000) String note) {}

    public record Decision(@Min(0) int version, @Size(max = 1000) String reason) {}

    public record View(
            Long id,
            String status,
            Long courtId,
            String courtName,
            String venueName,
            String customer,
            String contact,
            String note,
            Selection requestedSelection,
            Quote requestedQuote,
            int suggestedDiscount,
            int offerVersion,
            Selection offeredSelection,
            Quote offeredQuote,
            String offerNote,
            String rejectionReason,
            LocalDateTime expiresAt,
            Long bookingGroupId) {}

    @Transactional
    public View submit(Submit input) {
        var user =
                users.findById(auth.getCurrentUserId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy tài khoản"));
        if (user.getStatus() != UserStatus.ACTIVE)
            throw new ForbiddenException("Tài khoản chưa hoạt động");
        Court court =
                courts.findById(input.selection().courtId())
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sân"));
        SportService.requireActive(court.getSport());
        if (!"AVAILABLE".equals(court.getStatus())
                || !"ACTIVE".equals(court.getVenue().getStatus()))
            throw new ConflictException("Sân chưa hoạt động.");
        contracts.requireOwner(court.getVenue().getOwner().getId());
        if (input.contact().chars().filter(Character::isDigit).count() < 7)
            throw new IllegalArgumentException("Số điện thoại không hợp lệ.");
        Quote quoted = groups.quote(input.selection());
        if (quoted.sessions().isEmpty())
            throw new IllegalArgumentException("Hãy chọn ít nhất một buổi.");
        var request = new RecurringBookingRequest();
        request.setUser(user);
        request.setCourt(court);
        request.setContact(input.contact().strip());
        request.setCustomerNote(input.note());
        request.setRequestedSelection(write(input.selection()));
        request.setRequestedQuote(write(quoted));
        LocalDateTime now = time.now();
        request.setCreatedAt(now);
        request.setExpiresAt(now.plusDays(7));
        requests.save(request);
        notifications.send(
                court.getVenue().getOwner().getEmail(),
                "Có yêu cầu đặt sân cố định mới",
                request.getId());
        return view(request);
    }

    @Transactional(readOnly = true)
    public Page<View> mine(int page, int size, String keyword) {
        return requests.searchMine(
                        auth.getCurrentUserId(),
                        RecurringBookingService.searchKeyword(keyword),
                        BookingService.pageRequest(page, size))
                .map(this::view);
    }

    @Transactional(readOnly = true)
    public Page<View> owned(int page, int size) {
        Long owner = auth.getCurrentUserId();
        contracts.requireOwner(owner);
        return requests.findByCourtVenueOwnerId(owner, BookingService.pageRequest(page, size))
                .map(this::view);
    }

    @Transactional(readOnly = true)
    public Quote preview(Long id, Terms terms) {
        var request = requests.findById(id).orElseThrow(RecurringBookingWorkflow::missing);
        authorizeOwner(request);
        requireOpen(request);
        return price(request, request.getCourt(), terms);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public View offer(Long id, Offer offer) {
        var request = lock(id);
        Court court = groups.lockCourt(request.getCourt().getId());
        authorizeOwner(request);
        requireOpen(request);
        requireVersion(request, offer.version());
        Quote quote = price(request, court, offer.terms());
        if (!quote.canConfirm())
            throw new ConflictException(
                    "Hãy xử lý các buổi bị trùng, đủ số buổi tối thiểu từng tháng và đảm bảo tổng tiền hợp lệ.");
        if (!quote.revision().equals(offer.revision()))
            throw new ConflictException(
                    "Lịch hoặc giá đã thay đổi. Hãy xem lại báo giá trước khi gửi.");
        var first = quote.sessions().getFirst();
        LocalDateTime now = time.now();
        if (!offer.expiresAt().isAfter(now)
                || offer.expiresAt().isAfter(first.date().atTime(first.start())))
            throw new IllegalArgumentException(
                    "Thời hạn đề nghị phải sau hiện tại và trước hoặc bằng giờ bắt đầu buổi đầu.");
        request.setOfferedSelection(write(offer.terms().selection()));
        request.setOfferedQuote(write(quote));
        request.setOfferNote(offer.note());
        request.setExpiresAt(offer.expiresAt());
        request.setOfferVersion(request.getOfferVersion() + 1);
        request.setStatus(Status.OFFERED);
        notifications.send(
                request.getUser().getEmail(), "Chủ sân đã gửi đề nghị đặt sân cố định", id);
        return view(request);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public View accept(Long id, int version) {
        var request = lock(id);
        authorizeCustomer(request);
        requireVersion(request, version);
        if (request.getStatus() == Status.ACCEPTED) return view(request);
        requireOpen(request);
        if (request.getStatus() != Status.OFFERED)
            throw new ConflictException("Chưa có đề nghị để xác nhận.");
        var selection = read(request.getOfferedSelection(), Selection.class);
        var quote = read(request.getOfferedQuote(), Quote.class);
        var key =
                UUID.nameUUIDFromBytes(("recurring-offer:" + id).getBytes(StandardCharsets.UTF_8));
        request.setBookingGroup(groups.accept(selection, key, quote));
        if (!time.now().isBefore(request.getExpiresAt()))
            throw new ConflictException("Đề nghị đã hết hạn.");
        request.setStatus(Status.ACCEPTED);
        return view(request);
    }

    @Transactional
    public View reject(Long id, Decision decision, boolean owner) {
        var request = lock(id);
        if (owner) authorizeOwner(request);
        else authorizeCustomer(request);
        requireOpen(request);
        requireVersion(request, decision.version());
        if (owner && (decision.reason() == null || decision.reason().isBlank()))
            throw new IllegalArgumentException("Hãy nhập lý do từ chối.");
        if (!owner && request.getStatus() != Status.OFFERED)
            throw new ConflictException("Chưa có đề nghị để từ chối.");
        request.setRejectionReason(decision.reason());
        request.setStatus(Status.REJECTED);
        String email =
                owner
                        ? request.getUser().getEmail()
                        : request.getCourt().getVenue().getOwner().getEmail();
        notifications.send(email, "Yêu cầu đặt sân cố định đã bị từ chối", id);
        return view(request);
    }

    private Quote price(RecurringBookingRequest request, Court court, Terms terms) {
        Selection original = read(request.getRequestedSelection(), Selection.class);
        Selection selection = terms.selection();
        if (!court.getId().equals(selection.courtId()) || original.months() != selection.months())
            throw new IllegalArgumentException(
                    "Đề nghị phải dùng cùng sân và gói thời hạn đã yêu cầu.");
        return groups.offerQuote(court, selection, terms.discountPercent());
    }

    private void authorizeOwner(RecurringBookingRequest request) {
        Long owner = auth.getCurrentUserId();
        groups.requireOwner(request.getCourt(), owner);
        contracts.requireOwner(owner);
    }

    private void authorizeCustomer(RecurringBookingRequest request) {
        if (!request.getUser().getId().equals(auth.getCurrentUserId()))
            throw new ForbiddenException("Yêu cầu này thuộc tài khoản khác.");
    }

    private void requireOpen(RecurringBookingRequest request) {
        if ((request.getStatus() != Status.REQUESTED && request.getStatus() != Status.OFFERED)
                || !time.now().isBefore(request.getExpiresAt()))
            throw new ConflictException("Yêu cầu hoặc đề nghị đã kết thúc.");
    }

    private static void requireVersion(RecurringBookingRequest request, int version) {
        if (version != request.getOfferVersion())
            throw new ConflictException("Đề nghị đã thay đổi. Hãy tải lại để xem bản mới nhất.");
    }

    private RecurringBookingRequest lock(Long id) {
        return requests.lockById(id).orElseThrow(RecurringBookingWorkflow::missing);
    }

    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Không tìm thấy yêu cầu đặt sân cố định.");
    }

    private View view(RecurringBookingRequest request) {
        var group = request.getBookingGroup();
        var groupStatus = group == null ? null : groups.summary(group).status();
        var original = read(request.getRequestedSelection(), Selection.class);
        String status =
                switch (request.getStatus()) {
                    case ACCEPTED ->
                            switch (groupStatus) {
                                case PENDING -> "PENDING_PAYMENT";
                                default -> groupStatus.name();
                            };
                    case REQUESTED, OFFERED ->
                            time.now().isBefore(request.getExpiresAt())
                                    ? request.getStatus().name()
                                    : "EXPIRED";
                    case REJECTED -> "REJECTED";
                };
        return new View(
                request.getId(),
                status,
                request.getCourt().getId(),
                request.getCourt().getName(),
                request.getCourt().getVenue().getName(),
                request.getUser().getUsername(),
                request.getContact(),
                request.getCustomerNote(),
                original,
                read(request.getRequestedQuote(), Quote.class),
                groups.suggestedDiscount(request.getCourt(), original.months()),
                request.getOfferVersion(),
                read(request.getOfferedSelection(), Selection.class),
                read(request.getOfferedQuote(), Quote.class),
                request.getOfferNote(),
                request.getRejectionReason(),
                request.getExpiresAt(),
                group == null ? null : group.getId());
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException cause) {
            throw new IllegalStateException("Không lưu được dữ liệu đặt sân.", cause);
        }
    }

    private <T> T read(String value, Class<T> type) {
        if (value == null) return null;
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException cause) {
            throw new IllegalStateException("Không đọc được dữ liệu đặt sân.", cause);
        }
    }
}
