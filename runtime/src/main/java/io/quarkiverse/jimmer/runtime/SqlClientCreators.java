package io.quarkiverse.jimmer.runtime;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

import javax.sql.DataSource;

import jakarta.enterprise.util.TypeLiteral;

import org.babyfish.jimmer.sql.kt.KSqlClient;
import org.babyfish.jimmer.sql.kt.KSqlClientKt;
import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;

import io.quarkiverse.jimmer.runtime.cache.impl.ManagedTransactionCacheOperator;
import io.quarkiverse.jimmer.runtime.cfg.JimmerBuildTimeConfig;
import io.quarkiverse.jimmer.runtime.cfg.JimmerRuntimeConfig;
import io.quarkiverse.jimmer.runtime.event.QuarkusEventDispatcher;
import io.quarkiverse.jimmer.runtime.lifecycle.SqlClientCleanups;
import io.quarkus.agroal.runtime.AgroalDataSourceUtil;
import io.quarkus.arc.Arc;
import io.quarkus.arc.BeanCreator;
import io.quarkus.arc.InjectableInstance;
import io.quarkus.arc.SyntheticCreationalContext;

/** CDI owns each client and its dependent plugins, including clients recreated after explicit destruction. */
public final class SqlClientCreators {

    public static final String DATA_SOURCE_NAME = "dataSourceName";

    private SqlClientCreators() {
    }

    public static final class Java implements BeanCreator<JSqlClientImplementor> {

        @Override
        public JSqlClientImplementor create(SyntheticCreationalContext<JSqlClientImplementor> context) {
            return createSqlClient(context, false, Function.identity());
        }
    }

    public static final class Kotlin implements BeanCreator<KSqlClient> {

        @Override
        public KSqlClient create(SyntheticCreationalContext<KSqlClient> context) {
            return createSqlClient(context, true, KSqlClientKt::toKSqlClient);
        }
    }

    private static <T> T createSqlClient(SyntheticCreationalContext<?> context, boolean kotlin,
            Function<JSqlClientImplementor, T> adapt) {
        String name = (String) context.getParams().get(DATA_SOURCE_NAME);
        SqlClientResources resources = new SqlClientResources();
        try {
            DataSource dataSource = context.getInjectedReference(new TypeLiteral<InjectableInstance<DataSource>>() {
            }, AgroalDataSourceUtil.qualifier(name)).get();
            QuarkusSqlClientFactory factory = new QuarkusSqlClientFactory(
                    context.getInjectedReference(JimmerRuntimeConfig.class),
                    context.getInjectedReference(JimmerBuildTimeConfig.class),
                    context.getInjectedReference(QuarkusEventDispatcher.class));
            SqlClientBeans beans = new SqlClientBeans(Arc.requireContainer(), name, resources::track);
            JSqlClientImplementor javaClient = factory.createManagedSqlClient(dataSource, beans, kotlin);
            T client = adapt.apply(javaClient);
            SqlClientCleanups.register(javaClient, resources::close);
            if (javaClient.getCacheOperator() instanceof ManagedTransactionCacheOperator operator) {
                operator.clientCreated();
            }
            return client;
        } catch (RuntimeException | Error failure) {
            try {
                resources.close();
            } catch (RuntimeException | Error cleanupFailure) {
                if (cleanupFailure != failure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            try {
                context.release();
            } catch (RuntimeException | Error cleanupFailure) {
                if (cleanupFailure != failure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            throw failure;
        }
    }

    private static final class SqlClientResources {

        private final ReentrantLock lock = new ReentrantLock();
        private Deque<Runnable> stack = new ArrayDeque<>();

        private void track(Runnable destroy) {
            lock.lock();
            try {
                if (stack != null) {
                    stack.push(destroy);
                    return;
                }
            } finally {
                lock.unlock();
            }
            // A lazy provider can finish resolving a bean while the client is being destroyed.
            destroy.run();
            throw new IllegalStateException("The SQL client has already been destroyed");
        }

        private void close() {
            Deque<Runnable> handles;
            lock.lock();
            try {
                handles = stack;
                stack = null;
            } finally {
                lock.unlock();
            }
            if (handles == null) {
                return;
            }
            Throwable failure = null;
            for (Runnable destroy : handles) {
                try {
                    destroy.run();
                } catch (RuntimeException | Error ex) {
                    if (failure == null) {
                        failure = ex;
                    } else if (failure != ex) {
                        failure.addSuppressed(ex);
                    }
                }
            }
            if (failure instanceof RuntimeException ex) {
                throw ex;
            }
            if (failure instanceof Error error) {
                throw error;
            }
        }
    }
}
