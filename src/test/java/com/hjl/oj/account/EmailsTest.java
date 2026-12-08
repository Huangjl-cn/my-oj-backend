package com.hjl.oj.account;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EmailsTest {

    @Test
    void normalizesToLowerCaseAndRejectsBadFormats() {
        assertEquals("alice@qq.com", Emails.normalize("  Alice@QQ.com "));
        assertEquals("a.b+c@mail.example.cn", Emails.normalize("a.b+c@mail.example.cn"));
        assertNull(Emails.normalize(null));
        assertNull(Emails.normalize(""));
        assertNull(Emails.normalize("alice"));
        assertNull(Emails.normalize("alice@qq"));
        assertNull(Emails.normalize("a..b@qq.com"));
        assertNull(Emails.normalize("a b@qq.com"));
        assertNull(Emails.normalize("a".repeat(95) + "@qq.com"));
    }

    @Test
    void masksTheNameButKeepsTheDomain() {
        assertEquals("al***@qq.com", Emails.mask("alice@qq.com"));
        assertEquals("a***@qq.com", Emails.mask("ab@qq.com"));
        assertEquals("a***@qq.com", Emails.mask("a@qq.com"));
        assertNull(Emails.mask(null));
    }
}
