package com.meterian.factory.events;

import java.util.List;

/** Gives each line to all the destinations, in their order. */
public final class EventLinesFanOut implements EventLines {

    private final List<EventLines> destinations;

    public EventLinesFanOut(List<EventLines> destinations) {
        this.destinations = List.copyOf(destinations);
    }

    /** The lock gives the lines of two threads to each destination in the same order. */
    @Override
    public synchronized void append(String line) {
        destinations.forEach(destination -> destination.append(line));
    }
}
