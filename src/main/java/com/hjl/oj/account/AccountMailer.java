package com.hjl.oj.account;

/**
 * 发一封邮件（HTML 版 + 纯文字版）。开发时只打日志（{@link LogAccountMailer}），线上走 SMTP（{@link SmtpAccountMailer}），
 * 按 account.mail.mode 选；发不出去抛异常
 */
public interface AccountMailer {

    void send(String to, MailContent mail);
}
