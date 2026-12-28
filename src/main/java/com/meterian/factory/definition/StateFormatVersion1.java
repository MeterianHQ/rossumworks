package com.meterian.factory.definition;

import com.meterian.factory.state.ActionType;
import java.util.Optional;
import java.util.Set;

/** Version 1: each state has the key column, which is the stage. The action gives the condition. */
final class StateFormatVersion1 implements StateFormat {

    private static final String COLUMN = "column";

    @Override
    public Set<String> placeKeys() {
        return Set.of(COLUMN);
    }

    @Override
    public StatePlace readPlace(String stateName, DefinitionNode state, Optional<ActionType> action,
            String blockTarget) throws DefinitionException {
        String column = state.findText(COLUMN)
                .orElseThrow(() -> DefinitionNode.createFailure("the state " + stateName + " has no column"));
        StageNames.verify(stateName, COLUMN, column);
        return new StatePlace(column, ConditionRule.findCondition(stateName, action, blockTarget));
    }
}
