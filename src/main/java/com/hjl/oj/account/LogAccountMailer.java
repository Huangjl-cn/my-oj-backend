package com.hjl.oj.account;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 开发用：不真的发，把邮件的标题和纯文字版（含验证码）打进日志。线上 account.mail.mode 是 smtp，不会用到它
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "account.mail", name = "mode", havingValue = "log", matchIfMissing = true)
public class LogAccountMailer implements AccountMailer {

    @Override
    public void send(String to, MailContent mail) {
        log.info("【开发，没有真的发】给 {} 的邮件「{}」：\n{}", to, mail.subject(), mail.text());
    }
}
