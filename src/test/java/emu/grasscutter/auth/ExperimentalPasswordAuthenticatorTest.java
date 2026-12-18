package emu.grasscutter.auth;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class ExperimentalPasswordAuthenticatorTest {
    @Test
    void accountCreationFailureDoesNotTryToSavePassword() {
        assertFalse(
                DefaultAuthenticators.ExperimentalPasswordAuthenticator.savePassword(
                        null, "password123"));
    }
}
