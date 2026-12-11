package com.example.specification.stats;

/** How a statistics timeline is sliced; see {@link BucketPlan}. */
public enum StatsView {
    /** One bucket per calendar year, from the first year with data to the current year. */
    ALL_TIME,
    /** One bucket per month of the current year. */
    YEAR,
    /** One bucket per week of the current month (days 1-7, 8-14, 15-21, 22-28, 29-end). */
    MONTH,
    /** One bucket per three-hour slot of the current day. */
    TODAY
}
