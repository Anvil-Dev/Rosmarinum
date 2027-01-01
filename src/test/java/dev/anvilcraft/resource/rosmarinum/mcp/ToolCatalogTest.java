package dev.anvilcraft.resource.rosmarinum.mcp;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

final class ToolCatalogTest {
    @Test
    void listStripsInternalFieldsAndIncludesCoreTools() {
        var tools = ToolCatalog.list();
        assertTrue(tools.size() >= 25);
        boolean hasTypeText = false;
        boolean hasGetChat = false;
        boolean hasAssertChat = false;
        boolean hasAssertEntity = false;
        boolean hasAssertInventory = false;
        boolean hasSelectSlot = false;
        boolean hasReplayCancel = false;
        boolean hasStart = false;
        boolean hasStop = false;
        for (var element : tools) {
            var tool = element.getAsJsonObject();
            assertFalse(tool.has("record"));
            assertFalse(tool.has("recordActions"));
            assertFalse(tool.has("actionArguments"));
            switch (tool.get("name").getAsString()) {
                case "type_text" -> hasTypeText = true;
                case "get_chat" -> hasGetChat = true;
                case "assert_chat" -> hasAssertChat = true;
                case "assert_entity" -> hasAssertEntity = true;
                case "assert_inventory" -> hasAssertInventory = true;
                case "select_slot" -> hasSelectSlot = true;
                case "replay_cancel" -> hasReplayCancel = true;
                case "start" -> hasStart = true;
                case "stop" -> hasStop = true;
                default -> {
                }
            }
        }
        assertTrue(
            hasTypeText && hasGetChat && hasAssertChat && hasAssertEntity && hasAssertInventory
                && hasSelectSlot && hasReplayCancel && hasStart && hasStop
        );
    }

    @Test
    void stripsJsonNullAndEmptyStringForOptionalProperties() {
        var args = new JsonObject();
        args.addProperty("slot", 0);
        args.add("name", JsonNull.INSTANCE);
        args.addProperty("item", "minecraft:diamond");
        args.addProperty("count", "");
        args.add("lore_contains", JsonNull.INSTANCE);
        ToolCatalog.validate("assert_container_slot", args);
        assertFalse(args.has("name"));
        assertFalse(args.has("count"));
        assertFalse(args.has("lore_contains"));
        assertTrue(args.has("item"));
    }

    @Test
    void assertContainerSlotAcceptsLoreContainsOrRejectsEmptyExpectations() {
        var empty = new JsonObject();
        empty.addProperty("slot", 1);
        assertThrows(IllegalArgumentException.class, () -> ToolCatalog.validate("assert_container_slot", empty));

        var loreOnly = new JsonObject();
        loreOnly.addProperty("slot", 1);
        loreOnly.addProperty("lore_contains", "Legendary");
        ToolCatalog.validate("assert_container_slot", loreOnly);
    }

    @Test
    void typeTextValidatesLengthControlCharsAndBooleans() {
        var ok = new JsonObject();
        ok.addProperty("text", "hello world");
        ok.addProperty("clear", true);
        ok.addProperty("submit", false);
        ToolCatalog.validate("type_text", ok);

        var spaces = new JsonObject();
        spaces.addProperty("text", "   ");
        ToolCatalog.validate("type_text", spaces);

        var empty = new JsonObject();
        empty.addProperty("text", "");
        assertThrows(IllegalArgumentException.class, () -> ToolCatalog.validate("type_text", empty));

        var tooLong = new JsonObject();
        tooLong.addProperty("text", "x".repeat(513));
        assertThrows(IllegalArgumentException.class, () -> ToolCatalog.validate("type_text", tooLong));

        for (String bad : new String[]{"a\nb", "a\rb", "a\0b"}) {
            var ctrl = new JsonObject();
            ctrl.addProperty("text", bad);
            assertThrows(IllegalArgumentException.class, () -> ToolCatalog.validate("type_text", ctrl));
        }

        var wrongBool = new JsonObject();
        wrongBool.addProperty("text", "ok");
        wrongBool.addProperty("clear", "yes");
        assertThrows(IllegalArgumentException.class, () -> ToolCatalog.validate("type_text", wrongBool));
    }

    @Test
    void assertChatRejectsBlankContains() {
        var blank = new JsonObject();
        blank.addProperty("contains", " \t ");
        assertThrows(IllegalArgumentException.class, () -> ToolCatalog.validate("assert_chat", blank));

        var valid = new JsonObject();
        valid.addProperty("contains", "Saved");
        valid.addProperty("include_overlay", false);
        ToolCatalog.validate("assert_chat", valid);
    }

    @Test
    void assertEntityAndInventoryRejectInvertedCountRanges() {
        var entity = new JsonObject();
        entity.add("from", point(0, 0, 0));
        entity.add("to", point(10, 10, 10));
        entity.addProperty("min_count", 5);
        entity.addProperty("max_count", 2);
        assertThrows(IllegalArgumentException.class, () -> ToolCatalog.validate("assert_entity", entity));

        entity.addProperty("max_count", 5);
        ToolCatalog.validate("assert_entity", entity);

        var inv = new JsonObject();
        inv.addProperty("item", "minecraft:apple");
        inv.addProperty("min_count", 3);
        inv.addProperty("max_count", 1);
        assertThrows(IllegalArgumentException.class, () -> ToolCatalog.validate("assert_inventory", inv));

        inv.addProperty("max_count", 4);
        ToolCatalog.validate("assert_inventory", inv);
    }

    @Test
    void mouseInputStripsActionInapplicableArgumentsAndAcceptsTicksAndModifiers() {
        var click = new JsonObject();
        click.addProperty("action", "click");
        click.addProperty("ticks", 5);
        click.addProperty("modifiers", 3);
        click.addProperty("scroll", 2);
        ToolCatalog.validate("mouse_input", click);
        assertTrue(click.has("ticks"));
        assertTrue(click.has("modifiers"));
        assertFalse(click.has("scroll"));

        var move = new JsonObject();
        move.addProperty("action", "move");
        move.addProperty("x", 120);
        move.addProperty("y", 64);
        move.addProperty("button", 0);
        move.addProperty("scroll", -2);
        move.addProperty("ticks", 4);
        move.addProperty("modifiers", 1);
        move.addProperty("to_x", 200);
        move.addProperty("to_y", 96);
        ToolCatalog.validate("mouse_input", move);
        assertTrue(move.has("x"));
        assertTrue(move.has("y"));
        assertFalse(move.has("button"));
        assertFalse(move.has("scroll"));
        assertFalse(move.has("ticks"));
        assertFalse(move.has("modifiers"));
        assertFalse(move.has("to_x"));
        assertFalse(move.has("to_y"));
        assertTrue(ToolCatalog.replayable("mouse_input", move));
    }

    @Test
    void rejectsUnknownToolsAndUnexpectedProperties() {
        assertThrows(IllegalArgumentException.class, () -> ToolCatalog.validate("no_such_tool", new JsonObject()));

        var extra = new JsonObject();
        extra.addProperty("bogus", true);
        assertThrows(IllegalArgumentException.class, () -> ToolCatalog.validate("replay_cancel", extra));
    }

    @Test
    void startAndStopAcceptEmptyArgsRejectExtrasAndAreNotReplayable() {
        for (String tool : new String[]{"start", "stop"}) {
            var empty = new JsonObject();
            ToolCatalog.validate(tool, empty);
            assertFalse(ToolCatalog.replayable(tool, empty));

            var extra = new JsonObject();
            extra.addProperty("unexpected", true);
            assertThrows(IllegalArgumentException.class, () -> ToolCatalog.validate(tool, extra));
        }
    }

    private static JsonObject point(double x, double y, double z) {
        var p = new JsonObject();
        p.addProperty("x", x);
        p.addProperty("y", y);
        p.addProperty("z", z);
        return p;
    }
}
