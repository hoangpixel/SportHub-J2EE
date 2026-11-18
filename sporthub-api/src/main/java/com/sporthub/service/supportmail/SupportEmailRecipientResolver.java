package com.sporthub.service.supportmail;

import com.sporthub.enums.SupportMessageType;
import com.sporthub.enums.UserStatus;
import com.sporthub.event.SupportEmailNotificationEvent;
import com.sporthub.repository.SupportMessageRepository;
import com.sporthub.service.SupportAccessPolicy;
import jakarta.mail.internet.InternetAddress;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SupportEmailRecipientResolver {
  private final SupportMessageRepository messages;
  private final SupportAccessPolicy access;

  public record Delivery(String recipient, long conversationId) {
    @Override public String toString() { return "SupportEmailDelivery[REDACTED]"; }
  }

  // AFTER_COMMIT may still have the old transaction's resources bound. Always read
  // committed state in a separate transaction, and return only detached scalar data.
  @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
  public Optional<Delivery> resolve(SupportEmailNotificationEvent event) {
    if (!event.valid()) return Optional.empty();
    var message = messages.findById(event.messageId()).orElse(null);
    if (message == null || !Boolean.FALSE.equals(message.getDeleted())
        || message.getMessageType() != SupportMessageType.TEXT
        || !event.conversationId().equals(message.getConversation().getId()))
      return Optional.empty();
    var conversation = message.getConversation();
    var customer = conversation.getCustomerUser();
    var sender = message.getSender();
    if (customer.getStatus() != UserStatus.ACTIVE || !access.view(customer, conversation))
      return Optional.empty();
    Long firstMessage = messages.findFirstMessageId(conversation.getId());
    boolean first = message.getId().equals(firstMessage);
    if (event.kind() == SupportEmailNotificationEvent.Kind.REQUEST_RECEIVED) {
      if (!first || conversation.getInitiatedBy() == null
          || !customer.getId().equals(conversation.getInitiatedBy().getId())
          || !customer.getId().equals(sender.getId())) return Optional.empty();
    } else {
      // Initial staff outreach is not a reply. Do not require the current assignee:
      // legitimate concurrent replies may have handed responsibility on since commit.
      if (first || customer.getId().equals(sender.getId()) || !access.operator(sender)
          || !access.permission(sender, "MANAGE_SUPPORT") || !access.view(sender, conversation))
        return Optional.empty();
    }
    String address = customer.getEmail();
    if (!validAddress(address)) return Optional.empty();
    return Optional.of(new Delivery(address.strip(), conversation.getId()));
  }

  private boolean validAddress(String value) {
    if (value == null || value.isBlank() || value.length() > 254
        || value.chars().anyMatch(c -> Character.isISOControl(c) || c > 127)) return false;
    try {
      String address = value.strip();
      var parsed = new InternetAddress(address, true);
      parsed.validate();
      return !parsed.isGroup() && parsed.getPersonal() == null
          && address.equals(parsed.getAddress()) && address.contains("@");
    } catch (jakarta.mail.internet.AddressException ignored) {
      return false;
    }
  }
}
