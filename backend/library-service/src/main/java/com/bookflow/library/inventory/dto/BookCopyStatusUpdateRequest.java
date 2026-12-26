package com.bookflow.library.inventory.dto;

import com.bookflow.library.inventory.entity.BookCopyStatus;
import jakarta.validation.constraints.NotNull;

public record BookCopyStatusUpdateRequest(
        @NotNull(message = "Status is required")
        BookCopyStatus status
) {
}
