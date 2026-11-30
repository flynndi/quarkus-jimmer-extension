package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import jakarta.inject.Inject;
import jakarta.transaction.Status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.BeforeParameterizedClassInvocation;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.CsvSource;

import io.quarkus.arc.Arc;
import io.quarkus.builder.Version;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.Scheduler;
import io.quarkus.test.QuarkusExtensionTest;

@ParameterizedClass(name = "{0}")
@CsvSource({ "quarkus-scheduler," + Scheduled.SIMPLE, "quarkus-quartz," + Scheduled.QUARTZ })
class SchedulerCacheRetryTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClass(ScheduledRetryProbe.class));

    @Parameter(0)
    String artifact;

    @Parameter(1)
    String expectedScheduler;

    @BeforeParameterizedClassInvocation
    static void configure(String artifact, String expectedScheduler) {
        APP.resetForParameterizedClass()
                .setForcedDependencies(List.of(Dependency.of("io.quarkus", artifact, Version.getVersion())))
                .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
                .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
                .overrideConfigKey("quarkus.datasource.db-kind", "h2")
                .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:" + expectedScheduler + "-cache-retry")
                .overrideConfigKey("quarkus.jimmer.trigger-type", "TRANSACTION_ONLY")
                .overrideConfigKey("quarkus.jimmer.transaction-cache-operator-fixed-delay", "1s");
    }

    @Inject
    Scheduler scheduler;

    @Inject
    ScheduledRetryProbe operator;

    @Test
    void retriesTheFailedCacheJobInAnActiveTransaction() throws InterruptedException {
        assertEquals(expectedScheduler, scheduler.implementation(), artifact);
        assertEquals(1, Arc.container().listAll(Scheduler.class).size());
        assertTrue(scheduler.isRunning());
        assertNotNull(scheduler.getScheduledJob("jimmer.transaction-cache-operator-job"));
        assertEquals(1, scheduler.getScheduledJobs().size());
        assertTrue(operator.awaitSuccessfulRetry(), "The scheduled flusher must retry after its first failure");
        assertTrue(operator.calls() >= 2);
        assertEquals(Set.of(Status.STATUS_ACTIVE), operator.transactionStatuses());
    }
}
