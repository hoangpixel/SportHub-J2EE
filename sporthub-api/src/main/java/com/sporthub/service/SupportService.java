package com.sporthub.service;

import com.sporthub.dto.request.*;
import com.sporthub.dto.response.*;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.event.SupportChangedEvent;
import com.sporthub.event.SupportEmailNotificationEvent;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import java.time.LocalDateTime;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SupportService {
  private final UserRepository userRepository;
  private final SupportConversationRepository conversationRepository;
  private final SupportMessageRepository messageRepository;
  private final ApplicationEventPublisher eventPublisher;
  private final SupportConversationEventRepository events;
  private final SupportContactGrantRepository grants;
  private final SupportAccessPolicy access;
  private final VenueRepository venues;
  private final TournamentRepository tournaments;

  private Pageable page(int p, int s) {
    if (p < 0 || s < 1 || s > 100)
      throw new IllegalArgumentException("Phân trang không hợp lệ (size 1–100)");
    return PageRequest.of(p, s);
  }

  private User user(String name) {
    return userRepository
        .findWithRolesByUsername(name)
        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));
  }

  private User user(Long id) {
    return userRepository
        .findWithRolesById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));
  }

  private SupportConversation conversation(Long id, boolean lock) {
    return (lock ? conversationRepository.findLockedById(id) : conversationRepository.findById(id))
        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy hội thoại"));
  }

  @Transactional
  public SupportConversationResponse createConversation(
      String username, CreateSupportConversationRequest r) {
    User customer = user(username);
    if (customer.getStatus() != UserStatus.ACTIVE)
      throw new ForbiddenException("Tài khoản đã bị khóa");
    return create(customer, customer, r, false);
  }

  @Transactional
  public SupportConversationResponse createStaffConversation(
      String username, CreateStaffSupportConversationRequest r) {
    User actor = user(username);
    access.requireContact(actor, r.getCustomerUserId());
    if (!access.permission(actor, "MANAGE_SUPPORT"))
      throw new ForbiddenException("Không có quyền tạo hội thoại");
    User customer = user(r.getCustomerUserId());
    if (customer.getStatus() != UserStatus.ACTIVE || !access.role(customer, "USER"))
      throw new IllegalArgumentException("Khách hàng không hợp lệ");
    return create(actor, customer, r, true);
  }

  private SupportConversationResponse create(
      User actor, User customer, CreateSupportConversationRequest r, boolean staff) {
    if (r.getSubject() == null || r.getSubject().isBlank() || r.getSubject().length() > 200)
      throw new IllegalArgumentException("Chủ đề không hợp lệ");
    validContent(r.getInitialMessage());
    var c = new SupportConversation();
    c.setCustomerUser(customer);
    c.setInitiatedBy(actor);
    c.setSubject(r.getSubject().trim());
    if (staff) {
      grants
          .findByOperator_IdAndCustomer_Id(actor.getId(), customer.getId())
          .ifPresent(
              g -> {
                c.setVenue(g.getVenue());
                c.setTournament(g.getTournament());
              });
      c.setAssignedStaff(actor);
      c.setAssignedAt(LocalDateTime.now());
    }
    conversationRepository.saveAndFlush(c);
    audit(c, actor, "CREATED", null, null, "Đã tạo cuộc hội thoại.");
    if (staff)
      audit(c, actor, "ASSIGNED", null, null, display(actor) + " đã nhận xử lý yêu cầu của bạn.");
    var firstMessage = saveMessage(actor, c, r.getInitialMessage());
    changed(c);
    if (!staff) {
      eventPublisher.publishEvent(new SupportEmailNotificationEvent(
          SupportEmailNotificationEvent.Kind.REQUEST_RECEIVED, c.getId(), firstMessage.getId()));
      eventPublisher.publishEvent(new SupportEmailNotificationEvent(
          SupportEmailNotificationEvent.Kind.CUSTOMER_MESSAGE_RECEIVED, c.getId(), firstMessage.getId()));
    }
    return toConversationResponse(c);
  }

  @Transactional(readOnly = true)
  public Page<SupportConversationResponse> getMyConversations(String name, int p, int s) {
    return conversationRepository
        .findByCustomerUser_IdOrderByLastMessageAtDesc(user(name).getId(), page(p, s))
        .map(this::toConversationResponse);
  }

  @Transactional(readOnly = true)
  public SupportConversationResponse getConversation(String name, Long id) {
    var c = conversation(id, false);
    access.requireView(user(name), c);
    return toConversationResponse(c);
  }

  @Transactional(readOnly = true)
  public Page<SupportMessageResponse> getMessages(String name, Long id, int p, int s) {
    var c = conversation(id, false);
    access.requireView(user(name), c);
    return messageRepository
        .findByConversation_IdAndDeletedFalseOrderBySentAtDesc(id, page(p, s))
        .map(this::toMessageResponse);
  }

  @Transactional(readOnly = true)
  public Page<SupportEventResponse> getEvents(String name, Long id, int p, int s) {
    var c = conversation(id, false);
    access.requireView(user(name), c);
    return events
        .findByConversation_IdOrderByIdDesc(id, page(p, s))
        .map(
            e ->
                new SupportEventResponse(
                    e.getId(),
                    toUserSummary(e.getActor()),
                    e.getEventType(),
                    e.getOldStatus(),
                    e.getNewStatus(),
                    e.getOldAssigneeId(),
                    e.getNewAssigneeId(),
                    e.getNote(),
                    e.getCreatedAt()));
  }

  @Transactional
  public SupportMessageResponse sendMessage(String name, Long id, SendSupportMessageRequest r) {
    User sender = user(name);
    var c = conversation(id, true);
    access.requireView(sender, c);
    validContent(r.getContent());
    if (c.getStatus() == SupportStatus.CLOSED)
      throw new ConflictException("Cuộc hội thoại đã đóng. Vui lòng tạo cuộc hội thoại mới.");
    if (c.getCustomerUser().getId().equals(sender.getId())) {
      if (c.getStatus() == SupportStatus.RESOLVED) {
        var old = c.getStatus();
        c.setStatus(SupportStatus.OPEN);
        c.setResolvedAt(null);
        audit(c, sender, "REOPENED", old, null, "Khách hàng yêu cầu tiếp tục hỗ trợ.");
      }
    } else {
      access.requireOperator(sender);
      if (!access.permission(sender, "MANAGE_SUPPORT"))
        throw new ForbiddenException("Bạn không có quyền trả lời hội thoại");
      // Replying takes responsibility, including an authorized handover from another operator.
      // The conversation row remains locked until the message and assignment commit together.
      Long previousAssignee = c.getAssignedStaff() == null ? null : c.getAssignedStaff().getId();
      if (!sender.getId().equals(previousAssignee)) {
        c.setAssignedStaff(sender);
        c.setAssignedAt(LocalDateTime.now());
        audit(
            c,
            sender,
            previousAssignee == null ? "ASSIGNED" : "REASSIGNED",
            c.getStatus(),
            previousAssignee,
            display(sender) + " đã tiếp nhận hội thoại khi trả lời.");
      }
    }
    var result = saveMessage(sender, c, r.getContent());
    changed(c);
    if (!sender.getId().equals(c.getCustomerUser().getId()))
      eventPublisher.publishEvent(new SupportEmailNotificationEvent(
          SupportEmailNotificationEvent.Kind.PUBLIC_REPLY_RECEIVED, c.getId(), result.getId()));
    else
      eventPublisher.publishEvent(new SupportEmailNotificationEvent(
          SupportEmailNotificationEvent.Kind.CUSTOMER_MESSAGE_RECEIVED, c.getId(), result.getId()));
    return result;
  }

  private SupportMessageResponse saveMessage(User sender, SupportConversation c, String text) {
    var m = new SupportMessage();
    m.setConversation(c);
    m.setSender(sender);
    m.setContent(text.trim());
    m.setMessageType(SupportMessageType.TEXT);
    messageRepository.saveAndFlush(m);
    c.setLastMessageAt(m.getSentAt());
    conversationRepository.save(c);
    return toMessageResponse(m);
  }

  private void validContent(String s) {
    if (s == null || s.isBlank() || s.length() > 10000)
      throw new IllegalArgumentException("Tin nhắn phải có từ 1 đến 10000 ký tự");
  }

  private void requireReply(User u, SupportConversation c) {
    if (!access.permission(u, "MANAGE_SUPPORT")
        || (!access.admin(u)
            && (c.getAssignedStaff() == null || !c.getAssignedStaff().getId().equals(u.getId()))))
      throw new ForbiddenException("Bạn chưa được giao xử lý hội thoại");
  }

  @Transactional(readOnly = true)
  public Page<SupportConversationResponse> getStaffConversations(
      String name, SupportStatus status, int p, int s) {
    User actor = user(name);
    access.requireOperator(actor);
    Specification<SupportConversation> spec =
        (root, q, cb) -> {
          var predicates = new ArrayList<jakarta.persistence.criteria.Predicate>();
          if (status != null) predicates.add(cb.equal(root.get("status"), status));
          if (!access.admin(actor)) {
            var sub = q.subquery(Long.class);
            var grant = sub.from(SupportContactGrant.class);
            sub.select(grant.get("customer").get("id"));
            sub.where(cb.equal(grant.get("operator").get("id"), actor.getId()));
            sub.where(
                cb.equal(grant.get("operator").get("id"), actor.getId()),
                cb.equal(grant.get("customer").get("id"), root.get("customerUser").get("id")),
                cb.or(
                    cb.equal(grant.get("venue"), root.get("venue")),
                    cb.and(cb.isNull(grant.get("venue")), cb.isNull(root.get("venue")))),
                cb.or(
                    cb.equal(grant.get("tournament"), root.get("tournament")),
                    cb.and(cb.isNull(grant.get("tournament")), cb.isNull(root.get("tournament")))));
            if (access.role(actor, "OWNER")) {
              var grantVenue = grant.join("venue", jakarta.persistence.criteria.JoinType.LEFT);
              var grantTournament =
                  grant.join("tournament", jakarta.persistence.criteria.JoinType.LEFT);
              var tournamentVenue =
                  grantTournament.join("venue", jakarta.persistence.criteria.JoinType.LEFT);
              var previous = sub.getRestriction();
              sub.where(
                  previous,
                  cb.or(
                      cb.equal(grantVenue.get("owner").get("id"), actor.getId()),
                      cb.equal(grantTournament.get("createdBy").get("id"), actor.getId()),
                      cb.equal(tournamentVenue.get("owner").get("id"), actor.getId())));
            }
            predicates.add(cb.exists(sub));
          }
          return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
    Pageable pg = page(p, s);
    return conversationRepository
        .findAll(
            spec,
            PageRequest.of(
                pg.getPageNumber(),
                pg.getPageSize(),
                Sort.by(Sort.Direction.DESC, "lastMessageAt", "id")))
        .map(this::toConversationResponse);
  }

  @Transactional(readOnly = true)
  public Page<SupportUserSummaryResponse> searchCustomers(
      String name, String keyword, int p, int s) {
    User actor = user(name);
    access.requireOperator(actor);
    String term = (keyword == null ? "" : keyword.trim().toLowerCase());
    if (term.length() > 100) throw new IllegalArgumentException("Từ khóa quá dài");
    Specification<User> spec =
        (root, q, cb) -> {
          var conditions = new ArrayList<jakarta.persistence.criteria.Predicate>();
          conditions.add(cb.equal(root.get("status"), UserStatus.ACTIVE));
          var role = q.subquery(Long.class);
          var ur = role.from(UserRole.class);
          role.select(ur.get("user").get("id"));
          role.where(cb.equal(ur.get("role").get("name"), "USER"));
          conditions.add(root.get("id").in(role));
          if (!access.admin(actor)) {
            var sub = q.subquery(Long.class);
            var g = sub.from(SupportContactGrant.class);
            sub.select(g.get("customer").get("id"));
            sub.where(cb.equal(g.get("operator").get("id"), actor.getId()));
            if (access.role(actor, "OWNER")) {
              var v = g.join("venue", jakarta.persistence.criteria.JoinType.LEFT);
              var t = g.join("tournament", jakarta.persistence.criteria.JoinType.LEFT);
              var tv = t.join("venue", jakarta.persistence.criteria.JoinType.LEFT);
              sub.where(
                  sub.getRestriction(),
                  cb.or(
                      cb.equal(v.get("owner").get("id"), actor.getId()),
                      cb.equal(t.get("createdBy").get("id"), actor.getId()),
                      cb.equal(tv.get("owner").get("id"), actor.getId())));
            }
            conditions.add(root.get("id").in(sub));
          }
          var profile = root.join("profile", jakarta.persistence.criteria.JoinType.LEFT);
          String pattern =
              "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
          conditions.add(
              cb.or(
                  cb.like(cb.lower(root.get("username")), pattern, '!'),
                  cb.like(cb.lower(root.get("email")), pattern, '!'),
                  cb.like(cb.lower(profile.get("fullName")), pattern, '!')));
          return cb.and(conditions.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
    return userRepository.findAll(spec, page(p, s)).map(this::toUserSummary);
  }

  @Transactional
  public SupportConversationResponse assignConversation(
      String name, Long id, AssignSupportConversationRequest r) {
    User actor = user(name);
    access.requireOperator(actor);
    var c = conversation(id, true);
    access.requireView(actor, c);
    if (c.getStatus() == SupportStatus.CLOSED) throw new ConflictException("Hội thoại đã đóng");
    User target = user(r.getStaffId());
    access.requireContact(target, c.getCustomerUser().getId());
    if (!access.scope(target, c))
      throw new ForbiddenException("Người nhận ngoài phạm vi tài nguyên của hội thoại");
    if (!access.permission(target, "MANAGE_SUPPORT"))
      throw new ForbiddenException("Người nhận không có quyền xử lý");
    Long old = c.getAssignedStaff() == null ? null : c.getAssignedStaff().getId();
    if (Objects.equals(old, target.getId())) return toConversationResponse(c);
    if (old != null) {
      if (!access.manage(actor, c) || r.getReason() == null || r.getReason().isBlank())
        throw new ConflictException(
            "Hội thoại đã có người phụ trách. Chuyển giao cần quyền quản lý và lý do.");
    } else if (!actor.getId().equals(target.getId()) && !access.manage(actor, c))
      throw new ForbiddenException("Không có quyền phân công");
    c.setAssignedStaff(target);
    c.setAssignedAt(LocalDateTime.now());
    audit(
        c,
        actor,
        old == null ? "ASSIGNED" : "REASSIGNED",
        c.getStatus(),
        old,
        display(target)
            + " đã nhận xử lý yêu cầu của bạn."
            + (r.getReason() == null ? "" : " " + r.getReason().trim()));
    changed(c);
    return toConversationResponse(c);
  }

  @Transactional
  public SupportConversationResponse updateStatus(
      String name, Long id, UpdateSupportConversationStatusRequest r) {
    User actor = user(name);
    access.requireOperator(actor);
    var c = conversation(id, true);
    access.requireView(actor, c);
    if (!access.manage(actor, c)) requireReply(actor, c);
    var old = c.getStatus();
    var next = r.getStatus();
    if (next == null) throw new IllegalArgumentException("Thiếu trạng thái");
    if (old == next) return toConversationResponse(c);
    if (next == SupportStatus.OPEN) {
      if (!access.manage(actor, c) || r.getReason() == null || r.getReason().isBlank())
        throw new ForbiddenException("Mở lại cần quyền quản lý và lý do");
      c.setClosedAt(null);
      c.setResolvedAt(null);
    } else if (old == SupportStatus.CLOSED) throw new ConflictException("Hội thoại đã đóng");
    c.setStatus(next);
    if (next == SupportStatus.RESOLVED) c.setResolvedAt(LocalDateTime.now());
    if (next == SupportStatus.CLOSED) c.setClosedAt(LocalDateTime.now());
    audit(
        c,
        actor,
        next == SupportStatus.OPEN ? "REOPENED" : next.name(),
        old,
        c.getAssignedStaff() == null ? null : c.getAssignedStaff().getId(),
        next == SupportStatus.RESOLVED
            ? "Yêu cầu của bạn đã được xử lý."
            : next == SupportStatus.CLOSED ? "Cuộc hội thoại đã đóng." : r.getReason().trim());
    changed(c);
    return toConversationResponse(c);
  }

  @Transactional
  public SupportConversationResponse reopenConversation(String name, Long id) {
    User actor = user(name);
    var c = conversation(id, true);
    access.requireView(actor, c);
    if (c.getStatus() == SupportStatus.CLOSED)
      throw new ConflictException("Hội thoại CLOSED không thể tự mở lại");
    if (!c.getCustomerUser().getId().equals(actor.getId()))
      throw new ForbiddenException("Chỉ khách hàng phản hồi yêu cầu");
    if (c.getStatus() == SupportStatus.RESOLVED) {
      c.setStatus(SupportStatus.OPEN);
      c.setResolvedAt(null);
      audit(
          c,
          actor,
          "REOPENED",
          SupportStatus.RESOLVED,
          null,
          "Khách hàng yêu cầu tiếp tục hỗ trợ.");
      changed(c);
    }
    return toConversationResponse(c);
  }

  @Transactional
  public Long grantContact(String name, SupportContactGrantRequest r) {
    User actor = user(name);
    if (!access.admin(actor))
      throw new ForbiddenException("Chỉ ADMIN cấp phạm vi liên hệ khách hàng");
    User operator = user(r.operatorId()), customer = user(r.customerUserId());
    if (!access.operator(operator) || !access.role(customer, "USER"))
      throw new IllegalArgumentException("Người nhận quyền/khách hàng không hợp lệ");
    if (grants.existsByOperator_IdAndCustomer_Id(operator.getId(), customer.getId()))
      throw new ConflictException("Đã cấp quyền liên hệ");
    var grant = new SupportContactGrant();
    grant.setOperator(operator);
    grant.setCustomer(customer);
    grant.setGrantedBy(actor);
    grant.setReason(r.reason().trim());
    if (r.venueId() != null && r.tournamentId() != null)
      throw new IllegalArgumentException("Chọn một phạm vi sân hoặc giải đấu");
    if (r.venueId() != null)
      grant.setVenue(
          venues
              .findById(r.venueId())
              .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sân")));
    if (r.tournamentId() != null)
      grant.setTournament(
          tournaments
              .findById(r.tournamentId())
              .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy giải đấu")));
    if (!access.ownsScope(operator, grant))
      throw new ForbiddenException("OWNER phải sở hữu sân/giải đấu được cấp");
    return grants.saveAndFlush(grant).getId();
  }

  @Transactional
  public void revokeContact(String name, Long id) {
    if (!access.admin(user(name))) throw new ForbiddenException("Chỉ ADMIN thu hồi quyền");
    grants.deleteById(id);
  }

  private void audit(
      SupportConversation c,
      User actor,
      String type,
      SupportStatus old,
      Long oldAssignee,
      String note) {
    var e = new SupportConversationEvent();
    e.setConversation(c);
    e.setActor(actor);
    e.setEventType(type);
    e.setOldStatus(old == null ? null : old.name());
    e.setNewStatus(c.getStatus().name());
    e.setOldAssigneeId(
        oldAssignee == null
                && !List.of("CREATED", "ASSIGNED", "REASSIGNED").contains(type)
                && c.getAssignedStaff() != null
            ? c.getAssignedStaff().getId()
            : oldAssignee);
    e.setNewAssigneeId(c.getAssignedStaff() == null ? null : c.getAssignedStaff().getId());
    e.setNote(note == null ? null : note.substring(0, Math.min(500, note.length())));
    events.save(e);
    c.setLastMessageAt(LocalDateTime.now());
  }

  private void changed(SupportConversation c) {
    conversationRepository.flush();
    Set<String> recipients = new LinkedHashSet<>();
    recipients.add(c.getCustomerUser().getUsername());
    userRepository.findSupportAdmins().forEach(u -> recipients.add(u.getUsername()));
    grants.findByCustomer_Id(c.getCustomerUser().getId()).stream()
        .map(SupportContactGrant::getOperator)
        .filter(u -> access.view(u, c))
        .forEach(u -> recipients.add(u.getUsername()));
    eventPublisher.publishEvent(new SupportChangedEvent(c.getId(), List.copyOf(recipients)));
  }

  private String display(User u) {
    return u.getProfile() != null && u.getProfile().getFullName() != null
        ? u.getProfile().getFullName()
        : u.getUsername();
  }

  private SupportConversationResponse toConversationResponse(SupportConversation c) {
    return new SupportConversationResponse(
        c.getId(),
        toUserSummary(c.getCustomerUser()),
        c.getAssignedStaff() == null ? null : toUserSummary(c.getAssignedStaff()),
        c.getSubject(),
        c.getStatus(),
        c.getLastMessageAt(),
        c.getCreatedAt(),
        c.getUpdatedAt(),
        c.getInitiatedBy() == null ? null : c.getInitiatedBy().getId(),
        c.getAssignedAt(),
        c.getResolvedAt(),
        c.getClosedAt());
  }

  private SupportMessageResponse toMessageResponse(SupportMessage m) {
    return new SupportMessageResponse(
        m.getId(),
        toUserSummary(m.getSender()),
        m.getContent(),
        m.getMessageType(),
        m.getSentAt(),
        m.getEditedAt());
  }

  private SupportUserSummaryResponse toUserSummary(User u) {
    var p = u.getProfile();
    return new SupportUserSummaryResponse(
        u.getId(),
        u.getUsername(),
        p == null ? null : p.getFullName(),
        null,
        p == null ? null : p.getAvatarUrl(),
        u.getUserRoles().stream().map(x -> x.getRole().getName()).toList());
  }
}
