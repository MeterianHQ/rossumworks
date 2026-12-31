package com.meterian.factory;

import com.meterian.factory.account.AvatarImage;
import com.meterian.factory.account.FactoryAccount;
import com.meterian.factory.agent.LiveFiles;
import com.meterian.factory.agent.LiveSessions;
import com.meterian.factory.agent.UnavailableLiveSessions;
import com.meterian.factory.configuration.ConfigurationLoader;
import com.meterian.factory.configuration.FactoryConfiguration;
import com.meterian.factory.definition.BuiltInDefinition;
import com.meterian.factory.definition.DefinitionLookup;
import com.meterian.factory.definition.FactoryDefinition;
import com.meterian.factory.environment.SameUserLiveFolder;
import com.meterian.factory.environment.SameUserSessionFiles;
import com.meterian.factory.github.Issue;
import com.meterian.factory.github.RequestLabels;
import com.meterian.factory.state.IssueRecord;
import com.meterian.factory.web.LabelWriter;
import com.meterian.factory.web.WebServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The step board of the command self-check: the worker serves the board with one card, on a free loopback port. */
final class BoardSelfCheck {

    private static final String LOOPBACK_ADDRESS = "127.0.0.1";
    private static final String CARD_TITLE = "The card of the self-check";
    private static final List<String> OTHER_PATHS = List.of("/console", "/console/lines",
            "/console/content", "/settings", "/settings/content", "/settings/avatar", "/board",
            "/board?view=classic", "/board?view=factory-floor", "/reviews/1", "/page.css", "/page.js", "/live.js",
            "/floor.css", "/floor-belt.js", "/floor.js");
    private static final String ONE_PIXEL_IMAGE = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJ"
            + "AAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";
    private static final int HTTP_OK = 200;

    private BoardSelfCheck() {
    }

    static void verifyBoard(Path folder) throws Exception {
        FactoryConfiguration configuration = ConfigurationLoader.load(writeWorkerFile(folder, findFreePort()));
        Main.SharedState shared = Main.SharedState.create(configuration);
        FactoryDefinition definition = BuiltInDefinition.load();
        shared.board().recordIssue(new Issue(1, CARD_TITLE, "", Set.of(RequestLabels.FACTORY)),
                IssueRecord.queued(1, definition.workflow().start()));
        WebServer server = Main.createWebServer(configuration, shared, createLiveSessions(folder), false,
                refuseLabels(), DefinitionLookup.builtInOnly(definition), Optional::empty, () -> 0, () -> 0, () -> { },
                new SameUserSessionFiles(folder.resolve("claude-home")), createAccount()).orElseThrow();
        server.start();
        try {
            verifyPages(URI.create("http://" + LOOPBACK_ADDRESS + ":" + server.port()));
        } finally {
            server.stop();
        }
    }

    /** The avatar is a built-in image, so the self-check needs no network. */
    private static FactoryAccount createAccount() {
        AvatarImage avatar = new AvatarImage("image/png", Base64.getDecoder().decode(ONE_PIXEL_IMAGE));
        return new FactoryAccount("self-check", () -> Optional.of(avatar));
    }

    private static LiveSessions createLiveSessions(Path folder) {
        return new UnavailableLiveSessions(new LiveFiles(new SameUserLiveFolder(folder.resolve("live"))));
    }

    /** The web section has no password, so the page needs no login. */
    private static Path writeWorkerFile(Path folder, int port) throws IOException {
        return Files.writeString(folder.resolve("worker.yaml"), """
                repository: %s
                work-directory: %s
                gatekeeper-directory: %s
                web:
                  address: %s
                  port: %d
                """.formatted(SelfCheckSteps.CHECK_REPOSITORY, folder.resolve("work"),
                folder.resolve("gatekeeper.git"), LOOPBACK_ADDRESS, port));
    }

    private static int findFreePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    private static LabelWriter refuseLabels() {
        return (issueNumber, label) -> {
            throw new IllegalStateException("The self-check adds no label.");
        };
    }

    private static void verifyPages(URI base) throws IOException, InterruptedException {
        HttpClient client = Main.createHttpClient();
        String page = fetch(client, base.resolve("/"));
        if (!page.contains(CARD_TITLE)) {
            throw new IllegalStateException("The board does not show the card.");
        }
        for (String path : OTHER_PATHS) {
            fetch(client, base.resolve(path));
        }
    }

    private static String fetch(HttpClient client, URI address) throws IOException, InterruptedException {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(address).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != HTTP_OK) {
            throw new IllegalStateException(address.getRawPath()
                    + Optional.ofNullable(address.getRawQuery()).map(query -> "?" + query).orElse("")
                    + " gave the status " + response.statusCode() + ".");
        }
        return response.body();
    }
}
