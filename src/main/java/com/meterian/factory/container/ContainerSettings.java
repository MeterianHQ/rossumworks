package com.meterian.factory.container;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * The values of the owner for the containers. Docker cannot change the first three in a container that exists.
 *
 * @param image        the name of the image on this machine
 * @param memory       the memory limit in the form of Docker, for example 6g
 * @param allowedHosts the hosts of the build; the proxy also allows the hosts of claude
 */
public record ContainerSettings(String image, String memory, List<ReadOnlyMount> readOnlyMounts,
        List<AllowedHost> allowedHosts) {

    private static final String ALGORITHM = "SHA-256";

    public ContainerSettings {
        readOnlyMounts = List.copyOf(readOnlyMounts);
        allowedHosts = List.copyOf(allowedHosts);
    }

    /**
     * A new image can have the same name, so the hash also contains the ID of the image. Only the proxy uses the
     * allowed hosts, so the hash does not contain them.
     */
    String computeHash(String imageId) {
        return computeHash(imageId, ContainerCreator.DEFINITION_VERSION);
    }

    /** @param definitionVersion a new worker can create a container with other limits, so the hash has this version */
    String computeHash(String imageId, String definitionVersion) {
        MessageDigest digest = createDigest();
        addText(digest, definitionVersion);
        addText(digest, image);
        addText(digest, imageId);
        addText(digest, memory);
        for (ReadOnlyMount mount : readOnlyMounts) {
            addText(digest, mount.toMountOption());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** The length separates two texts, so text that moves from one value to the next changes the hash. */
    private static void addText(MessageDigest digest, String text) {
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(content.length).array());
        digest.update(content);
    }

    private static MessageDigest createDigest() {
        try {
            return MessageDigest.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("The JDK has no " + ALGORITHM + ".", exception);
        }
    }
}
