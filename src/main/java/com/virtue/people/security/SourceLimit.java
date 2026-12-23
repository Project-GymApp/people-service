package com.virtue.people.security;

import java.time.Duration;
import java.util.OptionalLong;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

final class SourceLimit {

    private static final long WINDOW = Duration.ofHours(1).toMillis();
    private static final int SWEEP_AT = 10_000;

    private record Window(long start, int count) {
    }

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final int limit;
    private final LongSupplier now;

    SourceLimit(int limit, LongSupplier now) {
        this.limit = limit;
        this.now = now;
    }

    OptionalLong retryAfterSeconds(String source) {
        long time = now.getAsLong();
        if (windows.size() >= SWEEP_AT) {
            windows.values().removeIf(w -> time - w.start() >= WINDOW);
        }
        Window window = windows.compute(source, (key, w) -> w == null || time - w.start() >= WINDOW
                ? new Window(time, 1) : new Window(w.start(), w.count() + 1));
        return window.count() <= limit ? OptionalLong.empty()
                : OptionalLong.of(Math.max(1, (window.start() + WINDOW - time + 999) / 1000));
    }
}
