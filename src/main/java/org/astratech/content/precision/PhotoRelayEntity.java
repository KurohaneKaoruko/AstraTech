package org.astratech.content.precision;

import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.astratech.platform.forge.block.entity.BlockEntity;

/** One removable photo-array. Signal strength belongs to the current environment. */
public final class PhotoRelayEntity extends BlockEntity {
    private static final String ARRAY = "PhotoArray";
    private ItemStack array = ItemStack.EMPTY;
    private Tag invalid;
    private boolean removed;

    public PhotoRelayEntity(BlockPos pos, BlockState state) {
        super(PrecisionContent.RELAY_ENTITY.get(), pos, state);
    }
    private boolean attached() {
        return !removed && !isRemoved() && level instanceof ServerLevel && level.hasChunkAt(worldPosition)
                && level.getBlockEntity(worldPosition) == this;
    }
    public ItemStack array() { return array.copy(); }
    public boolean install(ItemStack stack) {
        if (!attached() || invalid != null || !array.isEmpty() || stack.getCount() != 1 || !OpticsProcess.isArray(stack)) return false;
        array = stack.copy();
        stack.shrink(1);
        setChanged();
        sample();
        return true;
    }
    public ItemStack eject() {
        if (!attached() || array.isEmpty() || invalid != null) return ItemStack.EMPTY;
        var result = array;
        array = ItemStack.EMPTY;
        setChanged();
        sample();
        return result;
    }
    public void sample() {
        if (!attached()) return;
        BlockState state = getBlockState();
        boolean installed = !array.isEmpty() && invalid == null;
        int brightness = 0;
        if (installed) {
            BlockPos eye = worldPosition.relative(state.getValue(PhotoRelayBlock.FACING));
            if (level.hasChunkAt(eye)) {
                BlockState surface = level.getBlockState(eye);
                int emission = surface.getLightEmission(level, eye);
                brightness = surface.getLightBlock(level, eye) >= 15 ? emission
                        : Math.max(emission, level.getMaxLocalRawBrightness(eye));
            }
        }
        BlockState sampled = state.setValue(PhotoRelayBlock.INSTALLED, installed)
                .setValue(PhotoRelayBlock.POWER, Math.max(0, Math.min(brightness, 15)));
        if (state != sampled) level.setBlock(worldPosition, sampled, Block.UPDATE_ALL);
    }
    void release() {
        if (!attached()) return;
        removed = true;
        var body = new ItemStack(getBlockState().getBlock());
        if (invalid != null) saveToItem(body);
        if (!array.isEmpty()) Block.popResource(level, worldPosition, array);
        array = ItemStack.EMPTY;
        Block.popResource(level, worldPosition, body);
    }
    @Override protected void saveAdditional(CompoundTag tag, RegistryAccess registry) {
        super.saveAdditional(tag, registry);
        if (invalid != null) tag.put(ARRAY, invalid.copy());
        else if (!array.isEmpty()) tag.put(ARRAY, array.save(new CompoundTag()));
    }
    @Override protected void loadAdditional(CompoundTag tag, RegistryAccess registry) {
        super.loadAdditional(tag, registry);
        if (removed) return;
        array = ItemStack.EMPTY;
        invalid = null;
        if (tag.contains(ARRAY)) {
            Tag source = tag.get(ARRAY);
            invalid = source.copy();
            if (source instanceof CompoundTag payload) {
                ItemStack restored = ItemStack.of(payload);
                if (restored.getCount() == 1 && OpticsProcess.isArray(restored) && restored.save(new CompoundTag()).equals(source)) {
                    array = restored;
                    invalid = null;
                }
            }
        }
    }
}
