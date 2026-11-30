package io.quarkiverse.jimmer.runtime.lifecycle;

import org.babyfish.jimmer.sql.kt.KSqlClient;

import io.quarkus.arc.BeanDestroyer;
import io.quarkus.arc.SyntheticCreationalContext;

public final class KSqlClientDestroyer implements BeanDestroyer<KSqlClient> {
    @Override
    public void destroy(KSqlClient instance, SyntheticCreationalContext<KSqlClient> context) {
        SqlClientCleanups.release(instance.getJavaClient());
    }
}
