package com.meterian.factory.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.process.OperatingSystem;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

class DefaultTerminalCommandTest {

    @Test
    void linuxUsesGnomeTerminal() {
        assertThat(DefaultTerminalCommand.findFor(OperatingSystem.LINUX)).containsExactly("gnome-terminal", "--");
    }

    @Test
    void macosUsesTheTerminalApplication() {
        assertThat(DefaultTerminalCommand.findFor(OperatingSystem.MACOS))
                .startsWith("osascript")
                .contains("tell application \"Terminal\"", "do script commandText");
    }

    /** The script returns the text and does not open a window. */
    @Test
    @EnabledOnOs(OS.MAC)
    void theMacosScriptQuotesEachArgument() throws Exception {
        List<String> command = new ArrayList<>();
        for (String word : DefaultTerminalCommand.findFor(OperatingSystem.MACOS)) {
            command.add(replaceTheWindowWithAnAnswer(word));
        }
        command.addAll(List.of("tmux", "-L", "it's a server", "attach"));

        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

        assertThat(process.waitFor()).as(output).isZero();
        assertThat(output.strip()).isEqualTo("'tmux' '-L' 'it'\\''s a server' 'attach'");
    }

    private static String replaceTheWindowWithAnAnswer(String word) {
        return switch (word) {
            case "tell application \"Terminal\"" -> "tell me";
            case "do script commandText" -> "return commandText";
            case "activate" -> "";
            default -> word;
        };
    }
}
