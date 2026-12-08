package com.hjl.oj.account;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.lang3.StringUtils;

/**
 * 请求方的 IP。线上后端只在本机端口上监听、只有 nginx 能连，nginx 用 X-Real-IP 传真实地址
 * （会覆盖浏览器自己带的同名头，伪造不了）；开发时直连，用连接的地址
 */
public final class ClientIp {

    private static final int MAX_LENGTH = 64;

    private ClientIp() {
    }

    public static String of(HttpServletRequest request) {
        String ip = StringUtils.trimToNull(request.getHeader("X-Real-IP"));
        if (ip == null) {
            ip = request.getRemoteAddr();
        }
        return StringUtils.left(StringUtils.defaultString(ip, "unknown"), MAX_LENGTH);
    }
}
