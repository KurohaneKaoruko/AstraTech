package org.astratech.content.primitive;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.astratech.content.nativepower.MechanicalWorkReceiver;

/** No work buffer. Only a real accepted blast or tool strike charges the upstream shaft. */
public final class WorkshopActuatorEntity extends BlockEntity implements MechanicalWorkReceiver {
    public static final int STRIKE_INTERVAL = 5;
    private ItemStack tool = ItemStack.EMPTY;
    private long lastWork = Long.MIN_VALUE;
    private Tag quarantine;
    private boolean released, receiving, motionPending, breakPending;

    WorkshopActuatorEntity(BlockPos pos, BlockState state) { super(PrimitiveStartContent.ACTUATOR_ENTITY.get(), pos, state); }
    @Override public Level mechanicalLevel() { return level; }
    @Override public BlockPos mechanicalPosition() { return worldPosition; }
    @Override public Direction facing() { return getBlockState().getValue(WorkshopActuatorBlock.FACING); }
    public boolean hammer() { return getBlockState().getBlock() instanceof WorkshopActuatorBlock block && block.hammer(); }
    public ItemStack installedTool() { return tool.copy(); }
    public boolean quarantined() { return quarantine != null; }

    private boolean live() {
        return !released && !isRemoved() && level instanceof ServerLevel && level.hasChunkAt(worldPosition)
                && level.getBlockEntity(worldPosition) == this;
    }
    @Override public boolean operational() { return live() && quarantine == null && PrimitiveStartConfig.enabled(); }
    public boolean structureReady() {
        if (!operational()) return false;
        BlockPos target = worldPosition.relative(facing());
        return level.hasChunkAt(target) && level.hasChunkAt(worldPosition.below())
                && level.getBlockState(worldPosition.below()).isFaceSturdy(level, worldPosition.below(), Direction.UP)
                && level.isEmptyBlock(worldPosition.above())
                && (level.getBlockEntity(target) instanceof BloomeryEntity || level.getBlockEntity(target) instanceof PotteryHearthEntity);
    }

    public static boolean acceptsTool(ItemStack stack) {
        return stack.getCount() == 1 && stack.isDamageableItem() && stack.getDamageValue() >= 0
                && stack.getDamageValue() < stack.getMaxDamage()
                && (stack.is(PrimitiveStartContent.STONE_HAMMER.get()) || stack.is(PrimitiveStartContent.COPPER_HAMMER.get())
                || stack.is(PrimitiveStartContent.BRONZE_PICK.get()) || stack.is(PrimitiveStartContent.FORGE_HAMMER.get()));
    }

    @Override public int receiveWork(int maximum, Direction inputSide, boolean simulate) {
        if (maximum < 1 || !operational() || receiving || inputSide != facing().getOpposite() || !structureReady()
                || lastWork != Long.MIN_VALUE && (lastWork > level.getGameTime()
                || level.getGameTime() - lastWork < (hammer() ? STRIKE_INTERVAL : 1))
                || hammer() && !acceptsTool(tool)) return 0;
        var target = level.getBlockEntity(worldPosition.relative(facing()));
        receiving = true;
        try {
            boolean accepted = target instanceof BloomeryEntity bloomery
                    ? hammer() ? bloomery.mechanicalStrike(tool, simulate) : bloomery.mechanicalDraft(simulate)
                    : target instanceof PotteryHearthEntity hearth
                    && (hammer() ? hearth.mechanicalStrike(tool, simulate) : hearth.mechanicalDraft(simulate));
            if (!accepted) return 0;
            if (!simulate) {
                lastWork = level.getGameTime();
                if (hammer() && tool.hurt(1, level.random, null)) {
                    tool.shrink(1);
                    breakPending = true;
                }
                motionPending = true;
                setChanged();
            }
            return 1;
        } finally { receiving = false; }
    }

    void interact(Player player) {
        if (!live() || receiving || !player.isAlive() || player.isSpectator() || player.level() != level
                || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        var held = player.getMainHandItem();
        if (hammer() && quarantine == null) {
            if (held.isEmpty() && player.isShiftKeyDown() && !tool.isEmpty()) {
                ItemStack returning = tool.copy();
                if (HearthRetort.room(player, java.util.List.of(returning))) {
                    tool = ItemStack.EMPTY;
                    player.addItem(returning);
                    setChanged();
                } else {
                    player.displayClientMessage(Component.translatable("message.astratech.workshop_actuator.room"), true);
                    return;
                }
            } else if (operational() && tool.isEmpty() && acceptsTool(held)) {
                tool = held.split(1);
                setChanged();
            }
        }
        String key = quarantine != null ? "recover" : !PrimitiveStartConfig.enabled() ? "disabled"
                : !structureReady() ? "structure" : hammer() && tool.isEmpty() ? "tool" : "ready";
        player.displayClientMessage(Component.translatable("message.astratech.workshop_actuator." + key), true);
    }

    void tick() {
        if (!live()) return;
        if (motionPending) {
            motionPending = false;
            var state = getBlockState();
            level.setBlock(worldPosition, state.setValue(WorkshopActuatorBlock.MOTION,
                    1 - state.getValue(WorkshopActuatorBlock.MOTION)), Block.UPDATE_CLIENTS);
            level.playSound(null, worldPosition, hammer() ? SoundEvents.ANVIL_USE : SoundEvents.PISTON_EXTEND,
                    SoundSource.BLOCKS, hammer() ? .25F : .2F, hammer() ? .8F : 1.1F);
        }
        if (breakPending) {
            breakPending = false;
            level.playSound(null, worldPosition, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, .5F, 1);
        }
    }

    void recoverOnRemoval() {
        if (!live() || receiving) return;
        var body = new ItemStack(getBlockState().getBlock());
        BlockItem.setBlockEntityData(body, getType(), saveWithoutMetadata());
        released = true;
        tool = ItemStack.EMPTY;
        Block.popResource(level, worldPosition, body);
        setChanged();
    }
    @Override protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (quarantine != null) { tag.put("Actuator", quarantine.copy()); return; }
        var state = new CompoundTag();
        state.putInt("Version", 1);
        state.putBoolean("Hammer", hammer());
        state.put("Tool", tool.save(new CompoundTag()));
        state.putLong("LastWork", lastWork);
        tag.put("Actuator", state);
    }
    @Override public void load(CompoundTag tag) {
        super.load(tag);
        released = receiving = motionPending = breakPending = false;
        tool = ItemStack.EMPTY;
        lastWork = Long.MIN_VALUE;
        quarantine = null;
        if (!tag.contains("Actuator")) return;
        Tag rawTag = tag.get("Actuator");
        if (!(rawTag instanceof CompoundTag raw)) { quarantine = rawTag.copy(); return; }
        var candidate = ItemStack.of(raw.getCompound("Tool"));
        if (!tag.contains("Actuator", Tag.TAG_COMPOUND)
                || !raw.getAllKeys().equals(Set.of("Version", "Hammer", "Tool", "LastWork"))
                || !raw.contains("Version", Tag.TAG_INT) || raw.getInt("Version") != 1
                || !raw.contains("Hammer", Tag.TAG_BYTE) || raw.getBoolean("Hammer") != hammer()
                || !raw.contains("Tool", Tag.TAG_COMPOUND) || !candidate.save(new CompoundTag()).equals(raw.getCompound("Tool"))
                || !candidate.isEmpty() && (!hammer() || !acceptsTool(candidate))
                || !raw.contains("LastWork", Tag.TAG_LONG)
                || raw.getLong("LastWork") < 0 && raw.getLong("LastWork") != Long.MIN_VALUE) {
            quarantine = rawTag.copy();
            return;
        }
        tool = candidate;
        lastWork = raw.getLong("LastWork");
    }
}
