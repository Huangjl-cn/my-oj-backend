package com.hjl.oj.account;

import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmailCodesTest {

    private static final String EMAIL = "alice@qq.com";

    private static final String IP = "1.2.3.4";

    private final AtomicLong now = new AtomicLong(1_700_000_000_000L);

    private final AccountProperties properties = new AccountProperties();

    private final List<String[]> sent = new ArrayList<>();

    private boolean mailFails;

    private EmailCodes codes;

    @BeforeEach
    void setUp() {
        AccountMailer mailer = (to, mail) -> {
            if (mailFails) {
                throw new IllegalStateException("smtp down");
            }
            sent.add(new String[]{to, mail.subject(), mail.text(), mail.html()});
        };
        codes = new EmailCodes(properties, mailer, new MemoryAccountCounters(now::get),
                new MemoryEmailCodeStore(now::get));
    }

    @Test
    void theCodeInTheMailWorksOnce() {
        codes.send(EmailCodes.Purpose.REGISTER, EMAIL, IP);
        assertEquals(1, sent.size());
        assertEquals(EMAIL, sent.get(0)[0]);
        assertTrue(sent.get(0)[2].contains("注册 MyOJ 账号"), sent.get(0)[2]);
        String code = lastCode();
        assertTrue(sent.get(0)[2].contains(code));
        assertTrue(sent.get(0)[3].contains(code));
        assertDoesNotThrow(() -> codes.verify(EmailCodes.Purpose.REGISTER, EMAIL, " " + code + " "));
        BusinessException again = assertThrows(BusinessException.class,
                () -> codes.verify(EmailCodes.Purpose.REGISTER, EMAIL, code));
        assertEquals("验证码已失效，请重新获取", again.getMessage());
    }

    @Test
    void purposesDoNotMix() {
        codes.send(EmailCodes.Purpose.REGISTER, EMAIL, IP);
        String code = lastCode();
        assertThrows(BusinessException.class, () -> codes.verify(EmailCodes.Purpose.RESET, EMAIL, code));
        assertDoesNotThrow(() -> codes.verify(EmailCodes.Purpose.REGISTER, EMAIL, code));
    }

    @Test
    void fiveWrongTriesKillTheCode() {
        codes.send(EmailCodes.Purpose.RESET, EMAIL, IP);
        String code = lastCode();
        String wrong = code.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 5; i++) {
            BusinessException e = assertThrows(BusinessException.class,
                    () -> codes.verify(EmailCodes.Purpose.RESET, EMAIL, wrong));
            assertEquals("验证码不对", e.getMessage());
        }
        BusinessException e = assertThrows(BusinessException.class,
                () -> codes.verify(EmailCodes.Purpose.RESET, EMAIL, code));
        assertEquals("验证码已失效，请重新获取", e.getMessage());
    }

    @Test
    void codesExpire() {
        codes.send(EmailCodes.Purpose.BIND, EMAIL, IP);
        String code = lastCode();
        now.addAndGet(properties.getCodeTtlMinutes() * 60_000L + 1);
        assertThrows(BusinessException.class, () -> codes.verify(EmailCodes.Purpose.BIND, EMAIL, code));
    }

    @Test
    void resendingWaitsForTheCooldownAndReplacesTheOldCode() {
        codes.send(EmailCodes.Purpose.REGISTER, EMAIL, IP);
        String first = lastCode();
        BusinessException e = assertThrows(BusinessException.class,
                () -> codes.send(EmailCodes.Purpose.REGISTER, EMAIL, IP));
        assertEquals(ErrorCode.ACCOUNT_RATE_LIMITED.getCode(), e.getCode());
        assertTrue(e.getMessage().contains("60 秒后"), e.getMessage());
        now.addAndGet(60_000);
        codes.send(EmailCodes.Purpose.REGISTER, EMAIL, IP);
        String second = lastCode();
        if (!first.equals(second)) {
            assertThrows(BusinessException.class, () -> codes.verify(EmailCodes.Purpose.REGISTER, EMAIL, first));
        }
        assertDoesNotThrow(() -> codes.verify(EmailCodes.Purpose.REGISTER, EMAIL, second));
    }

    @Test
    void dailyLimitsPerEmailPerIpAndForTheSite() {
        properties.setCodesPerEmailPerDay(2);
        properties.setCodesPerIpPerDay(3);
        properties.setMailsPerDay(4);
        codes.send(EmailCodes.Purpose.REGISTER, EMAIL, IP);
        codes.send(EmailCodes.Purpose.RESET, EMAIL, IP);
        BusinessException perEmail = assertThrows(BusinessException.class,
                () -> codes.send(EmailCodes.Purpose.BIND, EMAIL, IP));
        assertTrue(perEmail.getMessage().contains("这个邮箱今天"), perEmail.getMessage());
        codes.send(EmailCodes.Purpose.REGISTER, "bob@qq.com", IP);
        BusinessException perIp = assertThrows(BusinessException.class,
                () -> codes.send(EmailCodes.Purpose.REGISTER, "carol@qq.com", IP));
        assertEquals("操作太频繁，明天再试", perIp.getMessage());
        codes.send(EmailCodes.Purpose.REGISTER, "dave@qq.com", "5.6.7.8");
        BusinessException site = assertThrows(BusinessException.class,
                () -> codes.send(EmailCodes.Purpose.REGISTER, "erin@qq.com", "9.9.9.9"));
        assertTrue(site.getMessage().contains("今天发出的邮件太多了"), site.getMessage());
        assertEquals(4, sent.size());
    }

    @Test
    void aFailedMailLeavesNoCodeAndNoCooldownBehind() {
        mailFails = true;
        BusinessException e = assertThrows(BusinessException.class,
                () -> codes.send(EmailCodes.Purpose.REGISTER, EMAIL, IP));
        assertEquals("邮件没发出去，稍后再试", e.getMessage());
        BusinessException none = assertThrows(BusinessException.class,
                () -> codes.verify(EmailCodes.Purpose.REGISTER, EMAIL, "123456"));
        assertEquals("验证码已失效，请重新获取", none.getMessage());
        // 没发出去就不用等冷却，马上可以再发
        mailFails = false;
        assertDoesNotThrow(() -> codes.send(EmailCodes.Purpose.REGISTER, EMAIL, IP));
    }

    @Test
    void hittingADailyLimitDoesNotStartTheCooldown() {
        properties.setCodesPerIpPerDay(1);
        codes.send(EmailCodes.Purpose.REGISTER, EMAIL, IP);
        BusinessException limited = assertThrows(BusinessException.class,
                () -> codes.send(EmailCodes.Purpose.RESET, "bob@qq.com", IP));
        assertEquals("操作太频繁，明天再试", limited.getMessage());
        // 换个网络马上就能给 bob 发：上一次没发出去，没有留下冷却
        assertDoesNotThrow(() -> codes.send(EmailCodes.Purpose.RESET, "bob@qq.com", "5.6.7.8"));
    }

    private String lastCode() {
        Matcher matcher = Pattern.compile("^(\\d{6}) 是你的 MyOJ 验证码$").matcher(sent.get(sent.size() - 1)[1]);
        assertTrue(matcher.find());
        return matcher.group(1);
    }
}
