package com.meterian.factory.account;

/** The bytes of an avatar and the value of its header Content-Type, for example image/png. */
public record AvatarImage(String contentType, byte[] content) {
}
