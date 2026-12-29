package com.meterian.factory.configuration;

import com.meterian.factory.container.AllowedHost;
import com.meterian.factory.container.ContainerSettings;
import com.meterian.factory.container.ReadOnlyMount;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Reads the section isolation of worker.yaml: the isolation mode, and the settings of the containers. */
final class IsolationSectionReader {

    /**
     * The isolation of the worker.
     *
     * @param containerSettings present only in the mode container
     */
    record Isolation(IsolationMode mode, Optional<ContainerSettings> containerSettings) {
    }

    static final String DEFAULT_MEMORY = "6g";

    private static final String SAME_USER = "same-user";
    private static final String CONTAINER = "container";
    private static final String MODE_KEY = "mode";
    private static final String IMAGE_KEY = "image";
    private static final String MEMORY_KEY = "memory";
    private static final String ALLOWED_HOSTS_KEY = "allowed-hosts";
    private static final String READ_ONLY_MOUNTS_KEY = "read-only-mounts";
    private static final Set<String> CONTAINER_KEYS =
            Set.of(MODE_KEY, IMAGE_KEY, MEMORY_KEY, ALLOWED_HOSTS_KEY, READ_ONLY_MOUNTS_KEY);
    /** The form of Docker, for example 512m or 6g. Docker refuses less than 6 MB. */
    private static final Pattern MEMORY = Pattern.compile("[1-9][0-9]*[kKmMgG]");

    private final ReadOnlyMountRules mountRules;

    IsolationSectionReader(ReadOnlyMountRules mountRules) {
        this.mountRules = mountRules;
    }

    Isolation read(ConfigurationSection root) throws ConfigurationException {
        Optional<ConfigurationSection> section = root.findSection("isolation");
        String mode = section.isEmpty() ? SAME_USER : section.get().findText(MODE_KEY).orElse(SAME_USER);
        return switch (mode) {
            case SAME_USER -> readSameUser(section);
            case CONTAINER -> new Isolation(IsolationMode.CONTAINER, Optional.of(readContainer(section.get())));
            case "separate-user" -> throw new ConfigurationException(
                    "The isolation.mode separate-user is not available in this version.");
            default -> throw new ConfigurationException("Unknown isolation.mode " + mode
                    + ". Write same-user or container.");
        };
    }

    private static Isolation readSameUser(Optional<ConfigurationSection> section) throws ConfigurationException {
        Set<String> otherKeys = new TreeSet<>(section.map(ConfigurationSection::listKeys).orElse(Set.of()));
        otherKeys.remove(MODE_KEY);
        if (!otherKeys.isEmpty()) {
            throw new ConfigurationException("The isolation.mode same-user does not use the keys isolation."
                    + String.join(", isolation.", otherKeys) + ". Remove them, or set isolation.mode to container.");
        }
        return new Isolation(IsolationMode.SAME_USER, Optional.empty());
    }

    private ContainerSettings readContainer(ConfigurationSection section) throws ConfigurationException {
        verifyKnownKeys(section);
        return new ContainerSettings(section.requireText(IMAGE_KEY), readMemory(section), readMounts(section),
                readAllowedHosts(section));
    }

    private static void verifyKnownKeys(ConfigurationSection section) throws ConfigurationException {
        Set<String> unknownKeys = new TreeSet<>(section.listKeys());
        unknownKeys.removeAll(CONTAINER_KEYS);
        if (!unknownKeys.isEmpty()) {
            throw new ConfigurationException("Unknown keys isolation." + String.join(", isolation.", unknownKeys)
                    + ". The known keys are " + String.join(", ", new TreeSet<>(CONTAINER_KEYS)) + ".");
        }
    }

    private static String readMemory(ConfigurationSection section) throws ConfigurationException {
        String memory = section.findText(MEMORY_KEY).orElse(DEFAULT_MEMORY);
        if (!MEMORY.matcher(memory).matches()) {
            throw section.createInvalidKeyException(MEMORY_KEY, "must be a number with the unit k, m, or g, for"
                    + " example 6g");
        }
        return memory;
    }

    private static List<AllowedHost> readAllowedHosts(ConfigurationSection section) throws ConfigurationException {
        List<AllowedHost> hosts = new ArrayList<>();
        for (String name : section.findTextList(ALLOWED_HOSTS_KEY).orElse(List.of())) {
            try {
                hosts.add(new AllowedHost(name));
            } catch (IllegalArgumentException exception) {
                throw new ConfigurationException("isolation.allowed-hosts: " + exception.getMessage());
            }
        }
        return hosts;
    }

    private List<ReadOnlyMount> readMounts(ConfigurationSection section) throws ConfigurationException {
        List<ReadOnlyMount> mounts = new ArrayList<>();
        for (ConfigurationSection mountSection : section.findSectionList(READ_ONLY_MOUNTS_KEY)) {
            ReadOnlyMount mount = new ReadOnlyMount(mountSection.requirePath("host"),
                    normalizeContainerFolder(mountSection.requireText(CONTAINER)));
            mountRules.verify(mount);
            mounts.add(mount);
        }
        return mounts;
    }

    /** The mount table of the kernel has the clean path: no "/" at the end, no "//", and no "..". */
    private static String normalizeContainerFolder(String containerFolder) {
        return Path.of(containerFolder).normalize().toString();
    }
}
