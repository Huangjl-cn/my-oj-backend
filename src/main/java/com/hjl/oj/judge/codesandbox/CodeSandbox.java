package com.hjl.oj.judge.codesandbox;

import com.hjl.oj.judge.codesandbox.model.ExecuteCodeRequest;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeResponse;

/**
 * 代码沙箱接口定义
 */
public interface CodeSandbox {

    /**
     * 执行代码
     *
     * @param executeCodeRequest 代码执行请求
     * @return 代码执行响应
     */
    ExecuteCodeResponse executeCode(ExecuteCodeRequest executeCodeRequest);

    /**
     * 探活：沙箱现在连不连得上。判题因为沙箱出错暂停以后，调度器先用它看沙箱回来了没有，
     * 不拿排队的提交去试（试一次就用掉那个提交的一次派发机会）
     */
    default boolean isAvailable() {
        return true;
    }
}
