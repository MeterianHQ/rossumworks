package com.meterian.factory.account;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * The GitHub account of the factory, as the settings page shows it.
 *
 * @param avatar gives the avatar, or nothing when the worker does not have it
 */
public record FactoryAccount(String login, Supplier<Optional<AvatarImage>> avatar) {
}
