package com.meterian.factory.workflow;

import com.meterian.factory.build.BuildSettings;
import com.meterian.factory.configuration.FactoryConfiguration;
import com.meterian.factory.definition.FactoryDefinition;
import com.meterian.factory.merge.Merger;
import com.meterian.factory.merge.ReviewedCommit;
import com.meterian.factory.prompt.PromptLibrary;
import com.meterian.factory.prompt.PromptTexts;
import com.meterian.factory.reviews.ReviewResultsStore;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * The helpers of one definition version. They use the merge target, the prompts, the build, and the allowed tools
 * of the version, so an issue keeps them when a new version comes.
 */
record VersionServices(PromptLibrary prompts, BuildSettings build, List<String> allowedTools,
                       String mergeTargetBranch, Merger merger, ConflictResolution conflictResolution,
                       IssueWorkspace workspace, PullRequestPublisher pullRequestPublisher,
                       ReviewedCommit reviewedCommit, ReviewRound reviewRound) {

    /** The build variables of the machine replace the variables of the definition with the same name. */
    static VersionServices create(FactoryDefinition definition, ActionServices services) {
        FactoryConfiguration configuration = services.configuration();
        String mergeTargetBranch = definition.mergeTargetBranch();
        Path clone = configuration.cloneDirectory();
        Path gatekeeperDirectory = configuration.gatekeeperDirectory().toAbsolutePath();
        Map<String, String> machineVariables = services.environment().usesBuildVariablesOfTheMachine()
                ? configuration.buildEnvironment() : Map.of();
        BuildSettings build = BuildSettings.combine(definition.build(), machineVariables);
        PromptLibrary prompts = new PromptLibrary(PromptTexts.from(definition), mergeTargetBranch);
        Merger merger = new Merger(services.git(), services.gitHub(), services.buildRunner(), clone,
                mergeTargetBranch, build, gatekeeperDirectory, services.mergeRetryDelay(), services.ownershipGuard(),
                definition.requiredChecks());
        return new VersionServices(prompts, build, definition.allowedTools(), mergeTargetBranch, merger,
                new ConflictResolution(services.git(), mergeTargetBranch),
                new IssueWorkspace(configuration, services.git(), mergeTargetBranch, services.environment()),
                new PullRequestPublisher(services.gitHub(), services.git(), mergeTargetBranch, gatekeeperDirectory,
                        services.ownershipGuard(), services.events(), services.environment().resultFiles()),
                new ReviewedCommit(services.git(), clone, mergeTargetBranch),
                new ReviewRound(services.phaseRunner(), services.statusPublisher(), prompts,
                        definition.allowedTools(), mergeTargetBranch, services.environment().resultFiles(),
                        new ReviewResultsStore(configuration.workDirectory()), services.clock()));
    }

    String mergeTargetReference() {
        return "origin/" + mergeTargetBranch;
    }
}
