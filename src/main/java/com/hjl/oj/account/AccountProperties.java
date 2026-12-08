package com.hjl.oj.account;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 账号安全的参数（account.*）：验证码、限频、人机校验、发信。规则见 AGENTS.md「账号」。
 * 计数都在内存里（单实例内有效，重启清零）
 */
@Data
@ConfigurationProperties(prefix = "account")
public class AccountProperties {

    /**
     * 验证码几分钟内有效
     */
    private int codeTtlMinutes = 10;

    /**
     * 一个验证码最多试几次，试完就作废
     */
    private int codeMaxAttempts = 5;

    /**
     * 同一个邮箱、同一种用途，隔多少秒才能再发
     */
    private int codeCooldownSeconds = 60;

    /**
     * 一个邮箱 24 小时内最多收几封验证码
     */
    private int codesPerEmailPerDay = 10;

    /**
     * 一个 IP 24 小时内最多发几封验证码
     */
    private int codesPerIpPerDay = 20;

    /**
     * 全站 24 小时内最多发几封邮件（防止被刷，也保护发信额度）
     */
    private int mailsPerDay = 200;

    /**
     * 一个 IP 24 小时内最多注册几个账号
     */
    private int registrationsPerIpPerDay = 5;

    /**
     * 人机校验的难度（要算出的哈希开头有几个 0 比特）：发验证码时用
     */
    private int powDifficulty = 18;

    /**
     * 登录连续输错以后的人机校验难度
     */
    private int powLoginDifficulty = 20;

    /**
     * 人机校验的题目几秒内有效
     */
    private int powTtlSeconds = 300;

    /**
     * 统计登录失败的时间窗（分钟）
     */
    private int loginFailureWindowMinutes = 15;

    /**
     * 一个账号在时间窗内输错几次以后，登录要先过人机校验
     */
    private int loginFailuresPerAccount = 5;

    /**
     * 一个 IP 在时间窗内输错几次以后，从这个 IP 登录都要先过人机校验
     */
    private int loginFailuresPerIp = 20;

    private Mail mail = new Mail();

    @Data
    public static class Mail {

        /**
         * log：只把邮件内容打进日志（开发用）；smtp：真的发（线上，服务器配置见 spring.mail.*）
         */
        private String mode = "log";

        /**
         * 发件地址（smtp 时必填，和 SMTP 的账号一致）
         */
        private String from;

        /**
         * 发件人名字
         */
        private String fromName = "MyOJ";

        /**
         * 网站地址，写在邮件底部
         */
        private String siteUrl = "https://myoj.space";
    }
}
