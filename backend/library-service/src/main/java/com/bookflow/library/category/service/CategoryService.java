package com.bookflow.library.category.service;

import com.bookflow.library.book.repository.BookRepository;
import com.bookflow.library.category.dto.CategoryMapper;
import com.bookflow.library.category.dto.CategoryPatchRequest;
import com.bookflow.library.category.dto.CategoryRequest;
import com.bookflow.library.category.dto.CategoryResponse;
import com.bookflow.library.category.entity.Category;
import com.bookflow.library.category.repository.CategoryRepository;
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

import java.util.Locale;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final BookRepository bookRepository;
    private final CategoryMapper categoryMapper;
    private final CatalogCacheInvalidator cacheInvalidator;

    @Transactional
    public CategoryResponse create(CategoryRequest request) {
        if (categoryRepository.existsByNameIgnoreCase(request.name())) {
            throw new DuplicateResourceException("Category already exists with name: " + request.name());
        }

        Category category = Category.builder()
                .name(request.name())
                .description(normalizeOptional(request.description()))
                .build();

        Category saved = categoryRepository.save(category);
        cacheInvalidator.evictCategoryAndDependentBooks(saved.getId());
        log.info("Created category id={} name={}", saved.getId(), saved.getName());
        return categoryMapper.toResponse(saved);
    }

    @Transactional(readOnly = true)
    @Cacheable(
            cacheNames = RedisCacheConfig.CACHE_CATEGORY_LIST,
            key = "T(com.bookflow.library.common.CacheKeyBuilder).listKey(#search, #pageable)"
    )
    public PageResponse<CategoryResponse> list(String search, Pageable pageable) {
        Page<Category> rawPage = (search == null || search.isBlank())
                ? categoryRepository.findAll(pageable)
                : categoryRepository.search("%" + search.trim().toLowerCase(Locale.ROOT) + "%", pageable);
        return PageResponse.from(rawPage.map(categoryMapper::toResponse));
    }

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = RedisCacheConfig.CACHE_CATEGORIES, key = "#id.toString()")
    public CategoryResponse getById(UUID id) {
        return categoryMapper.toResponse(findEntityOrThrow(id));
    }

    @Transactional
    public CategoryResponse replace(UUID id, CategoryRequest request) {
        Category category = findEntityOrThrow(id);
        if (categoryRepository.existsByNameIgnoreCaseAndIdNot(request.name(), id)) {
            throw new DuplicateResourceException("Category already exists with name: " + request.name());
        }

        category.setName(request.name());
        category.setDescription(normalizeOptional(request.description()));
        Category saved = categoryRepository.save(category);
        cacheInvalidator.evictCategoryAndDependentBooks(id);
        return categoryMapper.toResponse(saved);
    }

    @Transactional
    public CategoryResponse patch(UUID id, CategoryPatchRequest request) {
        Category category = findEntityOrThrow(id);
        if (request.name() != null) {
            String trimmed = request.name().trim();
            if (trimmed.isEmpty()) {
                throw new BusinessRuleException("Category name must not be blank");
            }
            if (categoryRepository.existsByNameIgnoreCaseAndIdNot(trimmed, id)) {
                throw new DuplicateResourceException("Category already exists with name: " + trimmed);
            }
            category.setName(trimmed);
        }
        if (request.description() != null) {
            category.setDescription(normalizeOptional(request.description()));
        }
        Category saved = categoryRepository.save(category);
        cacheInvalidator.evictCategoryAndDependentBooks(id);
        return categoryMapper.toResponse(saved);
    }

    @Transactional
    public void delete(UUID id) {
        Category category = findEntityOrThrow(id);
        if (bookRepository.existsByCategoryId(id)) {
            throw new BusinessRuleException("Cannot delete category while books reference this category");
        }
        categoryRepository.delete(category);
        cacheInvalidator.evictCategoryAndDependentBooks(id);
        log.info("Deleted category id={}", id);
    }

    public Category findEntityOrThrow(UUID id) {
        return categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found with id: " + id));
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
