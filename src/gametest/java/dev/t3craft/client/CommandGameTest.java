package dev.t3craft.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.t3craft.T3Craft;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState.SelectedGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import static dev.t3craft.client.TerminalGameTest.check;

public final class CommandGameTest implements FabricClientGameTest {
    private static void submit(ClientGameTestContext ctx) {
        ctx.getInput().pressKey(options->options.keyChat);
        ctx.waitForScreen(ChatScreen.class);
        ctx.getInput().typeChars("/t3code");
        ctx.getInput().pressKey(InputConstants.KEY_RETURN);
        ctx.waitTicks(3);
    }

    private static void open(ClientGameTestContext ctx) {
        submit(ctx);
        ctx.runOnClient(mc->check(mc.gui.screen() instanceof TerminalScreen,"/t3code did not stay open after Enter"));
    }

    private static void close(ClientGameTestContext ctx) {
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitFor(mc->mc.gui.screen()==null);
    }

    private static void useBlock(ClientGameTestContext ctx,BlockPos pos) {
        ctx.runOnClient(mc->mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false)));
        ctx.waitForScreen(TerminalScreen.class);
    }

    @Override public void runTest(ClientGameTestContext ctx) {
        try(var world=ctx.worldBuilder().adjustSettings(settings->{
            settings.setGameMode(SelectedGameMode.SURVIVAL);
            settings.setAllowCommands(false);
            settings.setDifficulty(Difficulty.PEACEFUL);
        }).create()) {
            world.getConnection().waitForChunksDownload();
            var server=world.getServer();
            server.runCommand("fill -6 99 -6 38 99 6 minecraft:stone");
            server.runCommand("fill -3 100 -3 3 104 3 minecraft:air");
            server.runCommand("tp @a 0.5 100 -1.5 0 24");
            server.runCommand("clear @a");
            ctx.waitFor(mc->mc.player.getY()>=99 && mc.gui.screen()==null);
            ctx.runOnClient(mc->{
                check(mc.gameMode.getPlayerMode()==GameType.SURVIVAL,"Expected Survival");
                check(!mc.player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER),"Test player has cheats");
                check(mc.player.getInventory().isEmpty(),"Expected an empty inventory");
            });

            // This world has never contained a terminal: no crafting or placement unlock.
            open(ctx);
            var session=ctx.computeOnClient(mc->{
                var screen=(TerminalScreen)mc.gui.screen();
                check(!screen.isPauseScreen(),"Command paused the game");
                screen.ws.drafts.put(screen.ws.key(),"Draft from /t3code");
                return screen.ws;
            });
            close(ctx);
            open(ctx);
            ctx.runOnClient(mc->{
                var screen=(TerminalScreen)mc.gui.screen();
                check(screen.ws==session,"Command replaced the shared session");
                check(((MultiLineEditBox)screen.children().getFirst()).getValue().equals("Draft from /t3code"),"Lost draft on reopen");
            });
            close(ctx);
            ctx.runOnClient(mc->{
                mc.player.connection.sendCommand("t3code");
                mc.gui.setScreen(new PauseScreen(true));
            });
            ctx.waitTicks(3);
            ctx.runOnClient(mc->{
                check(mc.gui.screen() instanceof PauseScreen,"Command replaced another menu");
                mc.gui.screen().onClose();
            });
            ctx.waitTicks(3);
            ctx.runOnClient(mc->check(mc.gui.screen()==null,"Discarded command reopened later"));
            RemoteChecks.switchOffline(ctx,null);

            BlockPos pos=new BlockPos(0,100,0);
            server.runCommand("setblock 0 100 0 t3craft:terminal");
            ctx.waitFor(mc->mc.level.getBlockState(pos).is(T3Craft.TERMINAL));
            useBlock(ctx,pos);
            ctx.runOnClient(mc->check(((TerminalScreen)mc.gui.screen()).ws==session,"Block uses a different session"));
            server.runCommand("tp @a 32.5 100 -1.5");
            ctx.waitFor(mc->mc.player.getX()>30 && mc.gui.screen()==null);

            open(ctx);
            server.runCommand("setblock 0 100 0 minecraft:air");
            ctx.waitTicks(5);
            ctx.runOnClient(mc->check(mc.gui.screen() instanceof TerminalScreen,"Command screen depends on a distant block"));
            close(ctx);

            // Stay above the Nether roof while its chunks load, without depending on generated terrain.
            server.runCommand("gamemode creative @a");
            ctx.waitFor(mc->mc.gameMode.getPlayerMode()==GameType.CREATIVE);
            server.runCommand("execute in minecraft:the_nether run tp @a 0.5 140 -1.5");
            ctx.waitFor(mc->mc.level!=null && mc.level.dimension()==Level.NETHER && mc.gui.screen()==null);
            open(ctx);
            close(ctx);

            server.runCommand("execute in minecraft:overworld run tp @a 0.5 100 -1.5 0 24");
            ctx.waitFor(mc->mc.level!=null && mc.level.dimension()==Level.OVERWORLD && mc.gui.screen()==null);
            server.runCommand("gamemode survival @a");
            ctx.waitFor(mc->mc.gameMode.getPlayerMode()==GameType.SURVIVAL);
            server.runCommand("setblock 0 100 0 t3craft:terminal");
            ctx.waitFor(mc->mc.level.getBlockState(pos).is(T3Craft.TERMINAL));
            useBlock(ctx,pos);
            server.runCommand("setblock 0 100 0 minecraft:air");
            ctx.waitFor(mc->mc.gui.screen()==null);

            server.runCommand("gamemode spectator @a");
            ctx.waitFor(mc->mc.player.isSpectator());
            submit(ctx);
            ctx.runOnClient(mc->check(mc.gui.screen()==null,"Command bypassed spectator restriction"));
            server.runCommand("gamemode survival @a");
            ctx.waitFor(mc->!mc.player.isSpectator());
            open(ctx);
        }
        ctx.waitTicks(3);
        ctx.runOnClient(mc->check(!(mc.gui.screen() instanceof TerminalScreen),"Terminal remained open after leaving the world"));
    }
}
