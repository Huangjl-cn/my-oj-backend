package com.hjl.oj.service.impl;

import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.companion.edit.CodeEditProposal;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.model.dto.companion.CompanionCodeEditDecideRequest;
import com.hjl.oj.model.entity.CompanionMessage;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.service.CompanionCodeEditService;
import com.hjl.oj.service.CompanionMessageService;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.Set;

/**
 * 鸭鸭的代码修改建议：记下用户接受还是拒绝
 */
@Service
public class CompanionCodeEditServiceImpl implements CompanionCodeEditService {

    private static final Set<String> DECISIONS = Set.of(CodeEditProposal.ACCEPTED, CodeEditProposal.REJECTED);

    private final CompanionMessageService companionMessageService;

    public CompanionCodeEditServiceImpl(CompanionMessageService companionMessageService) {
        this.companionMessageService = companionMessageService;
    }

    @Override
    public CodeEditProposal decide(User loginUser, CompanionCodeEditDecideRequest request) {
        if (request == null || request.getMessageId() == null || !DECISIONS.contains(request.getDecision())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        CompanionMessage message = companionMessageService.getById(request.getMessageId());
        // 别人的消息当作不存在
        if (message == null || !Objects.equals(message.getUserId(), loginUser.getId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "消息不存在");
        }
        CodeEditProposal proposal = companionMessageService.codeEdits(message);
        if (proposal == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "这条消息没有代码修改");
        }
        // 接受了就已经写进编辑器，之后不再改状态（撤回用编辑器的 Ctrl+Z）
        if (CodeEditProposal.ACCEPTED.equals(proposal.status())) {
            return proposal;
        }
        CodeEditProposal decided = proposal.withStatus(request.getDecision());
        companionMessageService.updateCodeEdits(message.getId(), decided);
        return decided;
    }
}
