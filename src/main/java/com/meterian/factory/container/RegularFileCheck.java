package com.meterian.factory.container;

/** The script that tells if a path in a container is a regular file. A symbolic link counts as a missing file. */
final class RegularFileCheck {

    /** Parameter: the path. The script writes the word present only for a regular file. */
    static final String SCRIPT = """
            if [ -f "$1" ] && [ ! -L "$1" ]; then echo present; fi
            """;

    private static final String PRESENT = "present";

    private RegularFileCheck() {
    }

    /** @param output the output of the script */
    static boolean isPresent(String output) {
        return output.strip().equals(PRESENT);
    }
}
