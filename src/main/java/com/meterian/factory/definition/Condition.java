package com.meterian.factory.definition;

import com.meterian.factory.state.ActionType;
import java.util.Arrays;
import java.util.Optional;

/** Tells if the work on an issue can continue in a state of the workflow. */
public enum Condition {
    /** The factory does the work of the state. The YAML has no word for it. */
    WORKING("working", ""),
    /** The factory needs a decision of the owner. */
    WAITING("waiting", "waits-for-you"),
    /** The owner talks to the agent. */
    LIVE("live", "waits-for-you"),
    /** The work stopped until the owner continues it or starts it again. */
    BLOCKED("blocked", "blocked");

    private final String yamlName;
    private final String stage;

    Condition(String yamlName, String stage) {
        this.yamlName = yamlName;
        this.stage = stage;
    }

    public String yamlName() {
        return yamlName;
    }

    /** The stage of a state that has a condition in place of a stage. The status comment and the label show it. */
    public String stage() {
        return stage;
    }

    /** The condition of a state with this action. */
    public static Condition ofAction(ActionType action) {
        if (action == ActionType.CONVERSATION) {
            return LIVE;
        }
        return action.waitsForYou() ? WAITING : WORKING;
    }

    /** Finds a condition that a state can have in the YAML. */
    static Optional<Condition> findByYamlName(String name) {
        return Arrays.stream(values())
                .filter(condition -> condition != WORKING && condition.yamlName.equals(name))
                .findFirst();
    }
}
