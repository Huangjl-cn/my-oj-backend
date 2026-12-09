package com.hjl.oj.service.impl;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.image.ImageKeys;
import com.hjl.oj.mapper.ImageMapper;
import com.hjl.oj.mapper.QuestionFeedbackMapper;
import com.hjl.oj.model.dto.feedback.QuestionFeedbackAddRequest;
import com.hjl.oj.model.dto.feedback.QuestionFeedbackHandleRequest;
import com.hjl.oj.model.dto.feedback.QuestionFeedbackQueryRequest;
import com.hjl.oj.model.entity.Image;
import com.hjl.oj.model.entity.Notification;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionFeedback;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ImagePurposeEnum;
import com.hjl.oj.model.enums.NotificationResultEnum;
import com.hjl.oj.model.enums.NotificationTypeEnum;
import com.hjl.oj.model.enums.QuestionFeedbackStatusEnum;
import com.hjl.oj.model.enums.QuestionFeedbackTypeEnum;
import com.hjl.oj.model.vo.QuestionFeedbackVO;
import com.hjl.oj.service.ImageRefService;
import com.hjl.oj.service.NotificationService;
import com.hjl.oj.service.QuestionFeedbackService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.UserService;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 题目反馈。规则见 AGENTS.md「题目反馈」
 */
@Service
public class QuestionFeedbackServiceImpl implements QuestionFeedbackService {

    /**
     * 说明最多几个字
     */
    static final int MAX_CONTENT_LENGTH = 500;

    static final int MAX_IMAGES = 3;

    static final int MAX_REPLY_LENGTH = 200;

    static final int MAX_LANGUAGE_LENGTH = 32;

    /**
     * 每人 24 小时内最多反馈几次
     */
    static final int MAX_PER_DAY = 10;

    /**
     * 我对一道题的反馈最多列几条
     */
    static final int MAX_MINE = 20;

    private static final int MAX_PAGE_SIZE = 50;

    /**
     * 反馈截图的文件名开头：只在读取时检查、用途是反馈
     */
    private static final String FEEDBACK_KEY_PREFIX = ImageKeys.CHECKED + "/" + ImagePurposeEnum.FEEDBACK.getValue() + "/";

    @Resource
    private QuestionFeedbackMapper feedbackMapper;

    @Resource
    private ImageMapper imageMapper;

    @Resource
    private ImageRefService imageRefService;

    @Resource
    private QuestionService questionService;

    @Resource
    private UserService userService;

    @Resource
    private NotificationService notificationService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public long add(QuestionFeedbackAddRequest request, User loginUser) {
        ThrowUtils.throwIf(request == null || request.getQuestionId() == null || request.getQuestionId() <= 0,
                ErrorCode.PARAMS_ERROR);
        QuestionFeedbackTypeEnum type = QuestionFeedbackTypeEnum.of(request.getType());
        ThrowUtils.throwIf(type == null, ErrorCode.PARAMS_ERROR, "选一个类型");
        String content = StringUtils.trimToNull(request.getContent());
        ThrowUtils.throwIf(content == null, ErrorCode.PARAMS_ERROR, "说说哪里有问题");
        ThrowUtils.throwIf(content.length() > MAX_CONTENT_LENGTH, ErrorCode.PARAMS_ERROR,
                "最多 " + MAX_CONTENT_LENGTH + " 字");
        String language = StringUtils.trimToNull(request.getLanguage());
        ThrowUtils.throwIf(language != null && language.length() > MAX_LANGUAGE_LENGTH, ErrorCode.PARAMS_ERROR);
        long me = loginUser.getId();
        // 看不到的题当作不存在
        Question question = questionService.getVisibleQuestion(request.getQuestionId(), loginUser);
        List<String> images = checkImages(request.getImages(), me);

        Date now = new Date();
        long recent = feedbackMapper.selectCount(new QueryWrapper<QuestionFeedback>()
                .eq("userId", me).ge("createTime", new Date(now.getTime() - Duration.ofDays(1).toMillis())));
        ThrowUtils.throwIf(recent >= MAX_PER_DAY, ErrorCode.FORBIDDEN_ERROR, "今天反馈太多了，明天再来");

        QuestionFeedback feedback = new QuestionFeedback();
        feedback.setQuestionId(question.getId());
        feedback.setUserId(me);
        feedback.setType(type.getValue());
        feedback.setContent(content);
        feedback.setImages(images.isEmpty() ? null : JSONUtil.toJsonStr(images));
        feedback.setLanguage(language);
        feedback.setStatus(QuestionFeedbackStatusEnum.PENDING.getValue());
        feedback.setCreateTime(now);
        feedbackMapper.insert(feedback);
        // 截图有了引用就不会被清理；管理员靠这条引用看得到它（ImageServiceImpl.canView）
        imageRefService.syncRefs(ImagePurposeEnum.FEEDBACK, feedback.getId(), String.join("\n", images));
        return feedback.getId();
    }

    /**
     * 截图：最多 3 张，只认自己传的反馈截图，存成 /img/… 地址（去掉域名和参数）
     */
    private List<String> checkImages(List<String> urls, long me) {
        if (urls == null || urls.isEmpty()) {
            return List.of();
        }
        Set<String> keys = new LinkedHashSet<>();
        for (String url : urls) {
            String key = ImageKeys.keyFromUrl(url);
            ThrowUtils.throwIf(key == null || !key.startsWith(FEEDBACK_KEY_PREFIX), ErrorCode.PARAMS_ERROR,
                    "截图无效");
            keys.add(key);
        }
        ThrowUtils.throwIf(keys.size() > MAX_IMAGES, ErrorCode.PARAMS_ERROR, "最多 " + MAX_IMAGES + " 张截图");
        List<Image> found = imageMapper.selectList(new QueryWrapper<Image>()
                .select("objectKey", "userId")
                .in("objectKey", keys));
        Set<String> mine = new HashSet<>();
        found.stream().filter(image -> Objects.equals(image.getUserId(), me))
                .forEach(image -> mine.add(image.getObjectKey()));
        ThrowUtils.throwIf(!mine.containsAll(keys), ErrorCode.PARAMS_ERROR, "截图无效");
        return keys.stream().map(ImageKeys::url).toList();
    }

    @Override
    public List<QuestionFeedbackVO> listMine(long questionId, User loginUser) {
        List<QuestionFeedback> rows = feedbackMapper.selectList(new QueryWrapper<QuestionFeedback>()
                .eq("questionId", questionId).eq("userId", loginUser.getId())
                .orderByDesc("id").last("LIMIT " + MAX_MINE));
        return rows.stream().map(row -> toVO(row, null)).toList();
    }

    // region 管理员

    @Override
    public Page<QuestionFeedbackVO> listFeedback(QuestionFeedbackQueryRequest request) {
        QuestionFeedbackQueryRequest query = request == null ? new QuestionFeedbackQueryRequest() : request;
        QuestionFeedbackStatusEnum status = query.getStatus() == null ? QuestionFeedbackStatusEnum.PENDING
                : QuestionFeedbackStatusEnum.of(query.getStatus());
        ThrowUtils.throwIf(status == null, ErrorCode.PARAMS_ERROR);
        long current = Math.max(1, query.getCurrent());
        long size = Math.max(1, Math.min(MAX_PAGE_SIZE, query.getPageSize()));
        QueryWrapper<QuestionFeedback> wrapper = new QueryWrapper<QuestionFeedback>()
                .eq("status", status.getValue())
                .eq(query.getQuestionId() != null, "questionId", query.getQuestionId());
        // 待处理的按先来后到；处理过的新的在前
        if (status == QuestionFeedbackStatusEnum.PENDING) {
            wrapper.orderByAsc("id");
        } else {
            wrapper.orderByDesc("handleTime").orderByDesc("id");
        }
        Page<QuestionFeedback> page = feedbackMapper.selectPage(new Page<>(current, size), wrapper);
        Page<QuestionFeedbackVO> result = new Page<>(current, size, page.getTotal());
        result.setRecords(toAdminVOs(page.getRecords()));
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean handle(QuestionFeedbackHandleRequest request, User admin) {
        ThrowUtils.throwIf(request == null || request.getId() == null, ErrorCode.PARAMS_ERROR);
        QuestionFeedbackStatusEnum status = QuestionFeedbackStatusEnum.of(request.getStatus());
        ThrowUtils.throwIf(status == null || status == QuestionFeedbackStatusEnum.PENDING, ErrorCode.PARAMS_ERROR,
                "选一种处理结果");
        String reply = StringUtils.trimToNull(request.getReply());
        ThrowUtils.throwIf(reply != null && reply.length() > MAX_REPLY_LENGTH, ErrorCode.PARAMS_ERROR,
                "回复最多 " + MAX_REPLY_LENGTH + " 字");
        QuestionFeedback feedback = feedbackMapper.selectById(request.getId());
        ThrowUtils.throwIf(feedback == null, ErrorCode.NOT_FOUND_ERROR, "反馈不存在");
        ThrowUtils.throwIf(feedback.getStatus() != QuestionFeedbackStatusEnum.PENDING.getValue(),
                ErrorCode.OPERATION_ERROR, "这条反馈已经处理过了");
        Date now = new Date();
        // 一条条条件更新：只改待处理的，两个管理员同时处理时只有一个生效，也知道结掉了哪几条（要通知反馈的人）
        ThrowUtils.throwIf(!close(feedback.getId(), status, reply, admin, now), ErrorCode.OPERATION_ERROR,
                "这条反馈已经处理过了");
        List<QuestionFeedback> closed = new ArrayList<>(List.of(feedback));
        if (Boolean.TRUE.equals(request.getIncludeSameQuestion())) {
            List<QuestionFeedback> others = feedbackMapper.selectList(new QueryWrapper<QuestionFeedback>()
                    .eq("questionId", feedback.getQuestionId())
                    .eq("status", QuestionFeedbackStatusEnum.PENDING.getValue())
                    .ne("id", feedback.getId())
                    .orderByAsc("id"));
            for (QuestionFeedback other : others) {
                if (close(other.getId(), status, reply, admin, now)) {
                    closed.add(other);
                }
            }
        }
        notifyClosed(closed, status, reply, admin);
        return true;
    }

    private boolean close(long id, QuestionFeedbackStatusEnum status, String reply, User admin, Date now) {
        return feedbackMapper.update(null, new UpdateWrapper<QuestionFeedback>()
                .eq("id", id)
                .eq("status", QuestionFeedbackStatusEnum.PENDING.getValue())
                .set("status", status.getValue())
                .set("reply", reply)
                .set("handlerId", admin.getId())
                .set("handleTime", now)) > 0;
    }

    /**
     * 告诉反馈的人结果：同一个人这次结掉几条只发一条，管理员自己反馈的不发
     */
    private void notifyClosed(List<QuestionFeedback> closed, QuestionFeedbackStatusEnum status, String reply,
                              User admin) {
        Question question = questionService.getById(closed.get(0).getQuestionId());
        NotificationResultEnum result = status == QuestionFeedbackStatusEnum.FIXED
                ? NotificationResultEnum.FIXED : NotificationResultEnum.DECLINED;
        Set<Long> told = new HashSet<>();
        List<Notification> notifications = new ArrayList<>();
        for (QuestionFeedback row : closed) {
            if (Objects.equals(row.getUserId(), admin.getId()) || !told.add(row.getUserId())) {
                continue;
            }
            Notification notification = Notification.of(row.getUserId(), NotificationTypeEnum.FEEDBACK, result,
                    row.getId());
            notification.setQuestionId(row.getQuestionId());
            notification.setSubType(row.getType());
            notification.setTitle(question == null ? null : question.getTitle());
            notification.setContent(reply);
            notifications.add(notification);
        }
        notificationService.send(notifications);
    }

    @Override
    public long countPending() {
        return feedbackMapper.selectCount(new QueryWrapper<QuestionFeedback>()
                .eq("status", QuestionFeedbackStatusEnum.PENDING.getValue()));
    }

    // endregion

    @Override
    public boolean isOwnedBy(long feedbackId, long userId) {
        QuestionFeedback feedback = feedbackMapper.selectById(feedbackId);
        return feedback != null && Objects.equals(feedback.getUserId(), userId);
    }

    /**
     * 管理员看的 VO：反馈人、处理人、题目一次查出，每道题待处理的条数一条 SQL 算出
     */
    private List<QuestionFeedbackVO> toAdminVOs(List<QuestionFeedback> rows) {
        if (rows.isEmpty()) {
            return new ArrayList<>();
        }
        Set<Long> userIds = new HashSet<>();
        Set<Long> questionIds = new HashSet<>();
        for (QuestionFeedback row : rows) {
            userIds.add(row.getUserId());
            questionIds.add(row.getQuestionId());
            if (row.getHandlerId() != null) {
                userIds.add(row.getHandlerId());
            }
        }
        Map<Long, User> users = new HashMap<>();
        userService.listByIds(userIds).forEach(user -> users.put(user.getId(), user));
        Map<Long, String> titles = new HashMap<>();
        questionService.listByIds(questionIds).forEach(question -> titles.put(question.getId(), question.getTitle()));
        Map<Long, Integer> pending = new HashMap<>();
        feedbackMapper.selectMaps(new QueryWrapper<QuestionFeedback>()
                        .select("questionId", "COUNT(*) AS total")
                        .in("questionId", questionIds)
                        .eq("status", QuestionFeedbackStatusEnum.PENDING.getValue())
                        .groupBy("questionId"))
                .forEach(row -> pending.put(toLong(row.get("questionId")), (int) toLong(row.get("total"))));
        return rows.stream().map(row -> {
            QuestionFeedbackVO vo = toVO(row, titles.get(row.getQuestionId()));
            User user = users.get(row.getUserId());
            vo.setUser(user == null ? null : ChatServiceImpl.toUserVO(user));
            User handler = row.getHandlerId() == null ? null : users.get(row.getHandlerId());
            vo.setHandlerName(handler == null ? null : handler.getUserName());
            vo.setQuestionPending(pending.getOrDefault(row.getQuestionId(), 0));
            return vo;
        }).toList();
    }

    /**
     * 反馈人自己看时题目名不用带（就在这道题的页面上）
     */
    static QuestionFeedbackVO toVO(QuestionFeedback row, String questionTitle) {
        QuestionFeedbackVO vo = new QuestionFeedbackVO();
        vo.setId(row.getId());
        vo.setQuestionId(row.getQuestionId());
        vo.setQuestionTitle(questionTitle);
        vo.setType(row.getType());
        QuestionFeedbackTypeEnum type = QuestionFeedbackTypeEnum.of(row.getType());
        vo.setTypeText(type == null ? row.getType() : type.getText());
        vo.setContent(row.getContent());
        vo.setImages(StringUtils.isBlank(row.getImages()) ? List.of()
                : JSONUtil.toList(row.getImages(), String.class));
        vo.setLanguage(row.getLanguage());
        vo.setStatus(row.getStatus());
        vo.setReply(row.getReply());
        vo.setHandleTime(row.getHandleTime());
        vo.setCreateTime(row.getCreateTime());
        return vo;
    }

    private static long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
    }
}
