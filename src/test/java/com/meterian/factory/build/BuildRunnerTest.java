package com.meterian.factory.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.meterian.factory.definition.BuildDefinition;
import com.meterian.factory.testing.RecordingEnvironment;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BuildRunnerTest {

    @TempDir
    Path worktree;

    @Test
    void stopBuildEndsTheRunningBuildOfTheWorktree() throws Exception {
        BuildRunner runner = createRunner();
        Path started = worktree.resolve("started");
        CompletableFuture<BuildOutcome> running = CompletableFuture.supplyAsync(
                () -> runner.run(worktree, "main", target("touch " + started + "; sleep 60", Map.of())));
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (!running.isDone() && System.nanoTime() < deadline) {
            if (Files.exists(started)) {
                runner.stopBuild(worktree);
            }
            Thread.sleep(50);
        }

        BuildOutcome outcome = running.get(1, TimeUnit.SECONDS);

        assertTrue(outcome.stopped());
        assertFalse(outcome.passed());
    }

    @Test
    void runsNoBuildAfterTheStopOfAllBuilds() {
        BuildRunner runner = createRunner();
        runner.stopAllBuilds();

        BuildOutcome outcome = runner.run(worktree, "main", target("touch ran", Map.of()));

        assertTrue(outcome.stopped());
        assertFalse(Files.exists(worktree.resolve("ran")));
    }

    @Test
    void aFinishedBuildIsNotStopped() {
        BuildOutcome outcome = createRunner().run(worktree, "main", target("exit 1", Map.of()));

        assertFalse(outcome.stopped());
    }

    @Test
    void passesOnExitZero() {
        BuildOutcome outcome = createRunner().run(worktree, "main", target("true", Map.of()));

        assertTrue(outcome.passed());
    }

    @Test
    void failsOnANonZeroExitWithTheTail() {
        BuildOutcome outcome = createRunner().run(worktree, "main", target("seq 1 500; exit 1", Map.of()));

        assertFalse(outcome.passed());
        assertTrue(outcome.outputTail().startsWith("301\n"));
        assertEquals(200, outcome.outputTail().lines().count());
    }

    @Test
    void addsTheBuildEnvironment() {
        BuildOutcome outcome = createRunner().run(worktree, "main",
                target("test \"$LANG\" = C.utf8", Map.of("LANG", "C.utf8")));

        assertTrue(outcome.passed());
    }

    @Test
    void removesTheCredentialVariables() {
        BuildRunner runner = createRunner(Map.of("PATH", System.getenv("PATH"), "GH_TOKEN", "secret",
                "ANTHROPIC_API_KEY", "secret"));

        BuildOutcome outcome = runner.run(worktree, "main",
                target("test -z \"$GH_TOKEN\" && test -z \"$ANTHROPIC_API_KEY\"", Map.of()));

        assertTrue(outcome.passed());
    }

    @Test
    void doesNotWaitForABackgroundProcess() {
        BuildOutcome outcome = createRunner().run(worktree, "main", target("sleep 30 & echo done", Map.of()));

        assertTrue(outcome.passed());
        assertTrue(outcome.outputTail().contains("done"));
    }

    @Test
    void removesCredentialVariablesGivenByTheBuildEnvironment() {
        BuildOutcome outcome = createRunner().run(worktree, "main",
                target("test -z \"$GH_TOKEN\" && test -z \"$ANTHROPIC_API_KEY\"",
                        Map.of("GH_TOKEN", "x", "ANTHROPIC_API_KEY", "y")));

        assertTrue(outcome.passed());
    }

    @Test
    void endsTheBuildWhenTheCallingThreadIsInterrupted() throws Exception {
        Path pidFile = worktree.resolve("build.pid");
        CompletableFuture<BuildOutcome> running = new CompletableFuture<>();
        Thread caller = Thread.ofVirtual().start(() -> running.complete(createRunner().run(worktree, "main",
                target("echo $$ > build.pid.partial; mv build.pid.partial build.pid; sleep 30", Map.of()))));
        waitForFile(pidFile);
        long pid = Long.parseLong(Files.readString(pidFile).trim());

        caller.interrupt();

        BuildOutcome outcome = running.get(5, TimeUnit.SECONDS);
        assertFalse(outcome.passed());
        assertEquals("The build was interrupted.", outcome.outputTail());
        for (int attempt = 0; attempt < 40 && ProcessHandle.of(pid).isPresent(); attempt++) {
            Thread.sleep(50);
        }
        assertFalse(ProcessHandle.of(pid).isPresent());
    }

    @Test
    void capsAnEndlessLine() {
        BuildOutcome outcome = createRunner().run(worktree, "main",
                target("head -c 1000000 /dev/zero | tr '\\0' x", Map.of()));

        assertTrue(outcome.passed());
        assertEquals(10_000, outcome.outputTail().length());
    }

    @Test
    void letsTheMachineReplaceAVariableOfTheDefinition() {
        BuildDefinition build = new BuildDefinition("test \"$LANG\" = C.utf8 && test \"$JAVA_HOME\" = /opt/jdk",
                Map.of("LANG", "en_US.UTF-8", "JAVA_HOME", "/opt/jdk"));

        BuildOutcome outcome = createRunner().run(worktree, "main",
                BuildSettings.combine(build, Map.of("LANG", "C.utf8")));

        assertTrue(outcome.passed());
    }

    @Test
    void preparesTheEnvironmentBeforeTheBuildAndCollectsTheFilesAfterIt() {
        assertEquals(stepsOfOneBuild(), recordStepsOfBuild("true"));
    }

    @Test
    void collectsTheFilesOfABuildThatFails() {
        assertEquals(stepsOfOneBuild(), recordStepsOfBuild("exit 1"));
    }

    @Test
    void aStopThatStillRunsEndsBeforeTheCollectAndRunsOneTime() throws Exception {
        RecordingEnvironment environment = createRecordingEnvironment();
        environment.delayEachStop(Duration.ofMillis(500));
        BuildRunner runner = new BuildRunner(environment);
        CompletableFuture<BuildOutcome> running = CompletableFuture.supplyAsync(
                () -> runner.run(worktree, "main", target("touch started; sleep 60", Map.of())));
        waitForFile(worktree.resolve("started"));

        runner.stopBuild(worktree);

        assertTrue(running.get(20, TimeUnit.SECONDS).stopped());
        assertEquals(stepsOfOneBuild(), environment.steps());
    }

    /** The worker sends the stop of a block only one time, and a prepare in a container takes seconds. */
    @Test
    void aStopDuringThePrepareStopsTheBuildBeforeItsStart() {
        RecordingEnvironment environment = createRecordingEnvironment();
        BuildRunner runner = new BuildRunner(environment);
        environment.runDuringEachPrepare(() -> runner.stopBuild(worktree));

        BuildOutcome outcome = runner.run(worktree, "main", target("touch ran", Map.of()));

        assertTrue(outcome.stopped());
        assertFalse(outcome.passed());
        assertFalse(Files.exists(worktree.resolve("ran")));
        assertEquals(stepsOf("prepare-BUILD-main", "collect-BUILD"), environment.steps());
    }

    @Test
    void theStopOfAllBuildsDuringThePrepareStopsTheBuildBeforeItsStart() {
        RecordingEnvironment environment = createRecordingEnvironment();
        BuildRunner runner = new BuildRunner(environment);
        environment.runDuringEachPrepare(runner::stopAllBuilds);

        BuildOutcome outcome = runner.run(worktree, "main", target("touch ran", Map.of()));

        assertTrue(outcome.stopped());
        assertEquals(stepsOf("prepare-BUILD-main", "collect-BUILD"), environment.steps());
    }

    /** The collect in a container also takes seconds. A build that passed must not publish a blocked issue. */
    @Test
    void aStopDuringTheCollectGivesAStoppedOutcome() {
        RecordingEnvironment environment = createRecordingEnvironment();
        BuildRunner runner = new BuildRunner(environment);
        environment.runDuringEachCollect(() -> runner.stopBuild(worktree));

        BuildOutcome outcome = runner.run(worktree, "main", target("true", Map.of()));

        assertTrue(outcome.stopped());
        assertEquals(stepsOfOneBuild(), environment.steps());
    }

    @Test
    void aStopOfOneBuildDoesNotStopTheNextBuildOfTheWorktree() {
        RecordingEnvironment environment = createRecordingEnvironment();
        BuildRunner runner = new BuildRunner(environment);
        environment.runDuringEachPrepare(() -> runner.stopBuild(worktree));
        runner.run(worktree, "main", target("true", Map.of()));
        environment.runDuringEachPrepare(() -> { });

        assertTrue(runner.run(worktree, "main", target("true", Map.of())).passed());
    }

    @Test
    void aPrepareThatFailsStartsNoCollect() {
        RecordingEnvironment environment = createRecordingEnvironment();
        environment.failEachPrepare();
        BuildRunner runner = new BuildRunner(environment);

        assertThrows(UncheckedIOException.class, () -> runner.run(worktree, "main", target("true", Map.of())));

        assertEquals(stepsOf("prepare-BUILD-main"), environment.steps());
    }

    /** A variable with a zero character stops the start of the process. */
    @Test
    void theFailureOfTheStartStaysTheFirstExceptionWhenTheCollectAlsoFails() {
        RecordingEnvironment environment = createRecordingEnvironment();
        environment.failEachCollect();
        BuildSettings wrongVariable = target("true", Map.of("WRONG", "a\0b"));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> new BuildRunner(environment).run(worktree, "main", wrongVariable));

        assertEquals("the transfer failed", exception.getSuppressed()[0].getCause().getMessage());
    }

    /** A Docker that does not answer for one build must not keep the other builds running at the shutdown. */
    @Test
    void aStopThatFailsDoesNotStopTheOtherBuildsAndTheSecondTryWorks() throws Exception {
        RecordingEnvironment environment = createRecordingEnvironment();
        BuildRunner runner = new BuildRunner(environment);
        Path first = Files.createDirectory(worktree.resolve("issue-1"));
        Path second = Files.createDirectory(worktree.resolve("issue-2"));
        CompletableFuture<BuildOutcome> firstBuild = startLongBuild(runner, first);
        CompletableFuture<BuildOutcome> secondBuild = startLongBuild(runner, second);
        waitForFile(first.resolve("started"));
        waitForFile(second.resolve("started"));
        environment.failTheNextStop();

        runner.stopAllBuilds();
        runner.stopBuild(first);
        runner.stopBuild(second);

        assertTrue(firstBuild.get(20, TimeUnit.SECONDS).stopped());
        assertTrue(secondBuild.get(20, TimeUnit.SECONDS).stopped());
        assertEquals(1, environment.steps().stream().filter(step -> step.startsWith("failed-stop")).count());
    }

    private static CompletableFuture<BuildOutcome> startLongBuild(BuildRunner runner, Path buildWorktree) {
        return CompletableFuture.supplyAsync(() -> runner.run(buildWorktree, "main",
                new BuildSettings("touch started; sleep 60", Map.of())));
    }

    private RecordingEnvironment createRecordingEnvironment() {
        return new RecordingEnvironment(RecordingEnvironment.createSameUser(worktree, System.getenv()));
    }

    private List<String> recordStepsOfBuild(String buildCommand) {
        RecordingEnvironment environment = createRecordingEnvironment();
        new BuildRunner(environment).run(worktree, "main", target(buildCommand, Map.of()));
        return environment.steps();
    }

    private List<String> stepsOfOneBuild() {
        return stepsOf("prepare-BUILD-main", "create-process", "stop", "collect-BUILD");
    }

    private List<String> stepsOf(String... names) {
        return Stream.of(names)
                .map(step -> step + " " + worktree.getFileName())
                .toList();
    }

    private BuildRunner createRunner() {
        return createRunner(System.getenv());
    }

    private BuildRunner createRunner(Map<String, String> parentEnvironment) {
        return new BuildRunner(RecordingEnvironment.createSameUser(worktree, parentEnvironment));
    }

    private void waitForFile(Path file) throws InterruptedException {
        for (int attempt = 0; attempt < 400 && Files.notExists(file); attempt++) {
            Thread.sleep(50);
        }
        assertTrue(Files.exists(file));
    }

    private BuildSettings target(String buildCommand, Map<String, String> buildEnvironment) {
        return new BuildSettings(buildCommand, buildEnvironment);
    }
}
