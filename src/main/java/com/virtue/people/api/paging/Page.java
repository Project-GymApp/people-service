package com.virtue.people.api.paging;

import java.util.List;

public record Page<T>(List<T> items, String nextCursor) {

    public static <T> Page<T> of(List<T> items, String nextCursor) {
        return new Page<>(items, nextCursor);
    }

    public static <T> Page<T> last(List<T> items) {
        return new Page<>(items, null);
    }
}
