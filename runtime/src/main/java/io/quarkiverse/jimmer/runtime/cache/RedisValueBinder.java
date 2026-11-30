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
import org.babyfish.jimmer.sql.cache.spi.AbstractRemoteValueBinder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import io.quarkiverse.jimmer.runtime.util.JimmerJsonCodecs;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.keys.KeyCommands;
import io.quarkus.redis.datasource.value.ValueCommands;
import tools.jackson.databind.json.JsonMapper;

public class RedisValueBinder<K, V> extends AbstractRemoteValueBinder<K, V> {

    private final RedisDataSource redisDataSource;

    private final ValueCommands<String, byte[]> valueCommands;

    private final KeyCommands<String> keyCommands;

    private final long fixedExpireMillis;

    protected RedisValueBinder(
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

    private RedisValueBinder(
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
        this.valueCommands = redisDataSource.value(byte[].class);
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
    protected List<byte[]> read(Collection<String> keys) {
        if (keys.isEmpty()) {
            return Collections.emptyList();
        }
        String[] array = keys.toArray(String[]::new);
        Map<String, byte[]> map = valueCommands.mget(array);
        List<byte[]> values = new ArrayList<>(array.length);
        for (String key : array) {
            values.add(map.get(key));
        }
        return values;
    }

    @Override
    protected void write(Map<String, byte[]> map) {
        if (map.isEmpty()) {
            return;
        }
        if (map.size() == 1) {
            Map.Entry<String, byte[]> entry = map.entrySet().iterator().next();
            valueCommands.psetex(entry.getKey(), nextExpireMillis(), entry.getValue());
            return;
        }
        redisDataSource.withConnection(ds -> {
            ValueCommands<String, byte[]> commands = ds.value(byte[].class);
            for (Map.Entry<String, byte[]> entry : map.entrySet()) {
                commands.psetex(entry.getKey(), nextExpireMillis(), entry.getValue());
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
    public static <K, V> Builder<K, V> forObject(ImmutableType type) {
        return new Builder<>(type, null);
    }

    @NotNull
    public static <K, V> Builder<K, V> forObject(ImmutableType type, @NotNull JsonCodec<?> jsonCodec) {
        return new Builder<>(type, null, jsonCodec);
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

        public RedisValueBinder<K, V> build() {
            if (redisDataSource == null) {
                throw new IllegalStateException("RedisDataSource has not been specified");
            }
            return new RedisValueBinder<>(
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
