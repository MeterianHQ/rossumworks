package com.meterian.factory.setup;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Reads a git setting of the user with git config, with the settings of the user and of the folder. Unlike the git
 * of the factory, it reads the global settings: they are the source of the proposal.
 */
public final class ProcessGitSettingReader implements UserCommitIdentity.GitSettingReader {

    private final Path folder;

    public ProcessGitSettingReader(Path folder) {
        this.folder = folder;
    }

    /** Empty when the setting does not exist, or when git cannot run. */
    @Override
    public Optional<String> read(String key) {
        try {
            Process process = new ProcessBuilder("git", "config", "--get", key)
                    .directory(folder.toFile())
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            process.getOutputStream().close();
            String value = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
            return process.waitFor() == 0 && !value.isEmpty() ? Optional.of(value) : Optional.empty();
        } catch (IOException exception) {
            return Optional.empty();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }
}
