package com.meterian.factory.container;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/** Finds the containers and the networks of the issues in Docker. */
final class ContainerFinder {

    private static final String SEPARATOR = "\t";
    private static final String NETWORK_SEPARATOR = ",";
    private static final String RUNNING = "running";

    private final DockerCommand docker;

    ContainerFinder(DockerCommand docker) {
        this.docker = docker;
    }

    Optional<ExistingContainer> findContainer(String name) {
        String format = String.join(SEPARATOR, "{{.Names}}", showLabel(ContainerLabels.WORK_FOLDER),
                showLabel(ContainerLabels.SETTINGS_HASH), "{{.State}}", "{{.Networks}}");
        return docker.run(List.of("container", "ls", "--all", "--filter", "name=" + name, "--format", format))
                .lines()
                .map(ContainerFinder::parseContainer)
                .filter(container -> container.name().equals(name))
                .findFirst();
    }

    /** A container refers to its network by the ID, so another network with the same name is not its network. */
    boolean hasItsNetwork(String containerName) {
        String networkId = docker.run(List.of("container", "inspect", "--format",
                "{{range .NetworkSettings.Networks}}{{.NetworkID}}{{end}}", containerName)).strip();
        return docker.run(List.of("network", "ls", "--no-trunc", "--quiet")).lines().anyMatch(networkId::equals);
    }

    /** True when the memory limit of the container ended a process since its last start. */
    boolean hasReachedTheMemoryLimit(String name) {
        String answer = docker.run(List.of("container", "inspect", "--format", "{{.State.OOMKilled}}", name));
        return Boolean.parseBoolean(answer.strip());
    }

    /** The work folder in the label of the network. It is empty text for a network without the label. */
    Optional<String> findWorkFolderOfNetwork(String name) {
        String format = String.join(SEPARATOR, "{{.Name}}", showLabel(ContainerLabels.WORK_FOLDER));
        return docker.run(List.of("network", "ls", "--filter", "name=" + name, "--format", format)).lines()
                .map(line -> line.split(SEPARATOR, -1))
                .filter(fields -> fields[0].equals(name))
                .map(fields -> fields[1])
                .findFirst();
    }

    /** The name of each container and network of the work folder, with the number of its issue. */
    Map<String, Integer> findIssueNumbers(Path workFolder) {
        Map<String, Integer> issueNumbers = new TreeMap<>();
        issueNumbers.putAll(listIssueNumbers(workFolder, "{{.Names}}", "container", "ls", "--all"));
        issueNumbers.putAll(listNetworks(workFolder));
        return issueNumbers;
    }

    /** The names of the networks of the issues of the work folder. */
    Set<String> findNetworks(Path workFolder) {
        return listNetworks(workFolder).keySet();
    }

    private Map<String, Integer> listNetworks(Path workFolder) {
        return listIssueNumbers(workFolder, "{{.Name}}", "network", "ls");
    }

    private Map<String, Integer> listIssueNumbers(Path workFolder, String showName, String... listCommand) {
        List<String> filters = List.of("--filter", "label=" + ContainerLabels.WORK_FOLDER + "=" + workFolder,
                "--filter", "label=" + ContainerLabels.ISSUE,
                "--format", showName + SEPARATOR + showLabel(ContainerLabels.ISSUE));
        Map<String, Integer> issueNumbers = new TreeMap<>();
        docker.run(join(List.of(listCommand), filters)).lines()
                .map(line -> line.split(SEPARATOR))
                .forEach(fields -> issueNumbers.put(fields[0], Integer.valueOf(fields[1])));
        return issueNumbers;
    }

    private static List<String> join(List<String> first, List<String> second) {
        return Stream.concat(first.stream(), second.stream()).toList();
    }

    private static ExistingContainer parseContainer(String line) {
        String[] fields = line.split(SEPARATOR, -1);
        return new ExistingContainer(fields[0], fields[1], fields[2], fields[3].equals(RUNNING),
                List.of(fields[4].split(NETWORK_SEPARATOR)));
    }

    private static String showLabel(String label) {
        return "{{.Label \"" + label + "\"}}";
    }
}
