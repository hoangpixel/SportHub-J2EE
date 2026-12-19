package com.sporthub.seeder;

import com.sporthub.constant.Roles;
import com.sporthub.entity.Role;
import com.sporthub.repository.RoleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RoleSeeder {

    private final RoleRepository roleRepository;

    public void seed() {
        seedMissing();
    }

    public java.util.Set<String> seedMissing() {
        var created = new java.util.HashSet<String>();
        for (String name : java.util.List.of(Roles.USER, Roles.OWNER, Roles.ADMIN, Roles.STAFF)) {
            var existing = roleRepository.findByName(name);
            if (existing.isPresent()) {
                if (!name.equals(existing.get().getName())
                        || existing.get().getId() == null
                        || existing.get().getId() <= 0)
                    throw new IllegalStateException(
                            "Canonical development role identity unavailable");
            } else {
                var role = new Role();
                role.setName(name);
                roleRepository.save(role);
                created.add(name);
            }
        }
        return java.util.Set.copyOf(created);
    }
}
