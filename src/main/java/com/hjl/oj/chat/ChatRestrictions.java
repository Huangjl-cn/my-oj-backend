package com.hjl.oj.chat;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hjl.oj.mapper.ChatReportMapper;
import com.hjl.oj.model.entity.ChatReport;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ChatReportStatusEnum;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;

/**
 * 因为举报受的限制（规则见 AGENTS.md「举报」）：
 * <ul>
 *     <li>禁止私信：管理员处理举报时设的 user.chatBanUntil，到期前不能发消息、回应、加好友；</li>
 *     <li>暂停：被几个不同的人举报、管理员还没处理时，不能给陌生人发消息、回应和加好友。处理完自动解除。</li>
 * </ul>
 * 只读举报表，聊天和好友都能用，不依赖它们（举报的服务反过来依赖聊天和好友）
 */
@Component
public class ChatRestrictions {

    public static final String PAUSED = "你被多人举报，暂时不能给陌生人发消息";

    public static final String PAUSED_REQUEST = "你被多人举报，暂时不能加好友";

    private static final DateTimeFormatter UNTIL_FORMAT = DateTimeFormatter.ofPattern("M 月 d 日 HH:mm");

    @Resource
    private ChatReportMapper reportMapper;

    @Resource
    private ChatProperties chatProperties;

    /**
     * 禁止私信到什么时候；没禁或已经过了为空
     */
    public static Date mutedUntil(User user) {
        Date until = user == null ? null : user.getChatBanUntil();
        return until != null && until.after(new Date()) ? until : null;
    }

    /**
     * 禁止私信中：返回提示；没禁为空
     */
    public static String mutedRefusal(User user) {
        Date until = mutedUntil(user);
        if (until == null) {
            return null;
        }
        LocalDateTime time = LocalDateTime.ofInstant(until.toInstant(), ZoneId.systemDefault());
        return "你被禁止私信到 " + time.format(UNTIL_FORMAT);
    }

    /**
     * 被足够多的不同的人举报、还没处理完
     */
    public boolean isPaused(long userId) {
        return countPendingReporters(userId) >= chatProperties.getReportPauseReporters();
    }

    /**
     * 有几个不同的人举报了他、还没处理
     */
    public long countPendingReporters(long userId) {
        return reportMapper.selectObjs(new QueryWrapper<ChatReport>()
                .select("DISTINCT reporterId")
                .eq("targetUserId", userId)
                .eq("status", ChatReportStatusEnum.PENDING.getValue())).size();
    }
}
