package com.hjl.oj.judge.codesandbox;

import com.hjl.oj.judge.codesandbox.impl.RemoteCodeSandbox;
import com.hjl.oj.judge.codesandbox.model.ExecuteCaseRequest;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeRequest;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeResponse;
import com.hjl.oj.model.enums.ExecuteStatusEnum;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

/**
 * 调用真实沙箱的端到端集成测试，默认跳过。运行方式：
 * RUN_SANDBOX_TESTS=true CODESANDBOX_URL=http://<沙箱地址>:8100 mvn test -Dtest=CodeSandboxTest
 */
@SpringBootTest
@ActiveProfiles({"dev", "test"})
@EnabledIfEnvironmentVariable(named = "RUN_SANDBOX_TESTS", matches = "true")
class CodeSandboxTest {

    @Resource
    private RemoteCodeSandbox remoteCodeSandbox;

    @Test
    void executeCode() {
        String code = "import java.io.*;\n"
                + "public class Main {\n"
                + "    public static void main(String[] args) throws IOException {\n"
                + "        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));\n"
                + "        System.out.print(in.readLine() + \":\" + in.readLine());\n"
                + "    }\n"
                + "}\n";
        ExecuteCodeRequest executeCodeRequest = ExecuteCodeRequest.builder()
                .code(code)
                .language(QuestionSubmitLanguageEnum.JAVA.getValue())
                .cases(List.of(
                        ExecuteCaseRequest.builder().input("1\n2\n").build(),
                        ExecuteCaseRequest.builder().input("3\n4\n").build()))
                .build();
        ExecuteCodeResponse executeCodeResponse = remoteCodeSandbox.executeCode(executeCodeRequest);

        Assertions.assertEquals(ExecuteStatusEnum.ACCEPTED.getValue(), executeCodeResponse.getStatus());
        Assertions.assertEquals(List.of("1:2", "3:4"), executeCodeResponse.getOutputList());
    }
}
