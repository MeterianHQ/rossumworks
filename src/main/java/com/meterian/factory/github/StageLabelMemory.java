package com.meterian.factory.github;

import com.meterian.factory.state.StageLabels;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers the stage label that the client set last on each issue, and the stage labels that the client
 * created. A caller can give an issue that it read before an earlier stage change of the same action, so its
 * labels alone can be old.
 */
final class StageLabelMemory {

    private final Map<Integer, String> lastSetLabels = new ConcurrentHashMap<>();
    private final Set<String> createdLabels = ConcurrentHashMap.newKeySet();

    /** The stage labels that can be on the issue: the labels of the caller, and the label set last. */
    Set<String> findPossibleStageLabels(Issue issue) {
        Set<String> possible = new LinkedHashSet<>();
        issue.labels().stream().filter(StageLabels::isStageLabel).forEach(possible::add);
        findLastSetLabel(issue.number()).ifPresent(possible::add);
        return possible;
    }

    /** True only when the labels of the caller have the label and no later stage change replaced it. */
    boolean isSurelyOnTheIssue(Issue issue, String stageLabel) {
        return issue.labels().contains(stageLabel)
                && findLastSetLabel(issue.number()).map(stageLabel::equals).orElse(true);
    }

    void remember(int issueNumber, String stageLabel) {
        lastSetLabels.put(issueNumber, stageLabel);
    }

    boolean isCreated(String stageLabel) {
        return createdLabels.contains(stageLabel);
    }

    void rememberCreated(String stageLabel) {
        createdLabels.add(stageLabel);
    }

    private Optional<String> findLastSetLabel(int issueNumber) {
        return Optional.ofNullable(lastSetLabels.get(issueNumber));
    }
}
