package com.meterian.factory.workflow;

import com.meterian.factory.definition.Condition;
import com.meterian.factory.definition.DefinitionLookup;
import com.meterian.factory.definition.StateDefinition;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.state.IssueRecord;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The facts of the definition of an issue that the status comment and the card show. */
public final class IssueDefinitionFacts {

    private final DefinitionLookup definitions;

    public IssueDefinitionFacts(DefinitionLookup definitions) {
        this.definitions = definitions;
    }

    /**
     * The limit of each state with a limit, by state name, in the order of the workflow. A definition that does
     * not load gives no limit: the note of the record tells why.
     */
    public Map<String, Integer> limitsOf(IssueRecord record) {
        Map<String, Integer> limits = new LinkedHashMap<>();
        try {
            for (StateDefinition state : definitions.definitionOf(record).workflow().states().values()) {
                state.limit().ifPresent(limit -> limits.put(state.name(), limit.entries()));
            }
        } catch (IllegalStateException exception) {
            return Map.of();
        }
        return limits;
    }

    /**
     * The names of the reviews of the state with the action reviews, in the order of the definition. Empty when the
     * workflow has no such state, or when the definition does not load.
     */
    public List<String> reviewNamesOf(IssueRecord record) {
        try {
            return definitions.definitionOf(record).workflow().findStateWithAction(ActionType.REVIEWS)
                    .flatMap(StateDefinition::action)
                    .map(action -> List.copyOf(action.promptPaths().keySet()))
                    .orElse(List.of());
        } catch (IllegalStateException exception) {
            return List.of();
        }
    }

    /** False when the definition does not load. */
    public boolean isInBlockTarget(IssueRecord record) {
        try {
            return record.state().equals(definitions.definitionOf(record).workflow().onAnyState().block());
        } catch (IllegalStateException exception) {
            return false;
        }
    }

    /** The stop of the work. Empty when the state works. The record gives the values that the definition does not have. */
    public Optional<WorkStop> findStop(IssueRecord record) {
        Map<String, StateDefinition> states = findStates(record);
        Condition condition = Optional.ofNullable(states.get(record.state()))
                .filter(StateDefinition::waitsForYou)
                .map(StateDefinition::condition)
                .orElseGet(() -> readCondition(record));
        if (condition == Condition.WORKING) {
            return Optional.empty();
        }
        String workState = record.previousState().orElse(record.state());
        String stage = Optional.ofNullable(states.get(workState)).map(StateDefinition::stage).orElse(record.stage());
        return Optional.of(new WorkStop(condition, workState, stage));
    }

    /** Empty when the definition does not load. */
    private Map<String, StateDefinition> findStates(IssueRecord record) {
        try {
            return definitions.definitionOf(record).workflow().states();
        } catch (IllegalStateException exception) {
            return Map.of();
        }
    }

    private static Condition readCondition(IssueRecord record) {
        Condition conditionWithoutAction = record.stage().equals(Condition.BLOCKED.stage())
                ? Condition.BLOCKED : Condition.WAITING;
        return record.action().map(Condition::ofAction).orElse(conditionWithoutAction);
    }
}
