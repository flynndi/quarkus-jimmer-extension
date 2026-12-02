package io.quarkiverse.jimmer.runtime.client;

import java.util.function.Consumer;

import io.vertx.core.Handler;
import io.vertx.ext.web.Route;
import io.vertx.ext.web.RoutingContext;

/** A management endpoint supplies both the Vert.x route customizer and its request handler. */
public interface JimmerRouteHandler extends Handler<RoutingContext>, Consumer<Route> {
}
