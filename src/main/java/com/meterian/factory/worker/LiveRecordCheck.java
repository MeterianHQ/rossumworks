package com.meterian.factory.worker;

import com.meterian.factory.agent.LiveSessions;
import com.meterian.factory.github.Issue;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.state.LiveSession;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.workflow.StatusPublisher;
import java.util.Optional;

/** Reads the live session of a live record at a poll: the continue request and a session that ended. */
final class LiveRecordCheck {

    private static final String ENDED_NOTE = "The live conversation ended without /factory:continue."
            + " Add the label factory:enter to open a new one.";

    private static final System.Logger LOGGER = System.getLogger(Worker.class.getName());

    private final LiveSessions liveSessions;
    private final StatusPublisher statusPublisher;

    LiveRecordCheck(LiveSessions liveSessions, StatusPublisher statusPublisher) {
        this.liveSessions = liveSessions;
        this.statusPublisher = statusPublisher;
    }

    boolean isContinueRequested(IssueRecord record) {
        return liveSessions.isContinueRequested(record.issueNumber());
    }

    /** A record with a link whose session ended has no open session, also with a continue request. */
    boolean hasOpenSession(IssueRecord record) {
        boolean hasLink = record.live().flatMap(LiveSession::link).isPresent();
        return hasLink && isSessionOpen(record.issueNumber());
    }

    /**
     * Fail closed: when the worker cannot read the state of the session, the session stays open and keeps its slot.
     * The poll then continues for the other issues.
     */
    boolean isSessionOpen(int issueNumber) {
        try {
            return liveSessions.isOpen(issueNumber);
        } catch (RuntimeException exception) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "The worker cannot read the live session of the issue #{0}, so it keeps its slot: {1}",
                    issueNumber, exception.getMessage());
            return true;
        }
    }

    /**
     * The record without the link tells the owner to enter again. The issue still waits in the conversation
     * state.
     */
    IssueRecord forgetEndedSession(Issue issue, IssueRecord record) {
        if (!hasEndedSession(record)) {
            return record;
        }
        return statusPublisher.publish(issue, record, record.withoutLiveLink().withNote(ENDED_NOTE));
    }

    /** Only a record that waits in the conversation counts: a block closes the session on purpose. */
    private boolean hasEndedSession(IssueRecord record) {
        boolean hasLink = record.live().flatMap(LiveSession::link).isPresent();
        boolean waitsInTheConversation = record.action().equals(Optional.of(ActionType.CONVERSATION));
        return hasLink && waitsInTheConversation && !isContinueRequested(record)
                && !isSessionOpen(record.issueNumber());
    }
}
