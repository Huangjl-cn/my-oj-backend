package com.hjl.oj.judge.codesandbox.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一次程序运行：input 原样作为程序的标准输入。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExecuteCaseRequest {

    private String input;
}
