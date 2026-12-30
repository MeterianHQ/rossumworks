package com.meterian.factory.testing;

import com.meterian.factory.agent.LiveSessionException;
import com.meterian.factory.agent.LiveSessions;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Live sessions in memory, for the workflow tests. The link of issue N is https://claude.ai/code/session_testN. */
public final class FakeLiveSessions implements LiveSessions {

    /** The arguments of one call of open. */
    public record OpenCall(int issueNumber, UUID sessionId, Path worktree) {
    }

    private final List<OpenCall> openCalls = new CopyOnWriteArrayList<>();
    private final List<Integer> closeCalls = new CopyOnWriteArrayList<>();
    private final List<Integer> continueCalls = new CopyOnWriteArrayList<>();
    private final Set<Integer> openIssues = ConcurrentHashMap.newKeySet();
    private final Set<Integer> continueRequests = ConcurrentHashMap.newKeySet();
    private final List<Integer> openedTerminals = new CopyOnWriteArrayList<>();
    private final Map<Integer, RuntimeException> isOpenFailures = new ConcurrentHashMap<>();
    private volatile LiveSessionException terminalFailure;
    private volatile boolean failsTheNextOpen;
    private volatile boolean failsTheNextClose;
    private volatile Runnable openingAction = () -> { };
    private volatile Runnable closingAction = () -> { };

    @Override
    public String open(int issueNumber, UUID sessionId, Path worktree, List<String> allowedTools)
            throws LiveSessionException {
        openCalls.add(new OpenCall(issueNumber, sessionId, worktree));
        continueRequests.remove(issueNumber);
        if (failsTheNextOpen) {
            failsTheNextOpen = false;
            openIssues.remove(issueNumber);
            throw new LiveSessionException("The live session did not show a Remote Control link in 90 seconds.");
        }
        runTheOpeningAction();
        if (Thread.currentThread().isInterrupted()) {
            throw new LiveSessionException("The open of the live session was interrupted.");
        }
        openIssues.add(issueNumber);
        return "https://claude.ai/code/session_test" + issueNumber;
    }

    @Override
    public boolean isOpen(int issueNumber) {
        RuntimeException failure = isOpenFailures.get(issueNumber);
        if (failure != null) {
            throw failure;
        }
        return openIssues.contains(issueNumber);
    }

    @Override
    public void close(int issueNumber) {
        runTheClosingAction();
        closeCalls.add(issueNumber);
        if (failsTheNextClose) {
            failsTheNextClose = false;
            throw new IllegalStateException("tmux cannot close the session of issue " + issueNumber);
        }
        openIssues.remove(issueNumber);
    }

    @Override
    public void openTerminal(int issueNumber) throws LiveSessionException {
        openedTerminals.add(issueNumber);
        if (terminalFailure != null) {
            throw terminalFailure;
        }
    }

    @Override
    public boolean isContinueRequested(int issueNumber) {
        return continueRequests.contains(issueNumber);
    }

    @Override
    public void clearContinueRequest(int issueNumber) {
        continueRequests.remove(issueNumber);
    }

    public List<OpenCall> openCalls() {
        return List.copyOf(openCalls);
    }

    public List<Integer> openedTerminals() {
        return List.copyOf(openedTerminals);
    }

    /** Every open of a terminal throws this exception, until the failure is null. */
    public void failOpenTerminalWith(LiveSessionException failure) {
        terminalFailure = failure;
    }

    public List<Integer> continueCalls() {
        return List.copyOf(continueCalls);
    }

    public List<Integer> closeCalls() {
        return List.copyOf(closeCalls);
    }

    /** Acts as the hook: the owner gives /factory:continue in the live session. */
    @Override
    public void requestContinue(int issueNumber) {
        continueCalls.add(issueNumber);
        continueRequests.add(issueNumber);
    }

    /** Acts as the owner who ends the live session without /factory:continue. */
    public void endSession(int issueNumber) {
        openIssues.remove(issueNumber);
    }

    /**
     * The next open runs the action before the session exists, as a slow start of tmux and claude does. An
     * interrupt during the action makes the open fail without a session, as tmux does.
     */
    public void whenOpening(Runnable action) {
        openingAction = action;
    }

    private void runTheOpeningAction() {
        Runnable action = openingAction;
        openingAction = () -> { };
        action.run();
    }

    /** The next close runs the action first, in the thread of the close. */
    public void whenClosing(Runnable action) {
        closingAction = action;
    }

    private void runTheClosingAction() {
        Runnable action = closingAction;
        closingAction = () -> { };
        action.run();
    }

    public void failTheNextOpen() {
        failsTheNextOpen = true;
    }

    public void failTheNextClose() {
        failsTheNextClose = true;
    }

    /** Every isOpen of the issue throws, as tmux does when it cannot run. */
    public void failEveryIsOpenOf(int issueNumber) {
        failEveryIsOpenOf(issueNumber,
                new IllegalStateException("tmux cannot read the session of issue " + issueNumber));
    }

    public void failEveryIsOpenOf(int issueNumber, RuntimeException failure) {
        isOpenFailures.put(issueNumber, failure);
    }
}
