package com.finance.mvp.common;

import java.time.Instant;
import java.util.List;

public record PageResponse<T>(
    List<T> items,
    Instant serverTime,
    boolean hasMore
) {
}
