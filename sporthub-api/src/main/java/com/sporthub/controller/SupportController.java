package com.sporthub.controller;

import com.sporthub.dto.request.CreateSupportConversationRequest;
import com.sporthub.dto.request.SendSupportMessageRequest;
import com.sporthub.dto.response.SupportConversationResponse;
import com.sporthub.dto.response.SupportMessageResponse;
import com.sporthub.service.SupportService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/support/conversations")
@RequiredArgsConstructor
public class SupportController {

    private final SupportService supportService;

    @PostMapping
    public ResponseEntity<SupportConversationResponse> createConversation(
            Authentication authentication,
            @Valid @RequestBody CreateSupportConversationRequest request) {
        SupportConversationResponse response =
                supportService.createConversation(authentication.getName(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/my")
    public ResponseEntity<Page<SupportConversationResponse>> getMyConversations(
            Authentication authentication,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok(
                supportService.getMyConversations(authentication.getName(), page, size));
    }

    @GetMapping("/{conversationId}")
    public SupportConversationResponse detail(
            Authentication auth, @PathVariable Long conversationId) {
        return supportService.getConversation(auth.getName(), conversationId);
    }

    @DeleteMapping("/{conversationId}")
    public ResponseEntity<Void> hide(Authentication auth, @PathVariable Long conversationId) {
        supportService.hideConversation(auth.getName(), conversationId, false);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{conversationId}/events")
    public Page<com.sporthub.dto.response.SupportEventResponse> events(
            Authentication auth,
            @PathVariable Long conversationId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size) {
        return supportService.getEvents(auth.getName(), conversationId, page, size);
    }

    @GetMapping("/{conversationId}/messages")
    public ResponseEntity<Page<SupportMessageResponse>> getMessages(
            Authentication authentication,
            @PathVariable Long conversationId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size) {
        return ResponseEntity.ok(
                supportService.getMessages(authentication.getName(), conversationId, page, size));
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

    @PutMapping("/{conversationId}/reopen")
    public ResponseEntity<SupportConversationResponse> reopenConversation(
            Authentication authentication, @PathVariable Long conversationId) {
        return ResponseEntity.ok(
                supportService.reopenConversation(authentication.getName(), conversationId));
    }
}
