package com.meterian.factory.worker;

import com.meterian.factory.github.Issue;
import com.meterian.factory.github.IssueComment;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Keeps what a poll knows about the slots of the cards. The poll checks the cards one by one, so it knows the slot
 * of each card only at the end of the checks. A card that asks for a new slot, for example for an enter request,
 * waits for this end, and the poll then checks it again. Only the poll thread uses this class.
 */
final class PollSlotChecks {

    /**
     * An issue that waits for the end of the checks, with the comments of its first check. The second check uses
     * these comments, so it sends no request again and does not read an older copy from GitHub.
     */
    record DeferredCheck(Issue issue, List<IssueComment> comments) {
    }

    private final List<DeferredCheck> checksThatWait = new ArrayList<>();
    private final Set<Integer> continuedIssues = new HashSet<>();
    private boolean allCardsChecked;
    private boolean aCheckFailed;

    void startPoll() {
        checksThatWait.clear();
        continuedIssues.clear();
        allCardsChecked = false;
        aCheckFailed = false;
    }

    /** The issue asks for a new slot before the end of the checks. The poll checks it again after the end. */
    void deferToTheEndOfTheChecks(Issue issue, List<IssueComment> comments) {
        checksThatWait.add(new DeferredCheck(issue, List.copyOf(comments)));
    }

    /** Ends the checks of the cards, and gives the checks that wait for this end. */
    List<DeferredCheck> finishChecks() {
        allCardsChecked = true;
        List<DeferredCheck> waitingChecks = List.copyOf(checksThatWait);
        checksThatWait.clear();
        return waitingChecks;
    }

    boolean areAllCardsChecked() {
        return allCardsChecked;
    }

    /** The issue starts at the end of the poll. Until then, only this class knows that it takes a slot. */
    void rememberContinue(int issueNumber) {
        continuedIssues.add(issueNumber);
    }

    Set<Integer> continuedIssues() {
        return Set.copyOf(continuedIssues);
    }

    /** After a failed check, the worker does not know the slot of each card. */
    void rememberFailedCheck() {
        aCheckFailed = true;
    }

    boolean hasAFailedCheck() {
        return aCheckFailed;
    }
}
