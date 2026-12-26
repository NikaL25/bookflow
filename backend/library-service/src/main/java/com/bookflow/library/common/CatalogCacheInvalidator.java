package com.bookflow.library.common;

import com.bookflow.library.config.RedisCacheConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Centralized transaction-aware cache invalidator.
 * Because RedisCacheManager is configured with transactionAware(), evictions invoked inside
 * @Transactional methods automatically execute only after PostgreSQL commits.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CatalogCacheInvalidator {

    private final CacheManager cacheManager;

    public void evictBookAndAvailability(UUID bookId) {
        if (bookId != null) {
            evictKey(RedisCacheConfig.CACHE_BOOK_DETAILS, bookId.toString());
            evictKey(RedisCacheConfig.CACHE_BOOK_AVAILABILITY, bookId.toString());
        }
        clearCache(RedisCacheConfig.CACHE_BOOK_CATALOG);
    }

    public void evictAuthorAndDependentBooks(UUID authorId) {
        if (authorId != null) {
            evictKey(RedisCacheConfig.CACHE_AUTHORS, authorId.toString());
        }
        clearCache(RedisCacheConfig.CACHE_AUTHOR_LIST);
        clearCache(RedisCacheConfig.CACHE_BOOK_DETAILS);
        clearCache(RedisCacheConfig.CACHE_BOOK_CATALOG);
    }

    public void evictCategoryAndDependentBooks(UUID categoryId) {
        if (categoryId != null) {
            evictKey(RedisCacheConfig.CACHE_CATEGORIES, categoryId.toString());
        }
        clearCache(RedisCacheConfig.CACHE_CATEGORY_LIST);
        clearCache(RedisCacheConfig.CACHE_BOOK_DETAILS);
        clearCache(RedisCacheConfig.CACHE_BOOK_CATALOG);
    }

    private void evictKey(String cacheName, String key) {
        try {
            Cache cache = cacheManager.getCache(cacheName);
            if (cache != null) {
                cache.evict(key);
            }
        } catch (RuntimeException ex) {
            log.warn("Failed to evict cache={} key={} ({})", cacheName, key, ex.getClass().getSimpleName());
        }
    }

    private void clearCache(String cacheName) {
        try {
            Cache cache = cacheManager.getCache(cacheName);
            if (cache != null) {
                cache.clear();
            }
        } catch (RuntimeException ex) {
            log.warn("Failed to clear cache={} ({})", cacheName, ex.getClass().getSimpleName());
        }
    }
}
