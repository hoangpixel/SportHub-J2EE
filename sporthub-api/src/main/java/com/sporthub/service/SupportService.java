package com.sporthub.service;

import com.sporthub.constant.Roles;
import com.sporthub.dto.request.AssignSupportConversationRequest;
import com.sporthub.dto.request.CreateSupportConversationRequest;
import com.sporthub.dto.request.SendSupportMessageRequest;
import com.sporthub.dto.request.UpdateSupportConversationStatusRequest;
import com.sporthub.dto.response.SupportConversationResponse;
import com.sporthub.dto.response.SupportMessageResponse;
import com.sporthub.dto.response.SupportUserSummaryResponse;
import com.sporthub.entity.Role;
import com.sporthub.entity.SupportConversation;
import com.sporthub.entity.SupportMessage;
import com.sporthub.entity.User;
import com.sporthub.entity.UserProfile;
import com.sporthub.entity.UserRole;
import com.sporthub.enums.SupportMessageType;
import com.sporthub.enums.SupportStatus;
import com.sporthub.event.SupportMessageCreatedEvent;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.SupportConversationRepository;
import com.sporthub.repository.SupportMessageRepository;
import com.sporthub.repository.UserRepository;
import lombok.RequiredArgsConstructor;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SupportService {

    private final UserRepository userRepository;
    private final SupportConversationRepository conversationRepository;
    private final SupportMessageRepository messageRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public SupportConversationResponse createConversation(String username, CreateSupportConversationRequest request) {
        User customer = findUserByUsername(username);

        SupportConversation conversation = new SupportConversation();
        conversation.setCustomerUser(customer);
        conversation.setSubject(request.getSubject().trim());
        conversation.setStatus(SupportStatus.OPEN);
        conversation.setLastMessageAt(LocalDateTime.now());

        return toConversationResponse(conversationRepository.save(conversation));
    }

    @Transactional(readOnly = true)
    public Page<SupportConversationResponse> getMyConversations(String username, int page, int size) {
        User user = findUserByUsername(username);
        Pageable pageable = PageRequest.of(page, size);

        return conversationRepository.findByCustomerUser_IdOrderByLastMessageAtDesc(user.getId(), pageable).map(this::toConversationResponse);
    }

    @Transactional(readOnly = true)
    public Page<SupportMessageResponse> getMessages(String username, Long conversationId, int page, int size) {
        User currentUser = findUserByUsername(username);
        SupportConversation conversation = findConversationById(conversationId);

        checkCanViewConversation(currentUser, conversation);

        Pageable pageable = PageRequest.of(page, size);
        return messageRepository.findByConversation_IdAndDeletedFalseOrderBySentAtDesc(conversationId, pageable).map(this::toMessageResponse);
    }

    @Transactional
    public SupportMessageResponse sendMessage(String username, Long conversationId, SendSupportMessageRequest request) {
        User sender = findUserWithRolesByUsername(username);
        SupportConversation conversation = findConversationById(conversationId);

        boolean isSupportStaff = hasRole(sender, Roles.STAFF) || hasRole(sender, Roles.ADMIN);
        if (isSupportStaff && conversation.getAssignedStaff() == null) conversation.setAssignedStaff(sender);

        checkCanSendMessage(sender, conversation);

        SupportMessage message = new SupportMessage();
        message.setConversation(conversation);
        message.setSender(sender);
        message.setContent(request.getContent().trim());
        message.setMessageType(SupportMessageType.TEXT);

        SupportMessage savedMessage = messageRepository.save(message);

        conversation.setLastMessageAt(savedMessage.getSentAt());
        conversationRepository.save(conversation);

        SupportMessageResponse response = toMessageResponse(savedMessage);
        eventPublisher.publishEvent(new SupportMessageCreatedEvent(conversationId, response));

        return response;
    }

    @Transactional(readOnly = true)
    public Page<SupportConversationResponse> getStaffConversations(String username, SupportStatus status, int page, int size) {
        User currentUser = findUserWithRolesByUsername(username);
        requireStaffOrAdmin(currentUser);

        Pageable pageable = PageRequest.of(page, size, Sort.by("lastMessageAt").descending());

        Page<SupportConversation> conversations = status == null ? conversationRepository.findAll(pageable) : conversationRepository.findByStatusOrderByLastMessageAtDesc(status, pageable);

        return conversations.map(this::toConversationResponse);
    }

    @Transactional
    public SupportConversationResponse assignConversation(String username, Long conversationId, AssignSupportConversationRequest request) {
        User currentUser = findUserWithRolesByUsername(username);
        requireStaffOrAdmin(currentUser);

        SupportConversation conversation = findConversationById(conversationId);
        User staff = userRepository.findWithRolesById(request.getStaffId()).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân viên có id = " + request.getStaffId()));

        if (!hasRole(staff, Roles.STAFF) && !hasRole(staff, Roles.ADMIN)) {
            throw new IllegalArgumentException("Người được gán phải có role STAFF hoặc ADMIN");
        }

        conversation.setAssignedStaff(staff);
        return toConversationResponse(conversationRepository.save(conversation));
    }

    @Transactional
    public SupportConversationResponse updateStatus(String username, Long conversationId, UpdateSupportConversationStatusRequest request) {
        User currentUser = findUserWithRolesByUsername(username);
        requireStaffOrAdmin(currentUser);

        SupportConversation conversation = findConversationById(conversationId);
        requireAssignedStaffOrAdmin(currentUser, conversation);

        conversation.setStatus(request.getStatus());
        return toConversationResponse(conversationRepository.save(conversation));
    }

    @Transactional
    public SupportConversationResponse reopenConversation(String username, Long conversationId) {
        User currentUser = findUserWithRolesByUsername(username);
        SupportConversation conversation = findConversationById(conversationId);

        checkCanViewConversation(currentUser, conversation);

        conversation.setStatus(SupportStatus.OPEN);
        conversation.setLastMessageAt(LocalDateTime.now());
        return toConversationResponse(conversationRepository.save(conversation));
    }

    private User findUserByUsername(String username) {
        return userRepository.findByUsername(username).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));
    }

    private User findUserWithRolesByUsername(String username) {
        return userRepository.findWithRolesByUsername(username).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));
    }

    private SupportConversation findConversationById(Long conversationId) {
        return conversationRepository.findById(conversationId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cuộc hội thoại hỗ trợ"));
    }

    private void checkCanViewConversation(User currentUser, SupportConversation conversation) {
        if (conversation.getCustomerUser().getId().equals(currentUser.getId())) return;

        User userWithRoles = userRepository.findWithRolesById(currentUser.getId()).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));
        if (hasRole(userWithRoles, Roles.STAFF) || hasRole(userWithRoles, Roles.ADMIN)) return;

        throw new ForbiddenException("Bạn không có quyền xem cuộc hội thoại này");
    }

    private void checkCanSendMessage(User sender, SupportConversation conversation) {
        if (conversation.getStatus() == SupportStatus.CLOSED) {
            if (conversation.getCustomerUser().getId().equals(sender.getId())) {
                conversation.setStatus(SupportStatus.OPEN);
                return;
            }
            throw new ConflictException("Cuộc hội thoại đã đóng");
        }

        if (conversation.getCustomerUser().getId().equals(sender.getId())) return;

        User senderWithRoles = userRepository.findWithRolesById(sender.getId()).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));

        if (hasRole(senderWithRoles, Roles.ADMIN)) return;

        if (hasRole(senderWithRoles, Roles.STAFF)) {
            if (conversation.getAssignedStaff() == null) throw new ConflictException("Cuộc hội thoại chưa được gán cho nhân viên");

            if (!conversation.getAssignedStaff().getId().equals(sender.getId())) throw new ForbiddenException("Cuộc hội thoại đang được nhân viên khác phụ trách");

            return;
        }

        throw new ForbiddenException("Bạn không có quyền gửi tin nhắn trong cuộc hội thoại này");
    }

    private void requireStaffOrAdmin(User user) {
        if (!hasRole(user, Roles.STAFF) && !hasRole(user, Roles.ADMIN)) throw new ForbiddenException("Chỉ Staff hoặc Admin mới được thực hiện chức năng này");
    }

    private void requireAssignedStaffOrAdmin(User user, SupportConversation conversation) {
        if (hasRole(user, Roles.ADMIN)) return;

        if (conversation.getAssignedStaff() == null || !conversation.getAssignedStaff().getId().equals(user.getId())) {
            throw new ForbiddenException("Bạn không phải nhân viên phụ trách cuộc hội thoại này");
        }
    }

    private boolean hasRole(User user, String roleName) {
        return user.getUserRoles().stream().map(UserRole::getRole).map(Role::getName).anyMatch(roleName::equals);
    }

    private SupportConversationResponse toConversationResponse(SupportConversation conversation) {
        SupportUserSummaryResponse customer = toUserSummary(conversation.getCustomerUser());
        SupportUserSummaryResponse assignedStaff = conversation.getAssignedStaff() == null ? null : toUserSummary(conversation.getAssignedStaff());

        return new SupportConversationResponse(conversation.getId(), customer, assignedStaff, conversation.getSubject(), conversation.getStatus(), conversation.getLastMessageAt(), conversation.getCreatedAt(), conversation.getUpdatedAt());
    }

    private SupportMessageResponse toMessageResponse(SupportMessage message) {
        return new SupportMessageResponse(message.getId(), toUserSummary(message.getSender()), message.getContent(), message.getMessageType(), message.getSentAt(), message.getEditedAt());
    }

    private SupportUserSummaryResponse toUserSummary(User user) {
        UserProfile profile = user.getProfile();
        List<String> roles = user.getUserRoles().stream().map(UserRole::getRole).map(Role::getName).toList();

        return new SupportUserSummaryResponse(
                user.getId(),
                user.getUsername(),
                profile != null ? profile.getFullName() : null,
                profile != null ? profile.getPhone() : null,
                profile != null ? profile.getAvatarUrl() : null,
                roles
        );
    }
}