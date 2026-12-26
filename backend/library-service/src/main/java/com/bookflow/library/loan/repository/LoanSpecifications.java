package com.bookflow.library.loan.repository;

import com.bookflow.library.loan.entity.Loan;
import com.bookflow.library.loan.entity.LoanStatus;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class LoanSpecifications {

    private LoanSpecifications() {
    }

    public static Specification<Loan> withFilters(LoanStatus status, UUID userId, UUID bookId) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (userId != null) {
                predicates.add(cb.equal(root.get("userId"), userId));
            }
            if (bookId != null) {
                predicates.add(cb.equal(root.get("bookCopy").get("book").get("id"), bookId));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}
