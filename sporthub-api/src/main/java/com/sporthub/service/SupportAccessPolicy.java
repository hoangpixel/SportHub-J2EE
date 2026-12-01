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

  public boolean general(SupportConversation c) {
    return c.getVenue() == null && c.getTournament() == null;
  }

  public boolean generalView(User u) {
    return operator(u) && role(u, "STAFF")
        && (permission(u, "VIEW_GENERAL_SUPPORT") || permission(u, "MANAGE_GENERAL_SUPPORT"));
  }

  public boolean generalReply(User u) {
    return operator(u) && role(u, "STAFF") && permission(u, "MANAGE_GENERAL_SUPPORT");
  }

  public boolean scopedView(User u) {
    return operator(u) && (permission(u, "VIEW_SUPPORT") || permission(u, "MANAGE_SUPPORT"));
  }

  public boolean reply(User u, SupportConversation c) {
    return operator(u) && view(u, c)
        && (admin(u) || (general(c) ? generalReply(u) : permission(u, "MANAGE_SUPPORT")));
  }

  public void requireOperator(User u) {
    if (!operator(u) || !(scopedView(u) || generalView(u)))
      throw new ForbiddenException("Không có quyền hỗ trợ");
  }

  public boolean contact(User u, Long customerId) {
    return operator(u)
        && (admin(u) || generalReply(u)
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
    if (general(c)) return generalView(u);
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
            || admin(u)
            || (operator(u)
                && (general(c) ? generalView(u) : scopedView(u))
                && scope(u, c)));
  }

  public void requireView(User u, SupportConversation c) {
    if (!view(u, c)) throw new ForbiddenException("Không có quyền xem hội thoại");
  }

  // Same operator visibility as view(), evaluated in SQL before pagination/count.
  public org.springframework.data.jpa.domain.Specification<SupportConversation> visibleTo(User actor) {
    return (root, q, cb) -> {
      if (!operator(actor)) return cb.disjunction();
      var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
      if (!admin(actor)) {
        var sub = q.subquery(Long.class);
        var grant = sub.from(SupportContactGrant.class);
        sub.select(grant.get("customer").get("id"));
        sub.where(
            cb.equal(grant.get("operator").get("id"), actor.getId()),
            cb.equal(grant.get("customer").get("id"), root.get("customerUser").get("id")),
            cb.or(
                cb.equal(grant.get("venue"), root.get("venue")),
                cb.and(cb.isNull(grant.get("venue")), cb.isNull(root.get("venue")))),
            cb.or(
                cb.equal(grant.get("tournament"), root.get("tournament")),
                cb.and(cb.isNull(grant.get("tournament")), cb.isNull(root.get("tournament")))));
        if (role(actor, "OWNER")) {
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
        var isGeneral = cb.and(cb.isNull(root.get("venue")), cb.isNull(root.get("tournament")));
        predicates.add(cb.or(
            generalView(actor) ? isGeneral : cb.disjunction(),
            scopedView(actor) ? cb.and(cb.not(isGeneral), cb.exists(sub)) : cb.disjunction()));
      }
      return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
    };
  }

  public boolean manage(User u, SupportConversation c) {
    return operator(u) && (admin(u) || (!general(c) && role(u, "OWNER")
        && view(u, c) && permission(u, "MANAGE_SUPPORT")));
  }
}
