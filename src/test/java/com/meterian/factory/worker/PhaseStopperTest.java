package com.meterian.factory.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.meterian.factory.agent.LiveFiles;
import com.meterian.factory.agent.UnavailableLiveSessions;
import com.meterian.factory.build.BuildOutcome;
import com.meterian.factory.build.BuildRunner;
import com.meterian.factory.build.BuildSettings;
import com.meterian.factory.environment.SameUserLiveFolder;
import com.meterian.factory.testing.FakeAgentRunner;
import com.meterian.factory.testing.RecordingEnvironment;
import com.meterian.factory.workflow.LiveFileCollector;
import com.meterian.factory.workflow.WorkspaceLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PhaseStopperTest {

    private static final int ISSUE = 7;

    @TempDir
    Path workFolder;

    /** The shutdown and the block of the other issues continue, so the failure only goes to the log. */
    @Test
    void aStopThatFailsDoesNotStopTheCallerAndTheNextStopEndsTheBuild() throws Exception {
        RecordingEnvironment environment =
                new RecordingEnvironment(RecordingEnvironment.createSameUser(workFolder, System.getenv()));
        BuildRunner buildRunner = new BuildRunner(environment);
        WorkspaceLayout layout = new WorkspaceLayout(workFolder);
        Path worktree = Files.createDirectories(layout.worktree(ISSUE));
        FakeAgentRunner agent = new FakeAgentRunner();
        PhaseStopper stopper = new PhaseStopper(agent, buildRunner, layout, createLiveSessions(),
                new LiveFileCollector(environment));
        CompletableFuture<BuildOutcome> build = CompletableFuture.supplyAsync(() -> buildRunner.run(worktree,
                "main", new BuildSettings("touch started; sleep 60", Map.of())));
        waitForFile(worktree.resolve("started"));
        environment.failTheNextStop();

        assertThatCode(() -> stopper.stopRunningWork(ISSUE)).doesNotThrowAnyException();
        stopper.stopRunningWork(ISSUE);

        assertThat(build.get(20, TimeUnit.SECONDS).stopped()).isTrue();
        assertThat(agent.stoppedIssues()).containsExactly(ISSUE, ISSUE);
    }

    @Test
    void aBlockRefusesTheNextPhasesUntilItsRelease() {
        FakeAgentRunner agent = new FakeAgentRunner();
        RecordingEnvironment environment =
                new RecordingEnvironment(RecordingEnvironment.createSameUser(workFolder, System.getenv()));
        PhaseStopper stopper = new PhaseStopper(agent, new BuildRunner(environment), new WorkspaceLayout(workFolder),
                createLiveSessions(), new LiveFileCollector(environment));

        stopper.stopIssueInWork(ISSUE);
        boolean refusedDuringTheBlock = agent.refusesPhasesOf(ISSUE);
        stopper.releaseBlock(ISSUE);

        assertThat(refusedDuringTheBlock).isTrue();
        assertThat(agent.refusesPhasesOf(ISSUE)).isFalse();
    }

    private UnavailableLiveSessions createLiveSessions() {
        return new UnavailableLiveSessions(new LiveFiles(new SameUserLiveFolder(workFolder.resolve("live"))));
    }

    private static void waitForFile(Path file) throws InterruptedException {
        for (int attempt = 0; attempt < 400 && Files.notExists(file); attempt++) {
            Thread.sleep(50);
        }
        assertThat(file).exists();
    }
}
