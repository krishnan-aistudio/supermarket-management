package com.supermarket.platform.user.application;

import java.util.UUID;

/** Published inside the transaction that creates the account, so listeners commit or roll back with it. */
public record CustomerAccountCreated(UUID userId) {
}
