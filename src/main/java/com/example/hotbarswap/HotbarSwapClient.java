package com.example.hotbarswap;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public class HotbarSwapClient implements ClientModInitializer {

    private static final KeyBinding.Category CATEGORY =
            KeyBinding.Category.create(Identifier.of("hotbarswap", "main"));

    private static KeyBinding swapKey;

    @Override
    public void onInitializeClient() {
        HotbarPresets.register();

        swapKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.hotbarswap.cycle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_R,
                CATEGORY
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (swapKey.wasPressed()) {
                cycleRows(client);
            }
        });
    }

    private static void cycleRows(MinecraftClient client) {
        if (client.player == null || client.interactionManager == null) return;
        if (client.currentScreen != null) return;

        int syncId = client.player.playerScreenHandler.syncId;

        for (int col = 0; col < 9; col++) {
            int row1 = 9 + col;
            int row2 = 18 + col;
            int row3 = 27 + col;

            client.interactionManager.clickSlot(syncId, row3, col, SlotActionType.SWAP, client.player);
            client.interactionManager.clickSlot(syncId, row2, col, SlotActionType.SWAP, client.player);
            client.interactionManager.clickSlot(syncId, row1, col, SlotActionType.SWAP, client.player);
        }
    }
}
