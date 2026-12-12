package com.hjl.oj.judge;

import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.judge.strategy.JudgeStrategy;
import com.hjl.oj.judge.strategy.LanguageJudgeStrategy;
import com.hjl.oj.judge.strategy.comparator.JudgeOutputComparator;
import com.hjl.oj.judge.strategy.impl.DefaultJudgeStrategy;
import com.hjl.oj.judge.strategy.model.JudgeContext;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.enums.JudgeInfoMessageEnum;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;
import org.springframework.stereotype.Service;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 判题管理：策略注册表 + 策略模式。
 * 构造时把每种语言映射到一个判题策略（默认策略兜底，特化策略覆盖），
 * 判题时按提交的语言查表，拿到对应策略执行，无需在调用处写 if/switch。
 */
@Service
public class JudgeManager {

    /**
     * 交给沙箱的用户代码容器内存上限（KB）的范围：沙箱和后端、MySQL 在同一台机器上（4G 内存），
     * 两个判题容器都吃满也不能把 MySQL、后端挤掉；太小了语言运行时自己都起不来
     */
    static final long SANDBOX_MIN_MEMORY_KB = 64L * 1024;

    static final long SANDBOX_MAX_MEMORY_KB = 256L * 1024;

    /**
     * 语言 -> 判题策略 的注册表（EnumMap 保证 key 是枚举且查表高效）
     */
    private final Map<QuestionSubmitLanguageEnum, JudgeStrategy> strategyRegistry;

    private final JudgeOutputComparator outputComparator;

    /**
     * 唯一构造器，Spring 自动注入（无需 @Autowired）。
     * 三个参数：
     * - defaultStrategy：默认策略 Bean（兜底所有语言）
     * - languageStrategies：容器里所有特化策略 Bean 的集合（如 Java 专用策略）
     * - outputComparator：所有语言共用的结构化输出比较器
     * <p>
     * 注册过程分两步：
     * 1. 先把所有语言都指向默认策略（铺底）；
     * 2. 再用特化策略按语言覆盖对应条目（如 JAVA -> JavaLanguageJudgeStrategy）。
     * 若两个特化策略声明了同一语言，启动时直接抛异常（fail-fast）。
     */
    public JudgeManager(DefaultJudgeStrategy defaultStrategy,
                        List<LanguageJudgeStrategy> languageStrategies,
                        JudgeOutputComparator outputComparator) {
        this.outputComparator = outputComparator;
        strategyRegistry = new EnumMap<>(QuestionSubmitLanguageEnum.class);
        // 第一步：所有语言默认都用默认策略
        for (QuestionSubmitLanguageEnum language : QuestionSubmitLanguageEnum.values()) {
            strategyRegistry.put(language, defaultStrategy);
        }
        // 第二步：特化策略覆盖对应语言；previous 不是默认策略说明该语言已被其他策略注册过
        for (LanguageJudgeStrategy strategy : languageStrategies) {
            JudgeStrategy previous = strategyRegistry.put(strategy.getLanguage(), strategy);
            if (previous != defaultStrategy) {
                throw new IllegalStateException("重复的判题策略: " + strategy.getLanguage().getValue());
            }
        }
    }

    /**
     * 从提交记录解析语言，并将判题上下文分发给对应策略
     *
     * @param judgeContext 判题上下文
     * @return 判题信息
     */
    JudgeInfo applyStrategy(JudgeContext judgeContext) {
        QuestionSubmit questionSubmit = judgeContext.getQuestionSubmit();
        QuestionSubmitLanguageEnum language = QuestionSubmitLanguageEnum.getEnumByValue(
                questionSubmit.getLanguage());
        if (language == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "不支持的编程语言");
        }
        JudgeInfo judgeInfo = resolveStrategy(language).evaluate(judgeContext);
        if (!JudgeInfoMessageEnum.ACCEPTED.getValue().equals(judgeInfo.getMessage())) {
            return judgeInfo;
        }
        return outputComparator.compare(judgeContext, judgeInfo);
    }

    /**
     * 查表获取策略；构造时所有语言都已铺底，所以不会返回 null
     */
    /**
     * 交给沙箱的 CPU 时间上限：题目时间限制加上语言补偿
     */
    long sandboxTimeLimit(QuestionSubmitLanguageEnum language, long questionTimeLimit) {
        return resolveStrategy(language).timeLimitWithAllowance(questionTimeLimit);
    }

    /**
     * 用户代码容器的内存上限（KB）：题目内存限制加语言补偿，夹在 64MB 到 256MB 之间。
     * 超过题目限制（加补偿）的由后端按沙箱测到的峰值判内存超限，容器的上限只是保护整台机器
     */
    long sandboxMemoryLimit(QuestionSubmitLanguageEnum language, long questionMemoryLimit) {
        long limit = resolveStrategy(language).memoryLimitWithAllowance(questionMemoryLimit);
        return Math.max(SANDBOX_MIN_MEMORY_KB, Math.min(SANDBOX_MAX_MEMORY_KB, limit));
    }

    JudgeStrategy resolveStrategy(QuestionSubmitLanguageEnum language) {
        return strategyRegistry.get(language);
    }
}
