package dev.anvilcraft.resource.rosmarinum.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.function.LongSupplier;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jspecify.annotations.Nullable;

final class ChatLog {
    static final int CAPACITY = 200;
    private static final int MAX_MESSAGE_LENGTH = 4096;
    private final ArrayDeque<Entry> entries = new ArrayDeque<>(CAPACITY);
    private long latestSeq;

    void record(long tick, String kind, Component message, boolean overlay) {
        String text = message.getString(MAX_MESSAGE_LENGTH + 1);
        String translationKey = message.getContents() instanceof TranslatableContents translation ? translation.getKey() : null;
        recordText(tick, kind, text, overlay, translationKey);
    }

    synchronized Entry recordText(long tick, String kind, @Nullable String text, boolean overlay, @Nullable String translationKey) {
        long seq = ++latestSeq;
        var entry = new Entry(seq, tick, kind, overlay, truncate(text), translationKey);
        if (entries.size() == CAPACITY) {
            entries.removeFirst();
        }
        entries.addLast(entry);
        return entry;
    }

    synchronized JsonObject query(Arguments args) {
        boolean hasSince = args.has("since_seq");
        long sinceSeq = hasSince ? args.values().get("since_seq").getAsLong() : 0L;
        int limit = Math.max(1, Math.min(CAPACITY, args.integer("limit", 50)));
        String contains = args.has("contains") ? args.text("contains") : null;
        boolean includeOverlay = args.bool("include_overlay", true);
        var matched = new ArrayList<Entry>();
        for (Entry entry : entries) {
            if (hasSince && entry.seq <= sinceSeq) {
                continue;
            }
            if (!includeOverlay && entry.overlay) {
                continue;
            }
            if (contains != null && !contains.isEmpty() && !entry.text.contains(contains)) {
                continue;
            }
            matched.add(entry);
        }
        int start = 0;
        int end = matched.size();
        if (matched.size() > limit) {
            if (hasSince) {
                end = limit;
            } else {
                start = matched.size() - limit;
            }
        }
        var messages = new JsonArray();
        for (int i = start; i < end; i++) {
            messages.add(matched.get(i).json());
        }
        var result = new JsonObject();
        result.addProperty("latest_seq", latestSeq);
        result.add("messages", messages);
        return result;
    }

    GameBridge.GameTask assertChat(Arguments args, LongSupplier currentTick) {
        String contains = args.text("contains");
        if (contains.isBlank()) {
            throw new IllegalArgumentException("contains must not be blank");
        }
        boolean hasSince = args.has("since_seq");
        long sinceSeq = hasSince ? args.values().get("since_seq").getAsLong() : 0L;
        int lookbackTicks = args.integer("lookback_ticks", 20);
        int waitTicks = args.integer("wait_ticks", 40);
        boolean includeOverlay = args.bool("include_overlay", true);
        long startTick = currentTick.getAsLong();
        long minTick = startTick - lookbackTicks;
        return new GameBridge.GameTask() {
            int remaining = waitTicks;

            @Override
            public @Nullable ToolResult tick() {
                Entry match = findMatch(contains, hasSince, sinceSeq, minTick, includeOverlay);
                if (match != null) {
                    return ToolResult.ok(match.json());
                }
                if (remaining-- == 0) {
                    int recent = countRecent(hasSince, sinceSeq, minTick, includeOverlay);
                    return ToolResult.error("No chat message containing \"" + contains + "\" found across " + recent + " recent message(s)");
                }
                return null;
            }
        };
    }

    private synchronized @Nullable Entry findMatch(String contains, boolean hasSince, long sinceSeq, long minTick, boolean includeOverlay) {
        for (Entry entry : entries) {
            if (!inScope(entry, hasSince, sinceSeq, minTick, includeOverlay)) {
                continue;
            }
            if (entry.text.contains(contains)) {
                return entry;
            }
        }
        return null;
    }

    private synchronized int countRecent(boolean hasSince, long sinceSeq, long minTick, boolean includeOverlay) {
        int count = 0;
        for (Entry entry : entries) {
            if (inScope(entry, hasSince, sinceSeq, minTick, includeOverlay)) {
                count++;
            }
        }
        return count;
    }

    private static boolean inScope(Entry entry, boolean hasSince, long sinceSeq, long minTick, boolean includeOverlay) {
        if (!includeOverlay && entry.overlay) {
            return false;
        }
        return hasSince ? entry.seq > sinceSeq : entry.tick >= minTick;
    }

    private static String truncate(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        if (raw.length() <= MAX_MESSAGE_LENGTH) {
            return raw;
        }
        int boundary = MAX_MESSAGE_LENGTH;
        if (Character.isHighSurrogate(raw.charAt(boundary - 1))) {
            boundary--;
        }
        return raw.substring(0, boundary);
    }

    record Entry(long seq, long tick, String kind, boolean overlay, String text, @Nullable String translationKey) {
        JsonObject json() {
            var row = new JsonObject();
            row.addProperty("seq", seq);
            row.addProperty("tick", tick);
            row.addProperty("kind", kind);
            row.addProperty("overlay", overlay);
            row.addProperty("text", text);
            if (translationKey != null) {
                row.addProperty("translation_key", translationKey);
            }
            return row;
        }
    }
}
