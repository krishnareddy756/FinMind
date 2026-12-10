package com.finmind.common.web;

import java.util.List;

/**
 * Standardized pagination envelopes matching contracts/openapi/common-components.v1.yaml (A-NFR-03).
 */
public final class PaginationEnvelopes {

    private PaginationEnvelopes() {}

    public record CursorPageMeta(int limit, int returnedCount, String nextCursor, boolean hasMore) {}

    public record CursorPage<T>(List<T> items, CursorPageMeta page) {}

    public record OffsetPageMeta(int page, int size, long totalElements, int totalPages) {}

    public record OffsetPage<T>(List<T> items, OffsetPageMeta page) {}
}
