package com.hjl.oj.judge.queue;

import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.enums.QuestionSubmitStatusEnum;
import com.hjl.oj.model.vo.QuestionSubmitQueueStatusVO;
import com.hjl.oj.realtime.RealtimeEvents;
import com.hjl.oj.realtime.RealtimeHub;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class JudgeQueueStatusTest {

    private final RealtimeHub hub = mock(RealtimeHub.class);

    private JudgeQueueStatus status;

    @BeforeEach
    void setUp() {
        status = new JudgeQueueStatus();
        ReflectionTestUtils.setField(status, "realtimeHub", hub);
    }

    @Test
    void queuePositionsComeFromTheSnapshot() {
        status.refresh(waiting(10, 20, 30), 3);

        assertQueue(status.statusOf(20L, 0), 0, 1, 3);
        assertQueue(status.statusOf(10L, 0), 0, 0, 3);
        // 刚交、还没进快照：前面就是快照里比它早的
        assertQueue(status.statusOf(40L, 0), 0, 3, 4);
        // 开始判了、判完了：不在排队
        assertQueue(status.statusOf(10L, 1), 1, 0, 3);
        assertQueue(status.statusOf(5L, 2), 2, 0, 3);
    }

    @Test
    void aCappedSnapshotKeepsTheRealTotal() {
        status.refresh(waiting(10, 20), 500);

        assertQueue(status.statusOf(20L, 0), 0, 1, 500);
    }

    @Test
    void onlyPeopleWhosePlaceChangedAreTold() {
        status.refresh(waiting(10, 20, 30), 3);
        // 一开始都是新排进来的
        verify(hub, times(3)).publish(anyCollection(), eq(RealtimeEvents.JUDGE), any());
        clearInvocations(hub);

        // 队尾来了新的：前面的人位置没变，只告诉新来的
        status.refresh(waiting(10, 20, 30, 40), 4);
        List<QuestionSubmitQueueStatusVO> told = pushes(1);
        assertEquals(40L, told.getFirst().getSubmissionId());
        assertEquals(3L, told.getFirst().getAheadCount());
        clearInvocations(hub);

        // 最前面的开始判了：后面的都往前挪
        status.refresh(waiting(20, 30, 40), 3);
        told = pushes(3);
        assertEquals(List.of(20L, 30L, 40L), told.stream().map(QuestionSubmitQueueStatusVO::getSubmissionId).toList());
        assertEquals(List.of(0L, 1L, 2L), told.stream().map(QuestionSubmitQueueStatusVO::getAheadCount).toList());
        clearInvocations(hub);

        // 没变化：谁都不推
        status.refresh(waiting(20, 30, 40), 3);
        verify(hub, never()).publish(anyCollection(), any(), any());
    }

    @Test
    void theOwnerHearsWhenJudgingStartsAndEnds() {
        status.refresh(waiting(10, 20), 2);
        clearInvocations(hub);

        status.started(submission(10, 1000));
        status.finished(10L, 1000L, QuestionSubmitStatusEnum.SUCCEED);

        ArgumentCaptor<Collection<Long>> who = collectionCaptor();
        ArgumentCaptor<Object> data = ArgumentCaptor.forClass(Object.class);
        verify(hub, times(2)).publish(who.capture(), eq(RealtimeEvents.JUDGE), data.capture());
        assertEquals(List.of(1000L), new ArrayList<>(who.getAllValues().getFirst()));
        assertEquals(1, ((QuestionSubmitQueueStatusVO) data.getAllValues().get(0)).getStatus());
        assertEquals(2, ((QuestionSubmitQueueStatusVO) data.getAllValues().get(1)).getStatus());
    }

    private List<QuestionSubmitQueueStatusVO> pushes(int count) {
        ArgumentCaptor<Object> data = ArgumentCaptor.forClass(Object.class);
        verify(hub, times(count)).publish(anyCollection(), eq(RealtimeEvents.JUDGE), data.capture());
        return data.getAllValues().stream().map(QuestionSubmitQueueStatusVO.class::cast).toList();
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<Collection<Long>> collectionCaptor() {
        return ArgumentCaptor.forClass(Collection.class);
    }

    private static void assertQueue(QuestionSubmitQueueStatusVO vo, int status, long ahead, long length) {
        assertEquals(status, vo.getStatus());
        assertEquals(ahead, vo.getAheadCount());
        assertEquals(length, vo.getQueueLength());
    }

    private static List<QuestionSubmit> waiting(long... ids) {
        List<QuestionSubmit> list = new ArrayList<>();
        for (long id : ids) {
            list.add(submission(id, id * 100));
        }
        return list;
    }

    private static QuestionSubmit submission(long id, long userId) {
        QuestionSubmit submission = new QuestionSubmit();
        submission.setId(id);
        submission.setUserId(userId);
        return submission;
    }
}
