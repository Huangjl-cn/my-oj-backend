package com.hjl.oj.companion.stream;

/**
 * 从模型一段段吐出来的 JSON 里，边收边取出顶层对象某个字符串字段的值。
 *
 * <p>提示是结构化输出（{"track": …, "message": …, "edits": […]}），不用等整个 JSON 写完再显示：
 * 每收到一段就把 message 新解出来的文字交出去，页面上一个个字往外出。只认顶层对象里的这个键；
 * 别的键的值（字符串、数字、嵌套的对象和数组，里面有同名的键也一样）跳过。
 * 转义（{@code \n}、{@code \"}、{@code \\uXXXX}）可能被切在两段之间，留到下一段再解；
 * 代理对（emoji）的前一半留到后一半来了一起交出去，免得交出去半个字符。
 *
 * <p>只为流式显示：最后存什么、合不合格，按整段 JSON 解析的结果算。
 */
public class JsonFieldStreamer {

    private final String field;

    private int depth;

    private boolean inString;

    private boolean escape;

    /**
     * 正在读 {@code \\u} 后面的四位十六进制，不在读时为 null
     */
    private StringBuilder unicode;

    /**
     * 顶层对象里下一个字符串是键（刚过了 { 或 ,）
     */
    private boolean expectKey;

    private boolean readingKey;

    private final StringBuilder key = new StringBuilder();

    /**
     * 顶层的冒号后面、值还没开始：值是字符串而且键对上了，就从这个字符串开始交出去
     */
    private boolean valuePending;

    private String lastKey;

    private boolean emitting;

    /**
     * 上一段末尾没交出去的高位代理
     */
    private char pendingHigh;

    public JsonFieldStreamer(String field) {
        this.field = field;
    }

    /**
     * @return 这一段里新解出来的字段内容，没有时是空串
     */
    public String accept(String chunk) {
        StringBuilder out = new StringBuilder();
        if (pendingHigh != 0) {
            out.append(pendingHigh);
            pendingHigh = 0;
        }
        if (chunk != null) {
            for (int i = 0; i < chunk.length(); i++) {
                read(chunk.charAt(i), out);
            }
        }
        if (!out.isEmpty() && Character.isHighSurrogate(out.charAt(out.length() - 1))) {
            pendingHigh = out.charAt(out.length() - 1);
            out.setLength(out.length() - 1);
        }
        return out.toString();
    }

    private void read(char c, StringBuilder out) {
        if (inString) {
            readInString(c, out);
            return;
        }
        switch (c) {
            case '"' -> startString();
            case '{', '[' -> {
                depth++;
                if (depth == 1 && c == '{') {
                    expectKey = true;
                }
                valuePending = false;
            }
            case '}', ']' -> depth--;
            case ':' -> {
                if (depth == 1) {
                    expectKey = false;
                    valuePending = true;
                }
            }
            case ',' -> {
                if (depth == 1) {
                    expectKey = true;
                    lastKey = null;
                }
            }
            default -> {
                // 数字、true、null、空白：值不是字符串，这个键没什么可交的
                if (!Character.isWhitespace(c)) {
                    valuePending = false;
                }
            }
        }
    }

    private void startString() {
        inString = true;
        if (depth == 1 && expectKey) {
            readingKey = true;
            key.setLength(0);
        } else {
            readingKey = false;
            emitting = depth == 1 && valuePending && field.equals(lastKey);
        }
        valuePending = false;
    }

    private void readInString(char c, StringBuilder out) {
        if (unicode != null) {
            unicode.append(c);
            if (unicode.length() == 4) {
                char decoded;
                try {
                    decoded = (char) Integer.parseInt(unicode.toString(), 16);
                } catch (NumberFormatException e) {
                    decoded = '�';
                }
                unicode = null;
                append(decoded, out);
            }
            return;
        }
        if (escape) {
            escape = false;
            switch (c) {
                case 'u' -> unicode = new StringBuilder(4);
                case 'n' -> append('\n', out);
                case 't' -> append('\t', out);
                case 'r' -> append('\r', out);
                case 'b' -> append('\b', out);
                case 'f' -> append('\f', out);
                default -> append(c, out);
            }
            return;
        }
        if (c == '\\') {
            escape = true;
        } else if (c == '"') {
            inString = false;
            if (readingKey) {
                lastKey = key.toString();
                readingKey = false;
            }
            emitting = false;
        } else {
            append(c, out);
        }
    }

    private void append(char c, StringBuilder out) {
        if (readingKey) {
            key.append(c);
        } else if (emitting) {
            out.append(c);
        }
    }
}
