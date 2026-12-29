package com.meterian.factory.web;

import com.meterian.factory.definition.Condition;
import java.util.Locale;

/** The words and the style of the badge of a stopped card. Only the board knows them. */
final class ConditionBadge {

    private ConditionBadge() {
    }

    static String describe(Condition condition) {
        return switch (condition) {
            case WORKING -> "Working";
            case WAITING -> "Waits for you";
            case LIVE -> "Live";
            case BLOCKED -> "Blocked";
        };
    }

    /** For example "2 wait for you". */
    static String describeTotal(Condition condition, long total) {
        return total + switch (condition) {
            case WORKING -> " working";
            case WAITING -> total == 1 ? " waits for you" : " wait for you";
            case LIVE -> " live";
            case BLOCKED -> " blocked";
        };
    }

    static String findStyleClass(Condition condition) {
        return "stop-" + condition.name().toLowerCase(Locale.ROOT);
    }
}
