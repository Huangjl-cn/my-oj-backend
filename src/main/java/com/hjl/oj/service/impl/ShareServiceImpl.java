package com.hjl.oj.service.impl;

import com.hjl.oj.chat.ChatCards;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.companion.context.Verdict;
import com.hjl.oj.companion.context.VerdictClassifier;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.model.dto.share.ShareRevokeRequest;
import com.hjl.oj.model.dto.share.ShareSendRequest;
import com.hjl.oj.model.dto.share.ShareStats;
import com.hjl.oj.model.entity.ContentShare;
import com.hjl.oj.model.entity.Friendship;
import com.hjl.oj.model.entity.Note;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionList;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ChatCardTypeEnum;
import com.hjl.oj.model.enums.QuestionListTypeEnum;
import com.hjl.oj.model.enums.QuestionReviewStatusEnum;
import com.hjl.oj.model.vo.ChatCardVO;
import com.hjl.oj.model.vo.QuestionSubmitRankVO;
import com.hjl.oj.model.vo.ShareRecipientVO;
import com.hjl.oj.model.vo.ShareResultVO;
import com.hjl.oj.service.ChatService;
import com.hjl.oj.service.ContentShareService;
import com.hjl.oj.service.NoteService;
import com.hjl.oj.service.QuestionListService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.QuestionSubmitService;
import com.hjl.oj.service.RelationService;
import com.hjl.oj.service.ShareService;
import com.hjl.oj.service.UserService;
import com.hjl.oj.utils.QuestionStats;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 分享。不加事务：每个人的卡片各在 ChatService.sendCard 自己的事务里发，一个人发不了不影响其他人
 */
@Service
public class ShareServiceImpl implements ShareService {

    static final String STATS_TITLE = "做题战绩";

    @Resource
    private ChatService chatService;

    @Resource
    private ContentShareService contentShareService;

    @Resource
    private QuestionService questionService;

    @Resource
    private QuestionSubmitService questionSubmitService;

    @Resource
    private NoteService noteService;

    @Resource
    private QuestionListService questionListService;

    @Resource
    private RelationService relationService;

    @Resource
    private UserService userService;

    /**
     * 准备好的卡片
     *
     * @param id    指向的对象（战绩为空）
     * @param data  快照
     * @param grant 要不要给对方开只读
     */
    record Prepared(Long id, String data, boolean grant) {
    }

    @Override
    public List<ShareResultVO> send(ShareSendRequest request, User loginUser) {
        ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR);
        ChatCardTypeEnum type = ChatCardTypeEnum.of(request.getType());
        ThrowUtils.throwIf(type == null, ErrorCode.PARAMS_ERROR, "不能分享这个");
        List<Long> targets = request.getUserIds() == null ? List.of()
                : request.getUserIds().stream().filter(Objects::nonNull).distinct().toList();
        ThrowUtils.throwIf(targets.isEmpty(), ErrorCode.PARAMS_ERROR, "选一个人");
        ThrowUtils.throwIf(targets.size() > MAX_TARGETS, ErrorCode.PARAMS_ERROR,
                "一次最多发给 " + MAX_TARGETS + " 个人");
        String caption = StringUtils.trimToNull(request.getMessage());
        ThrowUtils.throwIf(caption != null && caption.length() > MAX_MESSAGE_LENGTH, ErrorCode.PARAMS_ERROR,
                "附言最多 " + MAX_MESSAGE_LENGTH + " 字");
        Prepared card = prepare(type, request.getId(), loginUser);
        List<ShareResultVO> results = new ArrayList<>();
        for (Long userId : targets) {
            ShareResultVO result = new ShareResultVO();
            result.setUserId(userId);
            try {
                result.setMessage(chatService.sendCard(userId, type, card.id(), card.data(), caption, card.grant(),
                        loginUser));
                result.setSuccess(true);
            } catch (BusinessException e) {
                result.setSuccess(false);
                result.setError(e.getMessage());
            }
            results.add(result);
        }
        return results;
    }

    @Override
    public boolean revoke(ShareRevokeRequest request, User loginUser) {
        ThrowUtils.throwIf(request == null || request.getId() == null || request.getUserId() == null,
                ErrorCode.PARAMS_ERROR);
        ChatCardTypeEnum type = grantType(request.getType());
        requireOwned(type, request.getId(), loginUser);
        contentShareService.revoke(type.getValue(), request.getId(), loginUser.getId(), request.getUserId());
        return true;
    }

    @Override
    public List<ShareRecipientVO> listRecipients(String type, long id, User loginUser) {
        ChatCardTypeEnum cardType = grantType(type);
        requireOwned(cardType, id, loginUser);
        long me = loginUser.getId();
        List<ContentShare> shares = contentShareService.recipients(cardType.getValue(), id, me);
        if (shares.isEmpty()) {
            return List.of();
        }
        List<Long> userIds = shares.stream().map(ContentShare::getUserId).distinct().toList();
        // 不再是好友的看不了，不算
        Map<Long, Friendship> friends = relationService.friendships(me, userIds);
        Map<Long, User> users = userService.listByIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (first, second) -> first));
        List<ShareRecipientVO> result = new ArrayList<>();
        for (ContentShare share : shares) {
            User user = users.get(share.getUserId());
            Friendship friendship = friends.get(share.getUserId());
            if (user == null || friendship == null) {
                continue;
            }
            ShareRecipientVO vo = new ShareRecipientVO();
            vo.setUserId(user.getId());
            vo.setUserName(user.getUserName());
            vo.setUserAvatar(user.getUserAvatar());
            vo.setRemark(friendship.getRemark());
            vo.setShareTime(share.getCreateTime());
            result.add(vo);
        }
        return result;
    }

    /**
     * 检查我能不能分享这个，存下卡片上要显示的东西
     */
    Prepared prepare(ChatCardTypeEnum type, Long id, User loginUser) {
        ChatCardVO snapshot = new ChatCardVO();
        if (type == ChatCardTypeEnum.STATS) {
            ShareStats stats = questionSubmitService.getShareStats(loginUser);
            snapshot.setTitle(STATS_TITLE);
            snapshot.setAuthorId(loginUser.getId());
            snapshot.setAuthorName(loginUser.getUserName());
            snapshot.setSolved(stats.solved());
            snapshot.setStreak(stats.streak());
            snapshot.setWeekSolved(stats.weekSolved());
            snapshot.setWeekSubmits(stats.weekSubmits());
            snapshot.setWeekDays(stats.weekDays());
            snapshot.setSolvedByDifficulty(stats.byDifficulty());
            snapshot.setStatsDate(stats.date());
            snapshot.setCalendarDays(stats.calendarDays());
            return new Prepared(null, ChatCards.toData(snapshot), false);
        }
        ThrowUtils.throwIf(id == null || id <= 0, ErrorCode.PARAMS_ERROR);
        boolean grant = false;
        switch (type) {
            case QUESTION, SOLUTION -> {
                Question question = publicQuestion(id, loginUser);
                ThrowUtils.throwIf(type == ChatCardTypeEnum.SOLUTION && StringUtils.isBlank(question.getAnswer()),
                        ErrorCode.OPERATION_ERROR, "这道题还没有题解");
                snapshot.setTitle(question.getTitle());
                snapshot.setTags(QuestionStats.parseTags(question.getTags()));
            }
            case SUBMISSION -> fillSubmission(snapshot, id, loginUser);
            case NOTE -> {
                Note note = ownedNote(id, loginUser);
                snapshot.setTitle(note.getTitle());
                snapshot.setAuthorId(loginUser.getId());
                snapshot.setAuthorName(loginUser.getUserName());
                if (note.getQuestionId() != null) {
                    Question question = questionService.getById(note.getQuestionId());
                    if (question != null) {
                        snapshot.setQuestionId(question.getId());
                        snapshot.setQuestionTitle(question.getTitle());
                    }
                }
                grant = true;
            }
            case LIST -> {
                QuestionList list = questionListService.getReadable(id, loginUser);
                boolean official = QuestionListTypeEnum.OFFICIAL.getValue().equals(list.getType());
                ThrowUtils.throwIf(!official && !Objects.equals(list.getUserId(), loginUser.getId()),
                        ErrorCode.NO_AUTH_ERROR, "只能分享自己的题单");
                boolean favorite = QuestionListTypeEnum.FAVORITE.getValue().equals(list.getType());
                snapshot.setTitle(favorite ? loginUser.getUserName() + "的收藏" : list.getTitle());
                snapshot.setListType(list.getType());
                if (!official) {
                    snapshot.setAuthorId(loginUser.getId());
                    snapshot.setAuthorName(loginUser.getUserName());
                }
                // 官方题单本来谁都能看，不用开权限
                grant = !official;
            }
            default -> throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        return new Prepared(id, ChatCards.toData(snapshot), grant);
    }

    /**
     * 提交是公开的（谁都能看），判完了才能分享；通过的带上耗时超过了多少人
     */
    private void fillSubmission(ChatCardVO snapshot, long id, User loginUser) {
        QuestionSubmit submission = questionSubmitService.getById(id);
        ThrowUtils.throwIf(submission == null, ErrorCode.NOT_FOUND_ERROR, "提交不存在");
        Question question = publicQuestion(submission.getQuestionId(), loginUser);
        Verdict verdict = VerdictClassifier.classify(submission);
        ThrowUtils.throwIf(verdict == Verdict.JUDGING, ErrorCode.OPERATION_ERROR, "还在判题，判完再分享");
        JudgeInfo judgeInfo = VerdictClassifier.judgeInfo(submission);
        snapshot.setTitle(question.getTitle());
        snapshot.setQuestionId(question.getId());
        snapshot.setQuestionTitle(question.getTitle());
        snapshot.setJudgeResult(verdict.key());
        snapshot.setJudgeText(verdict == Verdict.UNKNOWN ? "其他" : verdict.getText());
        snapshot.setLanguage(submission.getLanguage());
        snapshot.setTime(judgeInfo.getTime());
        snapshot.setMemory(judgeInfo.getMemory());
        if (verdict == Verdict.ACCEPTED && judgeInfo.getTime() != null) {
            QuestionSubmitRankVO rank = questionSubmitService.getQuestionSubmitRank(id);
            if (rank.getTimeTotal() != null && rank.getTimeTotal() > 0 && rank.getTimeBeaten() != null) {
                snapshot.setBeatPercent(rank.getTimeBeaten() * 100.0 / rank.getTimeTotal());
            }
        }
        User author = userService.getById(submission.getUserId());
        snapshot.setAuthorId(submission.getUserId());
        snapshot.setAuthorName(author == null ? null : author.getUserName());
    }

    /**
     * 只有审核通过的题能分享（没通过的别人看不到）
     */
    private Question publicQuestion(long questionId, User loginUser) {
        Question question = questionService.getVisibleQuestion(questionId, loginUser);
        ThrowUtils.throwIf(!QuestionReviewStatusEnum.isApproved(question.getReviewStatus()),
                ErrorCode.OPERATION_ERROR, "题目还没通过审核，不能分享");
        return question;
    }

    /**
     * 能开只读权限的类型：笔记、题单
     */
    private static ChatCardTypeEnum grantType(String type) {
        ChatCardTypeEnum cardType = ChatCardTypeEnum.of(type);
        ThrowUtils.throwIf(cardType == null || !cardType.isGrantsAccess(), ErrorCode.PARAMS_ERROR);
        return cardType;
    }

    /**
     * 我自己的笔记、题单（官方题单不用开权限，也不算）；别人的当作不存在
     */
    private void requireOwned(ChatCardTypeEnum type, long id, User loginUser) {
        if (type == ChatCardTypeEnum.NOTE) {
            ownedNote(id, loginUser);
            return;
        }
        QuestionList list = questionListService.getById(id);
        ThrowUtils.throwIf(list == null || !Objects.equals(list.getUserId(), loginUser.getId())
                        || QuestionListTypeEnum.OFFICIAL.getValue().equals(list.getType()),
                ErrorCode.NOT_FOUND_ERROR, "题单不存在");
    }

    private Note ownedNote(long id, User loginUser) {
        Note note = noteService.getById(id);
        ThrowUtils.throwIf(note == null || !Objects.equals(note.getUserId(), loginUser.getId()),
                ErrorCode.NOT_FOUND_ERROR, "笔记不存在");
        return note;
    }
}
