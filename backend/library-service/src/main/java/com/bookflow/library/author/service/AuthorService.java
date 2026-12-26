package com.bookflow.library.author.service;

import com.bookflow.library.author.dto.AuthorMapper;
import com.bookflow.library.author.dto.AuthorPatchRequest;
import com.bookflow.library.author.dto.AuthorRequest;
import com.bookflow.library.author.dto.AuthorResponse;
import com.bookflow.library.author.entity.Author;
import com.bookflow.library.author.repository.AuthorRepository;
import com.bookflow.library.book.repository.BookRepository;
import com.bookflow.library.common.CatalogCacheInvalidator;
import com.bookflow.library.common.PageResponse;
import com.bookflow.library.config.RedisCacheConfig;
import com.bookflow.library.exception.BusinessRuleException;
import com.bookflow.library.exception.DuplicateResourceException;
import com.bookflow.library.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthorService {

    private final AuthorRepository authorRepository;
    private final BookRepository bookRepository;
    private final AuthorMapper authorMapper;
    private final CatalogCacheInvalidator cacheInvalidator;

    @Transactional
    public AuthorResponse create(AuthorRequest request) {
        ensureNoDuplicate(request.firstName(), request.lastName(), request.birthDate(), null);

        Author author = Author.builder()
                .firstName(request.firstName())
                .lastName(request.lastName())
                .biography(normalizeOptional(request.biography()))
                .birthDate(request.birthDate())
                .build();

        Author saved = authorRepository.save(author);
        cacheInvalidator.evictAuthorAndDependentBooks(saved.getId());
        log.info("Created author id={}", saved.getId());
        return authorMapper.toResponse(saved);
    }

    @Transactional(readOnly = true)
    @Cacheable(
            cacheNames = RedisCacheConfig.CACHE_AUTHOR_LIST,
            key = "T(com.bookflow.library.common.CacheKeyBuilder).listKey(#search, #pageable)"
    )
    public PageResponse<AuthorResponse> list(String search, Pageable pageable) {
        Page<Author> rawPage = (search == null || search.isBlank())
                ? authorRepository.findAll(pageable)
                : authorRepository.searchByName("%" + search.trim().toLowerCase(Locale.ROOT) + "%", pageable);
        return PageResponse.from(rawPage.map(authorMapper::toResponse));
    }

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = RedisCacheConfig.CACHE_AUTHORS, key = "#id.toString()")
    public AuthorResponse getById(UUID id) {
        return authorMapper.toResponse(findEntityOrThrow(id));
    }

    @Transactional
    public AuthorResponse replace(UUID id, AuthorRequest request) {
        Author author = findEntityOrThrow(id);
        ensureNoDuplicate(request.firstName(), request.lastName(), request.birthDate(), id);

        author.setFirstName(request.firstName());
        author.setLastName(request.lastName());
        author.setBiography(normalizeOptional(request.biography()));
        author.setBirthDate(request.birthDate());

        Author saved = authorRepository.save(author);
        cacheInvalidator.evictAuthorAndDependentBooks(id);
        return authorMapper.toResponse(saved);
    }

    @Transactional
    public AuthorResponse patch(UUID id, AuthorPatchRequest request) {
        Author author = findEntityOrThrow(id);

        String nextFirstName = author.getFirstName();
        if (request.firstName() != null) {
            String trimmed = request.firstName().trim();
            if (trimmed.isEmpty()) {
                throw new BusinessRuleException("First name must not be blank");
            }
            nextFirstName = trimmed;
        }

        String nextLastName = author.getLastName();
        if (request.lastName() != null) {
            String trimmed = request.lastName().trim();
            if (trimmed.isEmpty()) {
                throw new BusinessRuleException("Last name must not be blank");
            }
            nextLastName = trimmed;
        }

        LocalDate nextBirthDate = request.birthDate() != null ? request.birthDate() : author.getBirthDate();
        ensureNoDuplicate(nextFirstName, nextLastName, nextBirthDate, id);

        author.setFirstName(nextFirstName);
        author.setLastName(nextLastName);
        author.setBirthDate(nextBirthDate);
        if (request.biography() != null) {
            author.setBiography(normalizeOptional(request.biography()));
        }

        Author saved = authorRepository.save(author);
        cacheInvalidator.evictAuthorAndDependentBooks(id);
        return authorMapper.toResponse(saved);
    }

    @Transactional
    public void delete(UUID id) {
        Author author = findEntityOrThrow(id);
        if (bookRepository.existsByAuthorId(id)) {
            throw new BusinessRuleException("Cannot delete author while books reference this author");
        }
        authorRepository.delete(author);
        cacheInvalidator.evictAuthorAndDependentBooks(id);
        log.info("Deleted author id={}", id);
    }

    public Author findEntityOrThrow(UUID id) {
        return authorRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Author not found with id: " + id));
    }

    private void ensureNoDuplicate(String firstName, String lastName, LocalDate birthDate, UUID excludeId) {
        boolean duplicate;
        if (birthDate == null) {
            duplicate = (excludeId == null)
                    ? authorRepository.existsByFirstNameIgnoreCaseAndLastNameIgnoreCaseAndBirthDateIsNull(firstName, lastName)
                    : authorRepository.existsByFirstNameIgnoreCaseAndLastNameIgnoreCaseAndBirthDateIsNullAndIdNot(firstName, lastName, excludeId);
        } else {
            duplicate = (excludeId == null)
                    ? authorRepository.existsByFirstNameIgnoreCaseAndLastNameIgnoreCaseAndBirthDate(firstName, lastName, birthDate)
                    : authorRepository.existsByFirstNameIgnoreCaseAndLastNameIgnoreCaseAndBirthDateAndIdNot(firstName, lastName, birthDate, excludeId);
        }
        if (duplicate) {
            throw new DuplicateResourceException("An author with the same name and birth date already exists");
        }
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
