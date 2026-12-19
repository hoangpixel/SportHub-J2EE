package com.sporthub.integration;

import jakarta.persistence.Entity;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.tool.schema.spi.DelayedDropRegistryNotAvailableImpl;
import org.hibernate.tool.schema.spi.SchemaManagementToolCoordinator;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class J2eeSchemaDraftTest {
    @Test
    void exportsTargetEntitySchemaWithoutAnyDatabaseConnection() throws Exception {
        Path output = Path.of("target/j2ee-schema-create-review.sql");
        Files.createDirectories(output.getParent());
        Files.writeString(output, "");
        Map<String, Object> settings = new HashMap<>();
        settings.put("hibernate.dialect", "org.hibernate.dialect.MySQLDialect");
        settings.put("hibernate.temp.use_jdbc_metadata_defaults", "false");
        settings.put(
                "hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy");
        settings.put("jakarta.persistence.schema-generation.database.action", "none");
        settings.put("jakarta.persistence.schema-generation.scripts.action", "create");
        settings.put(
                "jakarta.persistence.schema-generation.scripts.create-target", output.toString());
        settings.put("hibernate.hbm2ddl.delimiter", ";");
        var registry = new StandardServiceRegistryBuilder().applySettings(settings).build();
        try {
            var sources = new MetadataSources(registry);
            try (var files = Files.list(Path.of("src/main/java/com/sporthub/entity"))) {
                for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                    String name = file.getFileName().toString().replace(".java", "");
                    Class<?> entity = Class.forName("com.sporthub.entity." + name);
                    if (entity.isAnnotationPresent(Entity.class)) sources.addAnnotatedClass(entity);
                }
            }
            SchemaManagementToolCoordinator.process(
                    sources.buildMetadata(),
                    registry,
                    settings,
                    DelayedDropRegistryNotAvailableImpl.INSTANCE);
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
        assertTrue(Files.readString(output).contains("create table matches"));
    }
}
