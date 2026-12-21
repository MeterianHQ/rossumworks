package com.meterian.factory.workflow;

import com.meterian.factory.definition.FactoryDefinition;
import com.meterian.factory.definition.OnAnyState;
import com.meterian.factory.definition.StateDefinition;
import com.meterian.factory.definition.Target;
import com.meterian.factory.definition.WorkflowDefinition;
import com.meterian.factory.environment.ResultFiles;
import com.meterian.factory.events.WorkerEvents;
import com.meterian.factory.prompt.Finding;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.state.PendingPrompt;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Moves an issue to the next state of its workflow, with the rules of the engine for each move (spec 6.6). Each
 * move writes an event, and a move to the block target also writes the reason of the block.
 */
final class MoveRunner {

    private static final String CONTINUE_EVENT = "continue";
    private static final String CONFLICT_EVENT = "conflict";

    private final MoveReport moveReport;
    private final ResultFiles resultFiles;

    MoveRunner(WorkerEvents events, ResultFiles resultFiles) {
        this.moveReport = new MoveReport(events);
        this.resultFiles = resultFiles;
    }

    /** Moves the issue by the on: entry of the event. The reason of the event becomes a note. */
    IssueRecord move(FactoryDefinition definition, ActionResult.Event event, Path worktree) {
        WorkflowDefinition workflow = definition.workflow();
        StateDefinition source = workflow.state(event.record().state());
        Target target = source.on().get(event.event());
        if (target == null) {
            throw new IllegalStateException("The state " + source.name() + " has no next state for the event "
                    + event.event() + ".");
        }
        IssueRecord noted = event.reason().map(event.record()::withNewestNote).orElse(event.record());
        boolean leavesTheBlockTarget = source.name().equals(workflow.onAnyState().block())
                && event.event().equals(CONTINUE_EVENT);
        IssueRecord counted = leavesTheBlockTarget ? noted.withoutEntries() : noted;
        return enter(workflow, counted, source, Optional.of(event), target, worktree);
    }

    /** Moves the issue without an event: a limit, a move of on-any-state, or a move of the worker. */
    IssueRecord moveTo(FactoryDefinition definition, IssueRecord record, Target target, Path worktree) {
        WorkflowDefinition workflow = definition.workflow();
        return enter(workflow, record, workflow.state(record.state()), Optional.empty(), target, worktree);
    }

    private IssueRecord enter(WorkflowDefinition workflow, IssueRecord record, StateDefinition source,
            Optional<ActionResult.Event> event, Target target, Path worktree) {
        StateDefinition destination = resolve(workflow, record, target);
        IssueRecord paused = markPausedEntry(record, source, event, destination);
        IssueRecord prompted = destination.actionType().equals(Optional.of(ActionType.CODING))
                ? markConflictEntry(workflow, choosePendingPrompt(workflow, paused, source, event, target, worktree),
                        source, event, target)
                : paused;
        IssueRecord moved = prompted.withMove(destination.name(), destination.actionType(), destination.column())
                .withoutFailedReviewRounds().withoutFailedForwardChecks();
        IssueRecord withPrevious = destination.waitsForYou() ? moved : moved.withPreviousState(destination.name());
        IssueRecord entered = isReturnFromConversation(source, event, destination)
                ? withPrevious.withAfterConversation() : withPrevious.withoutAfterConversation();
        reportMove(workflow, entered, source, event);
        return entered;
    }

    private void reportMove(WorkflowDefinition workflow, IssueRecord entered, StateDefinition source,
            Optional<ActionResult.Event> event) {
        if (event.isPresent()) {
            moveReport.writeMoveByEvent(workflow, event.get(), entered);
        } else {
            moveReport.writeMove(workflow, source.name(), entered);
        }
    }

    private static StateDefinition resolve(WorkflowDefinition workflow, IssueRecord record, Target target) {
        return switch (target) {
            case Target.ToState toState -> workflow.state(toState.name());
            case Target.ToPrevious toPrevious -> workflow.state(record.previousState().orElseThrow(
                    () -> new IllegalStateException("The issue has no previous state.")));
        };
    }

    /**
     * A return with continue from the block target or the enter target, and a return to previous from a state that
     * waits for you, keep the pending prompt. Each other entry gets a new pending prompt.
     */
    private IssueRecord choosePendingPrompt(WorkflowDefinition workflow, IssueRecord record,
            StateDefinition source, Optional<ActionResult.Event> event, Target target, Path worktree) {
        if (keepsThePendingPrompt(workflow.onAnyState(), source, target)) {
            return record;
        }
        Optional<ActionType> sourceType = source.actionType();
        if (sourceType.isPresent() && event.filter(found -> sourceType.get().carriesFindings(found.event())).isPresent()) {
            return withPendingFindings(record, PendingPrompt.FIX, event.get().findings(), worktree);
        }
        if (sourceType.equals(Optional.of(ActionType.PREPARE))) {
            return record.withPendingPrompt(PendingPrompt.IMPLEMENT);
        }
        List<Finding> findings = event.map(ActionResult.Event::findings).orElse(List.of());
        return withPendingFindings(record, PendingPrompt.RESUME, findings, worktree);
    }

    private static boolean keepsThePendingPrompt(OnAnyState onAnyState, StateDefinition source, Target target) {
        boolean isReturnWithContinue = source.name().equals(onAnyState.block())
                || source.name().equals(onAnyState.enter());
        return isReturnWithContinue || (source.waitsForYou() && target instanceof Target.ToPrevious);
    }

    /**
     * A conflict of the merge gate is not a failure of the agent, so its entry does not count against the limit. A
     * return that keeps the pending prompt is the same entry, so it keeps the mark too.
     */
    private static IssueRecord markConflictEntry(WorkflowDefinition workflow, IssueRecord record,
            StateDefinition source, Optional<ActionResult.Event> event, Target target) {
        if (keepsThePendingPrompt(workflow.onAnyState(), source, target)) {
            return record;
        }
        return record.withConflictEntry(isConflictOfTheMergeGate(source, event));
    }

    /**
     * A live conversation, after a question or an Enter, pauses the started action of the state that previous
     * names. The return with continue to this state continues the entry, so it keeps the mark. Each other move
     * removes it.
     */
    private static IssueRecord markPausedEntry(IssueRecord record, StateDefinition source,
            Optional<ActionResult.Event> event, StateDefinition destination) {
        if (destination.actionType().equals(Optional.of(ActionType.CONVERSATION))) {
            return record.withPausedEntry(record.actionStarted() && !source.waitsForYou());
        }
        boolean isReturnToThePausedState = isConversationContinue(source, event)
                && record.previousState().equals(Optional.of(destination.name()));
        return record.withPausedEntry(isReturnToThePausedState && record.pausedEntry());
    }

    private static boolean isConversationContinue(StateDefinition source, Optional<ActionResult.Event> event) {
        return source.actionType().equals(Optional.of(ActionType.CONVERSATION))
                && event.filter(found -> found.event().equals(CONTINUE_EVENT)).isPresent();
    }

    private static boolean isConflictOfTheMergeGate(StateDefinition source, Optional<ActionResult.Event> event) {
        return source.actionType().equals(Optional.of(ActionType.MERGE_GATE))
                && event.filter(found -> found.event().equals(CONFLICT_EVENT)).isPresent();
    }

    private IssueRecord withPendingFindings(IssueRecord record, PendingPrompt prompt, List<Finding> findings,
            Path worktree) {
        new FactoryFolder(resultFiles, worktree).writePendingFindings(findings);
        return record.withPendingPrompt(prompt);
    }

    /** Only the next coding action after the conversation gets the prompt continue. */
    private static boolean isReturnFromConversation(StateDefinition source, Optional<ActionResult.Event> event,
            StateDefinition destination) {
        return isConversationContinue(source, event)
                && destination.actionType().equals(Optional.of(ActionType.CODING));
    }
}
