package com.example.hotbarswap;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class HotbarPresets {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE =
            FabricLoader.getInstance().getConfigDir().resolve("hotbarswap_presets.json");

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(ClientCommandManager.literal("savehotbar")
                    .then(ClientCommandManager.argument("name", StringArgumentType.word())
                            .executes(ctx -> {
                                save(ctx.getSource(), StringArgumentType.getString(ctx, "name"));
                                return 1;
                            })));

            dispatcher.register(ClientCommandManager.literal("loadhotbar")
                    .then(ClientCommandManager.argument("name", StringArgumentType.word())
                            .suggests((ctx, builder) -> {
                                for (String key : readFile().keySet()) builder.suggest(key);
                                return builder.buildFuture();
                            })
                            .executes(ctx -> {
                                load(ctx.getSource(), StringArgumentType.getString(ctx, "name"));
                                return 1;
                            })));

            dispatcher.register(ClientCommandManager.literal("listhotbars")
                    .executes(ctx -> {
                        list(ctx.getSource());
                        return 1;
                    }));

            dispatcher.register(ClientCommandManager.literal("deletehotbar")
                    .then(ClientCommandManager.argument("name", StringArgumentType.word())
                            .suggests((ctx, builder) -> {
                                for (String key : readFile().keySet()) builder.suggest(key);
                                return builder.buildFuture();
                            })
                            .executes(ctx -> {
                                delete(ctx.getSource(), StringArgumentType.getString(ctx, "name"));
                                return 1;
                            })));
        });
    }

    // ---------- SAVE ----------

    private static void save(FabricClientCommandSource source, String name) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;

        var ops = client.player.getRegistryManager().getOps(JsonOps.INSTANCE);
        JsonArray array = new JsonArray();

        for (int i = 0; i < 9; i++) {
            ItemStack stack = client.player.getInventory().getStack(i).copy();
            if (!stack.isEmpty()) stack.setCount(1);
            JsonElement encoded = ItemStack.OPTIONAL_CODEC
                    .encodeStart(ops, stack)
                    .getOrThrow(IllegalStateException::new);
            array.add(encoded);
        }

        JsonObject root = readFile();
        root.add(name, array);
        writeFile(root);

        source.sendFeedback(Text.literal("Saved hotbar preset '" + name + "'."));
    }

    // ---------- LOAD ----------

    private static void load(FabricClientCommandSource source, String name) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.interactionManager == null) return;

        JsonObject root = readFile();
        if (!root.has(name)) {
            source.sendFeedback(Text.literal("No preset named '" + name + "'."));
            return;
        }

        var ops = client.player.getRegistryManager().getOps(JsonOps.INSTANCE);
        JsonArray array = root.getAsJsonArray(name);
        List<ItemStack> targets = new ArrayList<>();
        for (JsonElement element : array) {
            targets.add(ItemStack.OPTIONAL_CODEC
                    .parse(ops, element)
                    .result()
                    .orElse(ItemStack.EMPTY));
        }

        PlayerScreenHandler handler = client.player.playerScreenHandler;
        int syncId = handler.syncId;
        List<Integer> missing = new ArrayList<>();

        for (int i = 0; i < 9 && i < targets.size(); i++) {
            ItemStack target = targets.get(i);
            if (target.isEmpty()) continue;

            int hotbarSlot = 36 + i;
            ItemStack current = handler.slots.get(hotbarSlot).getStack();
            if (ItemStack.areItemsAndComponentsEqual(current, target)) continue;

            int src = find(handler, target, i, true);
            if (src == -1) {
                if (current.isOf(target.getItem())) continue;
                src = find(handler, target, i, false);
            }

            if (src == -1) {
                missing.add(i + 1);
                continue;
            }

            client.interactionManager.clickSlot(syncId, src, i, SlotActionType.SWAP, client.player);
        }

        if (missing.isEmpty()) {
            source.sendFeedback(Text.literal("Loaded hotbar preset '" + name + "'."));
        } else {
            source.sendFeedback(Text.literal("Loaded '" + name + "', but couldn't find items for slot(s): " + missing));
        }
    }

    private static int find(PlayerScreenHandler handler, ItemStack target, int hotbarIndex, boolean exact) {
        for (int s = 9; s <= 35; s++) {
            if (matches(handler.slots.get(s).getStack(), target, exact)) return s;
        }
        for (int j = hotbarIndex + 1; j < 9; j++) {
            if (matches(handler.slots.get(36 + j).getStack(), target, exact)) return 36 + j;
        }
        return -1;
    }

    private static boolean matches(ItemStack stack, ItemStack target, boolean exact) {
        if (stack.isEmpty()) return false;
        return exact
                ? ItemStack.areItemsAndComponentsEqual(stack, target)
                : stack.isOf(target.getItem());
    }

    // ---------- LIST ----------

    private static void list(FabricClientCommandSource source) {
        JsonObject root = readFile();
        if (root.size() == 0) {
            source.sendFeedback(Text.literal("You have no saved hotbar presets."));
            return;
        }

        source.sendFeedback(Text.literal("Saved hotbar presets:"));
        for (String name : root.keySet()) {
            int items = 0;
            for (JsonElement element : root.getAsJsonArray(name)) {
                if (element.isJsonObject() && element.getAsJsonObject().size() > 0) items++;
            }
            source.sendFeedback(Text.literal(" - " + name + " (" + items + " items)"));
        }
    }

    // ---------- DELETE ----------

    private static void delete(FabricClientCommandSource source, String name) {
        JsonObject root = readFile();
        if (!root.has(name)) {
            source.sendFeedback(Text.literal("No preset named '" + name + "'."));
            return;
        }
        root.remove(name);
        writeFile(root);
        source.sendFeedback(Text.literal("Deleted hotbar preset '" + name + "'."));
    }

    // ---------- FILE IO ----------

    private static JsonObject readFile() {
        try {
            if (Files.exists(FILE)) {
                JsonObject obj = GSON.fromJson(Files.readString(FILE), JsonObject.class);
                if (obj != null) return obj;
            }
        } catch (Exception ignored) {}
        return new JsonObject();
    }

    private static void writeFile(JsonObject obj) {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(obj));
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
