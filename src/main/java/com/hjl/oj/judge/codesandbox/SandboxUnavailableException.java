package com.hjl.oj.judge.codesandbox;

/**
 * 沙箱这次没给出执行结果：连不上、超时、HTTP 不是 200、响应不是执行结果，或者沙箱自己报了系统错误。
 *
 * <p>和用户的代码无关，判题时把提交退回排队、暂停派发一会儿再试（见 JudgeTaskDispatcher），
 * 不能当成判题结果写给用户。
 */
public class SandboxUnavailableException extends RuntimeException {

    public SandboxUnavailableException(String message) {
        super(message);
    }

    public SandboxUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
