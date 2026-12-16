package com.virtue.people.events;

/** {@code SYSTEM} covers operator work and scheduled jobs, which have no staff actor. */
public enum ActorType {
    STAFF,
    SYSTEM,
    /** A client acting on their own record (013 FR-028); the client is the event's subject. */
    CLIENT
}
