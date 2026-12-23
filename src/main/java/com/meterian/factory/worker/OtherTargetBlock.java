package com.meterian.factory.worker;

import com.meterian.factory.agent.LiveSessions;
import com.meterian.factory.definition.DefinitionSource;
import com.meterian.factory.definition.DefinitionVersion;
import com.meterian.factory.definition.WorkflowDefinition;
import com.meterian.factory.github.GitHubClient;
import com.meterian.factory.github.Issue;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.workflow.IssueDefinitionFacts;
import com.meterian.factory.workflow.OnAnyStateMoves;
import com.meterian.factory.workflow.StatusPublisher;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.util.Optional;

/**
 * Blocks an issue that started for another target branch, for example before a person moved it into a feature. Its
 * branch and its pull request are for the other target branch, so only Start again continues the issue.
 */
final class OtherTargetBlock {

    private static final String NOTE_START = "This issue started for another target branch.";

    private final Optional<FeatureTarget> feature;
    private final GitHubClient gitHub;
    private final StatusPublisher statusPublisher;
    private final DefinitionSource definitions;
    private final IssueDefinitionFacts facts;
    private final OnAnyStateMoves onAnyStateMoves;
    private final WorkerMove workerMove;
    private final PhaseStopper phaseStopper;
    private final LiveSessions liveSessions;

    /** @param feature the work of this factory; empty for a normal factory */
    OtherTargetBlock(Optional<FeatureTarget> feature, GitHubClient gitHub, StatusPublisher statusPublisher,
                     DefinitionSource definitions, OnAnyStateMoves onAnyStateMoves, WorkerMove workerMove,
                     PhaseStopper phaseStopper, LiveSessions liveSessions) {
        this.feature = feature;
        this.gitHub = gitHub;
        this.statusPublisher = statusPublisher;
        this.definitions = definitions;
        this.facts = new IssueDefinitionFacts(definitions);
        this.onAnyStateMoves = onAnyStateMoves;
        this.workerMove = workerMove;
        this.phaseStopper = phaseStopper;
        this.liveSessions = liveSessions;
    }

    /**
     * Gives the record of an issue that must not start. Empty when the normal work continues: the target is the
     * same, or the change is merged already. Without a current definition version, the record stays as it is, and a
     * later poll tries again.
     */
    Optional<IssueRecord> blockIfNeeded(Issue issue, IssueRecord record) {
        if (record.feature().equals(feature) || isInTheFinishState(record)) {
            return Optional.empty();
        }
        Optional<DefinitionVersion> currentVersion = definitions.current();
        if (currentVersion.filter(version -> isBlockedAlready(record, version)).isPresent()) {
            return Optional.of(record);
        }
        if (isMergedOnGitHub(record)) {
            return Optional.empty();
        }
        return Optional.of(currentVersion.map(version -> block(issue, record, version)).orElse(record));
    }

    /** Without a current definition version, a record can have no block and thus no note that tells the reason. */
    static boolean hasTheNoteOfTheBlock(IssueRecord record) {
        return record.newestNote().filter(note -> note.startsWith(NOTE_START)).isPresent();
    }

    /** A continue request needs a new block, which removes the request. */
    private boolean isBlockedAlready(IssueRecord record, DefinitionVersion currentVersion) {
        return facts.isInBlockTarget(record)
                && record.newestNote().equals(Optional.of(describeBlock(record.issueNumber(), currentVersion)))
                && !liveSessions.isContinueRequested(record.issueNumber());
    }

    /** The continue request goes away only after the record is on GitHub: a failure keeps it for the next poll. */
    private IssueRecord block(Issue issue, IssueRecord record, DefinitionVersion currentVersion) {
        String note = describeBlock(issue.number(), currentVersion);
        phaseStopper.closeLiveSession(issue.number());
        IssueRecord noted = record.withoutLive().withoutNotesStartingWith(NOTE_START).withNewestNote(note);
        IssueRecord blocked = moveToBlockTarget(noted, note, currentVersion);
        IssueRecord published = statusPublisher.publish(issue, record, blocked);
        liveSessions.clearContinueRequest(issue.number());
        return published;
    }

    /**
     * A record whose definition does not load gets the current version, so that Start again is possible. The current
     * version can miss the state of this record, so the move does not read that state.
     */
    private IssueRecord moveToBlockTarget(IssueRecord record, String note, DefinitionVersion currentVersion) {
        if (isDefinitionLoaded(record)) {
            return onAnyStateMoves.moveToBlockTarget(record, note);
        }
        WorkflowDefinition workflow = currentVersion.definition().workflow();
        return workerMove.moveTo(workflow, record.withDefinitionVersion(currentVersion.identifier()),
                workflow.state(workflow.onAnyState().block()));
    }

    private boolean isDefinitionLoaded(IssueRecord record) {
        try {
            definitions.definitionOf(record);
            return true;
        } catch (IllegalStateException exception) {
            return false;
        }
    }

    private boolean isMergedOnGitHub(IssueRecord record) {
        return record.pullRequestNumber().map(gitHub::isMerged).orElse(false);
    }

    private static boolean isInTheFinishState(IssueRecord record) {
        return record.action().equals(Optional.of(ActionType.FINISH));
    }

    private static String describeBlock(int issueNumber, DefinitionVersion currentVersion) {
        return NOTE_START + " To start it again for `" + currentVersion.definition().mergeTargetBranch()
                + "`, delete the branch `" + WorkspaceLayout.branch(issueNumber)
                + "` on GitHub, and then add the label `" + StartAgainRequests.START_AGAIN_LABEL + "`.";
    }
}
