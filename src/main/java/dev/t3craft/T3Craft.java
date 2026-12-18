package dev.t3craft;

import java.util.Map;
import java.util.function.Consumer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class T3Craft implements ModInitializer {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("t3craft", "terminal");
    public static Consumer<BlockPos> openClient = pos -> {};
    public static final Block TERMINAL = new Terminal(BlockBehaviour.Properties.of()
            .setId(ResourceKey.create(Registries.BLOCK, ID)).sound(BlockSoundSets.WOOD)
            .strength(1.8f).noOcclusion().lightLevel(state -> 4));

    @Override public void onInitialize() {
        Registry.register(BuiltInRegistries.BLOCK, ID, TERMINAL);
        Item item = Registry.register(BuiltInRegistries.ITEM, ID, new BlockItem(TERMINAL,
                new Item.Properties().setId(ResourceKey.create(Registries.ITEM, ID)).useBlockDescriptionPrefix()));
        var tab = ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("functional_blocks"));
        CreativeModeTabEvents.modifyOutputEvent(tab).register(output -> output.accept(item));
    }

    private static final class Terminal extends HorizontalDirectionalBlock {
        private static final Map<Direction, VoxelShape> SHAPES = Shapes.rotateHorizontal(Shapes.or(
                box(0,7,0,16,9,16), box(2,10,9,14,16,14), box(5,9,9,11,10,14),
                box(1,0,1,6,7,15), box(13,0,1,15,7,3), box(13,0,13,15,7,15),
                box(2,9,2,14,9.5,6)));

        Terminal(Properties properties) {
            super(properties);
            registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }
        @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
        }
        @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPES.get(state.getValue(FACING));
        }
        @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                               Player player, BlockHitResult hit) {
            if (level.isClientSide()) openClient.accept(pos.immutable());
            return InteractionResult.SUCCESS;
        }
    }
}
