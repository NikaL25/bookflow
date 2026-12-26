package com.bookflow.library.inventory.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record BookCopyCreateRequest(
        @NotBlank(message = "Inventory code is required")
        @Size(min = 2, max = 64, message = "Inventory code must be between 2 and 64 characters")
        @Pattern(
                regexp = "^[A-Za-z0-9._-]+$",
                message = "Inventory code may only contain letters, digits, dots, underscores, and hyphens"
        )
        String inventoryCode
) {
    public BookCopyCreateRequest {
        if (inventoryCode != null) {
            inventoryCode = inventoryCode.trim().toUpperCase();
        }
    }
}
