package com.meterian.factory;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.meterian.factory.agent.LiveFiles;
import com.meterian.factory.container.ProxyImageFiles;
import com.meterian.factory.definition.BuiltInDefinition;
import com.meterian.factory.definition.LocalVersion;
import com.meterian.factory.environment.SameUserLiveFolder;
import com.meterian.factory.events.EventsFile;
import com.meterian.factory.events.FactoryVersion;
import com.meterian.factory.events.WorkerEvents;
import com.meterian.factory.git.Gatekeeper;
import com.meterian.factory.github.IssueComment;
import com.meterian.factory.prompt.Finding;
import com.meterian.factory.setup.DefaultFactoryFolder;
import com.meterian.factory.setup.GeneratedFactoryFolder;
import com.meterian.factory.setup.RepositoryBuild;
import com.meterian.factory.state.ActionType;
import com.meterian.factory.state.FeatureTarget;
import com.meterian.factory.state.HandOver;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.state.LivePlace;
import com.meterian.factory.state.LiveSession;
import com.meterian.factory.state.PendingPrompt;
import com.meterian.factory.state.RiskLevel;
import com.meterian.factory.state.StatusComment;
import com.meterian.factory.state.Verdict;
import com.meterian.factory.web.login.PasswordHash;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The steps of the command self-check. Each step uses a part of the program that a native program can miss. */
final class SelfCheckSteps {

    static final String CHECK_REPOSITORY = "owner/project";
    private static final String CHECK_LOGIN = "self-check";
    private static final String DEFINITION_VERSION_KEY = "definitionCommit";
    private static final String UNKNOWN_VERSION = "unknown";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int CHECK_ITERATIONS = 1000;

    private SelfCheckSteps() {
    }

    static List<SelfCheckStep> all() {
        return List.of(
                new SelfCheckStep("version", folder -> verifyVersion()),
                new SelfCheckStep("definition", folder -> verifyDefinition()),
                new SelfCheckStep("status comment", folder -> verifyStatusComment()),
                new SelfCheckStep("findings", folder -> verifyFindings()),
                new SelfCheckStep("events", SelfCheckSteps::verifyEvents),
                new SelfCheckStep("live files", SelfCheckSteps::verifyLiveFiles),
                new SelfCheckStep("gatekeeper", SelfCheckSteps::verifyGatekeeper),
                new SelfCheckStep("proxy", ProxyImageFiles::writeTo),
                new SelfCheckStep("password", folder -> verifyPassword()),
                new SelfCheckStep("board", BoardSelfCheck::verifyBoard));
    }

    private static void verifyVersion() {
        if (FactoryVersion.current().equals(UNKNOWN_VERSION)) {
            throw new IllegalStateException("The program has no version.");
        }
    }

    /** The built-in definition and the default .factory come from the resources, and Jackson reads their YAML. */
    private static void verifyDefinition() throws Exception {
        BuiltInDefinition.load();
        GeneratedFactoryFolder.verifyLoads(DefaultFactoryFolder.files(RepositoryBuild.MAVEN, "main"));
    }

    /** Jackson writes a record into the comment, and reads it again with reflection. Each bound type has a value. */
    private static void verifyStatusComment() {
        IssueRecord record = IssueRecord.queued(1, "coding")
                .withMove("coding", Optional.of(ActionType.CODING), "in-progress")
                .withPendingPrompt(PendingPrompt.FIX)
                .withLive(new LiveSession("0123abcd", Optional.of("https://claude.ai/code/session"), LivePlace.TERMINAL))
                .withHandOver(HandOver.RELEASED)
                .withReview("correctness", Verdict.APPROVE)
                .withRisk(RiskLevel.LOW, true, List.of("A small change."))
                .withNote("The self-check wrote this record.")
                .withDefinitionVersion(LocalVersion.of("0".repeat(64)))
                .withFeature(Optional.of(new FeatureTarget(2, "feature/self-check")));
        String body = StatusComment.render(record, Map.of(), List.of("correctness"));
        verifyKeyOfTheDefinitionVersion(body);
        IssueRecord readRecord = StatusComment.findRecord(List.of(new IssueComment(1, CHECK_LOGIN, body)), CHECK_LOGIN)
                .orElseThrow(() -> new IllegalStateException("The status comment has no record."));
        if (!readRecord.equals(record)) {
            throw new IllegalStateException("The record of the status comment changed: " + readRecord);
        }
    }

    /** The jar and the native program must agree on the key, so each one reads the versions of the other. */
    private static void verifyKeyOfTheDefinitionVersion(String body) {
        if (!body.contains("\"" + DEFINITION_VERSION_KEY + "\":")) {
            throw new IllegalStateException("The status comment has no key " + DEFINITION_VERSION_KEY + ".");
        }
    }

    /** The worker keeps the findings of a review in pending-findings.json with the same Jackson binding. */
    private static void verifyFindings() throws Exception {
        List<Finding> findings = List.of(new Finding("A title", "A detail."));
        List<Finding> readFindings = MAPPER.readValue(MAPPER.writeValueAsString(findings), new TypeReference<>() {
        });
        if (!readFindings.equals(findings)) {
            throw new IllegalStateException("The findings changed: " + readFindings);
        }
    }

    private static void verifyEvents(Path folder) throws Exception {
        EventsFile eventsFile = EventsFile.inWorkFolder(folder);
        new WorkerEvents(eventsFile, Clock.systemUTC()).writeWorkerStart(FactoryVersion.current(), CHECK_REPOSITORY);
        List<String> lines = Files.exists(eventsFile.file()) ? Files.readAllLines(eventsFile.file()) : List.of();
        if (lines.size() != 1) {
            throw new IllegalStateException("The events file has " + lines.size() + " lines, not 1.");
        }
        JsonNode event = MAPPER.readTree(lines.getFirst());
        if (!event.isObject() || event.isEmpty()) {
            throw new IllegalStateException("The event is not a JSON object: " + lines.getFirst());
        }
    }

    /**
     * The login of the board uses PBKDF2 and SecureRandom. A fast iteration count keeps the step short. Each call
     * clears its password array, so each call gets a new array.
     */
    private static void verifyPassword() {
        String password = "a password of the self-check";
        PasswordHash hash = PasswordHash.parse(PasswordHash.create(password.toCharArray(), CHECK_ITERATIONS).format());
        if (!hash.matches(password.toCharArray()) || hash.matches("another password".toCharArray())) {
            throw new IllegalStateException("The password hash does not match its password.");
        }
    }

    private static void verifyLiveFiles(Path folder) {
        new LiveFiles(new SameUserLiveFolder(folder.resolve("live"))).install();
    }

    /** The gatekeeper needs git, and its hooks come from the resources. */
    private static void verifyGatekeeper(Path folder) {
        Path gatekeeper = folder.resolve("gatekeeper.git");
        Gatekeeper.ensure(gatekeeper, "git@github.com:" + CHECK_REPOSITORY + ".git");
        if (!Files.isExecutable(gatekeeper.resolve("hooks/pre-receive"))) {
            throw new IllegalStateException("The gatekeeper has no executable pre-receive hook.");
        }
    }
}
