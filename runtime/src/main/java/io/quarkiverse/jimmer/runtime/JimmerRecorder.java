package io.quarkiverse.jimmer.runtime;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.Supplier;

import javax.sql.DataSource;

import jakarta.enterprise.util.TypeLiteral;
import jakarta.inject.Inject;

import org.babyfish.jimmer.sql.JSqlClient;
import org.babyfish.jimmer.sql.cache.TransactionCacheOperator;
import org.babyfish.jimmer.sql.kt.KSqlClient;
import org.babyfish.jimmer.sql.kt.KSqlClientKt;
import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;

import io.quarkiverse.jimmer.runtime.cache.impl.LazyTransactionCacheOperator;
import io.quarkiverse.jimmer.runtime.cfg.JimmerBuildTimeConfig;
import io.quarkiverse.jimmer.runtime.cfg.JimmerConfigValidator;
import io.quarkiverse.jimmer.runtime.cfg.JimmerDataSourceRuntimeConfig;
import io.quarkiverse.jimmer.runtime.cfg.JimmerRuntimeConfig;
import io.quarkiverse.jimmer.runtime.dialect.DialectResolver;
import io.quarkiverse.jimmer.runtime.event.QuarkusEventDispatcher;
import io.quarkiverse.jimmer.runtime.lifecycle.SqlClientCleanups;
import io.quarkus.agroal.runtime.AgroalDataSourceUtil;
import io.quarkus.arc.ActiveResult;
import io.quarkus.arc.Arc;
import io.quarkus.arc.InjectableInstance;
import io.quarkus.arc.SyntheticCreationalContext;
import io.quarkus.runtime.RuntimeValue;
import io.quarkus.runtime.annotations.Recorder;

@Recorder
public class JimmerRecorder {

    private final JimmerBuildTimeConfig buildTimeConfig;
    private final RuntimeValue<JimmerRuntimeConfig> runtimeConfig;

    @Inject
    public JimmerRecorder(JimmerBuildTimeConfig buildTimeConfig, RuntimeValue<JimmerRuntimeConfig> runtimeConfig) {
        this.buildTimeConfig = buildTimeConfig;
        this.runtimeConfig = runtimeConfig;
    }

    public void registerDataSourceDialects(Map<String, String> dbKinds, Map<String, String> dbVersions) {
        DialectResolver.registerDataSources(dbKinds, dbVersions);
    }

    public Supplier<ActiveResult> checkActiveSupplier(String dataSourceName) {
        return () -> {
            if (runtimeConfig.getValue().dataSources().get(dataSourceName).active().filter(active -> !active).isPresent()) {
                return ActiveResult.inactive("Jimmer for datasource '" + dataSourceName + "' was explicitly deactivated");
            }
            ActiveResult dataSourceActive = AgroalDataSourceUtil.dataSourceInstance(dataSourceName)
                    .getHandle().getBean().checkActive();
            if (!dataSourceActive.value()) {
                return ActiveResult.inactive("Jimmer for datasource '" + dataSourceName
                        + "' is inactive because its datasource is inactive", dataSourceActive);
            }
            return ActiveResult.active();
        };
    }

    public void validateActiveDataSources(List<String> dataSourceNames) {
        Map<String, JimmerDataSourceRuntimeConfig> activeConfigs = new LinkedHashMap<>();
        for (String name : dataSourceNames) {
            JimmerDataSourceRuntimeConfig config = runtimeConfig.getValue().dataSources().get(name);
            if (config.active().filter(active -> !active).isPresent()) {
                continue;
            }
            // Bean metadata is sufficient: neither get() nor a JDBC connection is needed.
            if (AgroalDataSourceUtil.dataSourceInstance(name).getHandle().getBean().isActive()) {
                activeConfigs.put(name, config);
            }
        }
        JimmerConfigValidator.validateDataSources(activeConfigs);
    }

    public Function<SyntheticCreationalContext<JSqlClient>, JSqlClient> jSqlClientFunction(String dataSourceName) {
        return context -> {
            DependentHandles handles = new DependentHandles();
            try {
                DataSource dataSource = context.getInjectedReference(new TypeLiteral<InjectableInstance<DataSource>>() {
                }, AgroalDataSourceUtil.qualifier(dataSourceName)).get();
                QuarkusSqlClientFactory factory = new QuarkusSqlClientFactory(runtimeConfig.getValue(), buildTimeConfig,
                        context.getInjectedReference(QuarkusEventDispatcher.class));
                SqlClientBeans beans = new SqlClientBeans(Arc.requireContainer(), dataSourceName, handles::track);
                JSqlClientImplementor client = factory.createManagedSqlClient(dataSource, beans, false);
                SqlClientCleanups.register(client, handles::close);
                return client;
            } catch (RuntimeException | Error failure) {
                try {
                    handles.close();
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
        };
    }

    public Function<SyntheticCreationalContext<KSqlClient>, KSqlClient> kSqlClientFunction(String dataSourceName) {
        // Use an anonymous class rather than a lambda so javac does not emit a private KSqlClient-returning
        // synthetic method on JimmerRecorder, keeping jimmer-sql-kotlin optional on Java-only classpaths.
        return new Function<>() {
            @Override
            public KSqlClient apply(SyntheticCreationalContext<KSqlClient> context) {
                DependentHandles handles = new DependentHandles();
                try {
                    DataSource dataSource = context.getInjectedReference(
                            new TypeLiteral<InjectableInstance<DataSource>>() {
                            }, AgroalDataSourceUtil.qualifier(dataSourceName)).get();
                    QuarkusSqlClientFactory factory = new QuarkusSqlClientFactory(runtimeConfig.getValue(), buildTimeConfig,
                            context.getInjectedReference(QuarkusEventDispatcher.class));
                    SqlClientBeans beans = new SqlClientBeans(Arc.requireContainer(), dataSourceName, handles::track);
                    JSqlClientImplementor javaClient = factory.createManagedSqlClient(dataSource, beans, true);
                    KSqlClient client = KSqlClientKt.toKSqlClient(javaClient);
                    SqlClientCleanups.register(javaClient, handles::close);
                    return client;
                } catch (RuntimeException | Error failure) {
                    try {
                        handles.close();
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
        };
    }

    public Function<SyntheticCreationalContext<TransactionCacheOperator>, TransactionCacheOperator> transactionJCacheOperatorFunction(
            String dataSourceName) {
        return context -> new LazyTransactionCacheOperator(() -> context.getInjectedReference(
                new TypeLiteral<InjectableInstance<JSqlClient>>() {
                }, AgroalDataSourceUtil.qualifier(dataSourceName)).get());
    }

    public Function<SyntheticCreationalContext<TransactionCacheOperator>, TransactionCacheOperator> transactionKCacheOperatorFunction(
            String dataSourceName) {
        return new Function<>() {
            @Override
            public TransactionCacheOperator apply(SyntheticCreationalContext<TransactionCacheOperator> context) {
                return new LazyTransactionCacheOperator(() -> context.getInjectedReference(
                        new TypeLiteral<InjectableInstance<KSqlClient>>() {
                        }, AgroalDataSourceUtil.qualifier(dataSourceName)).get().getJavaClient());
            }
        };
    }

    private static final class DependentHandles {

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
