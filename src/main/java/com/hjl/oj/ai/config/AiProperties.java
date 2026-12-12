package com.hjl.oj.ai.config;

import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * AI 相关配置（前缀 ai），启动时由 AiConfig 校验，缺项或取值非法直接启动失败。
 */
@Data
@ConfigurationProperties(prefix = "ai")
public class AiProperties {

    /**
     * 调用模式，按环境在 profile 文件中配置
     */
    private AiMode mode;

    /**
     * 用户 API Key 的加密主密钥：Base64 编码的 32 字节
     */
    @ToString.Exclude
    private String keyEncryptionKey;

    private DeepSeek deepseek = new DeepSeek();

    private Companion companion = new Companion();

    /**
     * 全站同时进行的非流式 AI 调用（提交后反应、压缩上下文、旧的一次性提示接口）最多几个。它们在虚拟线程里等模型
     * （{@code AiWorkers}），不占 Tomcat 线程；这个数只防止同一时刻几百个调用把堆和连接占满（一个调用连提示词带回复
     * 最多约 0.5MB）。流式的聊天、看答案、提示不算在内
     */
    private int syncCallLimit = 60;

    @Data
    public static class DeepSeek {

        private String baseUrl;

        private String defaultModel;

        private Duration timeout = Duration.ofSeconds(180);

        private Duration verifyTimeout = Duration.ofSeconds(10);

        private List<ModelOption> models = new ArrayList<>();

        public Optional<ModelOption> findModel(String modelId) {
            return models.stream().filter(model -> model.getId().equals(modelId)).findFirst();
        }
    }

    @Data
    public static class ModelOption {

        private String id;

        private String displayName;

        /**
         * 上下文窗口（token 数）
         */
        private int contextWindow;
    }

    @Data
    public static class Companion {

        /**
         * 陪练角色的名字
         */
        private String personaName;

        /**
         * 上下文占用达到窗口的该比例时，发送前自动压缩记忆。用户关了自动压缩也按这条压：到了窗口上限模型会直接拒绝请求
         */
        private double compactRatio = 0.8;

        /**
         * 开着自动压缩（用户设置，默认开）时，上下文占用达到这么多 token 也压缩（取和 compact-ratio 两者中先到的）：
         * 窗口有 100 万 token，只按比例的话几乎不会压缩，记忆越积越大，每次调用都要整份读写、整份发给模型
         */
        private int compactTokens = 64000;

        /**
         * 压缩时原样保留的最近轮数
         */
        private int keepRecentRounds = 4;

        private int maxCodeChars = 20000;

        private int maxToolResultChars = 4000;

        private int recentSubmissionCount = 5;

        private int historyPageSize = 30;

        /**
         * 上下文占用到多少 token 时自动压缩
         *
         * @param contextWindow 模型的上下文窗口
         * @param autoCompact   用户开着自动压缩没有：关了只按 compact-ratio
         */
        public int compactThreshold(int contextWindow, boolean autoCompact) {
            int byRatio = (int) (contextWindow * compactRatio);
            return autoCompact ? Math.min(byRatio, compactTokens) : byRatio;
        }
    }
}
