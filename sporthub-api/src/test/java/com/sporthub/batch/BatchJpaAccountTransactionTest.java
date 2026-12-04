package com.sporthub.batch;

import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.service.*;
import com.sporthub.batch.accounts.AccountBatchResource;
import jakarta.persistence.*;
import jakarta.validation.Validation;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BatchJpaAccountTransactionTest {
    LocalContainerEntityManagerFactoryBean factory;
    EntityManager em;
    JpaTransactionManager manager;
    TransactionTemplate tx;
    AccountBatchResource resource;
    boolean fail;

    @BeforeEach
    void setup() {
        var ds =
                new DriverManagerDataSource(
                        "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1",
                        "sa",
                        "");
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(ds);
        factory.setPackagesToScan("com.sporthub.entity");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
        factory.afterPropertiesSet();
        em = SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
        manager = new JpaTransactionManager(factory.getObject());
        manager.setDataSource(ds);
        tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        var repositories = new JpaRepositoryFactory(em);
        var users = repositories.getRepository(UserRepository.class);
        var roles = repositories.getRepository(RoleRepository.class);
        var userRoles = repositories.getRepository(UserRoleRepository.class);
        var permissions = repositories.getRepository(PermissionRepository.class);
        tx.executeWithoutResult(
                status -> {
                    var role = new Role();
                    role.setName("USER");
                    em.persist(role);
                });
        var ranks = mock(AccountRankInitialization.class);
        var prepared = mock(AccountRankInitialization.Prepared.class);
        when(ranks.prepare()).thenReturn(prepared);
        doAnswer(
                        call -> {
                            var u = (User) call.getArgument(0);
                            assertNotNull(u.getProfile());
                            assertEquals("USER", u.getUserRoles().getFirst().getRole().getName());
                            em.createNativeQuery(
                                            "INSERT INTO rank_rollback_probe(user_id) VALUES(?)")
                                    .setParameter(1, u.getId())
                                    .executeUpdate();
                            if (fail) throw new IllegalStateException("RANK_INIT_FAILED");
                            return null;
                        })
                .when(prepared)
                .initialize(any(User.class));
        tx.executeWithoutResult(
                status ->
                        em.createNativeQuery("CREATE TABLE rank_rollback_probe(user_id BIGINT)")
                                .executeUpdate());
        var target =
                new UserService(
                        users,
                        roles,
                        userRoles,
                        new BCryptPasswordEncoder(4),
                        permissions,
                        mock(AzureBlobStorageService.class),
                        em,
                        ranks);
        var proxy = new ProxyFactory(target);
        proxy.addAdvice(
                new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        resource =
                new AccountBatchResource(
                        (UserService) proxy.getProxy(),
                        users,
                        Validation.buildDefaultValidatorFactory().getValidator());
    }

    @AfterEach
    void close() {
        if (factory != null) factory.destroy();
    }

    long count(String table) {
        return tx.execute(
                status ->
                        ((Number)
                                        em.createNativeQuery("SELECT COUNT(*) FROM " + table)
                                                .getSingleResult())
                                .longValue());
    }

    @Test
    void accountProfileRoleAndRankParticipantCommitTogether() {
        resource.write(List.of("player01", "player01@example.test", "Player", "Private123!"));
        assertEquals(1, count("users"));
        assertEquals(1, count("user_profiles"));
        assertEquals(1, count("user_roles"));
        assertEquals(1, count("rank_rollback_probe"));
        String hash =
                tx.execute(
                        status ->
                                (String)
                                        em.createNativeQuery("SELECT password_hash FROM users")
                                                .getSingleResult());
        assertNotEquals("Private123!", hash);
        assertTrue(new BCryptPasswordEncoder().matches("Private123!", hash));
    }

    @Test
    void rankFailureRollsBackAccountProfileRoleAndParticipantWrites() {
        fail = true;
        assertThrows(
                IllegalStateException.class,
                () ->
                        resource.write(
                                List.of(
                                        "player02",
                                        "player02@example.test",
                                        "Player",
                                        "Private123!")));
        for (String table : List.of("users", "user_profiles", "user_roles", "rank_rollback_probe"))
            assertEquals(0, count(table), table);
    }
}
