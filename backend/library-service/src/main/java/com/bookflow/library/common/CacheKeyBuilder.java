package com.bookflow.library.common;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Generates deterministic, human-readable Redis cache keys for paginated catalog queries.
 */
public final class CacheKeyBuilder {

    private CacheKeyBuilder() {
    }

    public static String listKey(String search, Pageable pageable) {
        return "q=" + norm(search) + "|" + pageablePart(pageable);
    }

    public static String bookSearchKey(
            String query,
            String title,
            String isbn,
            UUID authorId,
            UUID categoryId,
            Integer publicationYear,
            Boolean availableOnly,
            Pageable pageable
    ) {
        return "q=" + norm(query)
                + "|t=" + norm(title)
                + "|i=" + norm(isbn)
                + "|a=" + (authorId != null ? authorId : "")
                + "|c=" + (categoryId != null ? categoryId : "")
                + "|y=" + (publicationYear != null ? publicationYear : "")
                + "|av=" + (availableOnly != null ? availableOnly : "")
                + "|" + pageablePart(pageable);
    }

    private static String pageablePart(Pageable pageable) {
        String sort = pageable.getSort().stream()
                .map(order -> order.getProperty() + ":" + order.getDirection().name())
                .collect(Collectors.joining(","));
        return "p=" + pageable.getPageNumber() + "|s=" + pageable.getPageSize() + "|sort=" + sort;
    }

    private static String norm(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
