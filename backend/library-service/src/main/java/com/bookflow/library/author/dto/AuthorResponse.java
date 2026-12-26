package com.bookflow.library.author.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public record AuthorResponse(
        UUID id,
        String firstName,
        String lastName,
        String biography,
        LocalDate birthDate,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
