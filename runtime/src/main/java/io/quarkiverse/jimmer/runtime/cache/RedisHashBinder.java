package io.quarkiverse.jimmer.runtime.cache;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.babyfish.jimmer.jackson.codec.JsonCodec;
import org.babyfish.jimmer.meta.ImmutableProp;
import org.babyfish.jimmer.meta.ImmutableType;
import org.babyfish.jimmer.sql.cache.CacheTracker;
import org.babyfish.jimmer.sql.cache.RemoteKeyPrefixProvider;
import org.babyfish.jimmer.sql.cache.spi.AbstractRemoteHashBinder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import io.quarkiverse.jimmer.runtime.util.JimmerJsonCodecs;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.hash.HashCommands;
import io.quarkus.redis.datasource.keys.KeyCommands;
import tools.jackson.databind.json.JsonMapper;

public class RedisHashBinder<K, V> extends AbstractRemoteHashBinder<K, V> {

    private final RedisDataSource redisDataSource;

    private final HashCommands<String, String, byte[]> hashCommands;

    private final KeyCommands<String> keyCommands;

    private final long fixedExpireMillis;

    protected RedisHashBinder(
            @Nullable ImmutableType type,
            @Nullable ImmutableProp prop,
            @Nullable CacheTracker tracker,
            @Nullable JsonMapper jsonMapper,
            @Nullable RemoteKeyPrefixProvider keyPrefixProvider,
            @NotNull Duration duration,
            int randomPercent,
            @NotNull RedisDataSource redisDataSource) {
        this(type, prop, tracker, JimmerJsonCodecs.toJsonCodecV3(jsonMapper), keyPrefixProvider, duration,
                randomPercent, redisDataSource);
    }

    private RedisHashBinder(
            @Nullable ImmutableType type,
            @Nullable ImmutableProp prop,
            @Nullable CacheTracker tracker,
            @NotNull JsonCodec<?> jsonCodec,
            @Nullable RemoteKeyPrefixProvider keyPrefixProvider,
            @NotNull Duration duration,
            int randomPercent,
            @NotNull RedisDataSource redisDataSource) {
        super(
                type,
                prop,
                tracker,
                Objects.requireNonNull(jsonCodec, "jsonCodec cannot be null"),
                keyPrefixProvider,
                requirePositiveDuration(duration),
                randomPercent);
        this.redisDataSource = Objects.requireNonNull(redisDataSource, "redisDataSource cannot be null");
        this.hashCommands = redisDataSource.hash(byte[].class);
        this.keyCommands = redisDataSource.key();
        long millis = duration.toMillis();
        this.fixedExpireMillis = (randomPercent * millis / 100) == 0 ? millis : 0L;
    }

    private static Duration requirePositiveDuration(Duration duration) {
        Objects.requireNonNull(duration, "duration cannot be null");
        if (duration.isNegative() || duration.toMillis() <= 0) {
            throw new IllegalArgumentException("duration must be at least 1 millisecond");
        }
        return duration;
    }

    @Override
    protected long nextExpireMillis() {
        return fixedExpireMillis != 0L ? fixedExpireMillis : super.nextExpireMillis();
    }

    @Override
    protected List<byte[]> read(Collection<String> keys, String hashKey) {
        if (keys.isEmpty()) {
            return Collections.emptyList();
        }
        if (keys.size() == 1) {
            return Collections.singletonList(hashCommands.hget(keys.iterator().next(), hashKey));
        }
        List<byte[]> values = new ArrayList<>(keys.size());
        redisDataSource.withConnection(ds -> {
            HashCommands<String, String, byte[]> commands = ds.hash(byte[].class);
            for (String key : keys) {
                values.add(commands.hget(key, hashKey));
            }
        });
        return values;
    }

    @Override
    protected void write(Map<String, byte[]> map, String hashKey) {
        if (map.isEmpty()) {
            return;
        }
        redisDataSource.withConnection(ds -> {
            HashCommands<String, String, byte[]> hashes = ds.hash(byte[].class);
            KeyCommands<String> keys = ds.key();
            for (Map.Entry<String, byte[]> entry : map.entrySet()) {
                hashes.hset(entry.getKey(), hashKey, entry.getValue());
                keys.pexpire(entry.getKey(), nextExpireMillis());
            }
        });
    }

    @Override
    protected void deleteAllSerializedKeys(List<String> serializedKeys) {
        if (serializedKeys.isEmpty()) {
            return;
        }
        keyCommands.del(serializedKeys.toArray(String[]::new));
    }

    @Override
    protected boolean matched(@Nullable Object reason) {
        return "redis".equals(reason);
    }

    @NotNull
    public static <K, V> Builder<K, V> forProp(ImmutableProp prop) {
        return new Builder<>(null, prop);
    }

    @NotNull
    public static <K, V> Builder<K, V> forProp(ImmutableProp prop, @NotNull JsonCodec<?> jsonCodec) {
        return new Builder<>(null, prop, jsonCodec);
    }

    public static class Builder<K, V> extends AbstractBuilder<K, V, Builder<K, V>> {

        private RedisDataSource redisDataSource;

        private JsonCodec<?> codec;

        protected Builder(ImmutableType type, ImmutableProp prop) {
            this(type, prop, JimmerJsonCodecs.toJsonCodecV3(null));
        }

        protected Builder(ImmutableType type, ImmutableProp prop, @NotNull JsonCodec<?> jsonCodec) {
            super(type, prop, Objects.requireNonNull(jsonCodec, "jsonCodec cannot be null"));
            this.codec = jsonCodec;
        }

        public Builder<K, V> redis(RedisDataSource redisDataSource) {
            this.redisDataSource = redisDataSource;
            return this;
        }

        public Builder<K, V> jsonCodec(@NotNull JsonCodec<?> jsonCodec) {
            this.codec = Objects.requireNonNull(jsonCodec, "jsonCodec cannot be null");
            return this;
        }

        public Builder<K, V> jsonMapper(@Nullable JsonMapper jsonMapper) {
            this.codec = JimmerJsonCodecs.toJsonCodecV3(jsonMapper);
            return this;
        }

        /**
         * Sets the Jackson 3 mapper used to serialize cached values.
         *
         * @deprecated Use {@link #jsonMapper(JsonMapper)} or {@link #jsonCodec(JsonCodec)} instead.
         */
        @Deprecated
        public Builder<K, V> objectMapper(@Nullable JsonMapper jsonMapper) {
            return jsonMapper(jsonMapper);
        }

        public RedisHashBinder<K, V> build() {
            if (redisDataSource == null) {
                throw new IllegalStateException("RedisDataSource has not been specified");
            }
            return new RedisHashBinder<>(
                    type,
                    prop,
                    tracker,
                    codec,
                    keyPrefixProvider,
                    duration,
                    randomPercent,
                    redisDataSource);
        }
    }
}
