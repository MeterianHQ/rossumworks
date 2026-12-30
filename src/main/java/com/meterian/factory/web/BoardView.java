package com.meterian.factory.web;

import java.util.Arrays;
import java.util.Optional;

/** A view of the board: how the page shows the issues. The engine and the labels do not change. */
public enum BoardView {
    /** The default. A stopped card stays in the column of its stage, with a badge. */
    STAGES("stages", "Stages"),
    /** The columns Waits for you and Blocked come before the last stage, as in version 1. */
    CLASSIC("classic", "Classic"),
    /** Each issue is a robot on a conveyor belt, which goes through one room for each stage. */
    FACTORY_FLOOR("factory-floor", "Factory floor");

    private final String value;
    private final String displayName;

    BoardView(String value, String displayName) {
        this.value = value;
        this.displayName = displayName;
    }

    /** The value in the parameter view of the address, in the cookie, and in the form. */
    public String value() {
        return value;
    }

    String displayName() {
        return displayName;
    }

    /** Empty for a value that is not a view. */
    static Optional<BoardView> find(String value) {
        return Arrays.stream(values()).filter(view -> view.value.equals(value)).findFirst();
    }
}
