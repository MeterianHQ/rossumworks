package com.meterian.factory.account;

import java.util.Arrays;

/** The bytes of an avatar and the value of its header Content-Type, for example image/png. */
public record AvatarImage(String contentType, byte[] content) {

    /** Changes with the content, so that a browser does not show the old avatar after a change. */
    public String version() {
        return Integer.toHexString(Arrays.hashCode(content));
    }
}
