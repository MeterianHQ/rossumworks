package com.meterian.factory.git;

/**
 * The signature of each commit of the factory.
 *
 * @param format the format of the signature
 * @param key    the value of the git setting user.signingkey, for example the path of an SSH key
 */
public record CommitSigning(SigningFormat format, String key) {
}
