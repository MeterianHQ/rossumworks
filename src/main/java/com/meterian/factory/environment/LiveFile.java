package com.meterian.factory.environment;

/**
 * One file of the live folder.
 *
 * @param name        the path of the file in the live folder
 * @param permissions the POSIX permissions, for example rw-r--r--
 */
public record LiveFile(String name, byte[] content, String permissions) {
}
