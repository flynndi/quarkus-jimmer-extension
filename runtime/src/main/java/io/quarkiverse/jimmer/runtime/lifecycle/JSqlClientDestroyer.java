package io.quarkiverse.jimmer.runtime.lifecycle;

import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;

import io.quarkus.arc.BeanDestroyer;
import io.quarkus.arc.SyntheticCreationalContext;

public final class JSqlClientDestroyer implements BeanDestroyer<JSqlClientImplementor> {
    @Override
    public void destroy(JSqlClientImplementor instance, SyntheticCreationalContext<JSqlClientImplementor> context) {
        SqlClientCleanups.release(instance);
    }
}
