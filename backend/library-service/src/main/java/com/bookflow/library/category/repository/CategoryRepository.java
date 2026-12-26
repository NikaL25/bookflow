package com.bookflow.library.category.repository;

import com.bookflow.library.category.entity.Category;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface CategoryRepository extends JpaRepository<Category, UUID> {

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);

    @Query("""
            SELECT c
            FROM Category c
            WHERE LOWER(c.name) LIKE :searchPattern
               OR LOWER(COALESCE(c.description, '')) LIKE :searchPattern
            """)
    Page<Category> search(@Param("searchPattern") String searchPattern, Pageable pageable);
}
