package com.bookflow.library.common;

import org.springframework.data.domain.Page;

import java.util.ArrayList;
import java.util.List;

public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last
) {
    public PageResponse {
        content = (content == null) ? new ArrayList<>() : new ArrayList<>(content);
    }

    public static <T> PageResponse<T> from(Page<T> springPage) {
        return new PageResponse<>(
                new ArrayList<>(springPage.getContent()),
                springPage.getNumber(),
                springPage.getSize(),
                springPage.getTotalElements(),
                springPage.getTotalPages(),
                springPage.isFirst(),
                springPage.isLast()
        );
    }
}
