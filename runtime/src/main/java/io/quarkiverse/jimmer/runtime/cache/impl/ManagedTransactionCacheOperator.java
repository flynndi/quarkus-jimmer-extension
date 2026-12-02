package io.quarkiverse.jimmer.runtime.cache.impl;

import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

import jakarta.inject.Singleton;

import org.babyfish.jimmer.sql.cache.TransactionCacheOperator;
import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;

import io.quarkus.arc.ArcContainer;
import io.quarkus.arc.InjectableBean;
import io.quarkus.arc.InjectableContext;

public final class ManagedTransactionCacheOperator extends TransactionCacheOperator {

    // ArC removes singletons by bean identity. Serialize replacement and removal, outside JDBC work.
    private static final ReentrantLock LIFECYCLE_LOCK = new ReentrantLock();

    private Object owner;
    private volatile boolean bindingStarted;
    private volatile boolean ready;

    public static boolean isDefaultOperator(InjectableBean<?> bean) {
        return bean.getKind() == InjectableBean.Kind.SYNTHETIC && bean.getBeanClass() == ManagedTransactionCacheOperator.class;
    }

    public static ManagedTransactionCacheOperator acquire(ArcContainer container, InjectableBean<?> bean,
            Consumer<Runnable> onClientDestroy) {
        InjectableContext context = container.getActiveContext(Singleton.class);
        LIFECYCLE_LOCK.lock();
        try {
            // ArC can start the replacement client before the previous client's destroyer has finished.
            var existing = (ManagedTransactionCacheOperator) context.get(bean);
            if (existing != null && existing.bindingStarted) {
                existing.ready = false;
                context.destroy(bean);
            }
            var operator = (ManagedTransactionCacheOperator) container.instance(bean).get();
            // A builder customizer can leave the selected default unbound for the next client.
            var owner = new Object();
            operator.owner = owner;
            onClientDestroy.accept(() -> operator.release(context, bean, owner));
            return operator;
        } finally {
            LIFECYCLE_LOCK.unlock();
        }
    }

    private void release(InjectableContext context, InjectableBean<?> bean, Object owner) {
        LIFECYCLE_LOCK.lock();
        try {
            if (this.owner == owner && bindingStarted && context.get(bean) == this) {
                ready = false;
                context.destroy(bean);
            }
        } finally {
            LIFECYCLE_LOCK.unlock();
        }
    }

    @Override
    protected void onInitialize(JSqlClientImplementor sqlClient) {
        bindingStarted = true;
        super.onInitialize(sqlClient);
        if (owner == null) {
            ready = true;
        }
    }

    /** Jimmer finishes binding the operator after onInitialize returns. */
    public void clientCreated() {
        ready = true;
    }

    boolean isReady() {
        return ready;
    }

    @Override
    public void flush() {
        if (ready) {
            super.flush();
        }
    }
}
