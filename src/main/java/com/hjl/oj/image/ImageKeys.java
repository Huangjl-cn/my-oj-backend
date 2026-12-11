package com.hjl.oj.image;

import com.hjl.oj.model.enums.ImagePurposeEnum;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 图片在存储里的文件名和页面上的地址。
 * <pre>
 * 文件名  pub/question/2026/12/&lt;32 位随机&gt;.webp     页面地址  /img/pub/question/2026/12/….webp
 *         check/note/2026/12/&lt;32 位随机&gt;.png                 /img/check/note/2026/12/….png
 * </pre>
 * 第一段 pub 读取不检查（nginx 直接从 OSS 取）、check 每次读取都问后端能不能看；第二段是用途；再是年、月。
 * 文件名的随机部分猜不到；格式之外的地址一律不认，所以拿到的文件名可以直接拼路径
 */
public final class ImageKeys {

    public static final String URL_PREFIX = "/img/";

    public static final String PUBLIC = "pub";

    public static final String CHECKED = "check";

    private static final String KEY = "(?:pub|check)/(?:question|note|avatar|feedback|chat)/\\d{4}/\\d{2}/[0-9a-f]{32}"
            + "\\.(?:png|jpg|gif|webp)";

    private static final Pattern KEY_PATTERN = Pattern.compile(KEY);

    /**
     * 正文里的本站图片地址：Markdown 图片、HTML img、带不带域名都认
     */
    private static final Pattern URL_IN_TEXT = Pattern.compile("/img/(" + KEY + ")");

    /**
     * 一篇内容最多认这么多张图，再多的不记引用
     */
    static final int MAX_KEYS_PER_TEXT = 500;

    private ImageKeys() {
    }

    /**
     * 新文件名
     *
     * @param publicRead 读取时不检查（头像、管理员的题目图）
     */
    public static String newKey(boolean publicRead, ImagePurposeEnum purpose, String extension, LocalDate date) {
        String random = UUID.randomUUID().toString().replace("-", "");
        return String.format(Locale.ROOT, "%s/%s/%04d/%02d/%s.%s", publicRead ? PUBLIC : CHECKED,
                purpose.getValue(), date.getYear(), date.getMonthValue(), random, extension);
    }

    public static String url(String key) {
        return URL_PREFIX + key;
    }

    public static boolean isPublic(String key) {
        return key.startsWith(PUBLIC + "/");
    }

    /**
     * 头像：pub/avatar/…
     */
    public static boolean isAvatarKey(String key) {
        return key != null && key.startsWith(PUBLIC + "/" + ImagePurposeEnum.AVATAR.getValue() + "/");
    }

    public static boolean isValidKey(String key) {
        return key != null && KEY_PATTERN.matcher(key).matches();
    }

    /**
     * 从地址取文件名：/img/…、https://myoj.space/img/…，可以带 ?、#；不是本站图片地址返回 null
     */
    public static String keyFromUrl(String url) {
        if (url == null) {
            return null;
        }
        String path = url.trim();
        int cut = indexOfAny(path, '?', '#');
        if (cut >= 0) {
            path = path.substring(0, cut);
        }
        int scheme = path.indexOf("://");
        if (scheme >= 0) {
            int slash = path.indexOf('/', scheme + 3);
            path = slash >= 0 ? path.substring(slash) : "";
        }
        if (!path.startsWith(URL_PREFIX)) {
            return null;
        }
        String key = path.substring(URL_PREFIX.length());
        return isValidKey(key) ? key : null;
    }

    /**
     * 这些正文里用到的本站图片，按出现顺序去重
     */
    public static Set<String> keysIn(String... texts) {
        Set<String> keys = new LinkedHashSet<>();
        if (texts == null) {
            return keys;
        }
        for (String text : texts) {
            if (text == null || !text.contains(URL_PREFIX)) {
                continue;
            }
            Matcher matcher = URL_IN_TEXT.matcher(text);
            while (matcher.find() && keys.size() < MAX_KEYS_PER_TEXT) {
                keys.add(matcher.group(1));
            }
        }
        return keys;
    }

    private static int indexOfAny(String text, char a, char b) {
        int i = text.indexOf(a);
        int j = text.indexOf(b);
        if (i < 0) {
            return j;
        }
        return j < 0 ? i : Math.min(i, j);
    }
}
