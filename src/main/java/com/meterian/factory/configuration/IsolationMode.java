package com.meterian.factory.configuration;

import java.util.Locale;

public enum IsolationMode {
    SAME_USER,
    CONTAINER;

    /** The value of isolation.mode in worker.yaml. */
    public String configurationValue() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
