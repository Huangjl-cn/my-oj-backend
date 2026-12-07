package com.hjl.oj.chat;

/**
 * 表情回应只收表情：每个字符都是表情或表情的组成部分（变体选择符、零宽连接符、肤色、键帽、旗帜的标签），
 * 而且至少有一个是图形表情。不收文字，免得拿回应发话
 */
public final class ChatEmoji {

    /**
     * 最长的表情序列（家庭、职业加肤色）也不到 10 个码点
     */
    static final int MAX_CODE_POINTS = 16;

    private static final int ZWJ = 0x200D;

    private static final int VARIATION_SELECTOR = 0xFE0F;

    private static final int KEYCAP = 0x20E3;

    private ChatEmoji() {
    }

    public static boolean isEmoji(String value) {
        if (value == null || value.isEmpty() || value.length() > MAX_CODE_POINTS * 2) {
            return false;
        }
        int[] codePoints = value.codePoints().toArray();
        if (codePoints.length > MAX_CODE_POINTS) {
            return false;
        }
        boolean picture = false;
        for (int codePoint : codePoints) {
            if (!isPart(codePoint)) {
                return false;
            }
            if (Character.isExtendedPictographic(codePoint) || Character.isEmojiPresentation(codePoint)
                    || codePoint == KEYCAP) {
                picture = true;
            }
        }
        return picture;
    }

    private static boolean isPart(int codePoint) {
        return Character.isEmoji(codePoint) || Character.isEmojiComponent(codePoint)
                || codePoint == ZWJ || codePoint == VARIATION_SELECTOR || codePoint == KEYCAP
                || (codePoint >= 0xE0020 && codePoint <= 0xE007F);
    }
}
