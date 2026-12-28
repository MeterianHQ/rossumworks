package com.meterian.factory.workflow;

import com.meterian.factory.definition.DefinitionLookup;
import com.meterian.factory.definition.StateDefinition;
import com.meterian.factory.definition.WorkflowDefinition;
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

    /**
     * The stop of the work. Empty when the state works, when the definition does not load, or when the definition
     * does not have the states of the record.
     */
    public Optional<WorkStop> findStop(IssueRecord record) {
        WorkflowDefinition workflow;
        try {
            workflow = definitions.definitionOf(record).workflow();
        } catch (IllegalStateException exception) {
            return Optional.empty();
        }
        Optional<StateDefinition> workState = record.previousState().map(workflow.states()::get);
        return Optional.ofNullable(workflow.states().get(record.state()))
                .filter(StateDefinition::waitsForYou)
                .flatMap(state -> workState.map(
                        work -> new WorkStop(state.condition(), work.name(), work.stage())));
    }
}
