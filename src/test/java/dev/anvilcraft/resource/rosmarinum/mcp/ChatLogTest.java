package dev.anvilcraft.resource.rosmarinum.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

final class ChatLogTest {
    @Test
    void ringBufferEvictsOldestAtCapacity() {
        var log = new ChatLog();
        for (int i = 1; i <= ChatLog.CAPACITY + 25; i++) {
            log.recordText(i, "system", "msg-" + i, false, null);
        }
        var args = new JsonObject();
        args.addProperty("limit", 200);
        JsonObject result = log.query(new Arguments(args));
        assertEquals(ChatLog.CAPACITY + 25, result.get("latest_seq").getAsLong());
        JsonArray messages = result.getAsJsonArray("messages");
        assertEquals(ChatLog.CAPACITY, messages.size());
        assertEquals(26, messages.get(0).getAsJsonObject().get("seq").getAsLong());
        assertEquals("msg-26", messages.get(0).getAsJsonObject().get("text").getAsString());
        assertEquals(ChatLog.CAPACITY + 25, messages.get(messages.size() - 1).getAsJsonObject().get("seq").getAsLong());
    }

    @Test
    void truncatesWithoutSplittingSurrogatePair() {
        var log = new ChatLog();
        String emoji = "\uD83D\uDE00";
        String text = "a".repeat(4095) + emoji + "tail";
        ChatLog.Entry entry = log.recordText(1, "player", text, false, "chat.type.text");
        assertEquals(4095, entry.text().length());
        assertFalse(Character.isHighSurrogate(entry.text().charAt(entry.text().length() - 1)));
        assertEquals("chat.type.text", entry.translationKey());
    }

    @Test
    void queryFiltersBySinceSeqContainsOverlayAndLimit() {
        var log = new ChatLog();
        log.recordText(10, "system", "alpha one", false, null);
        log.recordText(11, "system", "alpha overlay", true, null);
        log.recordText(12, "player", "beta two", false, null);
        log.recordText(13, "system", "alpha three", false, null);

        var args = new JsonObject();
        args.addProperty("since_seq", 1);
        args.addProperty("contains", "alpha");
        args.addProperty("include_overlay", false);
        JsonObject res = log.query(new Arguments(args));
        assertEquals(4, res.get("latest_seq").getAsLong());
        JsonArray messages = res.getAsJsonArray("messages");
        assertEquals(1, messages.size());
        assertEquals("alpha three", messages.get(0).getAsJsonObject().get("text").getAsString());

        var recent = new JsonObject();
        recent.addProperty("limit", 2);
        JsonArray tail = log.query(new Arguments(recent)).getAsJsonArray("messages");
        assertEquals(2, tail.size());
        assertEquals(3, tail.get(0).getAsJsonObject().get("seq").getAsLong());
        assertEquals(4, tail.get(1).getAsJsonObject().get("seq").getAsLong());

        var paged = new JsonObject();
        paged.addProperty("since_seq", 0);
        paged.addProperty("limit", 2);
        JsonArray page = log.query(new Arguments(paged)).getAsJsonArray("messages");
        assertEquals(2, page.size());
        assertEquals(1, page.get(0).getAsJsonObject().get("seq").getAsLong());
        assertEquals(2, page.get(1).getAsJsonObject().get("seq").getAsLong());
    }

    @Test
    void assertChatMatchesLookbackAndSinceSeq() {
        var log = new ChatLog();
        log.recordText(50, "system", "old secret", false, null);
        log.recordText(90, "system", "recent secret", false, null);

        var lookbackArgs = new JsonObject();
        lookbackArgs.addProperty("contains", "secret");
        lookbackArgs.addProperty("lookback_ticks", 20);
        lookbackArgs.addProperty("wait_ticks", 0);
        ToolResult lookbackRes = log.assertChat(new Arguments(lookbackArgs), () -> 100).tick();
        assertNotNull(lookbackRes);
        assertFalse(lookbackRes.failed());
        assertEquals("recent secret", lookbackRes.data().get("text").getAsString());

        var sinceArgs = new JsonObject();
        sinceArgs.addProperty("contains", "old");
        sinceArgs.addProperty("since_seq", 1);
        sinceArgs.addProperty("wait_ticks", 0);
        ToolResult missed = log.assertChat(new Arguments(sinceArgs), () -> 100).tick();
        assertNotNull(missed);
        assertTrue(missed.failed());
        assertTrue(missed.data().get("error").getAsString().contains("1 recent message"));

        var pollArgs = new JsonObject();
        pollArgs.addProperty("contains", "later");
        pollArgs.addProperty("wait_ticks", 2);
        GameBridge.GameTask task = log.assertChat(new Arguments(pollArgs), () -> 100);
        assertNull(task.tick());
        log.recordText(101, "player", "arrived later", false, null);
        ToolResult matched = task.tick();
        assertNotNull(matched);
        assertFalse(matched.failed());
        assertEquals("arrived later", matched.data().get("text").getAsString());
        assertFalse(matched.data().has("translation_key"));
        assertNotEquals(JsonNull.INSTANCE, matched.data().get("seq"));
    }

    @Test
    void assertChatRejectsBlankAndRespectsOverlayFlag() {
        var log = new ChatLog();
        log.recordText(10, "system", "actionbar hit", true, null);

        var blank = new JsonObject();
        blank.addProperty("contains", "   ");
        assertThrows(IllegalArgumentException.class, () -> log.assertChat(new Arguments(blank), () -> 10));

        var noOverlay = new JsonObject();
        noOverlay.addProperty("contains", "hit");
        noOverlay.addProperty("include_overlay", false);
        noOverlay.addProperty("wait_ticks", 0);
        ToolResult result = log.assertChat(new Arguments(noOverlay), () -> 10).tick();
        assertNotNull(result);
        assertTrue(result.failed());
    }
}
