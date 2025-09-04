package com.metopsis.api.job;

import lombok.NonNull;

/**
 * A priority for jobs that determines their scheduling order.
 * Implementations must provide a stable integer value where higher values typically represent higher priority.
 */
public interface JobPriority {
    
    /**
     * Returns the scalar priority value used for ordering.
     * The interpretation of this value is implementation-specific but must be consistent.
     *
     * @return the priority value
     */
    int getValue();

    /**
     * Returns the sorting order for this priority.
     * By default, it is set to DESCENDING, meaning higher values indicate higher priority.
     *
     * @return the sorting order
     */
    default Sorting getSorting() {
        return Sorting.DESCENDING;
    }

    /**
     * Compares this job priority with another.
     * The comparison is based on the priority value and the sorting order.
     *
     * @param other the other job priority to compare with
     * @return a negative integer, zero, or a positive integer as this priority is less than, equal to, or greater than the specified priority
     */
    default int compareTo(@NonNull JobPriority other) {
        if (this.getSorting() == Sorting.DESCENDING) {
            return Integer.compare(other.getValue(), this.getValue());
        } else {
            return Integer.compare(this.getValue(), other.getValue());
        }
    }

    /**
     * Defines the sorting order for job priorities.
     * ASCENDING means lower values are higher priority, while DESCENDING means higher values are higher priority.
     */
    enum Sorting {
        ASCENDING,
        DESCENDING
    }

}