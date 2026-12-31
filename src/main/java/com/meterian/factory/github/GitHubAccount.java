package com.meterian.factory.github;

import java.net.URI;
import java.util.Optional;

/** The GitHub account of a token. */
public record GitHubAccount(String login, Optional<URI> avatarAddress) {
}
