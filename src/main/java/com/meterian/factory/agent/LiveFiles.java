package com.meterian.factory.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.meterian.factory.environment.LiveFile;
import com.meterian.factory.environment.LiveFolder;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;

/** The files of live mode: the factory plugin, the continue hook, and the settings and marker of each issue. */
public final class LiveFiles {

    private static final String PLUGIN_FOLDER_NAME = "plugin";
    private static final String HOOK_FILE_NAME = "continue-hook.sh";
    private static final String DECISIONS_REMINDER_FILE_NAME = "decisions-reminder.md";
    private static final Pattern CONTINUE_MARKER_NAME = Pattern.compile("issue-\\d+\\.continue");
    private static final String FILE_PERMISSIONS = "rw-r--r--";
    private static final String EXECUTABLE_PERMISSIONS = "rwxr-xr-x";
    private static final String PRIVATE_FILE_PERMISSIONS = "rw-------";
    private static final String PRIVATE_EXECUTABLE_PERMISSIONS = "rwx------";

    private final LiveFolder liveFolder;

    public LiveFiles(LiveFolder liveFolder) {
        this.liveFolder = liveFolder;
    }

    /** Fails closed when another user could replace a launch script in the live folder. */
    public void install() {
        liveFolder.prepare();
        writeResource("plugin.json", PLUGIN_FOLDER_NAME + "/.claude-plugin/plugin.json", FILE_PERMISSIONS);
        writeResource("continue.md", PLUGIN_FOLDER_NAME + "/commands/continue.md", FILE_PERMISSIONS);
        writeResource("how-the-factory-works.md", PLUGIN_FOLDER_NAME + "/skills/how-the-factory-works/SKILL.md",
                FILE_PERMISSIONS);
        writeResource(HOOK_FILE_NAME, HOOK_FILE_NAME, EXECUTABLE_PERMISSIONS);
        writeResource(DECISIONS_REMINDER_FILE_NAME, DECISIONS_REMINDER_FILE_NAME, FILE_PERMISSIONS);
    }

    /** Runs before each open of a live conversation, and before the other files of the issue. */
    public void prepareIssue(int issueNumber) {
        try {
            liveFolder.prepareIssue(issueNumber);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot prepare the live files of the issue " + issueNumber, exception);
        }
    }

    public Path pluginDirectory() {
        return liveFolder.resolve(PLUGIN_FOLDER_NAME);
    }

    /** Writes the settings file of the issue and returns its path. */
    public Path writeSettingsFile(int issueNumber) {
        return write(issueNumber, new LiveFile("issue-" + issueNumber + ".settings.json",
                createSettings(issueNumber), FILE_PERMISSIONS));
    }

    /** Writes the launch script of the issue and returns its path. Only the owner can read it: it holds the environment. */
    public Path writeLaunchScript(int issueNumber, String content) {
        return write(issueNumber, new LiveFile("issue-" + issueNumber + ".launch.sh",
                content.getBytes(StandardCharsets.UTF_8), PRIVATE_EXECUTABLE_PERMISSIONS));
    }

    /** The marker is outside the worktree, so the agent does not see it in its folder. */
    public Path continueMarker(int issueNumber) {
        return liveFolder.resolve(continueMarkerName(issueNumber));
    }

    /** The name of the marker in the live folder. */
    public static String continueMarkerName(int issueNumber) {
        return "issue-" + issueNumber + ".continue";
    }

    static boolean isContinueMarkerName(String fileName) {
        return CONTINUE_MARKER_NAME.matcher(fileName).matches();
    }

    public boolean isContinueRequested(int issueNumber) {
        return liveFolder.exists(issueNumber, continueMarkerName(issueNumber));
    }

    /** Writes the marker that the hook writes. Only the owner can read it. */
    public void requestContinue(int issueNumber) {
        LiveFile marker = new LiveFile(continueMarkerName(issueNumber),
                LocalDate.now().toString().getBytes(StandardCharsets.UTF_8), PRIVATE_FILE_PERMISSIONS);
        try {
            liveFolder.writeForTheWorker(marker);
        } catch (IOException exception) {
            throw createWriteFailure(marker, exception);
        }
    }

    public void clearContinueRequest(int issueNumber) {
        try {
            liveFolder.delete(issueNumber, continueMarkerName(issueNumber));
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot delete the marker " + continueMarker(issueNumber), exception);
        }
    }

    private Path hookFile() {
        return liveFolder.resolve(HOOK_FILE_NAME);
    }

    private Path decisionsReminderFile() {
        return liveFolder.resolve(DECISIONS_REMINDER_FILE_NAME);
    }

    private byte[] createSettings(int issueNumber) {
        ObjectMapper mapper = new ObjectMapper();
        ObjectNode hooks = mapper.createObjectNode();
        hooks.set("UserPromptSubmit", createHookGroups(mapper,
                List.of(hookFile().toString(), continueMarker(issueNumber).toString())));
        // Claude gives the output of this hook to the agent at each start, and again after it compacts the session.
        hooks.set("SessionStart", createHookGroups(mapper, List.of("cat", decisionsReminderFile().toString())));
        ObjectNode root = mapper.createObjectNode();
        root.set("hooks", hooks);
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot create the settings of the issue " + issueNumber, exception);
        }
    }

    private static ArrayNode createHookGroups(ObjectMapper mapper, List<String> commandWords) {
        ObjectNode hook = mapper.createObjectNode();
        hook.put("type", "command");
        hook.put("command", ShellQuoting.join(commandWords));
        ObjectNode group = mapper.createObjectNode();
        group.set("hooks", mapper.createArrayNode().add(hook));
        return mapper.createArrayNode().add(group);
    }

    private void writeResource(String resourceName, String fileName, String permissions) {
        LiveFile file = new LiveFile(fileName, readResource(resourceName), permissions);
        try {
            liveFolder.writeShared(file);
        } catch (IOException exception) {
            throw createWriteFailure(file, exception);
        }
    }

    /** Writes the file of the issue and returns its path. */
    private Path write(int issueNumber, LiveFile file) {
        try {
            liveFolder.write(issueNumber, file);
            return liveFolder.resolve(file.name());
        } catch (IOException exception) {
            throw createWriteFailure(file, exception);
        }
    }

    private UncheckedIOException createWriteFailure(LiveFile file, IOException exception) {
        return new UncheckedIOException("Cannot write the live file " + liveFolder.resolve(file.name()), exception);
    }

    private byte[] readResource(String resourceName) {
        try (InputStream source = LiveFiles.class.getResourceAsStream("/live/" + resourceName)) {
            if (source == null) {
                throw new IllegalStateException("The resource " + resourceName + " is missing");
            }
            return source.readAllBytes();
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read the resource " + resourceName, exception);
        }
    }
}
