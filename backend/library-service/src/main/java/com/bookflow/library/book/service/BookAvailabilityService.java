package com.bookflow.library.book.service;

import com.bookflow.library.book.response.BookAvailabilityCounts;
import com.bookflow.library.config.RedisCacheConfig;
import com.bookflow.library.inventory.entity.BookCopyStatus;
import com.bookflow.library.inventory.repository.BookCopyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Computes derived physical copy availability from authoritative book_copies records in batch
 * to avoid N+1 queries on catalog pages.
 */
@Service
@RequiredArgsConstructor
public class BookAvailabilityService {

    private final BookCopyRepository bookCopyRepository;

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = RedisCacheConfig.CACHE_BOOK_AVAILABILITY, key = "#bookId.toString()")
    public BookAvailabilityCounts computeForBook(UUID bookId) {
        return computeForBooks(List.of(bookId)).getOrDefault(bookId, BookAvailabilityCounts.EMPTY);
    }

    @Transactional(readOnly = true)
    public Map<UUID, BookAvailabilityCounts> computeForBooks(Collection<UUID> bookIds) {
        if (bookIds == null || bookIds.isEmpty()) {
            return Map.of();
        }

        List<BookCopyRepository.BookCopyStatusCount> rows = bookCopyRepository.countByBookIdsGroupByStatus(bookIds);
        Map<UUID, EnumMap<BookCopyStatus, Long>> grouped = new HashMap<>();

        for (BookCopyRepository.BookCopyStatusCount row : rows) {
            grouped.computeIfAbsent(row.getBookId(), ignored -> new EnumMap<>(BookCopyStatus.class))
                    .put(row.getStatus(), row.getCount());
        }

        Map<UUID, BookAvailabilityCounts> result = new HashMap<>(bookIds.size());
        for (UUID bookId : bookIds) {
            EnumMap<BookCopyStatus, Long> statusMap = grouped.get(bookId);
            if (statusMap == null) {
                result.put(bookId, BookAvailabilityCounts.EMPTY);
                continue;
            }
            long available = statusMap.getOrDefault(BookCopyStatus.AVAILABLE, 0L);
            long reserved = statusMap.getOrDefault(BookCopyStatus.RESERVED, 0L);
            long loaned = statusMap.getOrDefault(BookCopyStatus.LOANED, 0L);
            long maintenance = statusMap.getOrDefault(BookCopyStatus.MAINTENANCE, 0L);
            long lost = statusMap.getOrDefault(BookCopyStatus.LOST, 0L);
            long total = available + reserved + loaned + maintenance + lost;

            result.put(bookId, new BookAvailabilityCounts(total, available, reserved, loaned, maintenance, lost));
        }
        return result;
    }
}
