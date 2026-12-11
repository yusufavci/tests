package com.example.specification.stats;

import java.util.function.Function;

/** The group counts of one labelled bucket of a {@link Timeline}. */
public record BucketCounts<K>(String label, GroupCounts<K> counts) {

    public long total() {
        return counts.total();
    }

    public <R> BucketCounts<R> mapKeys(Function<? super K, ? extends R> mapper) {
        return new BucketCounts<>(label, counts.mapKeys(mapper));
    }
}
