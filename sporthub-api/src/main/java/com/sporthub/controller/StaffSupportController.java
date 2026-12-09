package com.sporthub.controller;

import com.sporthub.dto.request.AssignSupportConversationRequest;
import com.sporthub.dto.request.SendSupportMessageRequest;
import com.sporthub.dto.request.UpdateSupportConversationStatusRequest;
import com.sporthub.dto.response.SupportConversationResponse;
import com.sporthub.dto.response.SupportMessageResponse;
import com.sporthub.enums.SupportStatus;
import com.sporthub.service.SupportService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/staff/support/conversations")
@RequiredArgsConstructor
public class StaffSupportController {

    private final SupportService supportService;

    @PostMapping
    public ResponseEntity<SupportConversationResponse> create(
            Authentication auth,
            @Valid @RequestBody
                    com.sporthub.dto.request.CreateStaffSupportConversationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(supportService.createStaffConversation(auth.getName(), request));
    }

    @GetMapping("/customers")
    public Page<com.sporthub.dto.response.SupportUserSummaryResponse> customers(
            Authentication auth,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return supportService.searchCustomers(auth.getName(), keyword, page, size);
    }

    @GetMapping("/customers/{customerId}/venues")
    public java.util.List<SupportService.CustomerVenue> customerVenues(
            Authentication auth, @PathVariable long customerId) {
        return supportService.customerVenues(auth.getName(), customerId);
    }

    @PostMapping("/contact-grants")
    public ResponseEntity<Long> grant(
            Authentication auth,
            @Valid @RequestBody com.sporthub.dto.request.SupportContactGrantRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(supportService.grantContact(auth.getName(), request));
    }

    @DeleteMapping("/contact-grants/{grantId}")
    public ResponseEntity<Void> revoke(Authentication auth, @PathVariable Long grantId) {
        supportService.revokeContact(auth.getName(), grantId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    public ResponseEntity<Page<SupportConversationResponse>> getConversations(
            Authentication authentication,
            @RequestParam(required = false) SupportStatus status,
            @RequestParam(defaultValue = "false") boolean operationalQueue,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok(
                supportService.getStaffConversations(authentication.getName(), status, page, size, operationalQueue));
    }

    @DeleteMapping("/{conversationId}")
    public ResponseEntity<Void> hide(Authentication auth, @PathVariable Long conversationId) {
        supportService.hideConversation(auth.getName(), conversationId, true);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{conversationId}/assign")
    public ResponseEntity<SupportConversationResponse> assignConversation(
            Authentication authentication,
            @PathVariable Long conversationId,
            @Valid @RequestBody AssignSupportConversationRequest request) {
        return ResponseEntity.ok(
                supportService.assignConversation(
                        authentication.getName(), conversationId, request));
    }

    @PostMapping("/{conversationId}/messages")
    public ResponseEntity<SupportMessageResponse> sendMessage(
            Authentication authentication,
            @PathVariable Long conversationId,
            @Valid @RequestBody SendSupportMessageRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(
                        supportService.sendMessage(
                                authentication.getName(), conversationId, request));
    }

    @PutMapping("/{conversationId}/status")
    public ResponseEntity<SupportConversationResponse> updateStatus(
            Authentication authentication,
            @PathVariable Long conversationId,
            @Valid @RequestBody UpdateSupportConversationStatusRequest request) {
        return ResponseEntity.ok(
                supportService.updateStatus(authentication.getName(), conversationId, request));
    }
}
