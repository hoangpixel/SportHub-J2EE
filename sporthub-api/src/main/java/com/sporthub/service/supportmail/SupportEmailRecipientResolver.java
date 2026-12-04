package com.sporthub.service.supportmail;

import com.sporthub.enums.SupportMessageType;
import com.sporthub.enums.UserStatus;
import com.sporthub.event.SupportEmailNotificationEvent;
import com.sporthub.repository.SupportMessageRepository;
import com.sporthub.service.SupportAccessPolicy;
import jakarta.mail.internet.InternetAddress;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SupportEmailRecipientResolver {
    private final SupportMessageRepository messages;
    private final SupportAccessPolicy access;
    private final com.sporthub.repository.UserRepository users;

    public record Delivery(String recipient, long conversationId) {
        @Override
        public String toString() {
            return "SupportEmailDelivery[REDACTED]";
        }
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public List<Delivery> resolve(SupportEmailNotificationEvent event) {
        if (!event.valid()) return List.of();
        var message = messages.findById(event.messageId()).orElse(null);
        if (message == null
                || !Boolean.FALSE.equals(message.getDeleted())
                || message.getMessageType() != SupportMessageType.TEXT
                || !event.conversationId().equals(message.getConversation().getId()))
            return List.of();
        var conversation = message.getConversation();
        var customer = conversation.getCustomerUser();
        var sender = message.getSender();
        if (customer.getStatus() != UserStatus.ACTIVE || !access.view(customer, conversation))
            return List.of();
        Long firstMessage = messages.findFirstMessageId(conversation.getId());
        boolean first = message.getId().equals(firstMessage);
        if (event.kind() == SupportEmailNotificationEvent.Kind.REQUEST_RECEIVED) {
            if (!first
                    || conversation.getInitiatedBy() == null
                    || !customer.getId().equals(conversation.getInitiatedBy().getId())
                    || !customer.getId().equals(sender.getId())) return List.of();
        } else if (event.kind() == SupportEmailNotificationEvent.Kind.CUSTOMER_MESSAGE_RECEIVED) {
            if (!customer.getId().equals(sender.getId())
                    || (first
                            && (conversation.getInitiatedBy() == null
                                    || !customer.getId()
                                            .equals(conversation.getInitiatedBy().getId()))))
                return List.of();
            var deliveries = new java.util.LinkedHashMap<String, Delivery>();
            for (var recipient : users.findSupportEmailCandidates()) {
                if (customer.getId().equals(recipient.getId())
                        || !access.operator(recipient)
                        || !access.view(recipient, conversation)
                        || !validAddress(recipient.getEmail())
                        || recipient.getEmail().strip().equalsIgnoreCase(customer.getEmail()))
                    continue;
                String address = recipient.getEmail().strip();
                deliveries.putIfAbsent(
                        address.toLowerCase(java.util.Locale.ROOT),
                        new Delivery(address, conversation.getId()));
            }
            return List.copyOf(deliveries.values());
        } else {

            if (first
                    || customer.getId().equals(sender.getId())
                    || !access.operator(sender)
                    || !access.reply(sender, conversation)
                    || !access.view(sender, conversation)) return List.of();
        }
        String address = customer.getEmail();
        if (!validAddress(address)) return List.of();
        return List.of(new Delivery(address.strip(), conversation.getId()));
    }

    private boolean validAddress(String value) {
        if (value == null
                || value.isBlank()
                || value.length() > 254
                || value.chars().anyMatch(c -> Character.isISOControl(c) || c > 127)) return false;
        try {
            String address = value.strip();
            var parsed = new InternetAddress(address, true);
            parsed.validate();
            return !parsed.isGroup()
                    && parsed.getPersonal() == null
                    && address.equals(parsed.getAddress())
                    && address.contains("@");
        } catch (jakarta.mail.internet.AddressException ignored) {
            return false;
        }
    }
}
