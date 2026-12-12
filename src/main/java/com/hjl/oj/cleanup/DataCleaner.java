package com.hjl.oj.cleanup;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hjl.oj.mapper.CompanionTraceStepMapper;
import com.hjl.oj.mapper.CompanionTraceTurnMapper;
import com.hjl.oj.mapper.FriendRequestMapper;
import com.hjl.oj.mapper.NotificationMapper;
import com.hjl.oj.model.entity.CompanionTraceStep;
import com.hjl.oj.model.entity.CompanionTraceTurn;
import com.hjl.oj.model.entity.FriendRequest;
import com.hjl.oj.model.entity.Notification;
import com.hjl.oj.model.enums.FriendRequestStatusEnum;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 删掉只增不删的表里的旧数据：鸭鸭的轨迹（每一轮和它的每一步）、通知、处理过的好友申请。
 *
 * <p>都按 id 从小往大一批批删：轨迹和通知的 id 和时间同序（雪花 id），从最老的读起，读到没过期的就停，不用按时间建索引；
 * 好友申请的处理时间和 id 不同序，表也小，按条件查。每张表一次最多删 maxRowsPerRun 条，剩下的第二天接着删。
 * dryRun 时只数不删。每次的结果记一行日志。
 */
@Slf4j
@Component
public class DataCleaner {

    private final CompanionTraceTurnMapper turnMapper;

    private final CompanionTraceStepMapper stepMapper;

    private final NotificationMapper notificationMapper;

    private final FriendRequestMapper friendRequestMapper;

    private final DataCleanupProperties properties;

    public DataCleaner(CompanionTraceTurnMapper turnMapper, CompanionTraceStepMapper stepMapper,
                       NotificationMapper notificationMapper, FriendRequestMapper friendRequestMapper,
                       DataCleanupProperties properties) {
        this.turnMapper = turnMapper;
        this.stepMapper = stepMapper;
        this.notificationMapper = notificationMapper;
        this.friendRequestMapper = friendRequestMapper;
        this.properties = properties;
    }

    /**
     * 清理一次
     *
     * @param now 现在（测试时传固定的时间）
     */
    public Report run(Date now) {
        boolean dryRun = properties.isDryRun();
        long started = System.currentTimeMillis();
        Counted traces = safely("轨迹", () -> cleanTraces(daysBefore(now, properties.getTraceDays()), dryRun));
        Counted notifications = safely("通知",
                () -> cleanNotifications(daysBefore(now, properties.getNotificationDays()), dryRun));
        Counted requests = safely("好友申请",
                () -> cleanFriendRequests(daysBefore(now, properties.getFriendRequestDays()), dryRun));
        Report report = new Report(dryRun, traces.rows(), traces.children(), notifications.rows(), requests.rows(),
                traces.more() || notifications.more() || requests.more());
        log.info("清理旧数据{}：轨迹 {} 轮（{} 步）、通知 {} 条、好友申请 {} 条{}，用时 {}ms",
                dryRun ? "（只统计，没有删）" : "", report.traceTurns(), report.traceSteps(), report.notifications(),
                report.friendRequests(), report.more() ? "，还有没删完的，明天接着删" : "",
                System.currentTimeMillis() - started);
        return report;
    }

    // region 轨迹

    Counted cleanTraces(Date cutoff, boolean dryRun) {
        long cursor = 0;
        long turns = 0;
        long steps = 0;
        while (turns < properties.getMaxRowsPerRun()) {
            int limit = (int) Math.min(properties.getBatchSize(), properties.getMaxRowsPerRun() - turns);
            List<CompanionTraceTurn> rows = turnMapper.selectList(new QueryWrapper<CompanionTraceTurn>()
                    .select("id", "conversationId", "startTime")
                    .gt("id", cursor)
                    .orderByAsc("id")
                    .last("limit " + limit));
            List<CompanionTraceTurn> old = olderThan(rows, cutoff, CompanionTraceTurn::getStartTime);
            if (old.isEmpty()) {
                break;
            }
            List<Long> ids = old.stream().map(CompanionTraceTurn::getId).toList();
            cursor = ids.get(ids.size() - 1);
            if (dryRun) {
                steps += stepMapper.selectCount(new QueryWrapper<CompanionTraceStep>().in("turnId", ids));
            } else {
                keepPromptsForLaterTurns(old);
                steps += stepMapper.delete(new QueryWrapper<CompanionTraceStep>().in("turnId", ids));
                turnMapper.deleteByIds(ids);
            }
            turns += old.size();
            if (old.size() < rows.size() || rows.size() < limit) {
                break;
            }
            pause();
        }
        return new Counted(turns, steps, turns >= properties.getMaxRowsPerRun());
    }

    /**
     * 系统提示词和工具清单和上一轮相同时存空，读的时候沿用更早的一轮（CompanionTraceServiceImpl）。
     * 删掉一段对话里较早的轮之前，把它们最后存下的值补到留下来的第一轮上，留下的轮照样看得到
     */
    private void keepPromptsForLaterTurns(List<CompanionTraceTurn> deleting) {
        Map<Long, Long> lastDeleted = new HashMap<>();
        for (CompanionTraceTurn turn : deleting) {
            lastDeleted.merge(turn.getConversationId(), turn.getId(), Math::max);
        }
        lastDeleted.forEach((conversationId, lastId) -> {
            CompanionTraceTurn next = turnMapper.selectOne(new QueryWrapper<CompanionTraceTurn>()
                    .select("id", "systemPrompt", "tools")
                    .eq("conversationId", conversationId)
                    .gt("id", lastId)
                    .orderByAsc("id")
                    .last("limit 1"));
            if (next == null) {
                return;
            }
            UpdateWrapper<CompanionTraceTurn> update = new UpdateWrapper<CompanionTraceTurn>().eq("id", next.getId());
            boolean changed = false;
            if (next.getSystemPrompt() == null) {
                String value = latest(conversationId, next.getId(), "systemPrompt");
                if (value != null) {
                    update.set("systemPrompt", value);
                    changed = true;
                }
            }
            if (next.getTools() == null) {
                String value = latest(conversationId, next.getId(), "tools");
                if (value != null) {
                    update.set("tools", value);
                    changed = true;
                }
            }
            if (changed) {
                turnMapper.update(null, update);
            }
        });
    }

    /**
     * 这段对话里 beforeId 之前最后存下的系统提示词（或工具清单）
     */
    private String latest(long conversationId, long beforeId, String column) {
        CompanionTraceTurn turn = turnMapper.selectOne(new QueryWrapper<CompanionTraceTurn>()
                .select(column)
                .eq("conversationId", conversationId)
                .lt("id", beforeId)
                .isNotNull(column)
                .orderByDesc("id")
                .last("limit 1"));
        if (turn == null) {
            return null;
        }
        return "systemPrompt".equals(column) ? turn.getSystemPrompt() : turn.getTools();
    }

    // endregion

    Counted cleanNotifications(Date cutoff, boolean dryRun) {
        long cursor = 0;
        long count = 0;
        while (count < properties.getMaxRowsPerRun()) {
            int limit = (int) Math.min(properties.getBatchSize(), properties.getMaxRowsPerRun() - count);
            List<Notification> rows = notificationMapper.selectList(new QueryWrapper<Notification>()
                    .select("id", "createTime")
                    .gt("id", cursor)
                    .orderByAsc("id")
                    .last("limit " + limit));
            List<Notification> old = olderThan(rows, cutoff, Notification::getCreateTime);
            if (old.isEmpty()) {
                break;
            }
            List<Long> ids = old.stream().map(Notification::getId).toList();
            cursor = ids.get(ids.size() - 1);
            if (!dryRun) {
                notificationMapper.deleteByIds(ids);
            }
            count += old.size();
            if (old.size() < rows.size() || rows.size() < limit) {
                break;
            }
            pause();
        }
        return new Counted(count, 0, count >= properties.getMaxRowsPerRun());
    }

    /**
     * 处理过（通过、忽略、过期）的按处理时间算，一直没人处理的（早就过期了）按申请时间算
     */
    Counted cleanFriendRequests(Date cutoff, boolean dryRun) {
        long cursor = 0;
        long count = 0;
        int pending = FriendRequestStatusEnum.PENDING.getValue();
        while (count < properties.getMaxRowsPerRun()) {
            int limit = (int) Math.min(properties.getBatchSize(), properties.getMaxRowsPerRun() - count);
            List<FriendRequest> rows = friendRequestMapper.selectList(new QueryWrapper<FriendRequest>()
                    .select("id")
                    .gt("id", cursor)
                    .and(query -> query
                            .nested(handled -> handled.ne("status", pending)
                                    .apply("COALESCE(handleTime, createTime) < {0}", cutoff))
                            .or(open -> open.eq("status", pending).lt("createTime", cutoff)))
                    .orderByAsc("id")
                    .last("limit " + limit));
            if (rows.isEmpty()) {
                break;
            }
            List<Long> ids = rows.stream().map(FriendRequest::getId).toList();
            cursor = ids.get(ids.size() - 1);
            if (!dryRun) {
                friendRequestMapper.deleteByIds(ids);
            }
            count += rows.size();
            if (rows.size() < limit) {
                break;
            }
            pause();
        }
        return new Counted(count, 0, count >= properties.getMaxRowsPerRun());
    }

    /**
     * 按 id 排好的一批里，从头数时间早于 cutoff 的那些；遇到第一条没过期的就停（id 和时间同序，后面的也不会过期）
     */
    static <T> List<T> olderThan(List<T> rows, Date cutoff, Function<T, Date> timeOf) {
        List<T> old = new ArrayList<>();
        for (T row : rows) {
            Date time = timeOf.apply(row);
            if (time == null || !time.before(cutoff)) {
                break;
            }
            old.add(row);
        }
        return old;
    }

    static Date daysBefore(Date now, int days) {
        return new Date(now.getTime() - TimeUnit.DAYS.toMillis(days));
    }

    private void pause() {
        if (properties.getPauseMillis() <= 0) {
            return;
        }
        try {
            Thread.sleep(properties.getPauseMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 一张表出错不影响别的表
     */
    private static Counted safely(String what, Supplier<Counted> clean) {
        try {
            return clean.get();
        } catch (RuntimeException e) {
            log.error("清理{}失败", what, e);
            return new Counted(0, 0, false);
        }
    }

    /**
     * @param rows     删了（或 dryRun 时会删）几条
     * @param children 跟着删的子表行数（轨迹的步）
     * @param more     到了每次的上限，可能还有没删的
     */
    record Counted(long rows, long children, boolean more) {
    }

    /**
     * 一次清理的结果
     */
    public record Report(boolean dryRun, long traceTurns, long traceSteps, long notifications, long friendRequests,
                         boolean more) {
    }
}
