package org.astratech.content.electrochemistry;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.DOWN;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.NORTH;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.SOUTH;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST;

/** Visual joint state only. The process checks the actual neighbours independently on every step. */
@SuppressWarnings("deprecation")
public final class ChemicalConnectionBlock extends Block {
    private static final Map<Direction, BooleanProperty> SIDES = Map.of(Direction.NORTH, NORTH, Direction.EAST, EAST,
            Direction.SOUTH, SOUTH, Direction.WEST, WEST, Direction.DOWN, DOWN);
    private final boolean filter;
    private final Map<BlockState, VoxelShape> outlines = new IdentityHashMap<>();

    public ChemicalConnectionBlock(Properties properties, boolean filter) {
        super(properties.noOcclusion());
        this.filter = filter;
        registerDefaultState(stateDefinition.any().setValue(NORTH, false).setValue(EAST, false)
                .setValue(SOUTH, false).setValue(WEST, false).setValue(DOWN, false));
        for (var state : stateDefinition.getPossibleStates()) outlines.put(state, outline(state, filter));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, EAST, SOUTH, WEST, DOWN);
    }

    @Override
    public void appendHoverText(ItemStack stack, BlockGetter level, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, level, lines, flag);
        lines.add(Component.translatable(filter ? "tooltip.astratech.filter_housing.duty"
                : "tooltip.astratech.chemical_manifold.duty"));
        lines.add(Component.translatable("tooltip.astratech.chemical_connection.separate"));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = defaultBlockState();
        for (var side : SIDES.keySet()) {
            BlockPos adjacent = context.getClickedPos().relative(side);
            if (!context.getLevel().hasChunkAt(adjacent)) continue;
            BlockState neighbour = context.getLevel().getBlockState(adjacent);
            state = state.setValue(SIDES.get(side), ElectrochemistryConnections.connects(state, side, neighbour));
        }
        return state;
    }

    @Override
    public BlockState updateShape(BlockState state, Direction side, BlockState neighbour, LevelAccessor level,
                                  BlockPos pos, BlockPos other) {
        // Heads placed before the side fittings existed can still have the property-free default.
        // The column below shares our chunk. A lateral change must also restore its bottom socket.
        if (side.getAxis().isHorizontal() && !level.isOutsideBuildHeight(pos.below()) && level.hasChunkAt(pos)) {
            state = state.setValue(DOWN, ElectrochemistryConnections.connects(state, Direction.DOWN, level.getBlockState(pos.below())));
        }
        BooleanProperty property = SIDES.get(side);
        return property == null ? state : state.setValue(property, ElectrochemistryConnections.connects(state, side, neighbour));
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        BlockState result = state;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            result = result.setValue(SIDES.get(rotation.rotate(side)), state.getValue(SIDES.get(side)));
        }
        return result;
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        BlockState result = state;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            result = result.setValue(SIDES.get(mirror.mirror(side)), state.getValue(SIDES.get(side)));
        }
        return result;
    }

    private static VoxelShape outline(BlockState state, boolean filter) {
        // The plinth also supports legacy tower heads whose old save has no joint properties.
        VoxelShape body = filter ? box(2, 2, 2, 14, 14, 14) : box(3, 4, 3, 13, 12, 13);
        int ports = 0;
        if (state.getValue(NORTH)) { body = Shapes.or(body, box(5, 5, 0, 11, 11, 4)); ports++; }
        if (state.getValue(EAST)) { body = Shapes.or(body, box(12, 5, 5, 16, 11, 11)); ports++; }
        if (state.getValue(SOUTH)) { body = Shapes.or(body, box(5, 5, 12, 11, 11, 16)); ports++; }
        if (state.getValue(WEST)) { body = Shapes.or(body, box(0, 5, 5, 4, 11, 11)); ports++; }
        if (filter) return Shapes.or(body, box(3, 0, 3, 13, 2, 13), box(4, 14, 4, 12, 15, 12));
        boolean outlet = ports == 1 && !state.getValue(DOWN);
        return Shapes.or(body, box(4, 0, 4, 12, 4, 12), box(5, 12, 5, 11, outlet ? 16 : 13, 11));
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return outlines.get(state);
    }
}
