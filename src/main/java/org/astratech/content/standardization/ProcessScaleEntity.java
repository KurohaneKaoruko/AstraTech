package org.astratech.content.standardization;

import java.util.ArrayList;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.nativepower.MechanicalWorkReceiver;
import org.astratech.registry.MaterialBlocks;

/** The two outlets, feed tail and stroke clock change together, before any neighbour notification. */
public final class ProcessScaleEntity extends BlockEntity implements MechanicalWorkReceiver {
    private static final int INTERVAL = 4;
    private static final String DATA = "ProcessScale";
    private static final String[] PORTS = {"Feed", "Dose", "Coolant"};
    private final ItemStack[] inventory = {ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY};
    private ScaleSetting program = MeteringProgram.ABSORBER;
    private MeteringProgram.Cut preview;
    private long lastStroke = Long.MIN_VALUE;
    private boolean released;
    private boolean notifyAfterPayment;
    private Tag quarantine;
    private int previousSignal = -1;
    private long generation;

    public ProcessScaleEntity(BlockPos pos, BlockState state) {
        super(StandardizationContent.PROCESS_SCALE_ENTITY.get(), pos, state);
    }

    @Override public Level mechanicalLevel() { return level; }
    @Override public BlockPos mechanicalPosition() { return worldPosition; }

    @Override public Direction facing() { return getBlockState().getValue(ProcessScaleBlock.FACING); }

    @Override public boolean operational() {
        return !released && !isRemoved() && quarantine == null && level instanceof ServerLevel server
                && server.getServer().isSameThread() && server.hasChunkAt(worldPosition)
                && server.getBlockEntity(worldPosition) == this && lastStroke <= server.getGameTime();
    }

    private boolean fitted() {
        return level.getBlockState(worldPosition.above()).is(MaterialBlocks.PORTIONING_UNIT.get());
    }

    private boolean occupied() { return !inventory[1].isEmpty() || !inventory[2].isEmpty(); }

    private void updateFeed(ItemStack stack) {
        inventory[0] = stack;
        preview = program.prepare(stack);
    }

    public int signal() {
        if (!operational() || !fitted() || occupied() || inventory[0].isEmpty()) return 0;
        return preview == null ? 3 : 15;
    }

    void tickSignal() {
        int next = signal();
        if (next == previousSignal && !notifyAfterPayment) return;
        notifyAfterPayment = false;
        previousSignal = next;
        setChanged();
    }

    @Override public int receiveWork(int maximum, Direction side, boolean simulate) {
        if (maximum <= 0 || side != facing().getOpposite() || signal() != 15) return 0;
        long now = level.getGameTime();
        if (lastStroke != Long.MIN_VALUE && now - lastStroke < INTERVAL) return 0;
        if (simulate) return 1;
        MeteringProgram.Cut cut = preview;
        updateFeed(cut.remainder());
        inventory[1] = cut.dose();
        inventory[2] = cut.coolant();
        lastStroke = now;
        // The shaft pays immediately after return. Comparator callbacks run on the server ticker.
        level.blockEntityChanged(worldPosition);
        notifyAfterPayment = true;
        return 1;
    }

    private boolean allowed(Player player) {
        return operational() && player.level() == level && player.isAlive() && !player.isSpectator()
                && player.distanceToSqr(worldPosition.getCenter()) <= 64;
    }

    private void report(Player player, String key) {
        player.displayClientMessage(Component.translatable("message.astratech.scale." + key, program.label()), true);
    }

    public void select(Player player) { select(player, ItemStack.EMPTY); }

    void select(Player player, ItemStack sample) {
        if (!allowed(player) || !fitted()) return;
        if (occupied() || !inventory[0].isEmpty()) {
            report(player, "unload");
            return;
        }
        ScaleSetting next = sample.isEmpty() ? program.step(player.isShiftKeyDown()) : MineralDose.fromSample(sample);
        if (!sample.isEmpty() && next == null) next = MeteringProgram.ceramicSample(sample, program, player.isShiftKeyDown());
        if (next == null) {
            player.displayClientMessage(Component.translatable("message.astratech.scale.no_sample"), true);
            return;
        }
        program = next;
        setChanged();
        report(player, "mode");
    }

    public void interact(Player player, ItemStack held) {
        if (!allowed(player)) return;
        if (!held.isEmpty()) {
            if (!fitted() || player.isShiftKeyDown()) {
                player.displayClientMessage(MeteringProgram.reading(held), true);
                return;
            }
            if (preview != null) { report(player, "unload"); return; }
            ItemStack next = program.accumulate(inventory[0], held);
            if (next.isEmpty()) { report(player, "wrong"); return; }
            held.shrink(1);
            updateFeed(next);
            player.displayClientMessage(Component.translatable("message.astratech.scale.loaded", program.label(),
                    MeteringProgram.mass(program.source(inventory[0]).totalMicrograms())), true);
            setChanged();
            return;
        }
        if (player.isShiftKeyDown() || occupied()) {
            boolean all = player.isShiftKeyDown();
            var taken = new ArrayList<ItemStack>(4);
            if (all) taken.addAll(program.returnFeed(inventory[0]));
            taken.add(inventory[1]);
            taken.add(inventory[2]);
            if (all) updateFeed(ItemStack.EMPTY);
            inventory[1] = inventory[2] = ItemStack.EMPTY;
            setChanged();
            for (ItemStack result : taken) {
                if (!result.isEmpty() && !player.addItem(result) && !result.isEmpty()) player.drop(result, false);
            }
            report(player, "mode");
            return;
        }
        if (!fitted()) { report(player, "weigh"); return; }
        if (inventory[0].isEmpty()) { report(player, "mode"); return; }
        if (preview == null) { report(player, "short"); return; }
        if (receiveWork(1, facing().getOpposite(), false) != 0) report(player, "collect");
    }

    /** Bottom handles the main dose, horizontal sides can take coolant. Inputs are never extracted by hoppers. */
    public IItemHandler items(Direction side) {
        long lease = generation;
        // A vanilla hopper won't put a different lot into an occupied slot. This extra inlet
        // transfers straight into Feed and owns no inventory, even while a stroke is pending.
        boolean inlet = side != null && side != Direction.DOWN;
        return new IItemHandler() {
            private boolean live() { return lease == generation && operational(); }
            private boolean visible(int slot) {
                if (slot < 0 || slot >= getSlots()) throw new IndexOutOfBoundsException(slot);
                if (slot == PORTS.length) return false;
                if (side == null) return true;
                return slot == 0 ? side != Direction.DOWN : slot == 1 ? side == Direction.DOWN : side.getAxis().isHorizontal();
            }
            private boolean acceptsFeed(int slot) {
                if (inlet && slot == PORTS.length) return true;
                return visible(slot) && slot == 0;
            }
            @Override public int getSlots() { return PORTS.length + (inlet ? 1 : 0); }
            @Override public int getSlotLimit(int slot) { return 1; }
            @Override public ItemStack getStackInSlot(int slot) {
                return visible(slot) && live() ? inventory[slot].copy() : ItemStack.EMPTY;
            }
            @Override public boolean isItemValid(int slot, ItemStack stack) {
                return acceptsFeed(slot) && live() && fitted() && !program.accumulate(ItemStack.EMPTY, stack).isEmpty();
            }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                if (!acceptsFeed(slot) || !live() || !fitted() || preview != null) return stack;
                if (slot == PORTS.length && inventory[0].isEmpty()) return stack;
                ItemStack next = program.accumulate(inventory[0], stack);
                if (next.isEmpty()) return stack;
                ItemStack rest = stack.copyWithCount(stack.getCount() - 1);
                if (!simulate) {
                    updateFeed(next);
                    setChanged();
                }
                return rest;
            }
            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
                if (!visible(slot) || slot == 0 || !live() || amount < 1 || inventory[slot].isEmpty()) return ItemStack.EMPTY;
                ItemStack result = inventory[slot].copy();
                if (!simulate) {
                    inventory[slot] = ItemStack.EMPTY;
                    setChanged();
                }
                return result;
            }
        };
    }

    @Override public void setRemoved() {
        generation++;
        super.setRemoved();
    }

    void recover() {
        if (released || level == null || level.isClientSide) return;
        ItemStack body = new ItemStack(MaterialBlocks.PROCESS_SCALE.get());
        if (quarantine != null || !inventory[0].isEmpty() || occupied() || lastStroke != Long.MIN_VALUE
                || program != MeteringProgram.ABSORBER) {
            saveToItem(body);
        }
        released = true;
        generation++;
        invalidateCapabilities(worldPosition);
        Block.popResource(level, worldPosition, body);
    }

    private CompoundTag state(RegistryAccess registries) {
        CompoundTag data = new CompoundTag();
        data.putInt("Version", 1);
        data.putString("Program", program.name());
        data.putLong("LastStroke", lastStroke);
        for (int i = 0; i < PORTS.length; i++) data.put(PORTS[i], inventory[i].save(new net.minecraft.nbt.CompoundTag()));
        return data;
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        tag.put(DATA, quarantine == null ? state(registries) : quarantine.copy());
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        generation++;
        previousSignal = -1;
        notifyAfterPayment = false;
        quarantine = null;
        program = MeteringProgram.ABSORBER;
        lastStroke = Long.MIN_VALUE;
        java.util.Arrays.fill(inventory, ItemStack.EMPTY);
        preview = null;
        Tag raw = tag.get(DATA);
        try {
            if (raw == null) return;
            if (!(raw instanceof CompoundTag data) || data.getInt("Version") != 1
                    || !data.getAllKeys().equals(Set.of("Version", "Program", "LastStroke", "Feed", "Dose", "Coolant"))) {
                throw new IllegalArgumentException("Unknown metering data");
            }
            program = ScaleSetting.restore(data.getString("Program"));
            lastStroke = data.getLong("LastStroke");
            if (lastStroke < 0 && lastStroke != Long.MIN_VALUE) throw new IllegalArgumentException("Invalid stroke clock");
            for (int slot = 0; slot < PORTS.length; slot++) {
                ItemStack stack = ItemStack.of(data.getCompound(PORTS[slot]));
                if (stack.isEmpty()) continue;
                if (slot == 0) program.source(stack);
                else if (!program.validOutput(stack, slot)) throw new IllegalArgumentException("Invalid metered output");
                inventory[slot] = stack;
            }
            if (occupied() && lastStroke == Long.MIN_VALUE) throw new IllegalArgumentException("Output without a paid stroke");
            if (!data.equals(state(registries))) throw new IllegalArgumentException("Unrecognized scale payload");
            preview = program.prepare(inventory[0]);
        } catch (RuntimeException invalid) {
            quarantine = raw.copy();
            java.util.Arrays.fill(inventory, ItemStack.EMPTY);
            preview = null;
        } finally {
            if (level != null) invalidateCapabilities(worldPosition);
        }
    }
}
