package com.meterian.factory.web;

import com.meterian.factory.board.FactoryState;
import java.util.Locale;

/**
 * The text and the color class of the state of the factory.
 *
 * @param label     the text of the state, for example "Polling"
 * @param className the end of the class name, for example "polling" for the class state-polling
 */
record FactoryStateText(String label, String className) {

    /** A running factory without an issue in work only polls GitHub for new issues. */
    static FactoryStateText describe(FactoryState state, int issuesInWork) {
        if (state == FactoryState.RUNNING && issuesInWork == 0) {
            return new FactoryStateText("Polling", "polling");
        }
        return new FactoryStateText(state.displayName(), state.name().toLowerCase(Locale.ROOT));
    }
}
