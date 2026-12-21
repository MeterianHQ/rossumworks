package com.meterian.factory.events;

import java.util.Arrays;
import java.util.Optional;

/** The types of the log events that the console of the board shows. The header of the board shows the cost. */
public enum ConsoleLineType {
    WORKER("worker"),
    MOVE("move"),
    ACTION_END("action-end"),
    PULL_REQUEST("pr"),
    BLOCKED("blocked"),
    QUESTION("question"),
    WAIT("wait");

    private final String fieldValue;

    ConsoleLineType(String fieldValue) {
        this.fieldValue = fieldValue;
    }

    static Optional<ConsoleLineType> find(String fieldValue) {
        return Arrays.stream(values()).filter(type -> type.fieldValue.equals(fieldValue)).findFirst();
    }
}
