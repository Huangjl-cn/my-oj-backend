package com.hjl.oj.judge.codesandbox.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.util.function.Supplier;

/**
 * 一次程序运行：input 原样作为程序的标准输入。
 *
 * <p>沙箱的 v2 接口（见 docs/sandbox-contract.md）可以只带标准输入的指纹 inputHash（SHA-256）、不带 input：
 * 沙箱缓存着的直接用，没缓存的回 409 说缺哪些，再用 inputSource 取出原文补发。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExecuteCaseRequest {

    private String input;

    /**
     * 标准输入的 SHA-256（小写十六进制）
     */
    private String inputHash;

    /**
     * 只带指纹时，取标准输入原文（已经带上末尾换行）；不发给沙箱
     */
    @JsonIgnore
    @ToString.Exclude
    private transient Supplier<String> inputSource;

    /**
     * 标准输入原文：带着的直接用，只带指纹的现取
     */
    public String inputText() {
        if (input != null || inputSource == null) {
            return input;
        }
        return inputSource.get();
    }
}
