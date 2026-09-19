package com.virtue.people.domain.field;

/**
 * The data types a gym-defined field may have.
 *
 * <p>Fixed and small on purpose (research R-007). It is what makes a recorded
 * value checkable at all, and it covers every example the Virtue document gives.
 * Adding one is a product decision, not a configuration change, because every
 * consumer of these values has to know how to render it.
 */
public enum FieldType {
    TEXT,
    NUMBER,
    DATE,
    BOOLEAN,
    SINGLE_CHOICE
}
