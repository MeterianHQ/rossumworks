package com.meterian.factory.container;

import static org.assertj.core.api.Assertions.assertThat;

import com.meterian.factory.configuration.RepositoryName;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Point 7 of the integration tests of the design, in a real Docker. A container with the names allowed.test and
 * refused.test takes the place of the internet, so the tests need no connection to it.
 */
class NetworkFilterDockerTest {

    private static final String SERVER_ANSWER = "hello";
    private static final String REFUSED = "HTTP/1\\.[01] [45]\\d\\d (?s).*";

    private static RealDocker docker;
    private static String image;

    @TempDir
    Path directory;

    private final RepositoryName repository = new RepositoryName("Tests", UUID.randomUUID().toString());
    private final String namePrefix = "rossumworks-tests-" + repository.name();
    private final String container = namePrefix + "-issue-7";
    private final String otherContainer = namePrefix + "-issue-8";
    private final String server = namePrefix + "-server";
    private String proxy;
    private Path workFolder;
    private IssueContainers containers;

    @BeforeAll
    static void buildImage() {
        docker = RealDocker.requireOrSkip();
        image = docker.buildImage("normal-user");
    }

    @BeforeEach
    void prepareContainer() throws IOException {
        workFolder = Files.createDirectory(directory.resolve("work"));
        proxy = new ContainerNames(repository).nameProxyContainer(workFolder);
        Files.createDirectory(workFolder.resolve("issue-7"));
        Files.createDirectory(workFolder.resolve("issue-8"));
        containers = createContainers("allowed.test");
        containers.prepare(7, false);
    }

    @AfterEach
    void removeEverything() throws IOException {
        Files.delete(workFolder.resolve("issue-7"));
        Files.delete(workFolder.resolve("issue-8"));
        containers.removeWithoutWorktree();
        docker.run("container", "rm", "--force", proxy, server);
        docker.run("network", "rm", "--force", server);
        docker.run("volume", "rm", "--force", new ContainerNames(repository).nameClaudeVolume());
    }

    @Test
    void theProxyConnectsOnlyToPort443OfAnAllowedHost() {
        startServer();

        assertThat(openTunnel(container, "allowed.test:443")).contains(" 200 ").endsWith(SERVER_ANSWER);
        assertThat(openTunnel(container, "refused.test:443")).matches(REFUSED);
        assertThat(openTunnel(container, "allowed.test:8080")).matches(REFUSED);
        assertThat(openTunnel(container, "allowed.test.refused.test:443")).matches(REFUSED);
        assertThat(openTunnel(container, readAddress(server, server) + ":443")).matches(REFUSED);
    }

    /** The option ConnectPort of tinyproxy does not limit these requests. */
    @Test
    void theProxyRefusesEachRequestWithoutATunnel() {
        startServer();

        for (String target : List.of("http://allowed.test/", "http://allowed.test:443/", "http://allowed.test:8080/",
                "ftp://allowed.test/", "allowed.test:443", "/")) {
            assertThat(sendToTheProxy(container, "GET " + target + " HTTP/1.1\\r\\nHost: allowed.test\\r\\n\\r\\n"))
                    .as(target).matches(REFUSED).doesNotContain(SERVER_ANSWER);
        }
    }

    @Test
    void aContainerCannotConnectToTheContainerOfAnotherIssue() {
        containers.prepare(8, false);
        docker.run("container", "exec", "--detach", otherContainer, "nc", "-lk", "-p", "9000", "-e", "echo",
                SERVER_ANSWER);
        String otherAddress = readAddress(otherContainer, otherContainer);

        assertThat(findReachable(otherContainer, 9000, List.of(otherAddress))).isEqualTo(otherAddress);
        assertThat(findReachable(container, 9000, List.of(otherAddress, otherContainer))).isEmpty();
    }

    @Test
    void aContainerCannotConnectToAServiceOnTheHost() throws IOException {
        try (ServerSocket service = new ServerSocket(0)) {
            List<String> addresses = listAddressesOfTheHost();
            for (String address : addresses) {
                new Socket(address, service.getLocalPort()).close();
            }
            addresses.add(nameFirstAddressOfTheNetwork());
            addresses.add("host.docker.internal");

            assertThat(findReachable(container, service.getLocalPort(), addresses)).isEmpty();
        }
    }

    @Test
    void theProxyContainerHasNoRightsAndForwardsNoPacket() {
        assertThat(docker.run("container", "inspect", "--format",
                "{{.HostConfig.CapDrop}} {{.HostConfig.SecurityOpt}}", proxy)).isEqualTo("[ALL] [no-new-privileges]");
        assertThat(execute(proxy, "id -un")).isEqualTo("tinyproxy");
        assertThat(execute(proxy, "cat /proc/sys/net/ipv4/ip_forward")).isEqualTo("0");
    }

    @Test
    void aProxyThatEndedStartsAgainForAllTheIssues() {
        containers.prepare(8, false);
        docker.run("container", "kill", proxy);

        containers.prepare(7, false);
        startServer();

        assertThat(openTunnel(container, "allowed.test:443")).endsWith(SERVER_ANSWER);
        assertThat(openTunnel(otherContainer, "allowed.test:443")).endsWith(SERVER_ANSWER);
    }

    /** Only the proxy uses the allowed hosts, so the container of the issue stays. */
    @Test
    void theNextWorkerStartsTheProxyWithItsAllowedHosts() {
        String firstId = readId(container);

        createContainers("refused.test").startProxy();
        startServer();

        assertThat(openTunnel(container, "refused.test:443")).endsWith(SERVER_ANSWER);
        assertThat(openTunnel(container, "allowed.test:443")).matches(REFUSED);
        assertThat(readId(container)).isEqualTo(firstId);
    }

    @Test
    void theProxyStaysDuringTheWorkOfOneWorker() {
        String firstId = readId(proxy);

        containers.prepare(7, false);
        containers.prepare(8, false);

        assertThat(readId(proxy)).isEqualTo(firstId);
    }

    private IssueContainers createContainers(String allowedHost) {
        return new IssueContainers(docker.command(), repository, workFolder,
                new ContainerSettings(image, "64m", List.of(), List.of(new AllowedHost(allowedHost))));
    }

    /** Only the proxy has a path to the server. */
    private void startServer() {
        docker.run("network", "create", "--internal", server);
        docker.run("container", "run", "--detach", "--name", server, "--network", server,
                "--network-alias", "allowed.test", "--network-alias", "refused.test",
                "--network-alias", "allowed.test.refused.test", "--entrypoint", "sh", image, "-c",
                "for port in 80 443 8080; do nc -lk -p $port -e echo " + SERVER_ANSWER + " & done; wait");
        docker.run("network", "connect", server, proxy);
        String waitForTheServer = "attempt=0; until nc -z allowed.test 80 && nc -z allowed.test 443"
                + " && nc -z allowed.test 8080; do attempt=$((attempt + 1)); [ $attempt -lt 50 ] || exit 1;"
                + " sleep 0.1; done";
        execute(proxy, waitForTheServer);
    }

    private static String openTunnel(String containerName, String target) {
        return sendToTheProxy(containerName, "CONNECT " + target + " HTTP/1.1\\r\\nHost: " + target + "\\r\\n\\r\\n");
    }

    /** The address of the proxy comes from the variable of the container. */
    private static String sendToTheProxy(String containerName, String request) {
        return execute(containerName, """
                address=${HTTPS_PROXY#http://}
                (printf "$1"; sleep 1) | nc -w 5 "${address%:*}" "${address#*:}"
                """, request);
    }

    /** Gives each address that accepts a connection. */
    private static String findReachable(String containerName, int port, List<String> addresses) {
        List<String> parameters = new ArrayList<>(List.of(String.valueOf(port)));
        parameters.addAll(addresses);
        return execute(containerName, """
                port=$1
                shift
                for address in "$@"; do
                  if nc -z -w 1 "$address" "$port" 2> /dev/null; then echo "$address"; fi
                done
                """, parameters.toArray(String[]::new));
    }

    private static List<String> listAddressesOfTheHost() throws IOException {
        List<String> addresses = new ArrayList<>();
        for (NetworkInterface networkInterface : NetworkInterface.networkInterfaces().toList()) {
            networkInterface.inetAddresses()
                    .filter(address -> address instanceof Inet4Address && !address.isLoopbackAddress())
                    .map(InetAddress::getHostAddress)
                    .forEach(addresses::add);
        }
        assertThat(addresses).isNotEmpty();
        return addresses;
    }

    /** A normal Docker network gives this address to the host. */
    private String nameFirstAddressOfTheNetwork() {
        String subnet = docker.run("network", "inspect", "--format", "{{(index .IPAM.Config 0).Subnet}}", container);
        return subnet.replaceFirst("\\.\\d+/.*", ".1");
    }

    private static String readAddress(String containerName, String networkName) {
        return docker.run("container", "inspect", "--format",
                "{{(index .NetworkSettings.Networks \"" + networkName + "\").IPAddress}}", containerName);
    }

    private static String readId(String containerName) {
        return docker.run("container", "inspect", "--format", "{{.Id}}", containerName);
    }

    private static String execute(String containerName, String script, String... parameters) {
        List<String> command = new ArrayList<>(List.of("container", "exec", containerName, "sh", "-c", script, "test"));
        command.addAll(List.of(parameters));
        return docker.run(command.toArray(String[]::new));
    }
}
