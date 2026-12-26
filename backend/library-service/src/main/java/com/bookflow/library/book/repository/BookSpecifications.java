package com.bookflow.library.book.repository;

import com.bookflow.library.author.entity.Author;
import com.bookflow.library.book.entity.Book;
import com.bookflow.library.category.entity.Category;
import com.bookflow.library.inventory.entity.BookCopy;
import com.bookflow.library.inventory.entity.BookCopyStatus;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class BookSpecifications {

    private BookSpecifications() {
    }

    public static Specification<Book> withFilters(
            String query,
            String title,
            String isbn,
            UUID authorId,
            UUID categoryId,
            Integer publicationYear,
            Boolean availableOnly,
            boolean includeArchived
    ) {
        return (root, criteriaQuery, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (!includeArchived) {
                predicates.add(cb.isFalse(root.get("archived")));
            }

            if (query != null && !query.isBlank()) {
                String pattern = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
                Join<Book, Author> authorJoin = root.join("author", JoinType.INNER);
                Join<Book, Category> categoryJoin = root.join("category", JoinType.INNER);
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("title")), pattern),
                        cb.like(cb.lower(root.get("isbn")), pattern),
                        cb.like(cb.lower(authorJoin.get("firstName")), pattern),
                        cb.like(cb.lower(authorJoin.get("lastName")), pattern),
                        cb.like(cb.lower(categoryJoin.get("name")), pattern)
                ));
            }

            if (title != null && !title.isBlank()) {
                predicates.add(cb.like(cb.lower(root.get("title")), "%" + title.trim().toLowerCase(Locale.ROOT) + "%"));
            }

            if (isbn != null && !isbn.isBlank()) {
                predicates.add(cb.like(cb.lower(root.get("isbn")), "%" + isbn.trim().toLowerCase(Locale.ROOT) + "%"));
            }

            if (authorId != null) {
                predicates.add(cb.equal(root.get("author").get("id"), authorId));
            }

            if (categoryId != null) {
                predicates.add(cb.equal(root.get("category").get("id"), categoryId));
            }

            if (publicationYear != null) {
                predicates.add(cb.equal(root.get("publicationYear"), publicationYear));
            }

            if (Boolean.TRUE.equals(availableOnly)) {
                Subquery<Long> availableCopySubquery = criteriaQuery.subquery(Long.class);
                Root<BookCopy> copyRoot = availableCopySubquery.from(BookCopy.class);
                availableCopySubquery.select(cb.literal(1L))
                        .where(
                                cb.equal(copyRoot.get("book"), root),
                                cb.equal(copyRoot.get("status"), BookCopyStatus.AVAILABLE)
                        );
                predicates.add(cb.exists(availableCopySubquery));
            } else if (Boolean.FALSE.equals(availableOnly)) {
                Subquery<Long> availableCopySubquery = criteriaQuery.subquery(Long.class);
                Root<BookCopy> copyRoot = availableCopySubquery.from(BookCopy.class);
                availableCopySubquery.select(cb.literal(1L))
                        .where(
                                cb.equal(copyRoot.get("book"), root),
                                cb.equal(copyRoot.get("status"), BookCopyStatus.AVAILABLE)
                        );
                predicates.add(cb.not(cb.exists(availableCopySubquery)));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}
