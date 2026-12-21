package com.meterian.factory.environment;

import com.meterian.factory.agent.ContinueMarkerWatcher;
import com.meterian.factory.file.AtomicFileWriter;
import com.meterian.factory.file.PrivateFolderRule;
import com.meterian.factory.file.PrivateFolderRule.ProcessIdentity;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;

/** The live folder on the machine. All issues share it, and the file names have the issue number. */
public final class SameUserLiveFolder implements LiveFolder {

    private static final String PRIVATE_DIRECTORY_PERMISSIONS = "rwx------";

    private final Path liveDirectory;

    public SameUserLiveFolder(Path liveDirectory) {
        this.liveDirectory = liveDirectory.toAbsolutePath();
    }

    /** Fails closed when another user could replace a launch script in the live folder. */
    @Override
    public void prepare() {
        try {
            if (Files.isSymbolicLink(liveDirectory)) {
                throw new IllegalStateException(
                        "The live folder " + liveDirectory + " is a symbolic link. Use a real folder.");
            }
            verifyParentsArePrivate();
            if (Files.exists(liveDirectory, LinkOption.NOFOLLOW_LINKS)) {
                verifyLiveDirectoryIsPrivate();
            } else {
                createPrivateDirectories(liveDirectory);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot prepare the live folder " + liveDirectory, exception);
        }
    }

    /** Another user must not rename or replace the live folder, or a folder above it. A link is judged by its target. */
    private void verifyParentsArePrivate() throws IOException {
        ProcessIdentity identity = ProcessIdentity.current();
        for (Path parent = findNearestExistingParent().toRealPath(); parent != null; parent = parent.getParent()) {
            int mode = PrivateFolderRule.readMode(parent);
            int ownerId = (Integer) Files.getAttribute(parent, "unix:uid", LinkOption.NOFOLLOW_LINKS);
            int groupId = (Integer) Files.getAttribute(parent, "unix:gid", LinkOption.NOFOLLOW_LINKS);
            String groupName = PrivateFolderRule.readGroupName(parent);
            if (!PrivateFolderRule.isSafe(mode, ownerId, groupId, groupName, identity)) {
                throw new IllegalStateException(describeUnsafeParent(parent, mode, groupName));
            }
        }
    }

    private Path findNearestExistingParent() {
        Path parent = liveDirectory.getParent();
        while (!Files.exists(parent)) {
            parent = parent.getParent();
        }
        return parent;
    }

    static String describeUnsafeParent(Path parent, int mode, String groupName) {
        String writer = PrivateFolderRule.isWritableByOthers(mode) ? "others" : "the group " + groupName;
        return "The folder " + parent + " can be written by " + writer + ". Run: chmod go-w " + parent
                + ", or choose a live-directory in a private folder.";
    }

    private void verifyLiveDirectoryIsPrivate() throws IOException {
        if (isWritableByGroupOrOthers(liveDirectory) || !isOwnedByCurrentUser(liveDirectory)) {
            throw new IllegalStateException("The live folder " + liveDirectory + " must belong to the current user"
                    + " and must not be writable by the group or by others. Run: chmod 700 " + liveDirectory);
        }
    }

    private static boolean isWritableByGroupOrOthers(Path directory) throws IOException {
        return Files.getPosixFilePermissions(directory, LinkOption.NOFOLLOW_LINKS).stream()
                .anyMatch(permission -> permission == PosixFilePermission.GROUP_WRITE
                        || permission == PosixFilePermission.OTHERS_WRITE);
    }

    private static boolean isOwnedByCurrentUser(Path directory) throws IOException {
        return Files.getAttribute(directory, "unix:uid", LinkOption.NOFOLLOW_LINKS)
                .equals(ProcessIdentity.current().userId());
    }

    /** Each folder that does not exist yet gets the mode 0700, also the parents. */
    private static void createPrivateDirectories(Path directory) throws IOException {
        Path parent = directory.getParent();
        if (parent != null && !Files.exists(parent)) {
            createPrivateDirectories(parent);
        }
        Files.createDirectory(directory, PosixFilePermissions.asFileAttribute(
                PosixFilePermissions.fromString(PRIVATE_DIRECTORY_PERMISSIONS)));
    }

    @Override
    public Path resolve(String fileName) {
        return liveDirectory.resolve(fileName);
    }

    @Override
    public void writeShared(LiveFile file) throws IOException {
        writeFile(file);
    }

    @Override
    public void write(int issueNumber, LiveFile file) throws IOException {
        writeFile(file);
    }

    @Override
    public void prepareIssue(int issueNumber) {
        // All issues share the folder, and the start of the worker made it ready.
    }

    @Override
    public void writeForTheWorker(LiveFile file) throws IOException {
        writeFile(file);
    }

    @Override
    public boolean exists(int issueNumber, String fileName) {
        return Files.exists(resolve(fileName));
    }

    @Override
    public void delete(int issueNumber, String fileName) throws IOException {
        Files.deleteIfExists(resolve(fileName));
    }

    @Override
    public ContinueRequestWatcher createContinueWatcher(Runnable listener) {
        return new ContinueMarkerWatcher(liveDirectory, listener);
    }

    private void writeFile(LiveFile file) throws IOException {
        AtomicFileWriter.write(resolve(file.name()), file.content(), file.permissions());
    }
}
