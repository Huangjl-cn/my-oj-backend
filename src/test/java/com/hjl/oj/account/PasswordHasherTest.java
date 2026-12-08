package com.hjl.oj.account;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordHasherTest {

    private final PasswordHasher hasher = new PasswordHasher();

    @Test
    void newPasswordsUseBcryptWithRandomSalt() {
        String first = hasher.hash("secret-123");
        String second = hasher.hash("secret-123");
        assertTrue(first.startsWith("$2a$10$"), first);
        assertNotEquals(first, second);
        assertTrue(hasher.matches("secret-123", first));
        assertTrue(hasher.matches("secret-123", second));
        assertFalse(hasher.matches("secret-124", first));
        assertFalse(hasher.needsUpgrade(first));
    }

    @Test
    void oldMd5DigestsStillWorkAndAskForUpgrade() {
        // 开发库里 admin / 12345678 的老摘要（db/dev/R__dev_admin.sql）
        String legacy = "8c03c9839cb10c023d7ea362e4b42f69";
        assertTrue(hasher.matches("12345678", legacy));
        assertFalse(hasher.matches("12345679", legacy));
        assertTrue(hasher.needsUpgrade(legacy));
    }

    @Test
    void emptyOrBrokenValuesNeverMatch() {
        assertFalse(hasher.matches("x", null));
        assertFalse(hasher.matches("x", ""));
        assertFalse(hasher.matches(null, hasher.hash("x")));
        assertFalse(hasher.matches("x", "$2a$10$broken"));
    }
}
