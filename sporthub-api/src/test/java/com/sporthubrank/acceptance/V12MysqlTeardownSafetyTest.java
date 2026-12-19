package com.sporthubrank.acceptance;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.MySQLContainer;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class V12MysqlTeardownSafetyTest {
    @Test
    void discoveryFailureWithNoContainerIsNoop() {
        assertDoesNotThrow(() -> V12MysqlSupport.cleanup(null, null));
    }

    @Test
    void constructedButNeverCreatedContainerDoesNotResolveImageHostOrDocker() {
        var container = mock(MySQLContainer.class);
        assertDoesNotThrow(() -> V12MysqlSupport.cleanup(container, null));
        verify(container).getContainerId();
        verifyNoMoreInteractions(container);
    }

    @Test
    void actualDisposeAndCloseKeepPrimaryFailureWithoutSecondaryDiscovery() {
        var harness = new V12MysqlAcceptanceTest();
        var container = mock(MySQLContainer.class);
        harness.mysql = container;
        var primary = new IllegalStateException("primary discovery failure");
        try {
            throw primary;
        } catch (IllegalStateException error) {
            assertSame(primary, error);
            assertDoesNotThrow(harness::close);
            assertEquals(0, error.getSuppressed().length);
        }
        assertNull(harness.mysql);
        assertNull(harness.target);
        verify(container).getContainerId();
        verifyNoMoreInteractions(container);
    }

    @Test
    void createdIdWithoutVerifiedTargetNeverStopsUnknownContainer() {
        var container = mock(MySQLContainer.class);
        when(container.getContainerId()).thenReturn("a".repeat(64));
        assertThrows(IllegalStateException.class, () -> V12MysqlSupport.cleanup(container, null));
        verify(container, never()).stop();
        verify(container, never()).getDockerImageName();
        verify(container, never()).getHost();
    }

    @Test
    void differentContainerOrChangedIdCannotUseAnOwnershipProof() {
        var owned = mock(MySQLContainer.class);
        var other = mock(MySQLContainer.class);
        var target = target(owned, "a".repeat(64));
        when(other.getContainerId()).thenReturn("a".repeat(64));
        assertThrows(IllegalStateException.class, () -> V12MysqlSupport.cleanup(other, target));
        verify(target, never()).stop();
        when(owned.getContainerId()).thenReturn("b".repeat(64));
        assertThrows(IllegalStateException.class, () -> V12MysqlSupport.cleanup(owned, target));
        verify(target, never()).stop();
    }

    @Test
    void onlyExactPreviouslyVerifiedContainerReachesStop() {
        var container = mock(MySQLContainer.class);
        when(container.getContainerId()).thenReturn("a".repeat(64));
        var target = target(container, "a".repeat(64));
        V12MysqlSupport.cleanup(container, target);
        verify(target).stop();
        verify(container, never()).getDockerImageName();
        verify(container, never()).getHost();
    }

    @Test
    void targetStopNeedsSameIdAndSchemaWithoutResolvingImage() {
        var container = mock(MySQLContainer.class);
        when(container.getContainerId()).thenReturn("a".repeat(64));
        when(container.getDatabaseName()).thenReturn(V12MysqlSupport.SCHEMA);
        var target = target(container, "a".repeat(64));
        doCallRealMethod().when(target).stop();
        target.stop();
        verify(container).stop();
        verify(container, never()).getDockerImageName();
        verify(container, never()).getHost();
    }

    static V12MysqlSupport.Target target(MySQLContainer<?> container, String id) {
        var target = mock(V12MysqlSupport.Target.class);
        ReflectionTestUtils.setField(target, "container", container);
        ReflectionTestUtils.setField(target, "id", id);
        return target;
    }
}
