package com.meterian.factory.worker;

import com.meterian.factory.feature.FeatureScope;
import com.meterian.factory.github.Issue;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The log lines about the sub-issues that a normal factory ignores because of their feature. Each poll does not write
 * the same line again. Only the poll thread uses this class.
 */
final class IgnoredSubIssueNotices {

    private final FeatureScope featureScope;
    private Map<Integer, Integer> featureByIssue = Map.of();

    IgnoredSubIssueNotices(FeatureScope featureScope) {
        this.featureScope = featureScope;
    }

    /**
     * @param labeledIssues all the issues of this poll that a factory can take
     * @return one line for each sub-issue that is new here, or that has another feature than in the last poll
     */
    List<String> findNewLines(List<Issue> labeledIssues) {
        Map<Integer, Integer> currentFeatureByIssue = new HashMap<>();
        List<String> newLines = new ArrayList<>();
        for (Issue issue : labeledIssues) {
            featureScope.findFeatureThatKeepsAway(issue).ifPresent(feature -> {
                currentFeatureByIssue.put(issue.number(), feature);
                if (!feature.equals(featureByIssue.get(issue.number()))) {
                    newLines.add("The issue #" + issue.number() + " belongs to the feature #" + feature
                            + ", so this factory ignores it.");
                }
            });
        }
        featureByIssue = currentFeatureByIssue;
        return newLines;
    }
}
