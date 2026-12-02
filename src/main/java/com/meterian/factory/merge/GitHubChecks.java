package com.meterian.factory.merge;

import com.meterian.factory.github.CheckRun;
import com.meterian.factory.github.CheckRunPage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The result of the required check runs on a commit. Only a check run with a required name counts. A failed
 * required check run comes before a wait. A required check run that GitHub does not show yet makes the merge wait.
 * GitHub gives 100 check runs or less in one answer, so a required check run after them also makes the merge
 * wait. The limit of the wait then ends it, and the reason tells the owner about the limit of the answer.
 */
public sealed interface GitHubChecks {

    /** Each required check run passed. */
    record Passed() implements GitHubChecks {
    }

    /**
     * No required check run failed, but one or more are missing or not complete.
     *
     * @param waitingNames  the required names that are missing or not complete, in the order of the list
     * @param pageLimitText a sentence for the owner when a required check run is missing and the commit has more
     *                      check runs than the answer holds. Empty in each other case.
     */
    record NotComplete(List<String> waitingNames, Optional<String> pageLimitText) implements GitHubChecks {

        public NotComplete {
            waitingNames = List.copyOf(waitingNames);
        }
    }

    /** One or more required check runs failed. */
    record Failed(List<CheckRun> failedCheckRuns) implements GitHubChecks {

        public Failed {
            failedCheckRuns = List.copyOf(failedCheckRuns);
        }

        /** Names each failed check run and its link, for example "the check run build failed (https://...)". */
        public String describe() {
            return failedCheckRuns.stream()
                    .map(checkRun -> "the check run " + checkRun.name() + " failed (" + checkRun.url() + ")")
                    .collect(Collectors.joining(", "));
        }
    }

    static GitHubChecks evaluate(CheckRunPage page, List<String> requiredChecks) {
        List<CheckRun> requiredCheckRuns = keepTheCheckRunsThatDecide(page.checkRuns().stream()
                .filter(checkRun -> requiredChecks.contains(checkRun.name())).toList());
        List<CheckRun> failedCheckRuns = requiredCheckRuns.stream().filter(CheckRun::hasFailed).toList();
        if (!failedCheckRuns.isEmpty()) {
            return new Failed(failedCheckRuns);
        }
        Set<String> completeNames = requiredCheckRuns.stream().filter(CheckRun::isComplete).map(CheckRun::name)
                .collect(Collectors.toSet());
        Set<String> runningNames = requiredCheckRuns.stream().filter(checkRun -> !checkRun.isComplete())
                .map(CheckRun::name).collect(Collectors.toSet());
        List<String> waitingNames = requiredChecks.stream()
                .filter(name -> !completeNames.contains(name) || runningNames.contains(name)).toList();
        if (!waitingNames.isEmpty()) {
            return new NotComplete(waitingNames, describePageLimit(page, completeNames, runningNames, waitingNames));
        }
        return new Passed();
    }

    /**
     * One commit can have two check runs with the same name, for example from a workflow on push and on
     * pull_request. A skipped or cancelled check run does not count next to a check run of the same name with
     * another result. Each other check run counts, so one failed check run refuses the merge.
     */
    private static List<CheckRun> keepTheCheckRunsThatDecide(List<CheckRun> checkRuns) {
        Map<String, List<CheckRun>> checkRunsByName = checkRuns.stream()
                .collect(Collectors.groupingBy(CheckRun::name, LinkedHashMap::new, Collectors.toList()));
        List<CheckRun> decidingCheckRuns = new ArrayList<>();
        for (List<CheckRun> sameName : checkRunsByName.values()) {
            List<CheckRun> withAResult = sameName.stream().filter(checkRun -> !checkRun.isSkippedOrCancelled())
                    .toList();
            decidingCheckRuns.addAll(withAResult.isEmpty() ? sameName : withAResult);
        }
        return decidingCheckRuns;
    }

    /** A required check run can exist after the first page, so the owner must know that the worker did not read it. */
    private static Optional<String> describePageLimit(CheckRunPage page, Set<String> completeNames,
                                                      Set<String> runningNames, List<String> waitingNames) {
        boolean isARequiredNameMissing = waitingNames.stream()
                .anyMatch(name -> !completeNames.contains(name) && !runningNames.contains(name));
        if (!isARequiredNameMissing || page.totalCount() <= page.checkRuns().size()) {
            return Optional.empty();
        }
        return Optional.of("The commit has " + page.totalCount() + " check runs, and the worker reads only the first "
                + page.checkRuns().size() + ".");
    }
}
