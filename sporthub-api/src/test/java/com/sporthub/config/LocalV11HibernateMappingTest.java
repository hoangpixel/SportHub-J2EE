package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.mapping.Column;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypesScanner;

class LocalV11HibernateMappingTest {
    @Test
    void everyAdditionalManagedColumnMatchesOriginalDdl() throws Exception {
        SeasonRegistrationMappingTest.ForbiddenConnections.attempts.set(0);
        var registry =
                new StandardServiceRegistryBuilder()
                        .applySettings(
                                Map.of(
                                        "hibernate.dialect",
                                        "org.hibernate.dialect.MySQLDialect",
                                        "hibernate.temp.use_jdbc_metadata_defaults",
                                        false,
                                        "hibernate.hbm2ddl.auto",
                                        "none",
                                        "hibernate.connection.provider_class",
                                        SeasonRegistrationMappingTest.ForbiddenConnections.class
                                                .getName()))
                        .build();
        try {
            var sources = new MetadataSources(registry);
            var base =
                    new PersistenceManagedTypesScanner(new DefaultResourceLoader())
                            .scan("com.sporthub.entity");
            for (String name :
                    SeasonRegistrationCandidate.managedTypes(base).getManagedClassNames())
                sources.addAnnotatedClass(Class.forName(name));
            var metadata = sources.buildMetadata();
            String ddl = "";
            for (String script :
                    List.of(
                            "V5__team_membership.sql",
                            SeasonRegistrationCandidate.V8,
                            SeasonRegistrationCandidate.V9)) {
                try (var stream = getClass().getResourceAsStream("/db/migration/" + script)) {
                    assertNotNull(stream, script);
                    ddl += new String(stream.readAllBytes(), StandardCharsets.UTF_8) + "\n";
                }
            }
            var failures = new ArrayList<String>();
            int columns = 0;
            for (Class<?> type : SeasonRegistrationCandidate.additionalTypes()) {
                var table = metadata.getEntityBinding(type.getName()).getTable();
                var create =
                        Pattern.compile("(?is)CREATE TABLE " + table.getName() + "\\s*\\(")
                                .matcher(ddl);
                assertTrue(create.find(), table.getName());
                int opening = create.end() - 1;
                String body = ddl.substring(opening + 1, WorkflowSchemaModel.closing(ddl, opening));
                var alters =
                        Pattern.compile("(?is)ALTER TABLE " + table.getName() + "\\s+(.*?);")
                                .matcher(ddl);
                while (alters.find())
                    body += "\n" + alters.group(1).replaceAll("(?i)ADD COLUMN ", "");
                for (Column column : table.getColumns()) {
                    columns++;
                    String key = table.getName() + "." + column.getName();
                    var definition =
                            Pattern.compile(
                                            "(?im)^\\s*"
                                                    + column.getName()
                                                    + "\\s+([A-Z]+(?:\\([0-9,]+\\))?)([^\\r\\n]*)")
                                    .matcher(body);
                    assertTrue(definition.find(), key);
                    String expected = definition.group(1).toLowerCase(Locale.ROOT);
                    String actual = column.getSqlType(metadata).toLowerCase(Locale.ROOT);

                    boolean compatible =
                            expected.equals(actual)
                                    || expected.equals("int") && actual.equals("integer")
                                    || expected.equals("boolean")
                                            && Set.of("bit", "boolean", "tinyint").contains(actual);
                    if (!compatible)
                        failures.add(key + " DDL=" + expected + " Hibernate=" + actual);
                    boolean nullable =
                            !definition.group(2).contains("NOT NULL")
                                    && !column.getName().equals("id");
                    if (column.isNullable() != nullable)
                        failures.add(
                                key
                                        + " nullability DDL="
                                        + nullable
                                        + " Hibernate="
                                        + column.isNullable());
                    if (expected.equals("char(64)"))
                        if (column.getSqlTypeCode(metadata) != java.sql.Types.CHAR)
                            failures.add(key + " JDBC type must be CHAR");
                }
            }
            assertTrue(columns > 100, "Audit must cover every additional managed entity");
            assertEquals(List.of(), failures);
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
        assertEquals(0, SeasonRegistrationMappingTest.ForbiddenConnections.attempts.get());
    }
}
