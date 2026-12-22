package com.meterian.factory.feature;

import com.meterian.factory.Main.StartupException;
import com.meterian.factory.definition.DefinitionSource;
import com.meterian.factory.github.GitHubClient;
import com.meterian.factory.github.RequestLabels;
import com.meterian.factory.state.FeatureTarget;

/** The checks and the actions of a feature factory at start. */
public final class FeatureStart {

    private static final String ISSUE_BRANCH_FOLDER = "factory";
    private static final String ISSUE_BRANCH_PREFIX = ISSUE_BRANCH_FOLDER + "/";
    private static final String LABEL_COLOR = "5319e7";
    private static final String LABEL_DESCRIPTION = "The factory of this feature works on the sub-issues.";

    private final GitHubClient gitHub;
    private final String defaultBranch;

    public FeatureStart(GitHubClient gitHub, String defaultBranch) {
        this.gitHub = gitHub;
        this.defaultBranch = defaultBranch;
    }

    /**
     * Verifies the feature, creates its branch when the branch does not exist, and labels the feature issue.
     *
     * @param feature     the feature issue and the feature branch of this factory
     * @param definitions the source with the normal target branch, not with the feature branch
     * @throws StartupException when a check fails, or when GitHub refuses the branch
     */
    public void prepare(FeatureTarget feature, DefinitionSource definitions) throws StartupException {
        verifyFeatureIssue(feature.issueNumber());
        String targetBranch = findNormalTargetBranch(definitions);
        verifyFeatureBranch(feature.branch(), targetBranch);
        createBranchIfMissing(feature.branch(), targetBranch);
        labelFeatureIssue(feature.issueNumber());
    }

    private void verifyFeatureIssue(int number) throws StartupException {
        switch (gitHub.findIssueKind(number)) {
            case MISSING -> throw new StartupException("The feature issue #" + number + " does not exist.");
            case CLOSED_ISSUE -> throw new StartupException("The feature issue #" + number
                    + " is closed. Open it, and start the worker again.");
            case PULL_REQUEST -> throw new StartupException("#" + number + " is a pull request, not an issue.");
            case OPEN_ISSUE -> {
            }
        }
    }

    private String findNormalTargetBranch(DefinitionSource definitions) throws StartupException {
        return definitions.current()
                .map(version -> version.definition().mergeTargetBranch())
                .orElseThrow(() -> new StartupException(
                        "No version of the definition loads, so the worker does not know its target branch."
                                + definitions.warning().map(reason -> " " + reason).orElse("")));
    }

    private void verifyFeatureBranch(String featureBranch, String targetBranch) throws StartupException {
        if (featureBranch.equals(defaultBranch)) {
            throw new StartupException("The feature branch " + featureBranch
                    + " is the default branch. Give another branch.");
        }
        if (featureBranch.equals(targetBranch)) {
            throw new StartupException("The feature branch " + featureBranch
                    + " is the target branch of the definition. Give another branch.");
        }
        if (featureBranch.equals(ISSUE_BRANCH_FOLDER)) {
            throw new StartupException("The feature branch " + featureBranch
                    + " prevents the branches of the issues, for example " + ISSUE_BRANCH_PREFIX
                    + "issue-1. Give another branch.");
        }
        if (featureBranch.startsWith(ISSUE_BRANCH_PREFIX)) {
            throw new StartupException("The feature branch " + featureBranch + " starts with " + ISSUE_BRANCH_PREFIX
                    + ". These names are for the branches of the issues.");
        }
    }

    /** A feature branch that exists keeps its commits: the worker never moves it. */
    private void createBranchIfMissing(String featureBranch, String targetBranch) throws StartupException {
        if (gitHub.findBranchHead(featureBranch).isPresent()) {
            return;
        }
        String commit = gitHub.findBranchHead(targetBranch).orElseThrow(() -> new StartupException(
                "The target branch " + targetBranch + " does not exist on GitHub."));
        if (!gitHub.createBranch(featureBranch, commit)) {
            throw new StartupException("GitHub refuses to create the branch " + featureBranch + ". Check its name.");
        }
    }

    private void labelFeatureIssue(int number) {
        gitHub.ensureLabel(RequestLabels.FEATURE, LABEL_COLOR, LABEL_DESCRIPTION);
        gitHub.addLabel(number, RequestLabels.FEATURE);
    }
}
