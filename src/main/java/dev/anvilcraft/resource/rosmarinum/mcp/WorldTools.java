package dev.anvilcraft.resource.rosmarinum.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

final class WorldTools {
    private final Minecraft client;

    WorldTools(Minecraft client) {
        this.client = client;
    }

    JsonObject execute(String name, Arguments args) {
        return switch (name) {
            case "look" -> look(args);
            case "select_slot" -> selectSlot(args);
            case "get_entities" -> entities(args);
            case "get_block" -> readBlock(args.block("position"), true);
            case "get_blocks" -> blocks(args);
            case "get_player" -> playerData();
            case "assert_block" -> assertBlock(args);
            case "assert_player_position" -> assertPosition(args);
            case "assert_screen" -> assertScreen(args);
            default -> throw new IllegalArgumentException("Unknown tool " + name);
        };
    }

    GameBridge.GameTask assertBlockTask(Arguments args) {
        return pollAssertion(args, () -> assertBlock(args));
    }

    GameBridge.GameTask assertPositionTask(Arguments args) {
        return pollAssertion(args, () -> assertPosition(args));
    }

    GameBridge.GameTask assertScreenTask(Arguments args) {
        return pollAssertion(args, () -> assertScreen(args));
    }

    GameBridge.GameTask assertEntityTask(Arguments args) {
        return pollAssertion(args, () -> assertEntity(args));
    }

    GameBridge.GameTask assertInventoryTask(Arguments args) {
        return pollAssertion(args, () -> assertInventory(args));
    }

    private static GameBridge.GameTask pollAssertion(Arguments args, Supplier<JsonObject> check) {
        int waitTicks = args.integer("wait_ticks", 0);
        return new GameBridge.GameTask() {
            int remaining = waitTicks;

            @Override
            public @Nullable ToolResult tick() {
                try {
                    return ToolResult.ok(check.get());
                } catch (IllegalStateException mismatch) {
                    return remaining-- == 0 ? ToolResult.error(mismatch.getMessage()) : null;
                }
            }
        };
    }

    JsonObject status() {
        var result = new JsonObject();
        result.addProperty("minecraft", SharedConstants.getCurrentVersion().name());
        result.addProperty("in_world", client.level != null && client.player != null);
        result.addProperty("screen", GameUi.screenId(Platform.screen(client)));
        if (client.level != null) {
            result.addProperty("dimension", dimension());
        }
        result.add("control", ControlSession.statusJson());
        return result;
    }

    String dimension() {
        return level().dimension().identifier().toString();
    }

    ClientLevel level() {
        if (client.level == null) {
            throw new IllegalStateException("Join a world first");
        }
        return client.level;
    }

    LocalPlayer player() {
        if (client.player == null) {
            throw new IllegalStateException("Join a world first");
        }
        return client.player;
    }

    private JsonObject selectSlot(Arguments args) {
        LocalPlayer player = player();
        int slot = args.integer("slot");
        if (slot < 0 || slot > 8) {
            throw new IllegalArgumentException("slot must be between 0 and 8");
        }
        player.getInventory().setSelectedSlot(slot);
        var stack = player.getInventory().getItem(slot);
        var result = stackSummary(stack);
        result.addProperty("slot", slot);
        return result;
    }

    private JsonObject look(Arguments args) {
        LocalPlayer player = player();
        int forms = (args.has("target") ? 1 : 0) + (args.has("entity_uuid") ? 1 : 0) + (args.has("yaw") || args.has("pitch") ? 1 : 0);
        if (forms != 1 || args.has("yaw") != args.has("pitch")) {
            throw new IllegalArgumentException("Supply exactly one of target, entity_uuid, or both yaw and pitch");
        }
        if (args.has("yaw")) {
            orient(player, args.number("yaw"), args.number("pitch"));
        } else {
            Vec3 target = args.has("target") ? args.point("target") : entity(UUID.fromString(args.text("entity_uuid"))).getEyePosition();
            Vec3 direction = target.subtract(player.getEyePosition());
            if (direction.lengthSqr() < 1e-12) {
                throw new IllegalArgumentException("Target coincides with the player's eyes");
            }
            double yaw = Math.toDegrees(Math.atan2(-direction.x, direction.z));
            double pitch = Math.toDegrees(Math.atan2(-direction.y, Math.hypot(direction.x, direction.z)));
            orient(player, yaw, pitch);
        }
        var result = new JsonObject();
        result.addProperty("yaw", player.getYRot());
        result.addProperty("pitch", player.getXRot());
        return result;
    }

    static void orient(LocalPlayer player, double yaw, double pitch) {
        float yRot = (float) Mth.wrapDegrees(yaw);
        player.setYRot(yRot);
        player.setYHeadRot(yRot);
        player.setXRot((float) pitch);
    }

    Entity entity(UUID id) {
        Entity found = findEntity(id);
        if (found == null) {
            throw new IllegalArgumentException("Entity UUID is not loaded");
        }
        return found;
    }

    @Nullable Entity findEntity(UUID id) {
        if (player().getUUID().equals(id)) {
            return player();
        }
        for (Entity entity : level().entitiesForRendering()) {
            if (entity.getUUID().equals(id)) {
                return entity;
            }
        }
        return null;
    }

    private JsonObject entities(Arguments args) {
        Vec3 from = args.point("from");
        Vec3 to = args.point("to");
        if (!legalPoint(from) || !legalPoint(to)) {
            throw new IllegalArgumentException("Entity search corners are outside the world");
        }
        var bounds = new AABB(from, to).inflate(0.000001);
        String typeFilter = args.has("type") ? args.text("type") : null;
        String nameFilter = args.has("name") ? args.text("name").toLowerCase(Locale.ROOT) : null;
        LocalPlayer local = player();
        var result = new JsonObject();
        var rows = new JsonArray();
        boolean truncated = false;
        for (Entity entity : level().entitiesForRendering()) {
            if (!matchesEntity(entity, bounds, typeFilter, nameFilter)) {
                continue;
            }
            if (rows.size() == 500) {
                truncated = true;
                break;
            }
            rows.add(entityData(entity, local));
        }
        result.add("entities", rows);
        result.addProperty("truncated", truncated);
        return result;
    }

    private static boolean matchesEntity(Entity entity, AABB bounds, @Nullable String typeFilter, @Nullable String nameFilter) {
        if (!bounds.intersects(entity.getBoundingBox())) {
            return false;
        }
        if (typeFilter != null && !typeFilter.equals(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString())) {
            return false;
        }
        return nameFilter == null || entity.getName().getString().toLowerCase(Locale.ROOT).contains(nameFilter);
    }

    private static boolean legalPoint(Vec3 point) {
        return Math.abs(point.x) <= 30_000_000 && Math.abs(point.z) <= 30_000_000 && Math.abs(point.y) <= 20_000_000;
    }

    private JsonObject readBlock(BlockPos pos, boolean data) {
        ClientLevel level = level();
        requireLoaded(level, pos);
        return blockJson(level, pos, level.getBlockState(pos), data);
    }

    private static JsonObject blockJson(ClientLevel level, BlockPos pos, BlockState state, boolean data) {
        var result = new JsonObject();
        result.add("position", position(pos.getX(), pos.getY(), pos.getZ()));
        result.addProperty("block", BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        var properties = new JsonObject();
        for (Property<?> property : state.getProperties()) {
            properties.addProperty(property.getName(), stateValue(state, property));
        }
        result.add("properties", properties);
        if (data) {
            var blockEntity = level.getBlockEntity(pos);
            if (blockEntity != null) {
                result.addProperty("block_entity_snbt", blockEntity.saveWithFullMetadata(level.registryAccess()).toString());
            }
        }
        return result;
    }

    private static <T extends Comparable<T>> String stateValue(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }

    private JsonObject blocks(Arguments args) {
        ClientLevel level = level();
        BlockPos a = args.block("from");
        BlockPos b = args.block("to");
        requireLoaded(level, a);
        requireLoaded(level, b);
        long volume = (Math.abs((long) a.getX() - b.getX()) + 1)
            * (Math.abs((long) a.getY() - b.getY()) + 1)
            * (Math.abs((long) a.getZ() - b.getZ()) + 1);
        if (volume > 4096) {
            throw new IllegalArgumentException("Block query exceeds 4096 blocks");
        }
        boolean excludeAir = args.bool("exclude_air", false);
        String blockFilter = args.has("block") ? args.text("block") : null;
        int totalScanned = 0;
        var rows = new JsonArray();
        for (BlockPos pos : BlockPos.betweenClosed(a, b)) {
            requireLoaded(level, pos);
            BlockState state = level.getBlockState(pos);
            totalScanned++;
            if (excludeAir && state.isAir()) {
                continue;
            }
            if (blockFilter != null && !blockFilter.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString())) {
                continue;
            }
            rows.add(blockJson(level, pos, state, false));
        }
        var result = new JsonObject();
        result.add("blocks", rows);
        result.addProperty("total_scanned", totalScanned);
        return result;
    }

    static void requireLoaded(ClientLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)) {
            throw new IllegalArgumentException("Block is outside build height or its chunk is not loaded: " + pos.toShortString());
        }
    }

    private JsonObject playerData() {
        LocalPlayer player = player();
        var result = entityData(player, player);
        result.addProperty("dimension", dimension());
        result.addProperty("health", player.getHealth());
        result.addProperty("max_health", player.getMaxHealth());
        result.addProperty("food", player.getFoodData().getFoodLevel());
        result.addProperty("saturation", player.getFoodData().getSaturationLevel());
        result.addProperty("experience_level", player.experienceLevel);
        result.addProperty("experience_progress", player.experienceProgress);
        result.addProperty("on_ground", player.onGround());
        result.addProperty("sneaking", player.isCrouching());
        result.addProperty("sprinting", player.isSprinting());
        result.addProperty("swimming", player.isSwimming());
        result.addProperty("gliding", player.isFallFlying());
        result.addProperty("in_water", player.isInWater());
        result.addProperty("on_fire", player.isOnFire());
        result.addProperty("air_supply", player.getAirSupply());
        result.addProperty("max_air_supply", player.getMaxAirSupply());
        result.addProperty("selected_slot", player.getInventory().getSelectedSlot());
        if (client.gameMode != null) {
            result.addProperty("game_mode", client.gameMode.getPlayerMode().getName());
        }
        var equipment = new JsonObject();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack stack = player.getItemBySlot(slot);
            if (stack.isEmpty()) {
                continue;
            }
            equipment.add(slot.getName(), stackSummary(stack));
        }
        result.add("equipment", equipment);
        var effects = new JsonArray();
        for (MobEffectInstance effect : player.getActiveEffects()) {
            var row = new JsonObject();
            row.addProperty("id", effect.getEffect().getRegisteredName());
            row.addProperty("amplifier", effect.getAmplifier());
            row.addProperty("duration", effect.getDuration());
            row.addProperty("ambient", effect.isAmbient());
            row.addProperty("visible", effect.isVisible());
            effects.add(row);
        }
        result.add("effects", effects);
        result.add("crosshair_target", crosshairTarget());
        var inventory = new JsonArray();
        for (int index = 0; index < player.getInventory().getContainerSize(); index++) {
            var stack = player.getInventory().getItem(index);
            if (stack.isEmpty()) {
                continue;
            }
            var row = stackSummary(stack);
            row.addProperty("slot", index);
            inventory.add(row);
        }
        result.add("inventory", inventory);
        return result;
    }

    private JsonObject crosshairTarget() {
        var target = new JsonObject();
        var hit = client.hitResult;
        if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = blockHit.getBlockPos();
            target.addProperty("type", "block");
            target.add("position", position(pos.getX(), pos.getY(), pos.getZ()));
            target.addProperty("direction", blockHit.getDirection().getName());
            if (client.level != null && !client.level.isOutsideBuildHeight(pos) && client.level.hasChunkAt(pos)) {
                target.addProperty("block", BuiltInRegistries.BLOCK.getKey(client.level.getBlockState(pos).getBlock()).toString());
            }
        } else if (hit instanceof EntityHitResult entityHit && hit.getType() == HitResult.Type.ENTITY) {
            Entity entity = entityHit.getEntity();
            target.addProperty("type", "entity");
            target.addProperty("uuid", entity.getStringUUID());
            target.addProperty("entity_type", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
            target.addProperty("name", entity.getName().getString());
        } else {
            target.addProperty("type", "miss");
        }
        return target;
    }

    private JsonObject assertBlock(Arguments args) {
        boolean checkEntity = args.has("block_entity_contains");
        BlockPos pos = args.block("position");
        var actual = readBlock(pos, checkEntity);
        if (!args.text("block").equals(actual.get("block").getAsString())) {
            throw new IllegalStateException("Expected " + args.text("block") + " but found " + actual.get("block").getAsString());
        }
        if (args.has("properties")) {
            for (var property : args.object("properties").entrySet()) {
                var found = actual.getAsJsonObject("properties").get(property.getKey());
                if (!property.getValue().equals(found)) {
                    throw new IllegalStateException("Expected " + property.getKey() + "=" + property.getValue() + " but found " + found);
                }
            }
        }
        if (checkEntity) {
            String needle = args.text("block_entity_contains");
            String snbt = actual.has("block_entity_snbt") ? actual.get("block_entity_snbt").getAsString() : "";
            if (!snbt.contains(needle)) {
                throw new IllegalStateException("Block entity SNBT at " + pos.toShortString() + " does not contain \"" + needle + "\"");
            }
        }
        return actual;
    }

    private JsonObject assertPosition(Arguments args) {
        var player = player();
        double tolerance = args.number("tolerance", 0.5);
        if (player.position().distanceTo(args.point("position")) > tolerance) {
            throw new IllegalStateException("Player position " + position(player.position()) + " is outside tolerance " + tolerance);
        }
        return position(player.position());
    }

    private JsonObject assertScreen(Arguments args) {
        var result = status();
        Screen screen = Platform.screen(client);
        String current = result.get("screen").getAsString();
        if (!current.equals(args.text("screen"))) {
            throw new IllegalStateException("Expected screen " + args.text("screen") + " but found " + current);
        }
        String title = screen == null ? "" : screen.getTitle().getString();
        result.addProperty("title", title);
        if (args.has("title") && !args.text("title").equals(title)) {
            throw new IllegalStateException("Expected screen title \"" + args.text("title") + "\" but found \"" + title + "\"");
        }
        if (args.has("title_contains") && !title.contains(args.text("title_contains"))) {
            throw new IllegalStateException("Expected screen title to contain \"" + args.text("title_contains") + "\" but found \"" + title + "\"");
        }
        return result;
    }

    private JsonObject assertEntity(Arguments args) {
        Vec3 from = args.point("from");
        Vec3 to = args.point("to");
        if (!legalPoint(from) || !legalPoint(to)) {
            throw new IllegalArgumentException("Entity search corners are outside the world");
        }
        var bounds = new AABB(from, to).inflate(0.000001);
        String typeFilter = args.has("type") ? args.text("type") : null;
        String nameFilter = args.has("name") ? args.text("name").toLowerCase(Locale.ROOT) : null;
        LocalPlayer local = player();
        int count = 0;
        var sample = new JsonArray();
        for (Entity entity : level().entitiesForRendering()) {
            if (!matchesEntity(entity, bounds, typeFilter, nameFilter)) {
                continue;
            }
            count++;
            if (sample.size() < 50) {
                sample.add(entityData(entity, local));
            }
        }
        int minCount = args.has("min_count") ? args.integer("min_count") : (args.has("max_count") ? 0 : 1);
        Integer maxCount = args.has("max_count") ? args.integer("max_count") : null;
        if (count < minCount || (maxCount != null && count > maxCount)) {
            String range = maxCount == null ? ">= " + minCount : minCount + ".." + maxCount;
            throw new IllegalStateException("Matched " + count + " entities; expected " + range);
        }
        var result = new JsonObject();
        result.addProperty("count", count);
        result.add("entities", sample);
        return result;
    }

    private JsonObject assertInventory(Arguments args) {
        LocalPlayer player = player();
        var inventory = player.getInventory();
        String expectedItem = args.text("item");
        String expectedName = args.has("name") ? args.text("name") : null;
        boolean checkingAir = expectedItem.equals("minecraft:air");
        int total = 0;
        int matchedSlots = 0;
        if (args.has("slot")) {
            int slot = args.integer("slot");
            if (slot < 0 || slot >= inventory.getContainerSize()) {
                throw new IllegalArgumentException("Inventory slot " + slot + " is out of range (0.." + (inventory.getContainerSize() - 1) + ")");
            }
            ItemStack stack = inventory.getItem(slot);
            if (matchesStack(stack, expectedItem, expectedName)) {
                total = stack.getCount();
                matchedSlots = 1;
            } else if (checkingAir) {
                throw new IllegalStateException("Inventory slot " + slot + " contains "
                    + BuiltInRegistries.ITEM.getKey(stack.getItem()) + " x" + stack.getCount() + ", expected empty");
            }
        } else {
            var seen = Collections.newSetFromMap(new IdentityHashMap<ItemStack, Boolean>());
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                ItemStack stack = inventory.getItem(i);
                if (seen.add(stack) && matchesStack(stack, expectedItem, expectedName)) {
                    total += stack.getCount();
                    matchedSlots++;
                }
            }
            for (EquipmentSlot eq : EquipmentSlot.values()) {
                ItemStack stack = player.getItemBySlot(eq);
                if (seen.add(stack) && matchesStack(stack, expectedItem, expectedName)) {
                    total += stack.getCount();
                    matchedSlots++;
                }
            }
        }
        int minCount = args.has("min_count") ? args.integer("min_count") : (args.has("max_count") || checkingAir ? 0 : 1);
        Integer maxCount = args.has("max_count") ? args.integer("max_count") : null;
        if (total < minCount || (maxCount != null && total > maxCount)) {
            String range = maxCount == null ? ">= " + minCount : minCount + ".." + maxCount;
            throw new IllegalStateException("Found " + total + " of " + expectedItem + "; expected " + range);
        }
        if (checkingAir && !args.has("slot") && !args.has("min_count") && !args.has("max_count") && matchedSlots == 0) {
            throw new IllegalStateException("No empty inventory slots found");
        }
        var result = new JsonObject();
        result.addProperty("item", expectedItem);
        result.addProperty("count", total);
        result.addProperty("matched_slots", matchedSlots);
        if (args.has("slot")) {
            result.addProperty("slot", args.integer("slot"));
        }
        return result;
    }

    private static boolean matchesStack(ItemStack stack, String expectedItem, @Nullable String expectedName) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        if (!expectedItem.equals(id)) {
            return false;
        }
        if (expectedName != null) {
            String label = stack.isEmpty() ? "" : stack.getHoverName().getString();
            return expectedName.equals(label);
        }
        return true;
    }

    private static JsonObject stackSummary(ItemStack stack) {
        var row = new JsonObject();
        row.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        row.addProperty("count", stack.getCount());
        row.addProperty("name", stack.isEmpty() ? "" : stack.getHoverName().getString());
        return row;
    }

    private static JsonObject entityData(Entity entity, LocalPlayer local) {
        var result = new JsonObject();
        result.addProperty("uuid", entity.getStringUUID());
        result.addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
        result.addProperty("name", entity.getName().getString());
        result.add("position", position(entity.position()));
        result.addProperty("yaw", entity.getYRot());
        result.addProperty("pitch", entity.getXRot());
        result.addProperty("is_alive", entity.isAlive());
        result.addProperty("distance", entity.position().distanceTo(local.position()));
        if (entity instanceof LivingEntity living) {
            result.addProperty("health", living.getHealth());
            result.addProperty("max_health", living.getMaxHealth());
        }
        if (entity instanceof ItemEntity itemEntity) {
            ItemStack stack = itemEntity.getItem();
            result.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            result.addProperty("count", stack.getCount());
            result.addProperty("item_name", stack.isEmpty() ? "" : stack.getHoverName().getString());
        }
        return result;
    }

    static JsonObject position(Vec3 vec) {
        return position(vec.x, vec.y, vec.z);
    }

    private static JsonObject position(double x, double y, double z) {
        var result = new JsonObject();
        result.addProperty("x", x);
        result.addProperty("y", y);
        result.addProperty("z", z);
        return result;
    }
}
