package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.hjl.oj.mapper.QuestionSubmitMapper;
import com.hjl.oj.model.dto.questionsubmit.FirstAcceptedRow;
import com.hjl.oj.model.dto.questionsubmit.QuestionProgressRow;
import com.hjl.oj.model.dto.questionsubmit.SubmitDayRow;
import com.hjl.oj.model.dto.share.ShareStats;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.JudgeResultEnum;
import com.hjl.oj.model.vo.SubmitCalendarVO;
import com.hjl.oj.model.vo.SubmitDayVO;
import com.hjl.oj.service.QuestionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuestionSubmitServiceImplCalendarTest {

    private static final String ACCEPTED = JudgeResultEnum.ACCEPTED.getSqlFragment();

    @Mock
    private QuestionSubmitMapper questionSubmitMapper;

    @Mock
    private QuestionService questionService;

    @InjectMocks
    private QuestionSubmitServiceImpl questionSubmitService;

    private final User user = new User();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(questionSubmitService, "baseMapper", questionSubmitMapper);
        user.setId(7L);
    }

    @Test
    void calendarListsSubmitDaysAndTotals() {
        when(questionSubmitMapper.selectUserSubmitDays(ACCEPTED, 7L, 365))
                .thenReturn(List.of(day("2026-11-24", 3L, 1L), day("2026-11-25", 2L, null)));
        when(questionSubmitMapper.selectUserSubmitTotals(ACCEPTED, 7L)).thenReturn(day(null, 12L, 5L));

        SubmitCalendarVO calendar = questionSubmitService.getMySubmitCalendar(user, 365);

        assertEquals(List.of(new SubmitDayVO("2026-11-24", 3, 1), new SubmitDayVO("2026-11-25", 2, 0)),
                calendar.getDays());
        assertEquals(365, calendar.getRangeDays());
        assertEquals(12, calendar.getTotalSubmits());
        assertEquals(5, calendar.getAcceptedSubmits());
    }

    @Test
    void rangeIsClampedAndMissingTotalsCountAsZero() {
        when(questionSubmitMapper.selectUserSubmitDays(eq(ACCEPTED), eq(7L), anyInt())).thenReturn(List.of());

        SubmitCalendarVO tooLong = questionSubmitService.getMySubmitCalendar(user, 5000);
        SubmitCalendarVO tooShort = questionSubmitService.getMySubmitCalendar(user, 1);

        assertEquals(366, tooLong.getRangeDays());
        assertEquals(7, tooShort.getRangeDays());
        assertEquals(0, tooLong.getTotalSubmits());
        assertEquals(0, tooLong.getAcceptedSubmits());
        verify(questionSubmitMapper).selectUserSubmitDays(ACCEPTED, 7L, 366);
        verify(questionSubmitMapper).selectUserSubmitDays(ACCEPTED, 7L, 7);
    }

    @Test
    void theStreakCountsBackFromTodayOrYesterday() {
        LocalDate today = LocalDate.of(2026, 12, 7);

        assertEquals(3, QuestionSubmitServiceImpl.currentStreak(
                Set.of("2026-12-07", "2026-12-06", "2026-12-05", "2026-12-03"), today));
        // 今天还没做，昨天做了：还算连续
        assertEquals(2, QuestionSubmitServiceImpl.currentStreak(Set.of("2026-12-06", "2026-12-05"), today));
        assertEquals(0, QuestionSubmitServiceImpl.currentStreak(Set.of("2026-12-05"), today));
        assertEquals(0, QuestionSubmitServiceImpl.currentStreak(Set.of(), today));
    }

    @Test
    void shareStatsLookAtTheLastSevenDays() {
        LocalDate today = LocalDate.now();
        when(questionSubmitMapper.selectUserSubmitDays(ACCEPTED, 7L, 366)).thenReturn(List.of(
                day(today.minusDays(10).toString(), 5L, 0L),
                day(today.minusDays(3).toString(), 4L, 1L),
                day(today.minusDays(1).toString(), 1L, 0L),
                day(today.toString(), 2L, 1L)));
        when(questionSubmitMapper.selectUserFirstAccepted(ACCEPTED, 7L)).thenReturn(List.of(
                solved(1L, today), solved(2L, today.minusDays(6)), solved(3L, today.minusDays(7))));
        // 题库里 4 道题：简单、中等、困难各一道，还有一道没写难度；第 4 道只做过没通过
        when(questionService.list(any(Wrapper.class))).thenReturn(List.of(
                question(1L, "[\"easy\"]"), question(2L, "[\"medium\"]"), question(3L, "[\"hard\"]"),
                question(4L, "[\"数组\"]"), question(5L, "[\"easy\"]")));
        when(questionSubmitMapper.selectUserQuestionProgress(ACCEPTED, 7L)).thenReturn(List.of(
                progress(1L, 1), progress(2L, 1), progress(4L, 1), progress(5L, 0)));

        ShareStats stats = questionSubmitService.getShareStats(user);

        assertEquals(3, stats.solved());
        assertEquals(2, stats.streak());
        assertEquals(2, stats.weekSolved());
        assertEquals(7, stats.weekSubmits());
        assertEquals(List.of(0, 0, 0, 4, 0, 1, 2), stats.weekDays());
        assertEquals(3, stats.byDifficulty().getAll());
        assertEquals(1, stats.byDifficulty().getEasy());
        assertEquals(1, stats.byDifficulty().getMedium());
        assertEquals(0, stats.byDifficulty().getHard());
        assertEquals(today.toString(), stats.date());
        // 12 周，最后一天是今天；10 天前那天也在里面
        assertEquals(84, stats.calendarDays().size());
        assertEquals(2, stats.calendarDays().get(83));
        assertEquals(1, stats.calendarDays().get(82));
        assertEquals(5, stats.calendarDays().get(73));
        assertEquals(12, stats.calendarDays().stream().mapToInt(Integer::intValue).sum());
    }

    private static Question question(long id, String tags) {
        Question question = new Question();
        question.setId(id);
        question.setTags(tags);
        return question;
    }

    private static QuestionProgressRow progress(long questionId, int accepted) {
        QuestionProgressRow row = new QuestionProgressRow();
        row.setQuestionId(questionId);
        row.setAccepted(accepted);
        row.setPending(0);
        return row;
    }

    private static FirstAcceptedRow solved(long questionId, LocalDate day) {
        FirstAcceptedRow row = new FirstAcceptedRow();
        row.setQuestionId(questionId);
        row.setSolvedTime(Date.from(day.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant()));
        return row;
    }

    private static SubmitDayRow day(String date, Long submits, Long accepted) {
        SubmitDayRow row = new SubmitDayRow();
        row.setDay(date);
        row.setSubmitCount(submits);
        row.setAcceptedCount(accepted);
        return row;
    }
}
