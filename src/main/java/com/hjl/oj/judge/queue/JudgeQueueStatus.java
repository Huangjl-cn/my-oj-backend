package com.hjl.oj.judge.queue;

import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.enums.QuestionSubmitStatusEnum;
import com.hjl.oj.model.vo.QuestionSubmitQueueStatusVO;
import com.hjl.oj.realtime.RealtimeEvents;
import com.hjl.oj.realtime.RealtimeHub;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

/**
 * 判题进度：排队的快照和推送。
 * <ul>
 *   <li><b>排队快照</b>：调度器每轮（有新提交、判完一个、每秒兜底）把还在排队的提交（id 升序和提交人）交给 {@link #refresh}，
 *   排队状态接口按它算「前面几个人」，不再每次 COUNT 两遍提交表。只适用于单实例。</li>
 *   <li><b>推送</b>（{@link RealtimeEvents#JUDGE}，data 和排队状态接口一样）：开始判、判完推给提交人；
 *   排队的位置变了（前面有人开始判了、有提交退回排队）推给位置变了的人。推送只是提醒，页面照样会轮询兜底。</li>
 * </ul>
 */
@Component
public class JudgeQueueStatus {

    private record Snapshot(long[] ids, long[] owners, long total) {
    }

    private static final Snapshot EMPTY = new Snapshot(new long[0], new long[0], 0);

    @Resource
    private RealtimeHub realtimeHub;

    private volatile Snapshot snapshot = EMPTY;

    /**
     * 换上新的排队快照，给位置变了的人推一下（新排进来的也算：比如退回排队的）。
     * 排在后面新来的不影响前面的人，所以只有队尾变长时不推
     *
     * @param waiting 还在排队的提交（id 升序，要 id 和 userId），最多取了一部分
     * @param total   排队的总数（waiting 没取全时比它多）
     */
    public void refresh(List<QuestionSubmit> waiting, long total) {
        long[] ids = new long[waiting.size()];
        long[] owners = new long[waiting.size()];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = waiting.get(i).getId();
            Long owner = waiting.get(i).getUserId();
            owners[i] = owner == null ? 0 : owner;
        }
        Snapshot before = snapshot;
        Snapshot now = new Snapshot(ids, owners, Math.max(total, ids.length));
        snapshot = now;
        for (int i = 0; i < ids.length; i++) {
            int was = Arrays.binarySearch(before.ids(), ids[i]);
            if (was != i && owners[i] > 0) {
                push(owners[i], vo(ids[i], QuestionSubmitStatusEnum.WAITING, i, now.total()));
            }
        }
    }

    /**
     * 开始判了（领取成功）
     */
    public void started(QuestionSubmit submission) {
        if (submission.getUserId() != null) {
            push(submission.getUserId(), vo(submission.getId(), QuestionSubmitStatusEnum.RUNNING, 0,
                    Math.max(0, snapshot.total() - 1)));
        }
    }

    /**
     * 判完了（已判完或判题失败）。在事务里调用时提交以后才推
     */
    public void finished(long submissionId, Long userId, QuestionSubmitStatusEnum status) {
        if (userId != null) {
            push(userId, vo(submissionId, status, 0, snapshot.total()));
        }
    }

    /**
     * 排队状态接口：状态由调用方从库里取（只取 id 和状态），排队的人数用快照算。
     * 刚交、还没进快照的也对：前面的人数就是快照里 id 比它小的
     */
    public QuestionSubmitQueueStatusVO statusOf(long submissionId, Integer status) {
        Snapshot now = snapshot;
        QuestionSubmitQueueStatusVO vo = new QuestionSubmitQueueStatusVO();
        vo.setSubmissionId(submissionId);
        vo.setStatus(status);
        if (QuestionSubmitStatusEnum.WAITING.getValue().equals(status)) {
            int at = Arrays.binarySearch(now.ids(), submissionId);
            long ahead = at >= 0 ? at : -at - 1;
            vo.setAheadCount(ahead);
            vo.setQueueLength(Math.max(now.total(), ahead + 1));
        } else {
            vo.setAheadCount(0L);
            vo.setQueueLength(now.total());
        }
        return vo;
    }

    private void push(long userId, QuestionSubmitQueueStatusVO data) {
        realtimeHub.publish(List.of(userId), RealtimeEvents.JUDGE, data);
    }

    private static QuestionSubmitQueueStatusVO vo(long submissionId, QuestionSubmitStatusEnum status, long ahead,
                                                  long length) {
        QuestionSubmitQueueStatusVO vo = new QuestionSubmitQueueStatusVO();
        vo.setSubmissionId(submissionId);
        vo.setStatus(status.getValue());
        vo.setAheadCount(ahead);
        vo.setQueueLength(length);
        return vo;
    }
}
