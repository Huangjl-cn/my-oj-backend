package com.hjl.oj.model.dto.questionsubmit;

import lombok.Data;

/**
 * 一个人通过了几道题（QuestionSubmitMapper.selectSolvedCounts）
 */
@Data
public class UserSolvedCountRow {

    private Long userId;

    private Long solved;
}
