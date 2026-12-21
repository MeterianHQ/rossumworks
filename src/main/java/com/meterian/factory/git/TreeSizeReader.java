package com.meterian.factory.git;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * Adds the sizes of all the files of a tree, as git writes them to a worktree. Each name also counts, so that a tree
 * with a very large number of empty files or folders has a large size.
 */
final class TreeSizeReader implements GitProcess.OutputReader<Long> {

    private static final char END_OF_FACTS = '\t';
    private static final char END_OF_NAME = '\0';
    private static final int DECIMAL = 10;

    private final long maximumBytes;

    /** @param maximumBytes the reader stops at the first file that gives a larger sum */
    TreeSizeReader(long maximumBytes) {
        this.maximumBytes = maximumBytes;
    }

    /** The arguments of git that give the output of this reader. */
    static List<String> createArguments(String commit) {
        return List.of("ls-tree", "-r", "-t", "-l", "-z", "--full-tree", commit);
    }

    /** One entry is: mode, type, object, and size with spaces between them, a tab, the name, and a zero byte. */
    @Override
    public Long read(InputStream output) throws IOException {
        InputStream buffered = new BufferedInputStream(output);
        long sum = 0;
        long fileSize = 0;
        boolean isInTheName = false;
        int next;
        while (sum <= maximumBytes && (next = buffered.read()) >= 0) {
            if (isInTheName) {
                sum++;
                isInTheName = next != END_OF_NAME;
            } else if (next == END_OF_FACTS) {
                sum += fileSize;
                fileSize = 0;
                isInTheName = true;
            } else {
                fileSize = addDigit(fileSize, next);
            }
        }
        return sum;
    }

    /** Each other character starts a new number. Thus the last number before the tab is the size. */
    private static long addDigit(long number, int character) {
        return Character.isDigit(character) ? number * DECIMAL + Character.digit(character, DECIMAL) : 0;
    }
}
