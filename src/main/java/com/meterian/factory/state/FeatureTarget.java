package com.meterian.factory.state;

/**
 * The work of a feature factory.
 *
 * @param issueNumber the feature issue: the factory works only on its sub-issues
 * @param branch      the feature branch: the factory merges the changes into it
 */
public record FeatureTarget(int issueNumber, String branch) {
}
