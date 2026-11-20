package com.sporthub.service;

import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SupportAccessPolicy {
  private final SupportContactGrantRepository grants;
  private final PermissionRepository permissions;

  public boolean role(User u, String r) {
    return u.getUserRoles().stream().anyMatch(x -> r.equals(x.getRole().getName()));
  }

  public boolean admin(User u) {
    return role(u, "ADMIN") && u.getStatus() == UserStatus.ACTIVE;
  }

  public boolean operator(User u) {
    return u.getStatus() == UserStatus.ACTIVE
        && (role(u, "ADMIN") || role(u, "OWNER") || role(u, "STAFF"));
  }

  public boolean permission(User u, String code) {
    return admin(u)
        || permissions.findPermissionsByUsername(u.getUsername()).stream()
            .anyMatch(p -> code.equals(p.getCode()));
  }

  public void requireOperator(User u) {
    if (!operator(u) || !(permission(u, "VIEW_SUPPORT") || permission(u, "MANAGE_SUPPORT")))
      throw new ForbiddenException("Không có quyền hỗ trợ");
  }

  public boolean contact(User u, Long customerId) {
    return operator(u)
        && (admin(u)
            || grants
                .findByOperator_IdAndCustomer_Id(u.getId(), customerId)
                .filter(g -> ownsScope(u, g))
                .isPresent());
  }

  public boolean ownsScope(User u, SupportContactGrant g) {
    if (!role(u, "OWNER")) return true;
    return (g.getVenue() != null && g.getVenue().getOwner().getId().equals(u.getId()))
        || (g.getTournament() != null
            && (g.getTournament().getCreatedBy().getId().equals(u.getId())
                || (g.getTournament().getVenue() != null
                    && g.getTournament().getVenue().getOwner().getId().equals(u.getId()))));
  }

  public boolean scope(User u, SupportConversation c) {
    if (admin(u)) return true;
    return grants
        .findByOperator_IdAndCustomer_Id(u.getId(), c.getCustomerUser().getId())
        .filter(
            g ->
                ownsScope(u, g)
                    && java.util.Objects.equals(
                        g.getVenue() == null ? null : g.getVenue().getId(),
                        c.getVenue() == null ? null : c.getVenue().getId())
                    && java.util.Objects.equals(
                        g.getTournament() == null ? null : g.getTournament().getId(),
                        c.getTournament() == null ? null : c.getTournament().getId()))
        .isPresent();
  }

  public void requireContact(User u, Long customerId) {
    requireOperator(u);
    if (!contact(u, customerId)) throw new ForbiddenException("Khách hàng ngoài phạm vi được cấp");
  }

  public boolean view(User u, SupportConversation c) {
    return u.getStatus() == UserStatus.ACTIVE
        && (c.getCustomerUser().getId().equals(u.getId())
            || (operator(u)
                && (permission(u, "VIEW_SUPPORT") || permission(u, "MANAGE_SUPPORT"))
                && scope(u, c)));
  }

  public void requireView(User u, SupportConversation c) {
    if (!view(u, c)) throw new ForbiddenException("Không có quyền xem hội thoại");
  }

  public boolean manage(User u, SupportConversation c) {
    return admin(u) || (role(u, "OWNER") && scope(u, c) && permission(u, "MANAGE_SUPPORT"));
  }
}
