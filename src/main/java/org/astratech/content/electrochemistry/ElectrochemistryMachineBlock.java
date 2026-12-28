package org.astratech.content.electrochemistry;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import org.astratech.platform.forge.block.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.astratech.platform.forge.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;

/** A station's stage is fixed by its registered block, never a free player-selectable machine mode. */
public final class ElectrochemistryMachineBlock extends BaseEntityBlock {
    public static final MapCodec<ElectrochemistryMachineBlock> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Codec.STRING.xmap(Stage::valueOf, Stage::name).fieldOf("stage").forGetter(ElectrochemistryMachineBlock::stage),
            Codec.unit(Block.Properties.of()).fieldOf("properties").forGetter(block -> Block.Properties.of()))
            .apply(instance, ElectrochemistryMachineBlock::new));
    public static final net.minecraft.world.level.block.state.properties.DirectionProperty FACING =
            net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
    private final Stage stage;
    public ElectrochemistryMachineBlock(Stage stage, Properties properties) {
        super(properties);
        this.stage = stage;
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }
    public Stage stage() { return stage; }
    @Override protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING); }
    @Override public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }
    @Override public BlockState rotate(BlockState state, net.minecraft.world.level.block.Rotation rotation) { return state.setValue(FACING, rotation.rotate(state.getValue(FACING))); }
    @Override public BlockState mirror(BlockState state, net.minecraft.world.level.block.Mirror mirror) { return rotate(state, mirror.getRotation(state.getValue(FACING))); }
    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new ElectrochemistryMachineBlockEntity(pos, state); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, ElectrochemistryMachineContent.ENTITY.get(),
                (world, pos, block, station) -> station.processTick());
    }
    @Override protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
            Player player, net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof ElectrochemistryMachineBlockEntity station) station.interact(player, stack);
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof ElectrochemistryMachineBlockEntity station) station.interact(player, ItemStack.EMPTY);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) { return List.of(); }
    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moving) {
        if (!state.is(replacement.getBlock()) && level.getBlockEntity(pos) instanceof ElectrochemistryMachineBlockEntity station) station.recoverOnRemoval();
        super.onRemove(state, level, pos, replacement, moving);
    }
    @Override public void appendHoverText(ItemStack stack, net.minecraft.world.level.BlockGetter context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        if (stage == Stage.PREPARE_BRINE) {
            tooltip.add(Component.translatable("tooltip.astratech.brine_preparation.assembly"));
            tooltip.add(Component.translatable("tooltip.astratech.brine_preparation.filter"));
        } else if (stage == Stage.ELECTROLYZE) {
            tooltip.add(Component.translatable("tooltip.astratech.wet_electrolysis.assembly"));
            tooltip.add(Component.translatable("tooltip.astratech.wet_electrolysis.lines"));
            tooltip.add(Component.translatable("tooltip.astratech.wet_electrolysis.outlets"));
            tooltip.add(Component.translatable("tooltip.astratech.wet_electrolysis.model"));
        } else if (stage == Stage.SYNTHESIZE_AND_ABSORB) {
            tooltip.add(Component.translatable("tooltip.astratech.controlled_absorption.operation"));
            tooltip.add(Component.translatable("tooltip.astratech.controlled_absorption.coolant"));
        } else {
            tooltip.add(Component.translatable("tooltip.astratech.column." + ElectrochemistryPrototypeMaterials.itemPath(stage)));
            tooltip.add(Component.translatable("tooltip.astratech.column." + (stage == Stage.PRECIPITATE_CALCITE ? "filter" : "manifold")));
            if (stage == Stage.ABSORB_CARBON_DIOXIDE) {
                tooltip.add(Component.translatable("tooltip.astratech.flue_contact.assembly"));
                tooltip.add(Component.translatable("tooltip.astratech.flue_contact.demister"));
                tooltip.add(Component.translatable("tooltip.astratech.flue_contact.operation"));
            }
            if (stage == Stage.CONCENTRATE_BRINE) {
                tooltip.add(Component.translatable("tooltip.astratech.column.air"));
                tooltip.add(Component.translatable("tooltip.astratech.column.coolant"));
            }
        }
        tooltip.add(Component.translatable("tooltip.astratech.electrochemistry_machine.operation"));
        if (stage == Stage.PREPARE_BRINE || stage == Stage.ELECTROLYZE || stage == Stage.SYNTHESIZE_AND_ABSORB) {
            tooltip.add(Component.translatable("tooltip.astratech.electrochemistry_machine.hopper"));
        }
        if (stage == Stage.ELECTROLYZE) tooltip.add(Component.translatable("tooltip.astratech.electrochemistry_machine.power"));
        if (stage == Stage.PREPARE_BRINE) {
            tooltip.add(Component.translatable("tooltip.astratech.brine_preparation.separation"));
            tooltip.add(Component.translatable("tooltip.astratech.brine_preparation.model"));
        }
    }
}
