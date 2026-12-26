package com.bookflow.library.author.repository;

import com.bookflow.library.author.entity.Author;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.UUID;

@Repository
public interface AuthorRepository extends JpaRepository<Author, UUID> {

    boolean existsByFirstNameIgnoreCaseAndLastNameIgnoreCaseAndBirthDateIsNull(String firstName, String lastName);

    boolean existsByFirstNameIgnoreCaseAndLastNameIgnoreCaseAndBirthDateIsNullAndIdNot(
            String firstName, String lastName, UUID id
    );

    boolean existsByFirstNameIgnoreCaseAndLastNameIgnoreCaseAndBirthDate(
            String firstName, String lastName, LocalDate birthDate
    );

    boolean existsByFirstNameIgnoreCaseAndLastNameIgnoreCaseAndBirthDateAndIdNot(
            String firstName, String lastName, LocalDate birthDate, UUID id
    );

    @Query("""
            SELECT a
            FROM Author a
            WHERE LOWER(a.firstName) LIKE :searchPattern
               OR LOWER(a.lastName) LIKE :searchPattern
               OR LOWER(CONCAT(a.firstName, ' ', a.lastName)) LIKE :searchPattern
            """)
    Page<Author> searchByName(@Param("searchPattern") String searchPattern, Pageable pageable);
}
