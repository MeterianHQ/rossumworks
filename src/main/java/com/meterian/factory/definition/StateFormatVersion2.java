package com.meterian.factory.definition;

import com.meterian.factory.state.ActionType;
import java.util.Optional;
import java.util.Set;

/** Version 2: a state that works has the key stage, and each other state has the key condition. */
final class StateFormatVersion2 implements StateFormat {

    private static final String STAGE = "stage";
    private static final String CONDITION = "condition";

    @Override
    public Set<String> placeKeys() {
        return Set.of(STAGE, CONDITION);
    }

    @Override
    public StatePlace readPlace(String stateName, DefinitionNode state, Optional<ActionType> action,
            String blockTarget) throws DefinitionException {
        Optional<String> stage = state.findText(STAGE);
        Optional<String> condition = state.findText(CONDITION);
        if (stage.isPresent() && condition.isPresent()) {
            throw DefinitionNode.createFailure("the state " + stateName
                    + " has a stage and a condition; a state has only one of them");
        }
        if (condition.isPresent()) {
            return createPlace(stateName, condition.get());
        }
        String stageName = stage.orElseThrow(() -> DefinitionNode.createFailure("the state " + stateName
                + " has no stage and no condition"));
        StageNames.verify(stateName, STAGE, stageName);
        return new StatePlace(stageName, Condition.WORKING);
    }

    private static StatePlace createPlace(String stateName, String conditionName) throws DefinitionException {
        Condition condition = Condition.findByYamlName(conditionName)
                .orElseThrow(() -> DefinitionNode.createFailure("the state " + stateName
                        + " has the unknown condition " + conditionName
                        + "; a condition is waiting, live, or blocked"));
        return new StatePlace(condition.stage(), condition);
    }
}
