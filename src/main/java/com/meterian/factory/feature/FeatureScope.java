package com.meterian.factory.feature;

import com.meterian.factory.github.Issue;
import com.meterian.factory.github.RequestLabels;
import com.meterian.factory.state.FeatureTarget;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The issues that belong to this factory. A feature factory takes the direct sub-issues of its open feature. A normal
 * factory takes the issues that are not in an open feature. The poll thread writes the open features, and the issue
 * threads read them.
 */
public final class FeatureScope {

    private final Optional<FeatureTarget> ownFeature;
    /** The numbers of the last poll. Empty before the first poll. */
    private volatile Optional<Set<Integer>> openFeatureNumbers = Optional.empty();

    public FeatureScope(Optional<FeatureTarget> ownFeature) {
        this.ownFeature = ownFeature;
    }

    /** Replaces the features of the last poll. */
    public void rememberOpenFeatures(List<Issue> openFeatures) {
        openFeatureNumbers = Optional.of(
                openFeatures.stream().map(Issue::number).collect(Collectors.toUnmodifiableSet()));
    }

    public boolean contains(Issue issue) {
        if (issue.labels().contains(RequestLabels.FEATURE)) {
            return false;
        }
        Optional<Integer> openFeatureOfIssue = issue.parentNumber().filter(this::isOpenFeature);
        return openFeatureOfIssue.equals(ownFeature.map(FeatureTarget::issueNumber));
    }

    /** Gives the open feature that keeps the issue away from a normal factory. Empty for a feature factory. */
    public Optional<Integer> findFeatureThatKeepsAway(Issue issue) {
        if (ownFeature.isPresent() || issue.labels().contains(RequestLabels.FEATURE)) {
            return Optional.empty();
        }
        return issue.parentNumber().filter(this::isOpenFeature);
    }

    /** Tells why a feature factory starts no action. Empty before the first poll and for a normal factory. */
    public Optional<String> findWarning() {
        if (openFeatureNumbers.isEmpty()) {
            return Optional.empty();
        }
        return ownFeature.map(FeatureTarget::issueNumber)
                .filter(number -> !isOpenFeature(number))
                .map(number -> "The feature issue #" + number + " is closed, or it does not have the label "
                        + RequestLabels.FEATURE + ". The factory starts no action.");
    }

    private boolean isOpenFeature(int issueNumber) {
        return openFeatureNumbers.filter(numbers -> numbers.contains(issueNumber)).isPresent();
    }
}
