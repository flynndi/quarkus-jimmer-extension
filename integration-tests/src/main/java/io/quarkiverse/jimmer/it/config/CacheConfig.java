package io.quarkiverse.jimmer.it.config;

import java.time.Duration;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Singleton;

import org.babyfish.jimmer.meta.ImmutableProp;
import org.babyfish.jimmer.meta.ImmutableType;
import org.babyfish.jimmer.sql.cache.AbstractCacheFactory;
import org.babyfish.jimmer.sql.cache.Cache;
import org.babyfish.jimmer.sql.cache.CacheCreator;
import org.babyfish.jimmer.sql.cache.CacheFactory;
import org.babyfish.jimmer.sql.cache.redisson.RedissonCacheLocker;
import org.babyfish.jimmer.sql.cache.redisson.RedissonCacheTracker;
import org.redisson.api.RedissonClient;

import io.quarkiverse.jimmer.runtime.cache.RedisCacheCreator;
import io.quarkus.arc.Unremovable;
import io.quarkus.redis.datasource.RedisDataSource;
import tools.jackson.databind.json.JsonMapper;

@ApplicationScoped
public class CacheConfig {

    @Singleton
    @Unremovable
    public CacheFactory cacheFactory(RedissonClient redissonClient, RedisDataSource redisDataSource,
            JsonMapper jsonMapper) {
        CacheCreator creator = new RedisCacheCreator(redisDataSource, jsonMapper)
                .withRemoteDuration(Duration.ofHours(1))
                .withLocalCache(100, Duration.ofMinutes(5))
                .withMultiViewProperties(40, Duration.ofMinutes(2), Duration.ofMinutes(24))
                // Only the lock holder populates Redis after a cache miss.
                .withSoftLock(
                        new RedissonCacheLocker(redissonClient),
                        Duration.ofSeconds(30))
                // Invalidation messages evict local entries on other application instances.
                .withTracking(
                        new RedissonCacheTracker(redissonClient));

        return new AbstractCacheFactory() {

            @Override
            public Cache<?, ?> createObjectCache(ImmutableType type) {
                return creator.createForObject(type);
            }

            @Override
            public Cache<?, ?> createAssociatedIdCache(ImmutableProp prop) {
                // A target filter can give the same source ID a different association in each view.
                return creator.createForProp(prop, getFilterState().isAffected(prop.getTargetType()));
            }

            @Override
            public Cache<?, List<?>> createAssociatedIdListCache(ImmutableProp prop) {
                return creator.createForProp(prop, getFilterState().isAffected(prop.getTargetType()));
            }

            @Override
            public Cache<?, ?> createResolverCache(ImmutableProp prop) {
                return creator.createForProp(prop, true);
            }
        };
    }
}
