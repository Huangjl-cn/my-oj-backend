package com.hjl.oj.companion.stream;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JsonFieldStreamerTest {

    private static final String HINT = "{\"track\":\"IDEA\",\"message\":\"先想想\\\"哈希表\\\"：\\n每个数 \\u4F60 都要 😀 \\uD83D\\uDE00 查一次 \\\\ 就行\","
            + "\"edits\":[{\"oldText\":\"a\",\"newText\":\"b\",\"message\":\"不是这个\"}]}";

    private static final String MESSAGE = "先想想\"哈希表\"：\n每个数 你 都要 😀 😀 查一次 \\ 就行";

    @Test
    void decodesTheFieldWhetherTheJsonArrivesInOnePieceOrOneCharacterAtATime() {
        assertEquals(MESSAGE, new JsonFieldStreamer("message").accept(HINT));

        JsonFieldStreamer streamer = new JsonFieldStreamer("message");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < HINT.length(); i++) {
            out.append(streamer.accept(HINT.substring(i, i + 1)));
        }
        assertEquals(MESSAGE, out.toString());
    }

    @Test
    void anyWayOfCuttingTheJsonGivesTheSameText() {
        Random random = new Random(7);
        for (int round = 0; round < 200; round++) {
            JsonFieldStreamer streamer = new JsonFieldStreamer("message");
            StringBuilder out = new StringBuilder();
            int start = 0;
            while (start < HINT.length()) {
                int end = Math.min(HINT.length(), start + 1 + random.nextInt(9));
                String piece = streamer.accept(HINT.substring(start, end));
                // 交出去的每一段都不会断在半个 emoji 上
                if (!piece.isEmpty()) {
                    assertEquals(false, Character.isHighSurrogate(piece.charAt(piece.length() - 1)));
                }
                out.append(piece);
                start = end;
            }
            assertEquals(MESSAGE, out.toString());
        }
    }

    @Test
    void onlyTheTopLevelKeyCounts() {
        String json = "{\"edits\":[{\"message\":\"不是这个\"}],\"track\":\"{\\\"message\\\":\\\"也不是\\\"}\","
                + "\"note\":{\"message\":\"还不是\"},\"message\":\"是这个\"}";
        assertEquals("是这个", new JsonFieldStreamer("message").accept(json));
    }

    @Test
    void theFieldCanComeFirstOrLastOrBeMissing() {
        assertEquals("在前面", new JsonFieldStreamer("message").accept("{\"message\" : \"在前面\", \"track\":\"BUG\"}"));
        assertEquals("", new JsonFieldStreamer("message").accept("{\"track\":\"BUG\",\"message\":null}"));
        assertEquals("", new JsonFieldStreamer("message").accept("{\"track\":\"BUG\"}"));
    }

    @Test
    void aCodeFenceAroundTheJsonDoesNotMatter() {
        assertEquals("好", new JsonFieldStreamer("message").accept("```json\n{\"message\":\"好\"}\n```"));
    }
}
