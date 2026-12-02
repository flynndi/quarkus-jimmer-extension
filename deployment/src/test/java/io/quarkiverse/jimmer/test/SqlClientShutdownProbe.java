package io.quarkiverse.jimmer.test;

import java.util.concurrent.atomic.AtomicInteger;

/** Kept outside the application archive so the test can observe disposal after undeployment. */
public final class SqlClientShutdownProbe {

    public static final AtomicInteger BOOKS_BUILDER_DISPOSALS = new AtomicInteger();

    private SqlClientShutdownProbe() {
    }
}
