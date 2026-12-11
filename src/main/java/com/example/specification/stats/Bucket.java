package com.example.specification.stats;

/** A labelled slice of a timeline. */
public record Bucket(String label, TimeRange range) {
}
