package com.dimitrimonteiro.disbursement.common;

import java.util.List;
import org.springframework.data.domain.Page;

/** Stable page envelope; Spring's Page JSON shape is not a public contract. */
public record PageResponse<T>(
        List<T> content, int page, int size, long totalElements, int totalPages) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages());
    }
}
