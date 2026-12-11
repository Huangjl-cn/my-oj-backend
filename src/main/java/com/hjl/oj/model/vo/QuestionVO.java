package com.hjl.oj.model.vo;

import cn.hutool.json.JSONUtil;
import com.hjl.oj.model.dto.question.JudgeConfig;
import com.hjl.oj.model.entity.Question;
import lombok.Data;
import org.springframework.beans.BeanUtils;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 题目封装类
 */
@Data
public class QuestionVO implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;
    /**
     * id
     */
    private Long id;
    /**
     * 创建用户 id
     */
    private Long userid;
    /**
     * 标题
     */
    private String title;
    /**
     * 内容
     */
    private String content;
    /**
     * 标签列表（json 数组）
     */
    private List<String> tags;
    /**
     * 题目提交数
     */
    private Integer submitNum;
    /**
     * 题目通过数
     */
    private Integer acceptedNum;
    /**
     * 审核状态：0 待审核 / 1 已通过 / 2 未通过（别人只看得到已通过的）
     */
    private Integer reviewStatus;
    /**
     * 没通过的理由（只有作者和管理员看得到没通过的题）
     */
    private String reviewMessage;
    /**
     * 判题配置（json 数组）
     */
    private JudgeConfig judgeConfig;
    /**
     * 创建时间
     */
    private Date createTime;
    /**
     * 更新时间
     */
    private Date updateTime;
    /**
     * 创建题目人的信息
     */
    private UserVO userVO;

    /**
     * 对象转包装类
     */
    public static QuestionVO objToVo(Question question) {
        if (question == null) {
            return null;
        }
        QuestionVO questionVO = new QuestionVO();
        BeanUtils.copyProperties(question, questionVO);
        // 列表只取部分列（QuestionService.LIST_COLUMNS），没取的是 null
        questionVO.setTags(question.getTags() == null ? null : JSONUtil.toList(question.getTags(), String.class));
        questionVO.setJudgeConfig(question.getJudgeConfig() == null ? null
                : JSONUtil.toBean(question.getJudgeConfig(), JudgeConfig.class));
        return questionVO;
    }
}