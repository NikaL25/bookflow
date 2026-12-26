package com.bookflow.library.category.dto;

import jakarta.validation.constraints.Size;

public record CategoryPatchRequest(
        @Size(min = 1, max = 100, message = "Category name must be between 1 and 100 characters")
        String name,

        @Size(max = 2000, message = "Description must not exceed 2000 characters")
        String description
) {
}
