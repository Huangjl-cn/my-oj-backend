package com.hjl.oj.model.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 人机校验的题目：找一个由数字组成的 nonce，让 SHA-256(challenge + nonce) 的开头有 difficulty 个 0 比特。
 * 5 分钟内有效，只能用一次
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PowChallengeVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String challenge;

    private Integer difficulty;
}
