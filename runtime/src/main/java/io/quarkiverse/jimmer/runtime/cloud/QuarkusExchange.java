package io.quarkiverse.jimmer.runtime.cloud;

import java.io.IOException;
import java.net.URI;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.AutoClose;
import jakarta.enterprise.inject.Reserve;
import jakarta.enterprise.inject.Typed;

import org.babyfish.jimmer.impl.util.Classes;
import org.babyfish.jimmer.meta.ImmutableProp;
import org.babyfish.jimmer.runtime.ImmutableSpi;
import org.babyfish.jimmer.sql.ast.tuple.Tuple2;
import org.babyfish.jimmer.sql.fetcher.Fetcher;
import org.babyfish.jimmer.sql.runtime.MicroServiceExchange;
import org.jboss.logging.Logger;

import io.quarkus.rest.client.reactive.QuarkusRestClientBuilder;
import io.quarkus.restclient.config.RestClientsConfig;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.TypeFactory;

@ApplicationScoped
@Reserve
@Priority(0)
@AutoClose
@Typed({ QuarkusExchange.class, MicroServiceExchange.class })
public class QuarkusExchange implements MicroServiceExchange, AutoCloseable {

    private static final Logger LOG = Logger.getLogger(QuarkusExchange.class);

    private final JsonMapper jsonMapper;

    private final RestClientsConfig restClientsConfig;

    private final ConcurrentMap<String, ExchangeRestClient> clients = new ConcurrentHashMap<>();

    private final ReentrantLock clientCreationLock = new ReentrantLock();

    // Keep clients alive until every synchronous exchange finishes, and prevent creation during destruction.
    private final ReentrantReadWriteLock lifecycleLock = new ReentrantReadWriteLock(true);

    private boolean closed;

    public QuarkusExchange(JsonMapper jsonMapper, RestClientsConfig restClientsConfig) {
        this.jsonMapper = jsonMapper;
        this.restClientsConfig = restClientsConfig;
    }

    @Override
    public List<ImmutableSpi> findByIds(String microServiceName, Collection<?> ids, Fetcher<?> fetcher) throws Exception {
        lifecycleLock.readLock().lock();
        try {
            String json = client(microServiceName).findByIds(jsonMapper.writeValueAsString(ids), fetcher.toString());
            return jsonMapper.readValue(
                    json,
                    jsonMapper.getTypeFactory().constructParametricType(
                            List.class,
                            fetcher.getImmutableType().getJavaClass()));
        } finally {
            lifecycleLock.readLock().unlock();
        }
    }

    @Override
    public List<Tuple2<Object, ImmutableSpi>> findByAssociatedIds(String microServiceName, ImmutableProp prop,
            Collection<?> targetIds, Fetcher<?> fetcher) throws Exception {
        lifecycleLock.readLock().lock();
        try {
            String json = client(microServiceName).findByAssociatedIds(prop.getName(),
                    jsonMapper.writeValueAsString(targetIds),
                    fetcher.toString());
            TypeFactory typeFactory = jsonMapper.getTypeFactory();
            return jsonMapper.readValue(
                    json,
                    typeFactory.constructParametricType(
                            List.class,
                            typeFactory.constructParametricType(
                                    Tuple2.class,
                                    Classes.boxTypeOf(prop.getTargetType().getIdProp().getElementClass()),
                                    fetcher.getImmutableType().getJavaClass())));
        } finally {
            lifecycleLock.readLock().unlock();
        }
    }

    private ExchangeRestClient client(String microServiceName) {
        if (closed) {
            throw new IllegalStateException("The Jimmer microservice exchange is closed");
        }
        ExchangeRestClient client = clients.get(microServiceName);
        if (client != null) {
            return client;
        }
        clientCreationLock.lock();
        try {
            client = clients.get(microServiceName);
            if (client != null) {
                return client;
            }
            String address = Optional.ofNullable(restClientsConfig.clients().get(microServiceName))
                    .flatMap(config -> config.uriReload().or(config::urlReload))
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Set quarkus.rest-client.\"%1$s\".uri or quarkus.rest-client.\"%1$s\".url for the Jimmer microservice"
                                    .formatted(microServiceName)));
            client = QuarkusRestClientBuilder.newBuilder()
                    .baseUri(URI.create(address)).build(ExchangeRestClient.class);
            clients.put(microServiceName, client);
            return client;
        } finally {
            clientCreationLock.unlock();
        }
    }

    @Override
    public void close() {
        lifecycleLock.writeLock().lock();
        try {
            closed = true;
            clients.forEach((name, client) -> {
                try {
                    client.close();
                } catch (IOException | RuntimeException e) {
                    LOG.warnf(e, "Failed to close the Jimmer REST client for microservice %s", name);
                }
            });
            clients.clear();
        } finally {
            lifecycleLock.writeLock().unlock();
        }
    }
}
