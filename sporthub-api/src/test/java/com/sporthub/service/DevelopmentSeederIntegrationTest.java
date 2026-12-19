package com.sporthub.service;

import com.sporthub.config.FreshE2eGuard;
import com.sporthub.repository.*;
import com.sporthub.seeder.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(
        properties = {
            "spring.flyway.enabled=false",
            "sporthub.seed.enabled=true",
            "spring.jpa.hibernate.ddl-auto=create-drop"
        })
@ActiveProfiles("dev")
@Import({
    DatabaseSeeder.class,
    RoleSeeder.class,
    PermissionSeeder.class,
    DevelopmentSeeder.class,
    TimeSlotSeeder.class
})
class DevelopmentSeederIntegrationTest {
    @MockBean FreshE2eGuard guard;
    @Autowired DatabaseSeeder databaseSeeder;
    @Autowired TimeSlotSeeder timeSlotSeeder;
    @Autowired RoleRepository roles;
    @Autowired PermissionRepository permissions;
    @Autowired RolePermissionRepository links;
    @Autowired SportRepository sports;
    @Autowired TimeSlotRepository slots;
    @Autowired UserRepository users;

    @Test
    void twoRunsPreserveCountsAndNeverCreateUsers() {
        databaseSeeder.run();
        timeSlotSeeder.run();
        long roleCount = roles.count(),
                permissionCount = permissions.count(),
                linkCount = links.count(),
                sportCount = sports.count();
        long userCount = users.count();
        databaseSeeder.run();
        timeSlotSeeder.run();
        assertEquals(4, roleCount);
        assertTrue(roles.findByName("USER").isPresent());
        assertEquals(roleCount, roles.count());
        assertEquals(permissionCount, permissions.count());
        assertEquals(linkCount, links.count());
        assertEquals(sportCount, sports.count());
        assertEquals(17, slots.count());
        assertEquals(0, userCount);
        assertEquals(userCount, users.count());
    }

    @Test
    void missingSlotIsFilledWithoutReplacingExistingSlot() {
        timeSlotSeeder.run();
        var preserved =
                slots.findByStartTimeAndEndTime(
                                java.time.LocalTime.of(6, 0), java.time.LocalTime.of(7, 0))
                        .orElseThrow();
        var removed =
                slots.findByStartTimeAndEndTime(
                                java.time.LocalTime.of(7, 0), java.time.LocalTime.of(8, 0))
                        .orElseThrow();
        slots.delete(removed);
        slots.flush();
        timeSlotSeeder.run();
        assertEquals(17, slots.count());
        assertTrue(slots.findById(preserved.getId()).isPresent());
    }
}
