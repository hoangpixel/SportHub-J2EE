package com.sporthub.batch;

import com.sporthub.batch.shared.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BatchPreparationTest {
    @Test
    void previewDeclaresReadOnlyTransaction() {
        try {
            var annotation =
                    BatchService.class
                            .getMethod("preview", String.class, String.class, byte[].class)
                            .getAnnotation(
                                    org.springframework.transaction.annotation.Transactional.class);
            assertTrue(annotation.readOnly());
            assertEquals(
                    org.springframework.transaction.annotation.Isolation.READ_COMMITTED,
                    annotation.isolation());
        } catch (Exception missing) {
            throw new AssertionError(missing);
        }
    }

    @Test
    void csvQuotedCommaNewlineAndUtf8RemainExact() {
        var rows =
                BatchCsv.parse(
                        ("username,email,fullName,password\r\nu01,u@example.test,\"A, B\nC\",\"secret\"\"value\"\r\n")
                                .getBytes(StandardCharsets.UTF_8));
        assertEquals("A, B\nC", rows.get(1).get(2));
        assertEquals("secret\"value", rows.get(1).get(3));
    }

    @Test
    void malformedUtf8QuotesSizeAndRowsReject() {
        assertThrows(
                IllegalArgumentException.class,
                () -> BatchCsv.parse(new byte[] {(byte) 0xc3, 0x28}));
        assertThrows(
                IllegalArgumentException.class,
                () -> BatchCsv.parse("a\n\"unclosed".getBytes(StandardCharsets.UTF_8)));
        assertThrows(
                IllegalArgumentException.class,
                () -> BatchCsv.parse(new byte[BatchCsv.MAX_BYTES + 1]));
    }

    @Test
    void exportEscapesFormulasQuotesAndSeparators() {
        for (String formula : List.of("=1+1", " +1", "-42", "@cmd", "\tvalue"))
            assertTrue(BatchCsv.cell(formula).startsWith("\"'"));
        assertEquals("\"a,\"\"b\"", BatchCsv.cell("a,\"b"));
        assertEquals("\"\"", BatchCsv.cell(null));
    }

    @Test
    void registryRejectsUnregisteredResourcesAndDuplicateRegistrations() {
        var resource = mock(BatchResource.class);
        when(resource.id()).thenReturn("ACCOUNT");
        var registry = new BatchRegistry(List.of(resource));
        assertSame(resource, registry.require("ACCOUNT"));
        assertThrows(IllegalArgumentException.class, () -> registry.require("COURT"));
        assertThrows(
                IllegalStateException.class, () -> new BatchRegistry(List.of(resource, resource)));
    }

    @Test
    void unverifiedV15CannotActivateWriters() {
        assertThrows(
                IllegalStateException.class,
                () ->
                        new BatchLineageGate(
                                new org.springframework.mock.env.MockEnvironment(),
                                mock(javax.sql.DataSource.class),
                                mock(
                                        org.springframework.transaction.PlatformTransactionManager
                                                .class),
                                mock(jakarta.persistence.EntityManagerFactory.class)));
    }
}
