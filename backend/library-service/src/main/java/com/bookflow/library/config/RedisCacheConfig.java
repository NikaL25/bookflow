package com.bookflow.library.config;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import com.fasterxml.jackson.databind.jsontype.PolymorphicTypeValidator;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.temporal.Temporal;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Configures Redis caching strictly for catalog/read models using safe allow-listed JSON serialization.
 * Transaction-aware cache wrappers defer puts/evictions/clears until PostgreSQL commits while catching
 * post-commit Redis failures so committed writes never fail if Redis is temporarily unavailable.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class RedisCacheConfig implements CachingConfigurer {

    public static final String CACHE_BOOK_CATALOG = "bookCatalog";
    public static final String CACHE_BOOK_DETAILS = "books";
    public static final String CACHE_BOOK_AVAILABILITY = "bookAvailability";
    public static final String CACHE_AUTHORS = "authors";
    public static final String CACHE_AUTHOR_LIST = "authorList";
    public static final String CACHE_CATEGORIES = "categories";
    public static final String CACHE_CATEGORY_LIST = "categoryList";

    private final LibraryProperties libraryProperties;

    @Bean
    public CacheManager cacheManager(ObjectProvider<RedisConnectionFactory> connectionFactoryProvider) {
        LibraryProperties.Cache cfg = libraryProperties.getCache();
        if (!cfg.isEnabled()) {
            log.info("Redis caching is disabled via app.cache.enabled=false; using NoOpCacheManager");
            return new NoOpCacheManager();
        }
        RedisConnectionFactory connectionFactory = connectionFactoryProvider.getIfAvailable();
        if (connectionFactory == null) {
            log.warn("RedisConnectionFactory is unavailable; falling back to NoOpCacheManager");
            return new NoOpCacheManager();
        }

        GenericJackson2JsonRedisSerializer jsonSerializer = createSafeJsonSerializer();

        RedisCacheConfiguration defaultConfig = RedisCacheConfiguration.defaultCacheConfig()
                .prefixCacheNameWith("bookflow:library:")
                .entryTtl(Duration.ofSeconds(cfg.getDefaultTtlSeconds()))
                .disableCachingNullValues()
                .serializeKeysWith(RedisSerializationContext.SerializationPair.fromSerializer(new StringRedisSerializer()))
                .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(jsonSerializer));

        Map<String, RedisCacheConfiguration> perCacheConfigs = Map.of(
                CACHE_BOOK_DETAILS, defaultConfig.entryTtl(Duration.ofSeconds(cfg.getBookDetailsTtlSeconds())),
                CACHE_BOOK_CATALOG, defaultConfig.entryTtl(Duration.ofSeconds(cfg.getBookCatalogTtlSeconds())),
                CACHE_BOOK_AVAILABILITY, defaultConfig.entryTtl(Duration.ofSeconds(cfg.getAvailabilityTtlSeconds())),
                CACHE_AUTHORS, defaultConfig.entryTtl(Duration.ofSeconds(cfg.getAuthorsTtlSeconds())),
                CACHE_AUTHOR_LIST, defaultConfig.entryTtl(Duration.ofSeconds(cfg.getAuthorsTtlSeconds())),
                CACHE_CATEGORIES, defaultConfig.entryTtl(Duration.ofSeconds(cfg.getCategoriesTtlSeconds())),
                CACHE_CATEGORY_LIST, defaultConfig.entryTtl(Duration.ofSeconds(cfg.getCategoriesTtlSeconds()))
        );

        RedisCacheManager rawRedisCacheManager = RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(defaultConfig)
                .withInitialCacheConfigurations(perCacheConfigs)
                .build();
        rawRedisCacheManager.initializeCaches();

        return new ResilientTransactionAwareCacheManager(rawRedisCacheManager);
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new ResilientCacheErrorHandler();
    }

    private GenericJackson2JsonRedisSerializer createSafeJsonSerializer() {
        PolymorphicTypeValidator ptv = BasicPolymorphicTypeValidator.builder()
                .allowIfBaseType("com.bookflow.library.")
                .allowIfSubType("com.bookflow.library.")
                .allowIfBaseType("java.util.")
                .allowIfSubType("java.util.")
                .allowIfBaseType("java.time.")
                .allowIfSubType("java.time.")
                .build();

        ObjectMapper redisMapper = new ObjectMapper();
        redisMapper.registerModule(new JavaTimeModule());
        redisMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        // Include type metadata on domain records and non-final containers while restricting allowed types via PTV
        ObjectMapper.DefaultTypeResolverBuilder typer = new ObjectMapper.DefaultTypeResolverBuilder(
                ObjectMapper.DefaultTyping.NON_FINAL, ptv
        ) {
            @Override
            public boolean useForType(JavaType t) {
                if (t.isPrimitive()
                        || t.isTypeOrSubTypeOf(String.class)
                        || t.isTypeOrSubTypeOf(Number.class)
                        || t.isTypeOrSubTypeOf(Boolean.class)
                        || t.isEnumType()
                        || t.isTypeOrSubTypeOf(UUID.class)
                        || t.isTypeOrSubTypeOf(Temporal.class)) {
                    return false;
                }
                return t.isRecordType() || super.useForType(t);
            }
        };
        typer.init(JsonTypeInfo.Id.CLASS, null);
        typer.inclusion(JsonTypeInfo.As.PROPERTY);
        redisMapper.setDefaultTyping(typer);

        return new GenericJackson2JsonRedisSerializer(redisMapper);
    }

    /**
     * Wraps RedisCacheManager caches so write/evict/clear operations execute strictly after
     * PostgreSQL transaction commit and gracefully swallow post-commit Redis outage errors.
     */
    static final class ResilientTransactionAwareCacheManager implements CacheManager {

        private final CacheManager delegate;
        private final ConcurrentMap<String, Cache> wrappedCaches = new ConcurrentHashMap<>();

        ResilientTransactionAwareCacheManager(CacheManager delegate) {
            this.delegate = delegate;
        }

        @Override
        public Cache getCache(String name) {
            Cache raw = delegate.getCache(name);
            if (raw == null) {
                return null;
            }
            return wrappedCaches.computeIfAbsent(name, ignored -> new ResilientTransactionAwareCache(raw));
        }

        @Override
        public Collection<String> getCacheNames() {
            return delegate.getCacheNames();
        }
    }

    static final class ResilientTransactionAwareCache implements Cache {

        private final Cache delegate;

        ResilientTransactionAwareCache(Cache delegate) {
            this.delegate = delegate;
        }

        @Override
        public String getName() {
            return delegate.getName();
        }

        @Override
        public Object getNativeCache() {
            return delegate.getNativeCache();
        }

        @Override
        public ValueWrapper get(Object key) {
            return delegate.get(key);
        }

        @Override
        public <T> T get(Object key, Class<T> type) {
            return delegate.get(key, type);
        }

        @Override
        public <T> T get(Object key, Callable<T> valueLoader) {
            return delegate.get(key, valueLoader);
        }

        @Override
        public void put(Object key, Object value) {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        runResilient("PUT", key, () -> delegate.put(key, value));
                    }
                });
            } else {
                delegate.put(key, value);
            }
        }

        @Override
        public ValueWrapper putIfAbsent(Object key, Object value) {
            return delegate.putIfAbsent(key, value);
        }

        @Override
        public void evict(Object key) {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        runResilient("EVICT", key, () -> delegate.evict(key));
                    }
                });
            } else {
                delegate.evict(key);
            }
        }

        @Override
        public boolean evictIfPresent(Object key) {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        runResilient("EVICT", key, () -> delegate.evictIfPresent(key));
                    }
                });
                return false;
            }
            return delegate.evictIfPresent(key);
        }

        @Override
        public void clear() {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        runResilient("CLEAR", "*", delegate::clear);
                    }
                });
            } else {
                delegate.clear();
            }
        }

        void evictImmediately(Object key) {
            runResilient("IMMEDIATE_EVICT", key, () -> delegate.evict(key));
        }

        private void runResilient(String op, Object key, Runnable action) {
            try {
                action.run();
            } catch (RuntimeException ex) {
                log.warn("Redis cache {} failed after commit for cache={} key={} ({}); continuing gracefully",
                        op, getName(), key, ex.getClass().getSimpleName());
            }
        }
    }

    static class ResilientCacheErrorHandler implements CacheErrorHandler {

        @Override
        public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
            log.warn("Redis cache GET error for cache={} key={} ({}); falling back to PostgreSQL",
                    cache.getName(), key, exception.getClass().getSimpleName());
            if (exception instanceof SerializationException) {
                if (cache instanceof ResilientTransactionAwareCache resilientCache) {
                    resilientCache.evictImmediately(key);
                } else {
                    try {
                        cache.evict(key);
                    } catch (RuntimeException evictEx) {
                        log.debug("Best-effort eviction of malformed cache entry failed: {}", evictEx.getMessage());
                    }
                }
                log.info("Purged malformed cache entry cache={} key={}", cache.getName(), key);
            }
        }

        @Override
        public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
            log.warn("Redis cache PUT error for cache={} key={} ({}); continuing without caching",
                    cache.getName(), key, exception.getClass().getSimpleName());
        }

        @Override
        public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
            log.warn("Redis cache EVICT error for cache={} key={} ({})",
                    cache.getName(), key, exception.getClass().getSimpleName());
        }

        @Override
        public void handleCacheClearError(RuntimeException exception, Cache cache) {
            log.warn("Redis cache CLEAR error for cache={} ({})",
                    cache.getName(), exception.getClass().getSimpleName());
        }
    }
}
