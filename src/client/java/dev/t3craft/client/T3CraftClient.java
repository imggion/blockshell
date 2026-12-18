package dev.t3craft.client;

import dev.t3craft.T3Craft;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;

public final class T3CraftClient implements ClientModInitializer {
    @Override public void onInitializeClient() {
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(T3Session::tick);
        T3Craft.openClient = pos -> {
            var game = Minecraft.getInstance();
            if (game.gui.screen() == null && game.player != null && !game.player.isSpectator())
                game.gui.setScreen(new TerminalScreen(pos));
        };
    }
}
