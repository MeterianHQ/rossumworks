package com.meterian.factory.workflow;

import static com.meterian.factory.testing.TemporaryRepository.commitFile;
import static com.meterian.factory.testing.TemporaryRepository.createBare;
import static com.meterian.factory.testing.TemporaryRepository.createClone;
import static com.meterian.factory.testing.TemporaryRepository.run;
import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.build.BuildRunner;
import com.meterian.factory.build.BuildSettings;
import com.meterian.factory.configuration.ClaudeSettings;
import com.meterian.factory.configuration.FactoryConfiguration;
import com.meterian.factory.configuration.IsolationMode;
import com.meterian.factory.configuration.RepositoryName;
import com.meterian.factory.configuration.WorkerLimits;
import com.meterian.factory.environment.IssueEnvironment;
import com.meterian.factory.git.Git;
import com.meterian.factory.git.ProcessGit;
import com.meterian.factory.merge.MergeResult;
import com.meterian.factory.merge.Merger;
import com.meterian.factory.ownership.OwnershipGuard;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.testing.RecordStates;
import com.meterian.factory.testing.FakeGitHubClient;
import com.meterian.factory.testing.RecordingEnvironment;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IssueWorkspaceTest {

    private static final int ROUNDS = 20;

    @TempDir
    Path temporaryDirectory;

    private final Git git = new ProcessGit();

    /** Each round moves origin, so each fetch writes refs/remotes/origin/main of the shared clone. */
    @Test
    void theCreateAndTheFetchOfTheMergeShareOneLock() throws Exception {
        Path origin = createBare(temporaryDirectory.resolve("origin.git"));
        Path clone = createClone(origin, temporaryDirectory.resolve("work").resolve("repository"));
        Path pusher = temporaryDirectory.resolve("pusher");
        run(temporaryDirectory, "clone", "-q", origin.toString(), pusher.toString());
        run(pusher, "config", "user.name", "Factory Test");
        run(pusher, "config", "user.email", "factory-test@example.com");
        FactoryConfiguration configuration = new FactoryConfiguration(new RepositoryName("MeterianHQ", "sample"),
                temporaryDirectory.resolve("work"), temporaryDirectory.resolve("gatekeeper.git"),
                temporaryDirectory.resolve("live"), WorkerLimits.createDefaults(), Map.of(),
                IsolationMode.SAME_USER, ClaudeSettings.createDefaults(), Optional.empty(),
                FactoryConfiguration.DEFAULT_TERMINAL_COMMAND,
                false);
        IssueEnvironment environment = RecordingEnvironment.createSameUser(temporaryDirectory, System.getenv());
        IssueWorkspace workspace = new IssueWorkspace(configuration, git, "main", environment);
        Path mergeWorktree = temporaryDirectory.resolve("work").resolve("issue-2");
        workspace.create(2, mergeWorktree);
        Merger merger = new Merger(git, new FakeGitHubClient(), new BuildRunner(environment), clone, "main",
                new BuildSettings("true", Map.of()),
                temporaryDirectory.resolve("gatekeeper.git"), Duration.ZERO, OwnershipGuard.none(), List.of());
        IssueRecord record = RecordStates.queued(2).withPullRequest(500);
        List<MergeResult> mergeResults = new CopyOnWriteArrayList<>();
        ExecutorService executor = Executors.newFixedThreadPool(2);

        Future<?> creates = executor.submit(() -> {
            for (int round = 0; round < ROUNDS; round++) {
                workspace.create(1, temporaryDirectory.resolve("work").resolve("issue-1"));
            }
        });
        Future<?> merges = executor.submit(() -> {
            for (int round = 0; round < ROUNDS; round++) {
                commitFile(pusher, "base.txt", "round " + round + "\n", "Move the base " + round);
                run(pusher, "push", "-q", "origin", "HEAD:main");
                mergeResults.add(merger.merge(mergeWorktree, record));
            }
        });
        creates.get(2, TimeUnit.MINUTES);
        merges.get(2, TimeUnit.MINUTES);
        executor.shutdown();

        assertThat(mergeResults).hasSize(ROUNDS)
                .noneMatch(result -> result instanceof MergeResult.Failed failed
                        && failed.reason().startsWith("The fetch"));
    }

    @Test
    void createFromPushedBranchStartsAtTheBranchOnOrigin() {
        Path origin = createBare(temporaryDirectory.resolve("origin.git"));
        createClone(origin, temporaryDirectory.resolve("work").resolve("repository"));
        Path pusher = temporaryDirectory.resolve("pusher");
        run(temporaryDirectory, "clone", "-q", origin.toString(), pusher.toString());
        run(pusher, "config", "user.name", "Factory Test");
        run(pusher, "config", "user.email", "factory-test@example.com");
        run(pusher, "checkout", "-q", "-b", "factory/issue-7");
        commitFile(pusher, "pushed.txt", "pushed\n", "Change pushed by the earlier owner");
        run(pusher, "push", "-q", "origin", "factory/issue-7");
        String pushedCommit = run(pusher, "rev-parse", "HEAD").trim();
        FactoryConfiguration configuration = new FactoryConfiguration(new RepositoryName("MeterianHQ", "sample"),
                temporaryDirectory.resolve("work"), temporaryDirectory.resolve("gatekeeper.git"),
                temporaryDirectory.resolve("live"), WorkerLimits.createDefaults(), Map.of(),
                IsolationMode.SAME_USER, ClaudeSettings.createDefaults(), Optional.empty(),
                FactoryConfiguration.DEFAULT_TERMINAL_COMMAND, false);
        Path worktree = temporaryDirectory.resolve("work").resolve("issue-7");

        RecordingEnvironment environment = new RecordingEnvironment(
                RecordingEnvironment.createSameUser(temporaryDirectory, System.getenv()));

        new IssueWorkspace(configuration, git, "main", environment).createFromPushedBranch(7, worktree);

        assertThat(git.headCommit(worktree)).isEqualTo(pushedCommit);
        assertThat(environment.steps()).containsExactly("remove issue-7");
    }
}
