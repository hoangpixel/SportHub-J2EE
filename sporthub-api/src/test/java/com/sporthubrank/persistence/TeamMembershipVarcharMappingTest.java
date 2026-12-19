package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.sporthub.domain.team.TeamMembershipPolicy.Status;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.engine.jdbc.connections.spi.ConnectionProvider;
import org.hibernate.mapping.BasicValue;
import org.hibernate.type.SqlTypes;
import org.junit.jupiter.api.Test;

class TeamMembershipVarcharMappingTest {
    @Test
    void allMembershipStatusesResolveAsVarchar30WithoutJdbc() throws Exception {
        var connections = mock(ConnectionProvider.class);
        when(connections.getConnection())
                .thenThrow(new AssertionError("Offline metadata must never open JDBC"));
        var registry =
                new StandardServiceRegistryBuilder()
                        .addService(ConnectionProvider.class, connections)
                        .applySetting("hibernate.dialect", "org.hibernate.dialect.MySQLDialect")
                        .applySetting("hibernate.temp.use_jdbc_metadata_defaults", "false")
                        .applySetting("hibernate.boot.allow_jdbc_metadata_access", "false")
                        .applySetting("hibernate.hbm2ddl.auto", "none")
                        .build();
        try {
            var metadata =
                    new MetadataSources(registry)
                            .addAnnotatedClass(TeamMembershipEntity.class)
                            .addAnnotatedClass(TeamMembershipAuditEntity.class)
                            .buildMetadata();
            for (Class<?> entity :
                    new Class<?>[] {TeamMembershipEntity.class, TeamMembershipAuditEntity.class}) {
                for (String field :
                        entity == TeamMembershipEntity.class
                                ? new String[] {"status"}
                                : new String[] {"previousStatus", "newStatus"}) {
                    assertEquals(
                            EnumType.STRING,
                            entity.getDeclaredField(field).getAnnotation(Enumerated.class).value());
                    var property = metadata.getEntityBinding(entity.getName()).getProperty(field);
                    var value = (BasicValue) property.getValue();
                    assertEquals(
                            Status.class, value.resolve().getDomainJavaType().getJavaTypeClass());
                    assertEquals(
                            SqlTypes.VARCHAR,
                            value.resolve().getJdbcType().getJdbcTypeCode(),
                            entity.getSimpleName() + "." + field);
                    var column = value.getColumns().getFirst();
                    assertEquals("varchar(30)", column.getSqlType(metadata));
                    assertEquals(field.equals("previousStatus"), column.isNullable());
                }
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
            verify(connections, never()).getConnection();
        }
    }
}
