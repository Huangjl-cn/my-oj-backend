package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.mapper.QuestionJudgeCaseMapper;
import com.hjl.oj.mapper.QuestionJudgeCaseMapper.JudgeCaseSize;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.QuestionJudgeCaseSaveRequest;
import com.hjl.oj.model.entity.QuestionJudgeCase;
import com.hjl.oj.model.enums.JudgeCaseSourceEnum;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.model.vo.QuestionJudgeCaseVO;
import com.hjl.oj.model.vo.QuestionSubmitCaseVO;
import com.hjl.oj.service.JudgeCaseDataService;
import com.hjl.oj.service.QuestionJudgeCaseService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class QuestionJudgeCaseServiceImpl extends ServiceImpl<QuestionJudgeCaseMapper, QuestionJudgeCase>
        implements QuestionJudgeCaseService {

    /**
     * 不超过这么多字符的内容在列表里直接带全文
     */
    private static final int INLINE_CHARS = 20_000;

    /**
     * 大用例在列表里带的开头字符数
     */
    private static final int PREVIEW_CHARS = 200;

    @Resource
    private JudgeCaseDataService judgeCaseDataService;

    @Override
    public List<QuestionJudgeCase> listByQuestionId(long questionId) {
        return this.list(new LambdaQueryWrapper<QuestionJudgeCase>()
                .eq(QuestionJudgeCase::getQuestionId, questionId)
                .orderByAsc(QuestionJudgeCase::getSortOrder));
    }

    @Override
    public List<QuestionJudgeCase> listForJudge(long questionId) {
        return this.list(new LambdaQueryWrapper<QuestionJudgeCase>()
                .select(QuestionJudgeCase::getId, QuestionJudgeCase::getSortOrder, QuestionJudgeCase::getStdinHash,
                        QuestionJudgeCase::getExpectedOutput)
                .eq(QuestionJudgeCase::getQuestionId, questionId)
                .orderByAsc(QuestionJudgeCase::getSortOrder));
    }

    @Override
    public String inputOf(long caseId) {
        QuestionJudgeCase row = this.getOne(new LambdaQueryWrapper<QuestionJudgeCase>()
                .select(QuestionJudgeCase::getId, QuestionJudgeCase::getInput)
                .eq(QuestionJudgeCase::getId, caseId));
        ThrowUtils.throwIf(row == null, ErrorCode.NOT_FOUND_ERROR, "用例不存在了，可能刚改过题");
        return row.getInput();
    }

    @Override
    public List<QuestionJudgeCaseVO> listSummaries(long questionId) {
        return baseMapper.listSummaries(questionId, INLINE_CHARS, PREVIEW_CHARS);
    }

    @Override
    public SavePlan plan(Long questionId, JudgeCaseConfig config, boolean definitionsChanged,
                         List<QuestionJudgeCaseSaveRequest> requests) {
        ThrowUtils.throwIf(requests == null || requests.isEmpty(), ErrorCode.PARAMS_ERROR, "至少要有一个用例");
        ThrowUtils.throwIf(requests.size() > MAX_CASES, ErrorCode.PARAMS_ERROR, "用例最多 " + MAX_CASES + " 个");
        Map<Long, JudgeCaseSize> existing = new LinkedHashMap<>();
        if (questionId != null) {
            for (JudgeCaseSize size : baseMapper.listSizes(questionId)) {
                existing.put(size.getId(), size);
            }
        }
        String outputType = config.getOutputDefinition().getType();
        List<QuestionJudgeCase> inserts = new ArrayList<>();
        List<QuestionJudgeCase> updates = new ArrayList<>();
        Set<Long> kept = new HashSet<>();
        boolean changed = definitionsChanged;
        long totalBytes = 0;

        for (int i = 0; i < requests.size(); i++) {
            QuestionJudgeCaseSaveRequest request = requests.get(i);
            String label = "第 " + (i + 1) + " 个用例";
            ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR, label + "是空的");
            JudgeCaseSize old = null;
            if (request.getId() != null) {
                old = existing.get(request.getId());
                ThrowUtils.throwIf(old == null, ErrorCode.PARAMS_ERROR, label + "已经不存在，刷新后再试");
                ThrowUtils.throwIf(!kept.add(request.getId()), ErrorCode.PARAMS_ERROR, label + "重复了");
            }
            String input = request.getInput() == null ? null : QuestionJudgeCaseService.normalizeInput(request.getInput());
            String expected = request.getExpectedOutput() == null ? null : request.getExpectedOutput().strip();
            ThrowUtils.throwIf(old == null && (input == null || expected == null),
                    ErrorCode.PARAMS_ERROR, label + "缺少输入或预期输出");

            long inputBytes = input != null ? utf8Length(input) : old.getInputBytes();
            long outputBytes = expected != null ? utf8Length(expected) : old.getOutputBytes();
            ThrowUtils.throwIf(inputBytes > MAX_INPUT_BYTES, ErrorCode.PARAMS_ERROR, label + "的输入超过 8MB");
            ThrowUtils.throwIf(outputBytes > MAX_OUTPUT_BYTES, ErrorCode.PARAMS_ERROR, label + "的预期输出超过 1MB");
            totalBytes += inputBytes + outputBytes;

            // 参数定义改了，没改内容的旧用例也要按新定义检查
            String inputToCheck = input;
            String expectedToCheck = expected;
            if (definitionsChanged && old != null && (input == null || expected == null)) {
                QuestionJudgeCase stored = this.getById(old.getId());
                inputToCheck = input != null ? input : stored.getInput();
                expectedToCheck = expected != null ? expected : stored.getExpectedOutput();
            }
            if (inputToCheck != null) {
                String error = judgeCaseDataService.checkInputText(config.getInputDefinitions(), inputToCheck);
                ThrowUtils.throwIf(error != null, ErrorCode.PARAMS_ERROR, label + "：" + error);
            }
            if (expectedToCheck != null) {
                String error = judgeCaseDataService.checkValueText(outputType, expectedToCheck);
                ThrowUtils.throwIf(error != null, ErrorCode.PARAMS_ERROR, label + "：预期输出" + error);
            }

            QuestionJudgeCase entity = new QuestionJudgeCase();
            entity.setId(request.getId());
            entity.setSortOrder(i);
            entity.setInput(input);
            entity.setExpectedOutput(expected);
            entity.setInputSource(source(request.getInputSource(), false, label));
            entity.setOutputSource(source(request.getOutputSource(), true, label));
            entity.setVerified(Boolean.TRUE.equals(request.getVerified()) ? 1 : 0);
            if (old == null) {
                inserts.add(entity);
                changed = true;
            } else {
                updates.add(entity);
                changed |= input != null || expected != null || old.getSortOrder() != i;
            }
        }
        ThrowUtils.throwIf(totalBytes > MAX_TOTAL_BYTES, ErrorCode.PARAMS_ERROR, "全部用例加起来超过 16MB");
        List<Long> deletes = existing.keySet().stream().filter(id -> !kept.contains(id)).toList();
        return new SavePlan(inserts, updates, deletes, changed || !deletes.isEmpty());
    }

    @Override
    public void apply(long questionId, SavePlan plan) {
        if (!plan.deletes().isEmpty()) {
            baseMapper.deleteByIds(plan.deletes());
        }
        for (QuestionJudgeCase update : plan.updates()) {
            ThrowUtils.throwIf(baseMapper.updateById(update) != 1, ErrorCode.OPERATION_ERROR, "用例保存失败");
        }
        for (QuestionJudgeCase insert : plan.inserts()) {
            insert.setQuestionId(questionId);
            ThrowUtils.throwIf(baseMapper.insert(insert) != 1, ErrorCode.OPERATION_ERROR, "用例保存失败");
        }
    }

    @Override
    public QuestionSubmitCaseVO getSubmissionCase(long questionId, JudgeInfo judgeInfo) {
        ThrowUtils.throwIf(judgeInfo == null || judgeInfo.getCaseId() == null, ErrorCode.NOT_FOUND_ERROR,
                "这次提交没有记下出错的用例");
        QuestionJudgeCase stored = this.getById(judgeInfo.getCaseId());
        ThrowUtils.throwIf(stored == null || !Objects.equals(stored.getQuestionId(), questionId),
                ErrorCode.NOT_FOUND_ERROR, "这个用例已经删掉了");
        List<QuestionJudgeCase> order = this.list(new LambdaQueryWrapper<QuestionJudgeCase>()
                .select(QuestionJudgeCase::getId)
                .eq(QuestionJudgeCase::getQuestionId, questionId)
                .orderByAsc(QuestionJudgeCase::getSortOrder));
        QuestionSubmitCaseVO vo = new QuestionSubmitCaseVO();
        vo.setCaseIndex(judgeInfo.getCaseIndex());
        for (int i = 0; i < order.size(); i++) {
            if (Objects.equals(order.get(i).getId(), stored.getId())) {
                vo.setCurrentIndex(i + 1);
            }
        }
        vo.setChanged(!QuestionJudgeCaseService.fingerprint(stored.getInput(), stored.getExpectedOutput())
                .equals(judgeInfo.getCaseHash()));
        vo.setInput(stored.getInput());
        vo.setExpectedOutput(stored.getExpectedOutput());
        return vo;
    }

    private static String source(String value, boolean output, String label) {
        if (value == null) {
            return JudgeCaseSourceEnum.MANUAL.getValue();
        }
        JudgeCaseSourceEnum source = JudgeCaseSourceEnum.getEnumByValue(value);
        ThrowUtils.throwIf(source == null || !output && source == JudgeCaseSourceEnum.STANDARD,
                ErrorCode.PARAMS_ERROR, label + "的来源不对");
        return source.getValue();
    }

    private static long utf8Length(String text) {
        return text.getBytes(StandardCharsets.UTF_8).length;
    }
}
