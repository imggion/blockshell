package dev.t3craft.client;

import dev.t3craft.T3Craft;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

public final class T3CraftClient implements ClientModInitializer {
    private LocalPlayer commandPlayer;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher,context)->
                dispatcher.register(ClientCommands.literal("t3code").executes(command->{
                    var source=command.getSource();
                    if(source.getPlayer().isSpectator()) {
                        source.sendError(Component.translatable("command.t3craft.spectator"));
                        return 0;
                    }
                    commandPlayer=source.getPlayer();
                    return 1;
                })));
        T3Craft.openClient = pos -> {
            var game = Minecraft.getInstance();
            if (game.gui.screen() == null && game.player != null && !game.player.isSpectator())
                game.gui.setScreen(new TerminalScreen(pos));
        };
    }

    private void tick(Minecraft game) {
        T3Session.tick(game);
        var player=commandPlayer;
        commandPlayer=null;
        // ChatScreen closes after submitting a command. Open only once that input has finished.
        if(player!=null && player==game.player && game.level!=null && !player.isSpectator()
                && (game.gui.screen()==null || game.gui.screen() instanceof ChatScreen))
            game.gui.setScreen(new TerminalScreen());
    }
}
