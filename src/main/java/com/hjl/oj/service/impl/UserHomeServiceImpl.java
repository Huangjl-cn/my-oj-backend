package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.QuestionDifficultyEnum;
import com.hjl.oj.model.enums.QuestionReviewStatusEnum;
import com.hjl.oj.model.enums.UserRoleEnum;
import com.hjl.oj.model.vo.CompareQuestionVO;
import com.hjl.oj.model.vo.UserHomeVO;
import com.hjl.oj.service.FriendService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.QuestionSubmitService;
import com.hjl.oj.service.UserHomeService;
import com.hjl.oj.service.UserService;
import com.hjl.oj.utils.QuestionStats;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

@Service
public class UserHomeServiceImpl implements UserHomeService {

    private static final int MAX_PAGE_SIZE = 50;

    @Resource
    private UserService userService;

    @Resource
    private FriendService friendService;

    @Resource
    private QuestionService questionService;

    @Resource
    private QuestionSubmitService questionSubmitService;

    @Override
    public UserHomeVO getHome(long userId, User viewer) {
        User user = requireUser(userId);
        UserHomeVO vo = new UserHomeVO();
        if (isBanned(user)) {
            vo.setBanned(true);
            return vo;
        }
        vo.setBanned(false);
        vo.setCard(friendService.getCard(userId, viewer));
        vo.setCreateTime(user.getCreateTime());
        boolean self = userId == viewer.getId();
        boolean open = isRecordPublic(user);
        vo.setRecordPublic(open);
        vo.setAuthoredCount(questionService.count(new QueryWrapper<Question>()
                .eq("userId", userId)
                .eq("isDelete", false)
                .eq(QuestionServiceImpl.REVIEW_STATUS, QuestionReviewStatusEnum.APPROVED.getValue())));
        if (!open && !self) {
            return vo;
        }
        vo.setRecord(questionSubmitService.getSolvedRecord(userId));
        if (!self) {
            Set<Long> approved = new HashSet<>(questionService.list(new QueryWrapper<Question>()
                            .select("id")
                            .eq("isDelete", false)
                            .eq(QuestionServiceImpl.REVIEW_STATUS, QuestionReviewStatusEnum.APPROVED.getValue()))
                    .stream().map(Question::getId).toList());
            Set<Long> mine = solvedAmong(viewer.getId(), approved);
            Set<Long> theirs = solvedAmong(userId, approved);
            vo.setBothSolved((int) theirs.stream().filter(mine::contains).count());
            vo.setTheirsOnly((int) theirs.stream().filter(id -> !mine.contains(id)).count());
            vo.setMineOnly((int) mine.stream().filter(id -> !theirs.contains(id)).count());
        }
        return vo;
    }

    @Override
    public Page<CompareQuestionVO> compare(long userId, String kind, long current, long pageSize, User viewer) {
        ThrowUtils.throwIf(!Set.of(BOTH, THEIRS, MINE).contains(kind), ErrorCode.PARAMS_ERROR);
        ThrowUtils.throwIf(userId == viewer.getId(), ErrorCode.PARAMS_ERROR, "不能和自己比");
        User user = requireUser(userId);
        ThrowUtils.throwIf(isBanned(user) || !isRecordPublic(user), ErrorCode.FORBIDDEN_ERROR, "他没有公开做题记录");
        long page = Math.max(1, current);
        long size = Math.max(1, Math.min(MAX_PAGE_SIZE, pageSize));

        List<Question> questions = questionService.list(new QueryWrapper<Question>()
                .select("id", "title", "tags", "submitNum", "acceptedNum")
                .eq("isDelete", false)
                .eq(QuestionServiceImpl.REVIEW_STATUS, QuestionReviewStatusEnum.APPROVED.getValue()));
        Set<Long> approved = new HashSet<>(questions.stream().map(Question::getId).toList());
        Set<Long> mine = solvedAmong(viewer.getId(), approved);
        Set<Long> theirs = solvedAmong(userId, approved);
        Predicate<Long> wanted = switch (kind) {
            case BOTH -> id -> mine.contains(id) && theirs.contains(id);
            case THEIRS -> id -> theirs.contains(id) && !mine.contains(id);
            default -> id -> mine.contains(id) && !theirs.contains(id);
        };
        List<Question> matched = questions.stream()
                .filter(question -> wanted.test(question.getId()))
                .sorted(Comparator.comparingInt(UserHomeServiceImpl::difficultyRank)
                        .thenComparing(Question::getId))
                .toList();
        List<Question> slice = matched.stream().skip((page - 1) * size).limit(size).toList();
        // 他过了我没过的，我可能做过没过；其余两组我都过了
        Map<Long, String> statuses = THEIRS.equals(kind)
                ? questionSubmitService.questionStatuses(viewer.getId(), slice.stream().map(Question::getId).toList())
                : Map.of();
        Page<CompareQuestionVO> result = new Page<>(page, size, matched.size());
        result.setRecords(slice.stream().map(question -> {
            CompareQuestionVO vo = new CompareQuestionVO();
            vo.setQuestionId(question.getId());
            vo.setTitle(question.getTitle());
            vo.setTags(QuestionStats.parseTags(question.getTags()));
            vo.setSubmitNum(question.getSubmitNum());
            vo.setAcceptedNum(question.getAcceptedNum());
            vo.setMyStatus(THEIRS.equals(kind) ? statuses.getOrDefault(question.getId(), "")
                    : QuestionStats.STATUS_PASSED);
            return vo;
        }).toList());
        return result;
    }

    private User requireUser(long userId) {
        User user = userService.getById(userId);
        ThrowUtils.throwIf(user == null, ErrorCode.NOT_FOUND_ERROR, "用户不存在");
        return user;
    }

    private Set<Long> solvedAmong(long userId, Set<Long> approved) {
        Set<Long> solved = new HashSet<>(questionSubmitService.listSolvedQuestionIds(userId));
        solved.retainAll(approved);
        return solved;
    }

    private static boolean isBanned(User user) {
        return UserRoleEnum.BAN.getValue().equals(user.getUserRole());
    }

    static boolean isRecordPublic(User user) {
        return user.getShowSolved() == null || user.getShowSolved() != 0;
    }

    /**
     * 简单、中等、困难，没标难度的排最后
     */
    private static int difficultyRank(Question question) {
        return QuestionDifficultyEnum.fromTags(QuestionStats.parseTags(question.getTags()))
                .map(Enum::ordinal)
                .orElse(QuestionDifficultyEnum.values().length);
    }
}
