package io.quarkiverse.jimmer.runtime.lifecycle;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;

import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;

/** Keeps each managed client's dependent beans alive until ArC destroys that client. */
public final class SqlClientCleanups {

    private static final Map<JSqlClientImplementor, Runnable> CLIENT_CLEANUPS = Collections
            .synchronizedMap(new IdentityHashMap<>());

    private SqlClientCleanups() {
    }

    public static void register(JSqlClientImplementor client, Runnable cleanup) {
        CLIENT_CLEANUPS.put(client, cleanup);
    }

    static void release(JSqlClientImplementor client) {
        Runnable cleanup = CLIENT_CLEANUPS.remove(client);
        if (cleanup != null) {
            cleanup.run();
        }
    }
}
