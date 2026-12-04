package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;

import com.sporthub.config.GoogleAuthSchemaCompatibility;
import com.sporthub.entity.User;
import com.sporthub.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

@DataJpaTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:google_schema_startup;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
            "spring.datasource.driver-class-name=org.h2.Driver",
            "spring.datasource.username=sa",
            "spring.datasource.password=",
            "spring.jpa.hibernate.ddl-auto=update",
            "spring.sql.init.mode=always",
            "spring.sql.init.schema-locations=classpath:db/legacy-google-users.sql",
            "logging.level.root=WARN",
            "logging.level.org.hibernate.SQL=OFF"
        },
        showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(GoogleAuthSchemaCompatibility.class)
class GoogleAuthSchemaStartupTest {
    @Autowired UserRepository users;

    @Test
    void startupRepairsLegacyConstraintBeforeJpaAndPreservesPasswordUsers() {
        assertEquals(
                "existing-password-hash",
                users.findByUsername("legacyfixture").orElseThrow().getPasswordHash());
        User googleOnly = new User();
        googleOnly.setUsername("googlefixture");
        googleOnly.setEmail("google@example.invalid");
        googleOnly = users.saveAndFlush(googleOnly);
        assertNotNull(googleOnly.getId());
        assertNull(googleOnly.getPasswordHash());
    }
}
