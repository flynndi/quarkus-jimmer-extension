package io.quarkiverse.jimmer.runtime.cache;

import java.time.Duration;
import java.util.Objects;

import org.babyfish.jimmer.jackson.codec.JsonCodec;
import org.babyfish.jimmer.lang.NewChain;
import org.babyfish.jimmer.meta.ImmutableProp;
import org.babyfish.jimmer.meta.ImmutableType;
import org.babyfish.jimmer.sql.cache.Cache;
import org.babyfish.jimmer.sql.cache.CacheCreator;
import org.babyfish.jimmer.sql.cache.RemoteKeyPrefixProvider;
import org.babyfish.jimmer.sql.cache.caffeine.CaffeineHashBinder;
import org.babyfish.jimmer.sql.cache.caffeine.CaffeineValueBinder;
import org.babyfish.jimmer.sql.cache.chain.ChainCacheBuilder;
import org.babyfish.jimmer.sql.cache.chain.LoadingBinder;
import org.babyfish.jimmer.sql.cache.chain.SimpleBinder;
import org.babyfish.jimmer.sql.cache.spi.AbstractCacheCreator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import io.quarkiverse.jimmer.runtime.util.JimmerJsonCodecs;
import io.quarkus.redis.datasource.RedisDataSource;
import tools.jackson.databind.json.JsonMapper;

public class RedisCacheCreator extends AbstractCacheCreator {

    public RedisCacheCreator(RedisDataSource redisDataSource) {
        this(redisDataSource, null);
    }

    public RedisCacheCreator(RedisDataSource redisDataSource, @Nullable JsonMapper jsonMapper) {
        this(new Root(redisDataSource, JimmerJsonCodecs.toJsonCodecV3(jsonMapper)));
    }

    protected RedisCacheCreator(Cfg cfg) {
        super(cfg);
    }

    public static RedisCacheCreator withJsonCodec(RedisDataSource redisDataSource, @NotNull JsonCodec<?> jsonCodec) {
        return new RedisCacheCreator(new Root(redisDataSource, jsonCodec));
    }

    @NewChain
    @NotNull
    public CacheCreator withKeyPrefixProvider(@Nullable RemoteKeyPrefixProvider keyPrefixProvider) {
        return newCacheCreator(new KeyPrefix(cfg, keyPrefixProvider));
    }

    @Override
    public <K, V> Cache<K, V> createForObject(ImmutableType type) {
        Objects.requireNonNull(type, "type cannot be null");
        return new ChainCacheBuilder<K, V>()
                .add(caffeineValueBinder(type))
                .add(redisValueBinder(type))
                .build();
    }

    @Override
    public <K, V> Cache<K, V> createForProp(ImmutableProp prop, boolean multiView) {
        Objects.requireNonNull(prop, "prop cannot be null");
        if (multiView) {
            return new ChainCacheBuilder<K, V>()
                    .add(caffeineHashBinder(prop))
                    .add(redisHashBinder(prop))
                    .build();
        }
        return new ChainCacheBuilder<K, V>()
                .add(caffeineValueBinder(prop))
                .add(redisValueBinder(prop))
                .build();
    }

    @Override
    protected Args newArgs(Cfg cfg) {
        return new Args(cfg);
    }

    @Override
    protected CacheCreator newCacheCreator(Cfg cfg) {
        return new RedisCacheCreator(cfg);
    }

    private <K, V> LoadingBinder<K, V> caffeineValueBinder(ImmutableType type) {
        Args args = args();
        if (!args.useLocalCache || args.localCacheMaximumSize <= 0) {
            return null;
        }
        return CaffeineValueBinder
                .<K, V> forObject(type)
                .subscribe(args.tracker)
                .maximumSize(args.localCacheMaximumSize)
                .duration(args.localCacheDuration)
                .build();
    }

    private <K, V> LoadingBinder<K, V> caffeineValueBinder(ImmutableProp prop) {
        Args args = args();
        if (!args.useLocalCache || args.localCacheMaximumSize <= 0) {
            return null;
        }
        return CaffeineValueBinder
                .<K, V> forProp(prop)
                .subscribe(args.tracker)
                .maximumSize(args.localCacheMaximumSize)
                .duration(args.localCacheDuration)
                .build();
    }

    private <K, V> SimpleBinder<K, V> caffeineHashBinder(ImmutableProp prop) {
        Args args = args();
        if (!args.useMultiViewLocalCache || args.multiViewLocalCacheMaximumSize <= 0) {
            return null;
        }
        Duration duration = args.multiViewLocalCacheDuration != null
                ? args.multiViewLocalCacheDuration
                : DEFAULT_LOCAL_DURATION;
        return CaffeineHashBinder
                .<K, V> forProp(prop)
                .subscribe(args.tracker)
                .maximumSize(args.multiViewLocalCacheMaximumSize)
                .duration(duration)
                .build();
    }

    private <K, V> SimpleBinder<K, V> redisValueBinder(ImmutableType type) {
        Args args = args();
        return RedisValueBinder
                .<K, V> forObject(type, args.jsonCodec)
                .publish(args.tracker)
                .keyPrefixProvider(args.effectiveKeyPrefixProvider)
                .duration(args.duration)
                .randomPercent(args.randomDurationPercent)
                .redis(args.redisDataSource)
                .build()
                .lock(args.locker, args.lockWaitDuration, args.lockLeaseDuration);
    }

    private <K, V> SimpleBinder<K, V> redisValueBinder(ImmutableProp prop) {
        Args args = args();
        return RedisValueBinder
                .<K, V> forProp(prop, args.jsonCodec)
                .publish(args.tracker)
                .keyPrefixProvider(args.effectiveKeyPrefixProvider)
                .duration(args.duration)
                .randomPercent(args.randomDurationPercent)
                .redis(args.redisDataSource)
                .build()
                .lock(args.locker, args.lockWaitDuration, args.lockLeaseDuration);
    }

    private <K, V> SimpleBinder.Parameterized<K, V> redisHashBinder(ImmutableProp prop) {
        Args args = args();
        return RedisHashBinder
                .<K, V> forProp(prop, args.jsonCodec)
                .publish(args.tracker)
                .keyPrefixProvider(args.effectiveKeyPrefixProvider)
                .duration(args.multiVewDuration)
                .randomPercent(args.randomDurationPercent)
                .redis(args.redisDataSource)
                .build()
                .lock(args.locker, args.lockWaitDuration, args.lockLeaseDuration);
    }

    private static class Root extends Cfg {

        final RedisDataSource redisDataSource;

        final JsonCodec<?> jsonCodec;

        private Root(RedisDataSource redisDataSource, JsonCodec<?> jsonCodec) {
            super(null);
            this.redisDataSource = Objects.requireNonNull(redisDataSource, "redisDataSource cannot be null");
            this.jsonCodec = Objects.requireNonNull(jsonCodec, "jsonCodec cannot be null");
        }
    }

    private static class KeyPrefix extends Cfg {

        final RemoteKeyPrefixProvider keyPrefixProvider;

        private KeyPrefix(Cfg prev, RemoteKeyPrefixProvider keyPrefixProvider) {
            super(prev);
            this.keyPrefixProvider = keyPrefixProvider;
        }
    }

    static class Args extends AbstractCacheCreator.Args {

        final RedisDataSource redisDataSource;

        final JsonCodec<?> jsonCodec;

        final RemoteKeyPrefixProvider effectiveKeyPrefixProvider;

        Args(Cfg cfg) {
            super(cfg);
            Root root = cfg.as(Root.class);
            KeyPrefix keyPrefix = cfg.as(KeyPrefix.class);
            this.redisDataSource = root.redisDataSource;
            this.jsonCodec = root.jsonCodec;
            this.effectiveKeyPrefixProvider = keyPrefix != null ? keyPrefix.keyPrefixProvider : this.keyPrefixProvider;
        }
    }
}
