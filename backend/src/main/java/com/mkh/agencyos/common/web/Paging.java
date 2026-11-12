package com.mkh.agencyos.common.web;

import com.mkh.agencyos.common.error.ApiException;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Builds a page request from query parameters. Sort fields are whitelisted per endpoint
 * (API name → entity property) so clients cannot sort on arbitrary columns. Max page size 100.
 */
public final class Paging {

    public static final int MAX_SIZE = 100;

    private Paging() { }

    public static Pageable of(Integer page, Integer size, String sort, Map<String, String> allowed, Sort fallback) {
        int p = page == null ? 0 : Math.max(0, page);
        int s = size == null ? 25 : Math.clamp(size, 1, MAX_SIZE);
        Sort order = fallback;
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            String property = allowed.get(parts[0]);
            if (property == null) throw ApiException.field("sort", "Sorting by '" + parts[0] + "' is not supported.");
            Sort.Direction dir = parts.length > 1 && parts[1].equalsIgnoreCase("desc") ? Sort.Direction.DESC : Sort.Direction.ASC;
            order = Sort.by(dir, property).and(fallback);
        }
        return PageRequest.of(p, s, order);
    }

    /** Page window for hand-written SQL: {@code [page, size, offset]} with the same limits as {@link #of}. */
    public static int[] window(Integer page, Integer size) {
        int p = page == null ? 0 : Math.max(0, page);
        int s = size == null ? 25 : Math.clamp(size, 1, MAX_SIZE);
        return new int[] { p, s, p * s };
    }

    /**
     * Whitelisted ORDER BY clause for hand-written SQL. {@code allowed} maps API names to SQL column
     * expressions written by us, never by the client; anything else is rejected.
     */
    public static String sqlOrder(String sort, Map<String, String> allowed, String fallback) {
        if (sort == null || sort.isBlank()) return fallback;
        String[] parts = sort.split(",");
        String column = allowed.get(parts[0]);
        if (column == null) throw ApiException.field("sort", "Sorting by '" + parts[0] + "' is not supported.");
        String dir = parts.length > 1 && parts[1].equalsIgnoreCase("desc") ? "DESC" : "ASC";
        return column + " " + dir + " NULLS LAST, " + fallback;
    }
}
