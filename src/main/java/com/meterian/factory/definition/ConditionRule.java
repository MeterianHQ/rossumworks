package com.meterian.factory.definition;

import com.meterian.factory.state.ActionType;
import java.util.Optional;

/** The condition that belongs to the action of a state. Version 1 has no conditions, and version 2 must obey the rule. */
final class ConditionRule {

    private ConditionRule() {
    }

    static Condition findCondition(String stateName, Optional<ActionType> action, String blockTarget) {
        if (stateName.equals(blockTarget)) {
            return Condition.BLOCKED;
        }
        if (action.equals(Optional.of(ActionType.CONVERSATION))) {
            return Condition.LIVE;
        }
        return action.map(ActionType::waitsForYou).orElse(true) ? Condition.WAITING : Condition.WORKING;
    }

    static void verify(WorkflowDefinition workflow) throws DefinitionException {
        for (StateDefinition state : workflow.states().values()) {
            Condition required = findCondition(state.name(), state.actionType(), workflow.onAnyState().block());
            if (state.condition() != required) {
                throw createFailure(state.name(), required);
            }
        }
    }

    private static DefinitionException createFailure(String stateName, Condition required) {
        return DefinitionNode.createFailure(required == Condition.WORKING
                ? "the state " + stateName + " has an action that works, so it needs a stage and no condition"
                : "the state " + stateName + " needs the condition " + required.yamlName());
    }
}
