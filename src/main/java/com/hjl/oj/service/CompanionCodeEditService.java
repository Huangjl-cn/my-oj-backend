package com.hjl.oj.service;

import com.hjl.oj.companion.edit.CodeEditProposal;
import com.hjl.oj.model.dto.companion.CompanionCodeEditDecideRequest;
import com.hjl.oj.model.entity.User;

/**
 * 鸭鸭的代码修改建议：记下用户接受还是拒绝。代码只在前端的编辑器里改，后端不碰。
 */
public interface CompanionCodeEditService {

    /**
     * 改写消息上建议的状态，返回改完的建议。已拒绝的还可以改成接受，已接受的不再变
     */
    CodeEditProposal decide(User loginUser, CompanionCodeEditDecideRequest request);
}
