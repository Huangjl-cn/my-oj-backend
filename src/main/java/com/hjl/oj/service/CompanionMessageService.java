package com.hjl.oj.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.hjl.oj.companion.edit.CodeEditProposal;
import com.hjl.oj.companion.memory.UserQuestions;
import com.hjl.oj.companion.note.NoteProposal;
import com.hjl.oj.model.dto.companion.CodeQuote;
import com.hjl.oj.model.entity.CompanionConversation;
import com.hjl.oj.model.entity.CompanionMessage;
import com.hjl.oj.model.enums.CompanionMessageTypeEnum;
import com.hjl.oj.model.vo.CompanionMessageVO;

import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 陪练消息（给前端展示的对话历史）
 */
public interface CompanionMessageService extends IService<CompanionMessage> {

    /**
     * 保存一条消息，附带的修改建议序列化为 JSON
     */
    default CompanionMessage saveMessage(CompanionMessage message, CodeEditProposal codeEdits) {
        return saveMessage(message, codeEdits, List.of());
    }

    /**
     * 保存一条消息，附带的代码修改建议和笔记提议序列化为 JSON（没有笔记提议时传空列表）
     */
    CompanionMessage saveMessage(CompanionMessage message, CodeEditProposal codeEdits, List<NoteProposal> noteEdits);

    /**
     * 消息上的笔记提议，解析失败或没有时返回空列表
     */
    List<NoteProposal> noteEdits(CompanionMessage message);

    /**
     * 改写消息上的笔记提议（用户接受或拒绝后改状态）
     */
    void updateNoteEdits(long messageId, List<NoteProposal> noteEdits);

    /**
     * 消息上的代码修改建议，解析失败或没有时返回 null
     */
    CodeEditProposal codeEdits(CompanionMessage message);

    /**
     * 改写消息上的代码修改建议（用户接受或拒绝后改状态）
     */
    void updateCodeEdits(long messageId, CodeEditProposal codeEdits);

    /**
     * 保存用户说的一句话，quote 为引用的代码，可为空
     */
    CompanionMessage saveUserMessage(CompanionConversation conversation, CompanionMessageTypeEnum type, String content,
                                     CodeQuote quote);

    /**
     * 取对话里 beforeId 之前（不含）最近的 limit 条，按时间正序返回；beforeId 为空时取最新的
     */
    List<CompanionMessage> listLatest(long conversationId, Long beforeId, int limit);

    boolean hasMessages(long conversationId);

    /**
     * 本题每段对话的消息数，key 为对话 id，没有消息的对话不在其中
     */
    Map<Long, Long> countByConversation(long userId, long questionId);

    CompanionMessage findReaction(long userId, long submissionId);

    /**
     * 本题最近几次提交后陪练说过的话（新的在前，不分对话），用来避免重复
     */
    List<String> recentReactionLines(long userId, long questionId, int limit);

    /**
     * 对话里 since 之后的提交反应，按时间正序；since 为空时取最近的 limit 条
     */
    List<CompanionMessage> reactionsSince(long conversationId, Date since, int limit);

    /**
     * 用户在这段对话里问过的问题（原文，按时间正序），按上一次压缩分成之前的和之后的
     */
    UserQuestions userQuestions(long conversationId);

    CompanionMessageVO toVO(CompanionMessage message);
}
