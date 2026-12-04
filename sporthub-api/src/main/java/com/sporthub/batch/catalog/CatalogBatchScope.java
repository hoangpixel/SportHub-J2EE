package com.sporthub.batch.catalog;

import com.sporthub.batch.shared.*;
import com.sporthub.security.*;
import com.sporthub.service.ContractScope;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class CatalogBatchScope {
    private final BatchAccess access;
    private final CustomUserDetailsService details;
    private final ContractScope contracts;

    public CatalogBatchScope(
            BatchAccess access, CustomUserDetailsService details, ContractScope contracts) {
        this.access = access;
        this.details = details;
        this.contracts = contracts;
    }

    public <T> T run(
            BatchResource.Actor actor, String permission, boolean writing, Supplier<T> action) {
        if (actor == null || access.require(actor.username(), permission) != actor.id())
            throw new SecurityException("BATCH_FORBIDDEN");
        var user = (CustomUserDetails) details.loadUserByUsername(actor.username());
        if (!user.isEnabled() || !Objects.equals(user.getId(), actor.id()))
            throw new SecurityException("BATCH_FORBIDDEN");
        boolean admin =
                user.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        boolean owner =
                user.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_OWNER"));
        boolean staff =
                user.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_STAFF"));
        if (writing ? !(admin || owner) : !(admin || owner || staff))
            throw new SecurityException("CATALOG_ROLE_REQUIRED");
        if (writing && !admin) contracts.requireOwner(actor.id());
        var previous = SecurityContextHolder.getContext();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
        try {
            SecurityContextHolder.setContext(context);
            return action.get();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    public boolean admin() {
        return role("ADMIN");
    }

    public boolean owner() {
        return role("OWNER");
    }

    private boolean role(String name) {
        return SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_" + name));
    }

    public void requireVenue(long venue) {
        if (!contracts.venueAllowed(SecurityContextHolder.getContext().getAuthentication(), venue))
            throw new SecurityException("VENUE_OUT_OF_SCOPE");
    }

    public List<Long> staffVenues(long actor) {
        return contracts.staffVenues(actor);
    }

    static Long id(String value) {
        if (value == null || !value.trim().matches("[1-9][0-9]*"))
            throw new IllegalArgumentException("INVALID_IDENTIFIER");
        return Long.valueOf(value.trim());
    }

    static String optional(Map<String, String> f, String key) {
        String value = f.get(key);
        return value == null || value.isBlank() ? null : value.trim();
    }

    static Long filterId(Map<String, String> f, String key) {
        var value = optional(f, key);
        return value == null ? null : id(value);
    }

    static String key(String text) {
        return java.text.Normalizer.normalize(text.trim(), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ");
    }
}
