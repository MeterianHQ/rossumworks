package com.meterian.factory.configuration;

import com.meterian.factory.process.OperatingSystem;
import java.util.List;

/** The terminal command of the live mode when worker.yaml has none. The worker adds the attach command at its end. */
final class DefaultTerminalCommand {

    private static final List<String> GNOME_TERMINAL = List.of("gnome-terminal", "--");

    /** The script quotes each argument, because Terminal gives the text to a shell. */
    private static final List<String> MACOS_TERMINAL = List.of("osascript",
            "-e", "on run arguments",
            "-e", "set commandText to \"\"",
            "-e", "repeat with argument in arguments",
            "-e", "set commandText to commandText & quoted form of argument & space",
            "-e", "end repeat",
            "-e", "tell application \"Terminal\"",
            "-e", "do script commandText",
            "-e", "activate",
            "-e", "end tell",
            "-e", "end run");

    private DefaultTerminalCommand() {
    }

    static List<String> findFor(OperatingSystem operatingSystem) {
        return switch (operatingSystem) {
            case LINUX -> GNOME_TERMINAL;
            case MACOS -> MACOS_TERMINAL;
        };
    }
}
