package com.hjl.oj.model.dto.user;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 管理员给某个人重置密码（他没绑邮箱、找不回来时）
 */
@Data
public class AdminPasswordResetRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long userId;
}
