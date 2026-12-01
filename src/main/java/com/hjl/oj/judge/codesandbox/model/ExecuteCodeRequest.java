package com.hjl.oj.judge.codesandbox.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExecuteCodeRequest {

    private List<ExecuteCaseRequest> cases;

    private String code;

    private String language;

    /**
     * 每个用例的 CPU 时间上限（毫秒）：题目的时间限制加上语言补偿，沙箱到点就停
     */
    private Long timeLimit;
}
