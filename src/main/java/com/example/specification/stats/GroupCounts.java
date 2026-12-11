package com.example.specification.stats;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Row counts per group key (e.g. per status) within one time range.
 * Immutable; keeps the insertion order of the keys.
 */
public record GroupCounts<K>(Map<K, Long> counts) {

    public GroupCounts {
        counts = Collections.unmodifiableMap(new LinkedHashMap<>(counts));
    }

    /** Every given key with a count of zero. */
    public static <K> GroupCounts<K> zeroed(Collection<K> keys) {
        Map<K, Long> counts = new LinkedHashMap<>();
        keys.forEach(key -> counts.put(key, 0L));
        return new GroupCounts<>(counts);
    }

    /** The count for a key; zero when the key is absent. */
    public long of(K key) {
        return counts.getOrDefault(key, 0L);
    }

    public long total() {
        return counts.values().stream().mapToLong(Long::longValue).sum();
    }

    /** Re-keys the counts (e.g. entity enum to domain enum); keys mapping to the same value are summed. */
    public <R> GroupCounts<R> mapKeys(Function<? super K, ? extends R> mapper) {
        Map<R, Long> mapped = new LinkedHashMap<>();
        counts.forEach((key, count) -> mapped.merge(mapper.apply(key), count, Long::sum));
        return new GroupCounts<>(mapped);
    }
}
