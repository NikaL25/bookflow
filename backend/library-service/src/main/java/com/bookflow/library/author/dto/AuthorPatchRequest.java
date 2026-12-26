package com.bookflow.library.author.dto;

import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record AuthorPatchRequest(
        @Size(min = 1, max = 100, message = "First name must be between 1 and 100 characters")
        String firstName,

        @Size(min = 1, max = 100, message = "Last name must be between 1 and 100 characters")
        String lastName,

        @Size(max = 5000, message = "Biography must not exceed 5000 characters")
        String biography,

        @Past(message = "Birth date must be in the past")
        LocalDate birthDate
) {
}
