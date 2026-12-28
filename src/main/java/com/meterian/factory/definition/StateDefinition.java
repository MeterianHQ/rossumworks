package com.meterian.factory.definition;

import com.meterian.factory.state.ActionType;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** A state of the workflow: its stage, its condition, its action, its limit, and the next state for each event. */
public record StateDefinition(String name, String stage, Condition condition,
        Optional<ActionDefinition> action, Optional<LimitDefinition> limit, Map<String, Target> on) {

    public Optional<ActionType> actionType() {
        return action.map(ActionDefinition::type);
    }

    /** True when the factory does no work in the state: it waits for you, it is live, or it is blocked. */
    public boolean waitsForYou() {
        return condition != Condition.WORKING;
    }

    /** The events that the state can give: the events of its action, or continue without an action. */
    public Set<String> events() {
        return actionType().map(ActionType::events).orElse(ActionType.EVENTS_WITHOUT_ACTION);
    }
}
