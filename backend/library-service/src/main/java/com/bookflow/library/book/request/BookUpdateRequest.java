package com.bookflow.library.book.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record BookUpdateRequest(
        @Size(min = 10, max = 20, message = "ISBN must be between 10 and 20 characters")
        @Pattern(
                regexp = "^(?:97[89][-\\s]?)?[0-9][-\\s0-9]{8,15}[0-9Xx]$",
                message = "ISBN must be a valid ISBN-10 or ISBN-13 format"
        )
        String isbn,

        @Size(min = 1, max = 255, message = "Title must be between 1 and 255 characters")
        String title,

        @Size(max = 5000, message = "Description must not exceed 5000 characters")
        String description,

        @Size(max = 150, message = "Publisher must not exceed 150 characters")
        String publisher,

        @Min(value = 1450, message = "Publication year must be >= 1450")
        @Max(value = 2100, message = "Publication year must be <= 2100")
        Integer publicationYear,

        UUID authorId,
        UUID categoryId
) {
    public BookUpdateRequest {
        if (isbn != null) isbn = isbn.trim().toUpperCase();
        if (title != null) title = title.trim();
        if (description != null) description = description.trim();
        if (publisher != null) publisher = publisher.trim();
    }
}
