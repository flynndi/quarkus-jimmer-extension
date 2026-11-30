package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Consumer;

import org.babyfish.jimmer.meta.ImmutableProp;
import org.babyfish.jimmer.meta.ImmutableType;
import org.babyfish.jimmer.sql.JSqlClient;
import org.babyfish.jimmer.sql.cache.Cache;
import org.babyfish.jimmer.sql.cache.CacheCreator;
import org.babyfish.jimmer.sql.cache.CacheEnvironment;
import org.babyfish.jimmer.sql.cache.RemoteKeyPrefixProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkiverse.jimmer.runtime.cache.RedisCacheCreator;
import io.quarkiverse.jimmer.runtime.cache.RedisHashBinder;
import io.quarkiverse.jimmer.runtime.cache.RedisValueBinder;
import io.quarkiverse.jimmer.runtime.util.JimmerJsonCodecs;
import io.quarkiverse.jimmer.test.model.CdiBook;
import io.quarkiverse.jimmer.test.model.CdiBookDraft;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.hash.HashCommands;
import io.quarkus.redis.datasource.keys.KeyCommands;
import io.quarkus.redis.datasource.value.ValueCommands;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

class RedisBinderCommandsTest {

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void creatorBuildsObjectAndPropertyCachesWithACallerSuppliedMapperOrCodec(boolean supplyCodec) {
        RedisCommands redis = new RedisCommands();
        JsonMapper mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
        var modules = List.copyOf(mapper.registeredModules());
        RedisCacheCreator baseCreator = supplyCodec
                ? RedisCacheCreator.withJsonCodec(redis.dataSource, JimmerJsonCodecs.toJsonCodecV3(mapper))
                : new RedisCacheCreator(redis.dataSource, mapper);
        CacheCreator creator = baseCreator
                .withKeyPrefixProvider(new RemoteKeyPrefixProvider() {
                    @Override
                    public String typeKeyPrefix(ImmutableType type) {
                        return "ns:" + type.getJavaClass().getSimpleName() + ':';
                    }

                    @Override
                    public String propKeyPrefix(ImmutableProp prop) {
                        return "ns:" + prop.getDeclaringType().getJavaClass().getSimpleName() + '.' + prop.getName() + ':';
                    }
                })
                .withRemoteDuration(Duration.ofSeconds(2), 0)
                .withoutLocalCache();
        var type = ImmutableType.get(CdiBook.class);
        var name = type.getProp("name");

        Cache<Long, CdiBook> objects = creator.createForObject(type);
        assertSame(type, objects.type());
        assertSame(name, creator.createForProp(name, false).prop());
        assertSame(name, creator.createForProp(name, true).prop());
        assertEquals(modules, List.copyOf(mapper.registeredModules()));
        assertTrue(redis.calls.isEmpty());

        CdiBook book = CdiBookDraft.$.produce(draft -> draft.setId(1L).setName("Example"));
        InvocationHandler unexpectedSql = (proxy, method, args) -> {
            throw new AssertionError("Unexpected SQL operation: " + method);
        };
        var environment = new CacheEnvironment<Long, CdiBook>(RedisCommands.proxy(JSqlClient.class, unexpectedSql),
                RedisCommands.proxy(Connection.class, unexpectedSql), keys -> Map.of(1L, book), false);
        assertEquals(book, objects.get(1L, environment));
        assertTrue(new String(redis.values.get("ns:CdiBook:1"), StandardCharsets.UTF_8).contains("\n"));
        assertEquals(2000L, redis.expirations.get("ns:CdiBook:1"));
        assertEquals(book, objects.get(1L, environment));
        assertEquals(List.of("mget", "psetex:ns:CdiBook:1", "mget"), redis.calls);
    }

    @Test
    void hashWritesExpireEachKeyOnceAndKeepParameterVariantsSeparate() {
        RedisCommands redis = new RedisCommands();
        RedisHashBinder<Long, String> binder = hashBinder(redis);
        Map<Long, String> values = new LinkedHashMap<>();
        values.put(1L, "first");
        values.put(2L, "second");
        SortedMap<String, Object> firstParameters = new TreeMap<>(Map.of("tenant", "first"));
        SortedMap<String, Object> secondParameters = new TreeMap<>(Map.of("tenant", "second"));

        binder.setAll(values, firstParameters);

        assertEquals(List.of("hset:CdiBook.name-1", "pexpire:CdiBook.name-1", "hset:CdiBook.name-2",
                "pexpire:CdiBook.name-2"), redis.calls);
        assertEquals(1, redis.connectionAcquisitions);
        assertExpireMillis(redis, "CdiBook.name-1", "CdiBook.name-2");
        assertEquals(values, binder.getAll(values.keySet(), firstParameters));
        assertEquals(2, redis.connectionAcquisitions);
        assertTrue(binder.getAll(values.keySet(), secondParameters).isEmpty());

        binder.setAll(Map.of(1L, "other variant"), secondParameters);
        assertEquals("first", binder.getAll(List.of(1L), firstParameters).get(1L));
        assertEquals("other variant", binder.getAll(List.of(1L), secondParameters).get(1L));

        binder.deleteAll(List.of(1L, 2L), "redis");

        assertEquals(List.of("CdiBook.name-1", "CdiBook.name-2"), redis.deletedKeys);
        assertEquals(List.of(List.of("CdiBook.name-1", "CdiBook.name-2")), redis.deleteCommands);
        assertTrue(binder.getAll(values.keySet(), firstParameters).isEmpty());
        assertTrue(binder.getAll(List.of(1L), secondParameters).isEmpty());
    }

    @Test
    void valueWritesSetMillisecondExpiryAtomicallyAndBatchDeletesKeys() {
        RedisCommands redis = new RedisCommands();
        RedisValueBinder<Long, String> binder = valueBinder(redis);
        Map<Long, String> values = new LinkedHashMap<>();
        values.put(1L, "first");
        values.put(2L, "second");

        binder.setAll(values);

        assertEquals(List.of("psetex:CdiBook.name-1", "psetex:CdiBook.name-2"), redis.calls);
        assertEquals(1, redis.connectionAcquisitions);
        assertExpireMillis(redis, "CdiBook.name-1", "CdiBook.name-2");
        assertEquals(values, binder.getAll(values.keySet()));

        binder.deleteAll(List.of(1L, 2L), "redis");

        assertEquals(List.of("CdiBook.name-1", "CdiBook.name-2"), redis.deletedKeys);
        assertEquals(List.of(List.of("CdiBook.name-1", "CdiBook.name-2")), redis.deleteCommands);
        assertTrue(binder.getAll(values.keySet()).isEmpty());
    }

    @Test
    void emptyBatchesDoNotSendRedisCommands() {
        RedisCommands redis = new RedisCommands();
        RedisHashBinder<Long, String> hashBinder = hashBinder(redis);
        RedisValueBinder<Long, String> valueBinder = valueBinder(redis);

        hashBinder.setAll(Map.of());
        valueBinder.setAll(Map.of());
        assertTrue(hashBinder.getAll(List.of()).isEmpty());
        assertTrue(valueBinder.getAll(List.of()).isEmpty());
        hashBinder.deleteAll(List.of(), "redis");
        valueBinder.deleteAll(List.of(), "redis");

        assertTrue(redis.calls.isEmpty());
        assertEquals(0, redis.connectionAcquisitions);
    }

    private static RedisHashBinder<Long, String> hashBinder(RedisCommands redis) {
        return RedisHashBinder.<Long, String> forProp(ImmutableType.get(CdiBook.class).getProp("name"))
                .duration(Duration.ofSeconds(2)).randomPercent(10).redis(redis.dataSource).build();
    }

    private static RedisValueBinder<Long, String> valueBinder(RedisCommands redis) {
        return RedisValueBinder.<Long, String> forProp(ImmutableType.get(CdiBook.class).getProp("name"))
                .duration(Duration.ofSeconds(2)).randomPercent(10).redis(redis.dataSource).build();
    }

    private static void assertExpireMillis(RedisCommands redis, String... keys) {
        assertEquals(Arrays.asList(keys), new ArrayList<>(redis.expirations.keySet()));
        redis.expirations.values().forEach(millis -> assertTrue(millis >= 1800 && millis < 2200,
                "The configured duration must be passed in milliseconds: " + millis));
    }

    private static final class RedisCommands {

        final List<String> calls = new ArrayList<>();
        final Map<String, Long> expirations = new LinkedHashMap<>();
        final Map<String, Map<String, byte[]>> hashes = new LinkedHashMap<>();
        final Map<String, byte[]> values = new LinkedHashMap<>();
        final List<String> deletedKeys = new ArrayList<>();
        final List<List<String>> deleteCommands = new ArrayList<>();
        int connectionAcquisitions;
        private int activeConnection;
        final RedisDataSource dataSource = newDataSource(0);

        private RedisDataSource newDataSource(int connectionId) {
            var hashCommands = commands(HashCommands.class, connectionId, (proxy, method, args) -> {
                String key = (String) args[0];
                if (method.getName().equals("hset")) {
                    calls.add("hset:" + key);
                    hashes.computeIfAbsent(key, ignored -> new LinkedHashMap<>()).put((String) args[1], (byte[]) args[2]);
                    return true;
                }
                if (method.getName().equals("hget")) {
                    calls.add("hget:" + key);
                    return hashes.getOrDefault(key, Map.of()).get(args[1]);
                }
                throw new AssertionError("Unexpected hash command: " + method);
            });
            var keyCommands = commands(KeyCommands.class, connectionId, (proxy, method, args) -> {
                if (method.getName().equals("pexpire")) {
                    String key = (String) args[0];
                    assertTrue(hashes.containsKey(key) || values.containsKey(key), "Expiry must follow the write");
                    calls.add("pexpire:" + key);
                    expirations.put(key, (Long) args[1]);
                    return true;
                }
                if (method.getName().equals("del")) {
                    calls.add("del");
                    String[] keys = (String[]) args[0];
                    deleteCommands.add(List.copyOf(Arrays.asList(keys)));
                    deletedKeys.addAll(Arrays.asList(keys));
                    for (String key : keys) {
                        hashes.remove(key);
                        values.remove(key);
                        expirations.remove(key);
                    }
                    return keys.length;
                }
                throw new AssertionError("Unexpected key command: " + method);
            });
            var valueCommands = commands(ValueCommands.class, connectionId, (proxy, method, args) -> {
                if (method.getName().equals("psetex")) {
                    String key = (String) args[0];
                    calls.add("psetex:" + key);
                    expirations.put(key, (Long) args[1]);
                    values.put(key, (byte[]) args[2]);
                    return null;
                }
                if (method.getName().equals("mget")) {
                    calls.add("mget");
                    Map<String, byte[]> output = new LinkedHashMap<>();
                    for (String key : (String[]) args[0]) {
                        output.put(key, values.get(key));
                    }
                    return output;
                }
                throw new AssertionError("Unexpected value command: " + method);
            });
            return proxy(RedisDataSource.class, (proxy, method, args) -> switch (method.getName()) {
                case "hash" -> hashCommands;
                case "key" -> keyCommands;
                case "value" -> valueCommands;
                case "withConnection" -> {
                    @SuppressWarnings("unchecked")
                    Consumer<RedisDataSource> consumer = (Consumer<RedisDataSource>) args[0];
                    activeConnection = ++connectionAcquisitions;
                    try {
                        consumer.accept(newDataSource(activeConnection));
                    } finally {
                        activeConnection = 0;
                    }
                    yield null;
                }
                default -> throw new AssertionError("Unexpected datasource operation: " + method);
            });
        }

        private <T> T commands(Class<T> type, int connectionId, InvocationHandler handler) {
            return proxy(type, (proxy, method, args) -> {
                assertEquals(activeConnection, connectionId, "Unexpected connection for " + method.getName());
                return handler.invoke(proxy, method, args);
            });
        }

        @SuppressWarnings("unchecked")
        private static <T> T proxy(Class<T> type, InvocationHandler handler) {
            return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, handler);
        }
    }
}
