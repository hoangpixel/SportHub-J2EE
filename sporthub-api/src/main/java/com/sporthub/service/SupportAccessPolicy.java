package com.sporthub.service;

import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.*;
import jakarta.persistence.criteria.CommonAbstractCriteria;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SupportAccessPolicy {
    private final SupportContactGrantRepository grants;
    private final PermissionRepository permissions;
    private final ContractScope contracts;

    public java.util.List<Long> staffVenues(User user) {
        return contracts.staffVenues(user.getId());
    }

    public java.util.List<Long> staffContracts(User user) {
        return contracts.staffContractIds(user.getId());
    }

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
        return operator(u)
                && role(u, "STAFF")
                && (permission(u, "VIEW_GENERAL_SUPPORT")
                        || permission(u, "MANAGE_GENERAL_SUPPORT"))
                && !contracts.hasEmploymentHistory(u.getId());
    }

    public boolean generalReply(User u) {
        return operator(u)
                && role(u, "STAFF")
                && permission(u, "MANAGE_GENERAL_SUPPORT")
                && !contracts.hasEmploymentHistory(u.getId());
    }

    public boolean scopedView(User u) {
        return operator(u) && (permission(u, "VIEW_SUPPORT") || permission(u, "MANAGE_SUPPORT"));
    }

    public boolean reply(User u, SupportConversation c) {
        return operator(u)
                && view(u, c)
                && (admin(u) || (general(c) ? generalReply(u) : permission(u, "MANAGE_SUPPORT")));
    }

    public void requireOperator(User u) {
        if (!operator(u) || !(scopedView(u) || generalView(u)))
            throw new ForbiddenException("Không có quyền hỗ trợ");
    }

    public boolean contact(User u, Long customerId) {
        if (venueStaff(u))
            return permission(u, "MANAGE_SUPPORT") && !customerVenues(u, customerId).isEmpty();
        return operator(u)
                && (admin(u)
                        || generalReply(u)
                        || grants.findByOperator_IdAndCustomer_Id(u.getId(), customerId).stream()
                                .anyMatch(g -> ownsScope(u, g)));
    }

    public boolean venueStaff(User user) {
        return role(user, "STAFF")
                && !role(user, "OWNER")
                && !admin(user)
                && contracts.hasEmploymentHistory(user.getId());
    }

    public List<Long> customerVenues(User user, long customerId) {
        if (!venueStaff(user) || !scopedView(user)) return List.of();
        return staffVenues(user).stream()
                .distinct()
                .filter(venueId -> contracts.customerAtVenue(customerId, venueId))
                .sorted()
                .toList();
    }

    public Predicate bookedAtStaffVenue(
            CommonAbstractCriteria query,
            CriteriaBuilder cb,
            List<Long> venueIds,
            Expression<Long> customerId,
            Expression<Long> venueId) {
        if (venueIds.isEmpty()) return cb.disjunction();
        var booking = query.subquery(Long.class);
        var detail = booking.from(BookingDetail.class);
        var bookedVenue = detail.get("court").get("venue").<Long>get("id");
        booking.select(detail.get("id"));
        var customer = cb.equal(detail.get("booking").get("user").get("id"), customerId);
        booking.where(
                customer,
                bookedVenue.in(venueIds),
                venueId == null ? cb.conjunction() : cb.equal(bookedVenue, venueId));
        return cb.exists(booking);
    }

    public boolean ownsScope(User u, SupportContactGrant g) {
        if (admin(u)) return true;
        if (role(u, "STAFF") && !role(u, "OWNER")) {
            if (g.getVenue() == null && g.getTournament() == null)
                return !contracts.hasEmploymentHistory(u.getId());
            return g.getVenue() != null
                    && g.getStaffContractId() != null
                    && staffVenues(u).contains(g.getVenue().getId())
                    && staffContracts(u).contains(g.getStaffContractId());
        }
        if (!role(u, "OWNER")) return true;
        return contracts.entitled(u.getId())
                && ((g.getVenue() != null && g.getVenue().getOwner().getId().equals(u.getId()))
                        || (g.getTournament() != null
                                && (g.getTournament().getCreatedBy().getId().equals(u.getId())
                                        || (g.getTournament().getVenue() != null
                                                && g.getTournament()
                                                        .getVenue()
                                                        .getOwner()
                                                        .getId()
                                                        .equals(u.getId())))));
    }

    public boolean scope(User u, SupportConversation c) {
        if (admin(u)) return true;
        if (general(c)) return generalView(u);
        if (venueStaff(u)) {
            return c.getVenue() != null
                    && c.getTournament() == null
                    && customerVenues(u, c.getCustomerUser().getId())
                            .contains(c.getVenue().getId());
        }
        return grants
                .findByOperator_IdAndCustomer_Id(u.getId(), c.getCustomerUser().getId())
                .stream()
                .anyMatch(
                        g ->
                                ownsScope(u, g)
                                        && java.util.Objects.equals(
                                                g.getVenue() == null ? null : g.getVenue().getId(),
                                                c.getVenue() == null ? null : c.getVenue().getId())
                                        && java.util.Objects.equals(
                                                g.getTournament() == null
                                                        ? null
                                                        : g.getTournament().getId(),
                                                c.getTournament() == null
                                                        ? null
                                                        : c.getTournament().getId()));
    }

    public void requireContact(User u, Long customerId) {
        requireOperator(u);
        if (!contact(u, customerId))
            throw new ForbiddenException("Khách hàng ngoài phạm vi được cấp");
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

    public org.springframework.data.jpa.domain.Specification<SupportConversation> visibleTo(
            User actor) {
        return (root, q, cb) -> {
            if (!operator(actor)) return cb.disjunction();
            if (venueStaff(actor)) {
                return scopedView(actor)
                        ? cb.and(
                                cb.isNull(root.get("tournament")),
                                bookedAtStaffVenue(
                                        q,
                                        cb,
                                        staffVenues(actor),
                                        root.get("customerUser").get("id"),
                                        root.get("venue").get("id")))
                        : cb.disjunction();
            }
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            if (!admin(actor)) {
                var sub = q.subquery(Long.class);
                var grant = sub.from(SupportContactGrant.class);
                sub.select(grant.get("customer").get("id"));
                sub.where(
                        cb.equal(grant.get("operator").get("id"), actor.getId()),
                        cb.equal(
                                grant.get("customer").get("id"),
                                root.get("customerUser").get("id")),
                        cb.or(
                                cb.equal(grant.get("venue"), root.get("venue")),
                                cb.and(
                                        cb.isNull(grant.get("venue")),
                                        cb.isNull(root.get("venue")))),
                        cb.or(
                                cb.equal(grant.get("tournament"), root.get("tournament")),
                                cb.and(
                                        cb.isNull(grant.get("tournament")),
                                        cb.isNull(root.get("tournament")))));
                if (role(actor, "OWNER")) {
                    var grantVenue =
                            grant.join("venue", jakarta.persistence.criteria.JoinType.LEFT);
                    var grantTournament =
                            grant.join("tournament", jakarta.persistence.criteria.JoinType.LEFT);
                    var tournamentVenue =
                            grantTournament.join(
                                    "venue", jakarta.persistence.criteria.JoinType.LEFT);
                    var previous = sub.getRestriction();
                    sub.where(
                            previous,
                            cb.or(
                                    cb.equal(grantVenue.get("owner").get("id"), actor.getId()),
                                    cb.equal(
                                            grantTournament.get("createdBy").get("id"),
                                            actor.getId()),
                                    cb.equal(
                                            tournamentVenue.get("owner").get("id"), actor.getId())),
                            contracts.entitled(actor.getId())
                                    ? cb.conjunction()
                                    : cb.disjunction());
                } else if (role(actor, "STAFF")) {
                    var venueIds = staffVenues(actor);
                    var contractIds = staffContracts(actor);
                    sub.where(
                            sub.getRestriction(),
                            venueIds.isEmpty() || contractIds.isEmpty()
                                    ? cb.disjunction()
                                    : cb.and(
                                            grant.get("venue").get("id").in(venueIds),
                                            grant.get("staffContractId").in(contractIds)));
                }
                var isGeneral =
                        cb.and(cb.isNull(root.get("venue")), cb.isNull(root.get("tournament")));
                predicates.add(
                        cb.or(
                                generalView(actor) ? isGeneral : cb.disjunction(),
                                scopedView(actor)
                                        ? cb.and(cb.not(isGeneral), cb.exists(sub))
                                        : cb.disjunction()));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
    }

    public boolean manage(User u, SupportConversation c) {
        return operator(u)
                && (admin(u)
                        || (!general(c)
                                && role(u, "OWNER")
                                && view(u, c)
                                && permission(u, "MANAGE_SUPPORT")));
    }
}
