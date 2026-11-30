package com.hjl.oj.companion.hint;

import com.hjl.oj.companion.edit.EditKind;
import lombok.Getter;

import java.util.EnumSet;
import java.util.Set;

/**
 * 陪练改用户代码的权限：每档允许哪几类修改，由 CodeEditPolicy 按修改内容强制执行。
 */
@Getter
public enum EditPermission {

    NONE("不改代码", EnumSet.noneOf(EditKind.class)),

    SKELETON("修语法、加批注、搭框架（函数签名、空实现、调用、读写输入输出、调试打印），不写解题逻辑",
            EnumSet.of(EditKind.SYNTAX, EditKind.ANNOTATION, EditKind.SKELETON)),

    IMPLEMENT("修语法、加批注、搭框架，并且可以写用户点名的那部分实现；不能整体替换",
            EnumSet.allOf(EditKind.class)),

    UNRESTRICTED("不限，可以整体替换", EnumSet.allOf(EditKind.class));

    /**
     * 写进提示词，让模型知道自己能改到什么程度
     */
    private final String description;

    private final Set<EditKind> allowed;

    EditPermission(String description, Set<EditKind> allowed) {
        this.description = description;
        this.allowed = allowed;
    }

    public boolean allows(EditKind kind) {
        return allowed.contains(kind);
    }
}
