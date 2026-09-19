package com.virtue.people.domain.person;

/**
 * The only lifecycle any record in this service has.
 *
 * <p>One vocabulary across people, profiles, job titles and fields, so a status
 * never means something different depending on which table it sits on. There is
 * no DELETED member and no delete path: nothing here is ever destroyed
 * (Constitution VII, spec FR-007).
 */
public enum ActivationStatus {
    ACTIVE,
    INACTIVE
}
