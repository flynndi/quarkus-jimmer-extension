package io.quarkiverse.jimmer.runtime.cache.impl;

import org.babyfish.jimmer.sql.cache.TransactionCacheOperator;
import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;

public final class ManagedTransactionCacheOperator extends TransactionCacheOperator {

    private volatile boolean initialized;

    @Override
    protected void onInitialize(JSqlClientImplementor sqlClient) {
        super.onInitialize(sqlClient);
        initialized = true;
    }

    @Override
    public void flush() {
        // A user-supplied CacheOperator may have been selected instead of this default.
        if (initialized) {
            super.flush();
        }
    }
}
