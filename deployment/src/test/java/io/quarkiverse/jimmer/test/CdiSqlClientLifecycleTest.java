package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Collection;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.Typed;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.babyfish.jimmer.sql.JSqlClient;
import org.babyfish.jimmer.sql.cache.CacheOperator;
import org.babyfish.jimmer.sql.cache.UsedCache;
import org.babyfish.jimmer.sql.event.EntityEvent;
import org.babyfish.jimmer.sql.filter.Filter;
import org.babyfish.jimmer.sql.filter.FilterArgs;
import org.babyfish.jimmer.sql.kt.cfg.KCustomizer;
import org.babyfish.jimmer.sql.kt.cfg.KSqlClientDsl;
import org.babyfish.jimmer.sql.runtime.Customizer;
import org.babyfish.jimmer.sql.runtime.Initializer;
import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.jimmer.runtime.Jimmer;
import io.quarkiverse.jimmer.test.model.CdiBook;
import io.quarkiverse.jimmer.test.model.CdiBookDraft;
import io.quarkiverse.jimmer.test.model.CdiBookProps;
import io.quarkus.agroal.DataSource;
import io.quarkus.arc.Arc;
import io.quarkus.arc.ClientProxy;
import io.quarkus.datasource.common.runtime.DataSourceUtil;
import io.quarkus.test.QuarkusExtensionTest;

class CdiSqlClientLifecycleTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addPackage(CdiBook.class.getPackage())
                    .addClasses(Probe.class, ClientDependentFilter.class, ClientDependentCustomizer.class,
                            ClientDependentInitializer.class, OtherDataSourceCustomizer.class,
                            UnselectedKotlinCustomizer.class, TrackingCacheOperator.class, SharedBuilder.class,
                            UnusedDependentBean.class)
                    .addAsResource(new StringAsset(CdiBook.class.getName() + "\n"), "META-INF/jimmer/entities"))
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.datasource.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:cdi-client-lifecycle;DB_CLOSE_DELAY=-1")
            .overrideConfigKey("quarkus.datasource.books.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.books.jdbc.url", "jdbc:h2:mem:cdi-books-lifecycle")
            .overrideConfigKey("quarkus.jimmer.books.trigger-type", "BINLOG_ONLY")
            .overrideConfigKey("quarkus.jimmer.trigger-type", "BINLOG_ONLY")
            .setAllowTestClassOutsideDeployment(true)
            .setAfterUndeployListener(() -> assertEquals(1, SqlClientShutdownProbe.BOOKS_BUILDER_DISPOSALS.getAndSet(0)));

    @Inject
    JSqlClient client;

    @Inject
    Probe probe;

    @Test
    void activeClientsInitializeAtStartupAndAllManagedEntrypointsShareTheSameProxy() {
        assertInstanceOf(ClientProxy.class, client);
        assertInstanceOf(JSqlClientImplementor.class, client);
        assertSame(client, Jimmer.getDefaultJSqlClient());
        assertSame(client, Jimmer.getJSqlClient(DataSourceUtil.DEFAULT_DATASOURCE_NAME));
        assertSame(client, Arc.container().select(JSqlClient.class).get());
        assertSame(client, Arc.container().select(JSqlClientImplementor.class).get());
        assertEquals(2, probe.customizations.get());
        assertEquals(2, probe.initializedClients.size());
        assertEquals(2, probe.filterConstructions.get());
        assertEquals(1, probe.cacheOperatorCreations);

        client.getCaches();
        assertEquals(23, ((JSqlClientImplementor) client).getDefaultBatchSize());
        assertNotNull(client.getFilters().getFilter(CdiBook.class));
        assertSame(client, probe.filterClient);
        assertSame(client, probe.customizerClient);
        assertSame(client, probe.initializerClient);
        assertTrue(probe.initializedClients.contains(ClientProxy.unwrap(client)));
        assertEquals(1, probe.cacheOperatorCreations);
        assertSame(probe.cacheOperator, ((JSqlClientImplementor) client).getCacheOperator());
        assertSame(ClientProxy.unwrap(client), probe.cacheOperator.initializedClient);

        client.getCaches();
        Arc.container().select(JSqlClient.class).get().getTriggers();
        Jimmer.getDefaultJSqlClient().getFilters();
        assertEquals(2, probe.customizations.get());
        assertEquals(2, probe.initializedClients.size());
        assertEquals(1, probe.cacheOperatorCreations);

        CdiBook book = CdiBookDraft.$.produce(draft -> draft.setId(1L).setName("Alpha"));
        client.getTriggers().fireEntityTableChange(null, book, null);
        assertEquals(1, probe.events);
        assertEquals(1L, probe.lastEvent.getId());
        assertSame(book, probe.lastEvent.getNewEntity());

        var named = Arc.container().instance(JSqlClient.class, new DataSource.DataSourceLiteral("books"));
        var namedClient = ClientProxy.unwrap(named.get());
        assertTrue(probe.initializedClients.contains(namedClient));
        assertEquals(0, probe.filterDestructions);
        assertEquals(0, probe.cacheOperatorDisposals);
        Arc.container().instance(JSqlClient.class).destroy();
        assertEquals(1, probe.filterDestructions);
        assertEquals(1, probe.cacheOperatorDisposals);
        assertSame(namedClient, ClientProxy.unwrap(named.get()));
        // The named client stays alive until the application shuts down.
        assertEquals(0, SqlClientShutdownProbe.BOOKS_BUILDER_DISPOSALS.get());
        assertEquals(0, probe.sharedCustomizerDestructions);
        assertEquals(0, probe.sharedBuilderDestructions);
        assertTrue(Arc.container().beanManager().getBeans(UnusedDependentBean.class).isEmpty());
    }

    @Dependent
    public static class UnusedDependentBean {
    }

    @Singleton
    public static class Probe {
        final AtomicInteger filterConstructions = new AtomicInteger();
        int filterDestructions;
        int sharedCustomizerDestructions;
        final AtomicInteger customizations = new AtomicInteger();
        final Set<JSqlClient> initializedClients = ConcurrentHashMap.newKeySet();
        int events;
        int cacheOperatorCreations;
        int cacheOperatorDisposals;
        int sharedBuilderDestructions;
        TrackingCacheOperator cacheOperator;
        JSqlClient filterClient;
        JSqlClient customizerClient;
        JSqlClient initializerClient;
        EntityEvent<?> lastEvent;

        @Produces
        @Dependent
        CacheOperator cacheOperator() {
            cacheOperatorCreations++;
            cacheOperator = new TrackingCacheOperator();
            return cacheOperator;
        }

        void disposeCacheOperator(@Disposes CacheOperator operator) {
            assertSame(cacheOperator, operator);
            cacheOperatorDisposals++;
        }

        @Produces
        @Dependent
        @DataSource("books")
        Consumer<JSqlClient.Builder> namedBuilder(SharedBuilder shared) {
            return shared;
        }

        void disposeBuilder(@Disposes @DataSource("books") Consumer<JSqlClient.Builder> builder) {
            assertInstanceOf(ClientProxy.class, builder);
            SqlClientShutdownProbe.BOOKS_BUILDER_DISPOSALS.incrementAndGet();
        }

        void onEntityChange(@Observes EntityEvent<?> event) {
            events++;
            lastEvent = event;
        }
    }

    @ApplicationScoped
    @Typed(SharedBuilder.class)
    public static class SharedBuilder implements Consumer<JSqlClient.Builder> {
        @Inject
        Probe probe;

        @Override
        public void accept(JSqlClient.Builder builder) {
        }

        @PreDestroy
        void destroy() {
            probe.sharedBuilderDestructions++;
        }
    }

    @Dependent
    public static class ClientDependentFilter implements Filter<CdiBookProps> {
        private final Probe probe;

        public ClientDependentFilter(JSqlClient client, Probe probe) {
            this.probe = probe;
            probe.filterConstructions.incrementAndGet();
            probe.filterClient = client;
        }

        @PreDestroy
        void destroy() {
            probe.filterDestructions++;
        }

        @Override
        public void filter(FilterArgs<CdiBookProps> args) {
        }
    }

    @ApplicationScoped
    public static class ClientDependentCustomizer implements Customizer {
        private final Probe probe;

        public ClientDependentCustomizer(JSqlClient client, Probe probe) {
            this.probe = probe;
            probe.customizerClient = client;
        }

        @Override
        public void customize(JSqlClient.Builder builder) {
            probe.customizations.incrementAndGet();
            builder.setDefaultBatchSize(23);
        }

        @PreDestroy
        void destroy() {
            probe.sharedCustomizerDestructions++;
        }
    }

    @Singleton
    public static class ClientDependentInitializer implements Initializer {
        private final Probe probe;

        public ClientDependentInitializer(JSqlClient client, Probe probe) {
            this.probe = probe;
            probe.initializerClient = client;
        }

        @Override
        public void initialize(JSqlClient sqlClient) {
            // Initializers use the provided, constructed client; invoking the injected proxy here would re-enter creation.
            assertEquals(23, ((JSqlClientImplementor) sqlClient).getDefaultBatchSize());
            assertTrue(probe.initializedClients.add(sqlClient));
        }
    }

    @Singleton
    @DataSource("other")
    public static class OtherDataSourceCustomizer implements Customizer {
        public OtherDataSourceCustomizer() {
            throw new AssertionError("A datasource-specific SPI must not be instantiated by another datasource");
        }

        @Override
        public void customize(JSqlClient.Builder builder) {
        }
    }

    @Singleton
    public static class UnselectedKotlinCustomizer implements KCustomizer {
        public UnselectedKotlinCustomizer() {
            throw new AssertionError("Java mode must not instantiate Kotlin customizers");
        }

        @Override
        public void customize(KSqlClientDsl dsl) {
        }
    }

    public static class TrackingCacheOperator implements CacheOperator {
        JSqlClient initializedClient;

        @Override
        public void initialize(JSqlClient sqlClient) {
            initializedClient = sqlClient;
        }

        @Override
        public void delete(UsedCache<Object, ?> cache, Object key, Object reason) {
        }

        @Override
        public void deleteAll(UsedCache<Object, ?> cache, Collection<Object> keys, Object reason) {
        }
    }
}
