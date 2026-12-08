package com.hjl.oj.model.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 管理员新建用户、重置密码时生成的临时密码：只在这次返回里出现，管理员转告本人后让他自己改
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TempPasswordVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long userId;

    @ToString.Exclude
    private String password;
}
