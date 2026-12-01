package com.hjl.oj.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hjl.oj.model.entity.QuestionJudgeCase;
import com.hjl.oj.model.vo.QuestionJudgeCaseVO;
import lombok.Data;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 判题用例 Mapper
 */
public interface QuestionJudgeCaseMapper extends BaseMapper<QuestionJudgeCase> {

    /**
     * 编辑页用的列表：不超过 inlineChars 个字符的内容带全文，更长的只带开头 previewChars 个字符
     */
    @Select("""
            select id, inputSource, outputSource, verified,
                   if(char_length(input) <= #{inlineChars}, input, null) as input,
                   if(char_length(input) <= #{inlineChars}, null, left(input, #{previewChars})) as inputPreview,
                   octet_length(input) as inputBytes,
                   if(char_length(expectedOutput) <= #{inlineChars}, expectedOutput, null) as expectedOutput,
                   if(char_length(expectedOutput) <= #{inlineChars}, null, left(expectedOutput, #{previewChars}))
                       as outputPreview,
                   octet_length(expectedOutput) as outputBytes
            from question_judge_case
            where questionId = #{questionId}
            order by sortOrder
            """)
    List<QuestionJudgeCaseVO> listSummaries(@Param("questionId") long questionId,
                                            @Param("inlineChars") int inlineChars,
                                            @Param("previewChars") int previewChars);

    /**
     * 每个用例的 id、顺序和大小，不读内容
     */
    @Select("""
            select id, sortOrder, octet_length(input) as inputBytes, octet_length(expectedOutput) as outputBytes
            from question_judge_case
            where questionId = #{questionId}
            order by sortOrder
            """)
    List<JudgeCaseSize> listSizes(@Param("questionId") long questionId);

    /**
     * 用例的 id、顺序和大小
     */
    @Data
    class JudgeCaseSize {
        private Long id;
        private Integer sortOrder;
        private Long inputBytes;
        private Long outputBytes;
    }
}
