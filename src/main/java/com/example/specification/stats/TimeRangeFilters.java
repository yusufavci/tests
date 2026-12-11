package com.example.specification.stats;

import com.example.specification.FilterCriteria;
import com.example.specification.FilterGroup;
import com.example.specification.SearchOperator;

/** Time-range conditions expressed in the generic filter model. */
public final class TimeRangeFilters {

    private TimeRangeFilters() {
    }

    /** {@code field >= from AND field < to}. */
    public static FilterGroup halfOpen(String field, Object from, Object to) {
        return FilterGroup.and()
                .addCondition(FilterCriteria.of(field, SearchOperator.GREATER_THAN_OR_EQUAL, from))
                .addCondition(FilterCriteria.of(field, SearchOperator.LESS_THAN, to));
    }

    /** The half-open range combined (AND) with a client filter, which may be null or empty. */
    public static FilterGroup within(FilterGroup clientFilter, String field, Object from, Object to) {
        FilterGroup group = halfOpen(field, from, to);
        if (clientFilter != null && !clientFilter.isEmpty()) {
            group.addGroup(clientFilter);
        }
        return group;
    }
}
