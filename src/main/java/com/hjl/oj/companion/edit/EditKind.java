package com.hjl.oj.companion.edit;

import lombok.Getter;

/**
 * 一处代码修改改的是什么，按透露解法的程度从低到高排列。由 {@link EditClassifier} 按内容判断，不信模型自报。
 */
@Getter
public enum EditKind {

    /**
     * 只补删括号、分号、引号这类符号，或者改正拼错的单词（行里的其余内容不变）
     */
    SYNTAX("修语法"),

    /**
     * 只加了注释
     */
    ANNOTATION("加批注"),

    /**
     * 框架：import、函数签名、空实现、返回默认值、不带运算的声明、调用函数、读输入、打印，以及原样挪动用户自己的代码
     */
    SKELETON("搭框架"),

    /**
     * 其余都算解题逻辑：循环、分支、运算、库函数调用……拿不准的也算
     */
    LOGIC("写解题逻辑");

    private final String text;

    EditKind(String text) {
        this.text = text;
    }
}
