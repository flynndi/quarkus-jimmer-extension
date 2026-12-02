package io.quarkiverse.jimmer.runtime;

import java.lang.annotation.Annotation;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Default;
import jakarta.enterprise.inject.spi.Bean;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.enterprise.util.TypeLiteral;

import org.babyfish.jimmer.sql.cache.CacheOperator;
import org.jetbrains.annotations.Nullable;

import io.quarkiverse.jimmer.runtime.cache.impl.ManagedTransactionCacheOperator;
import io.quarkus.agroal.DataSource;
import io.quarkus.agroal.DataSource.DataSourceLiteral;
import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.InjectableBean;
import io.quarkus.arc.InstanceHandle;
import io.quarkus.arc.impl.InstanceImpl;
import io.quarkus.datasource.common.runtime.DataSourceUtil;

/**
 * Datasource-aware CDI bean lookup for Jimmer SQL clients and their plugins.
 */
public final class SqlClientBeans {

    private final ArcContainer container;

    private final BeanManager beanManager;

    private final String dataSourceName;

    private final DataSourceLiteral dataSourceQualifier;

    private final Consumer<Runnable> registerCleanup;

    SqlClientBeans(ArcContainer container, @Nullable String dataSourceName) {
        this(container, dataSourceName, ignored -> {
        });
    }

    SqlClientBeans(
            ArcContainer container,
            @Nullable String dataSourceName,
            Consumer<Runnable> registerCleanup) {
        this.container = Objects.requireNonNull(container, "container must not be null");
        this.beanManager = container.beanManager();
        this.dataSourceName = dataSourceName != null ? dataSourceName : DataSourceUtil.DEFAULT_DATASOURCE_NAME;
        this.dataSourceQualifier = new DataSourceLiteral(this.dataSourceName);
        this.registerCleanup = Objects.requireNonNull(registerCleanup, "registerCleanup must not be null");
    }

    String dataSourceName() {
        return dataSourceName;
    }

    <T> @Nullable T optional(Class<T> type) {
        return optional((Type) type);
    }

    <T> @Nullable T optional(TypeLiteral<T> type) {
        return optional(type.getType());
    }

    <T> T requiredForDataSource(Class<T> type) {
        Annotation qualifier = DataSourceUtil.isDefault(dataSourceName)
                ? Default.Literal.INSTANCE
                : dataSourceQualifier;
        return required(type, qualifier);
    }

    <T> T required(Class<T> type, Annotation qualifier) {
        return get(InstanceImpl.forGlobalEntrypoint(type, Set.of(qualifier)));
    }

    <T> List<T> matching(Class<T> type) {
        List<T> result = new ArrayList<>();
        collectMatching(container.listAll(type), new HashSet<>(), result);
        return result;
    }

    <T> List<T> matching(Class<? super T> rawType, TypeLiteral<T> parameterizedType) {
        List<T> result = new ArrayList<>();
        Set<InjectableBean<?>> seen = new HashSet<>();
        @SuppressWarnings("unchecked")
        List<InstanceHandle<T>> rawHandles = (List<InstanceHandle<T>>) (List<?>) container.listAll(rawType);
        collectMatching(rawHandles, seen, result);
        collectMatching(container.listAll(parameterizedType), seen, result);
        return result;
    }

    public boolean hasAny(Class<?> type) {
        return !container.select(type, Any.Literal.INSTANCE).isUnsatisfied();
    }

    public <T> @Nullable T optionalAny(Class<T> type) {
        return select(type, Any.Literal.INSTANCE);
    }

    public <T> T named(Class<T> expectedType, String ref) {
        return named(expectedType, ref, null);
    }

    public <T> T named(Class<T> expectedType, String ref, @Nullable Consumer<String> errorLogger) {
        InstanceHandle<Object> handle = container.instance(ref);
        Object instance = handle.isAvailable() ? handle.get() : null;
        if (expectedType.isInstance(instance)) {
            if (handle.getBean().getScope() == Dependent.class) {
                registerCleanup.accept(handle::destroy);
            }
            return expectedType.cast(instance);
        }
        if (instance != null && handle.getBean().getScope() == Dependent.class) {
            handle.destroy();
        }
        String message = instance == null
                ? "Cannot resolve a Quarkus bean named \"" + ref + "\""
                : "Quarkus bean named \"" + ref + "\" has type \"" + instance.getClass().getName()
                        + "\", expected \"" + expectedType.getName() + "\"";
        if (errorLogger != null) {
            errorLogger.accept(message);
        }
        throw new IllegalStateException(message);
    }

    @Nullable
    CacheOperator resolveCacheOperator() {
        Map<Bean<?>, Annotation> matchedQualifiers = new LinkedHashMap<>();
        // Accept both @Default and the explicitly named default datasource.
        List<? extends Annotation> candidateQualifiers = DataSourceUtil.isDefault(dataSourceName)
                ? List.of(dataSourceQualifier, Default.Literal.INSTANCE)
                : List.of(dataSourceQualifier);
        for (Annotation qualifier : candidateQualifiers) {
            for (Bean<?> bean : beanManager.getBeans(CacheOperator.class, qualifier)) {
                if (!(bean instanceof InjectableBean<?> injectable && injectable.isSuppressed())) {
                    matchedQualifiers.putIfAbsent(bean, qualifier);
                }
            }
        }
        // Resolve the combined qualifier sets through ArC, then instantiate only the winner.
        Bean<?> selected = beanManager.resolve(matchedQualifiers.keySet());
        if (selected instanceof InjectableBean<?> bean && ManagedTransactionCacheOperator.isDefaultOperator(bean)) {
            return ManagedTransactionCacheOperator.acquire(container, bean, registerCleanup);
        }
        return selected != null ? select(CacheOperator.class, matchedQualifiers.get(selected)) : null;
    }

    private <T> @Nullable T optional(Type requiredType) {
        InstanceImpl<T> qualified = InstanceImpl.forGlobalEntrypoint(requiredType, Set.of(dataSourceQualifier));
        return !qualified.isUnsatisfied() ? get(qualified) : select(requiredType);
    }

    private <T> @Nullable T select(Type requiredType, Annotation... qualifiers) {
        InstanceImpl<T> instance = InstanceImpl.forGlobalEntrypoint(requiredType, Set.of(qualifiers));
        return instance.isUnsatisfied() ? null : get(instance);
    }

    private <T> T get(InstanceImpl<T> instance) {
        try {
            T value = instance.get();
            if (value != null && instance.hasDependentInstances()) {
                registerCleanup.accept(instance::destroy);
            } else {
                instance.destroy();
            }
            return value;
        } catch (RuntimeException | Error ex) {
            instance.destroy();
            throw ex;
        }
    }

    private <T> void collectMatching(
            List<InstanceHandle<T>> handles,
            Set<InjectableBean<?>> seen,
            List<T> destination) {
        for (InstanceHandle<T> handle : handles) {
            InjectableBean<T> bean = handle.getBean();
            // Inspect qualifiers before get(): unrelated datasource beans must not be instantiated.
            if (bean.getQualifiers().stream()
                    .noneMatch(q -> q instanceof DataSource ds && !dataSourceName.equals(ds.value()))
                    && seen.add(bean)) {
                T value = handle.get();
                if (value != null) {
                    if (bean.getScope() == Dependent.class) {
                        registerCleanup.accept(handle::destroy);
                    }
                    destination.add(value);
                }
            }
        }
    }
}
