package com.hjl.oj.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hjl.oj.model.dto.report.ChatReportHandleRequest;
import com.hjl.oj.model.dto.report.ChatReportQueryRequest;
import com.hjl.oj.model.dto.report.ChatReportRequest;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.ChatReportVO;

/**
 * 举报和管理员处理。规则见 AGENTS.md「举报」
 */
public interface ChatReportService {

    /**
     * 举报别人发给我的一条消息，或者一个人的资料；存下当时的内容。block 为 true 时同时拉黑
     */
    boolean report(ChatReportRequest request, User loginUser);

    Page<ChatReportVO> listReports(ChatReportQueryRequest request);

    /**
     * 一条举报，带被举报的消息前后各几条和被举报人的近况
     */
    ChatReportVO getReport(long id);

    boolean handle(ChatReportHandleRequest request, User admin);

    long countPending();
}
