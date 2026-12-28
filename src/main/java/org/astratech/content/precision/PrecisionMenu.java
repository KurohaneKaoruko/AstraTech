package org.astratech.content.precision;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.SlotItemHandler;
import org.astratech.content.orbital.LaunchProcess;
import org.astratech.content.orbital.OrbitalFabrication;

/** Both sides use the same slot positions. Only the server may advance a charge or change its meter. */
public final class PrecisionMenu extends AbstractContainerMenu {
    public static final int FIRST_PRODUCT = PrecisionMachineEntity.OUTPUT, END = PrecisionMachineEntity.SLOTS;
    private static final List<String> STEPS = Stream.of(Stream.of("idle", "float_zone", "directional_growth", "wire_saw", "lapping",
                    "glass_lap", "mask_rule", "mask_clean", "titania_film", "mask_align", "uv_expose", "copper_develop", "carrier_release"),
            Stream.of(OrbitalFabrication.stageIds()), Stream.of(LaunchProcess.stageIds()), Stream.of("slurry_filter")).flatMap(s -> s).toList();
    private static final List<String> PROGRAMS = List.of("idle", "crystal", "contact_mask", "photo_array",
            "collector_dish", "collector_satellite", "ground_test", "launch");
    private static final String AUTO = "precision.astratech.automation.";
    private final SimpleContainerData data = new SimpleContainerData(12);
    private final Level level;
    private final BlockPos pos;
    private final PrecisionMachineEntity machine;
    private final long generation;
    public final PrecisionStation station;

    public PrecisionMenu(int id, Inventory inv, FriendlyByteBuf buffer) {
        this(id, inv, buffer.readBlockPos(), PrecisionStation.values()[buffer.readUnsignedByte()], null);
    }
    public PrecisionMenu(int id, Inventory inv, PrecisionMachineEntity machine) {
        this(id, inv, machine.getBlockPos(), machine.station(), machine);
    }
    private PrecisionMenu(int id, Inventory inv, BlockPos pos, PrecisionStation station, PrecisionMachineEntity machine) {
        super(PrecisionContent.MENU.get(), id);
        this.level = inv.player.level();
        this.pos = pos.immutable();
        this.machine = machine;
        this.generation = machine == null ? 0 : machine.generation();
        this.station = station;
        ItemStackHandler items = machine == null ? new ItemStackHandler(END) : machine.playerSlots();
        for (int slot = 0; slot < END; ++slot) {
            final int i = slot;
            boolean input = i < FIRST_PRODUCT;
            int x = (input ? 17 : 139) + (i % 3) * 20;
            int y = (input ? 42 : 31) + ((input ? i : i - FIRST_PRODUCT) / 3) * 20;
            addSlot(new SlotItemHandler(items, i, x, y) {
                @Override public boolean isActive() { return !input || i < station.inputs; }
                @Override public boolean mayPlace(ItemStack stack) {
                    if (!input || locked() || !isActive()) return false;
                    if (machine != null) return machine.generation() == generation && items.isItemValid(i, stack);
                    var selected = selection();
                    return selected == PrecisionAutomation.MANUAL ? station.accepts(i, stack)
                            : selected.accepts(i, stack, items::getStackInSlot);
                }
                @Override public int getMaxStackSize(ItemStack stack) { return Math.min(64, stack.getMaxStackSize()); }
                @Override public boolean mayPickup(Player player) {
                    return isActive() && !quarantined() && (!input || !locked()) && stillValid(player);
                }
                @Override public void setChanged() { if (machine != null) machine.changed(i); }
            });
        }
        for (int row = 0; row < 3; row++) for (int col = 0; col < 9; col++)
            addSlot(new Slot(inv, 9 + col + row * 9, 27 + col * 18, 132 + row * 18));
        for (int col = 0; col < 9; col++) addSlot(new Slot(inv, col, 27 + col * 18, 190));
        addDataSlots(data);
        refresh();
    }
    @Override public boolean stillValid(Player player) {
        return player.isAlive() && !player.isSpectator() && player.level() == level && level.hasChunkAt(pos)
                && level.getBlockState(pos).getBlock() instanceof PrecisionMachineBlock block && block.station == station
                && player.distanceToSqr(pos.getCenter()) <= 64 && (level.isClientSide || machine != null
                && generation == machine.generation() && machine.canUse(player));
    }
    @Override public void clicked(int slot, int button, ClickType type, Player player) {
        if (!level.isClientSide && !stillValid(player)) return;
        super.clicked(slot, button, type, player);
    }
    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size() || !stillValid(player)) return ItemStack.EMPTY;
        Slot from = slots.get(index);
        if (!from.hasItem() || !from.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack original = from.getItem().copy(), remainder = original.copy();
        if (index < END) {
            if (!moveItemStackTo(remainder, END, slots.size(), true)) return ItemStack.EMPTY;
        } else {
            // Vanilla's merge pass can grow a matching locked stack without calling mayPlace.
            for (int i = 0; i < FIRST_PRODUCT && !remainder.isEmpty(); ++i) {
                Slot to = slots.get(i);
                ItemStack here = to.getItem();
                if (!to.mayPlace(remainder) || !here.isEmpty() && !ItemStack.isSameItemSameTags(here, remainder)) continue;
                int n = Math.min(remainder.getCount(), to.getMaxStackSize(remainder) - here.getCount());
                if (n <= 0) continue;
                to.set(remainder.copyWithCount(here.getCount() + n));
                remainder.shrink(n);
            }
            if (remainder.getCount() == original.getCount()) return ItemStack.EMPTY;
        }
        from.set(remainder.isEmpty() ? ItemStack.EMPTY : remainder);
        from.onTake(player, original.copyWithCount(original.getCount() - remainder.getCount()));
        return original;
    }
    @Override public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.index >= END && super.canTakeItemForPickAll(stack, slot);
    }
    @Override public void broadcastChanges() { refresh(); super.broadcastChanges(); }
    @Override public void broadcastFullState() { refresh(); super.broadcastFullState(); }
    private void refresh() {
        if (machine == null || machine.generation() != generation) return;
        var step = machine.step();
        data.set(0, machine.energyStorage().getEnergyStored());
        data.set(1, machine.progress());
        data.set(2, machine.duration());
        data.set(3, step == null ? 0 : step.fePerTick());
        data.set(4, step == null ? 0 : STEPS.indexOf(step.id()));
        data.set(5, machine.status().ordinal());
        data.set(6, machine.fault().ordinal());
        data.set(7, machine.paid() & 0xffff);
        data.set(8, machine.paid() >>> 16);
        data.set(9, PROGRAMS.indexOf(machine.program()));
        data.set(10, machine.selection().ordinal());
        data.set(11, machine.outlet().ordinal());
    }
    public int energy() { return data.get(0); }
    public int progress() { return data.get(1); }
    public int duration() { return data.get(2); }
    public int rate() { return data.get(3); }
    public int paid() { return (data.get(7) & 0xffff) | data.get(8) << 16; }
    public PrecisionMachineEntity.Status status() { return PrecisionMachineEntity.Status.values()[data.get(5)]; }
    public boolean quarantined() { return machine != null ? machine.quarantined() : status() == PrecisionMachineEntity.Status.FAULT; }
    private PrecisionAutomation selection() { return PrecisionAutomation.values()[data.get(10)]; }
    public boolean automatic() { return selection() != PrecisionAutomation.MANUAL; }
    public PrecisionMachineEntity.Outlet outlet() { return PrecisionMachineEntity.Outlet.values()[data.get(11)]; }
    public boolean outletBlocked() {
        return automatic() && status() == PrecisionMachineEntity.Status.COLLECT && outlet().blocked;
    }
    public boolean locked() {
        return machine != null ? machine.locked() : progress() > 0 || quarantined()
                || selection() != PrecisionAutomation.MANUAL && status() == PrecisionMachineEntity.Status.COLLECT;
    }
    public Component programLabel() {
        if (automatic()) return selection().label();
        return Component.translatable("precision.astratech.program." + PROGRAMS.get(Math.max(0, data.get(9))));
    }
    public Component stepLabel() {
        return Component.translatable("precision.astratech.step." + STEPS.get(Math.max(0, data.get(4))));
    }
    public Component statusLabel() {
        if (automatic()) {
            if (status() == PrecisionMachineEntity.Status.INPUT) {
                for (int i = 0; i < station.inputs; i++)
                    if (usesInput(i) && !getSlot(i).hasItem()) return Component.translatable(AUTO + "feed");
                return Component.translatable(AUTO + "quantity");
            }
            if (status() == PrecisionMachineEntity.Status.RUNNING && selection() != PrecisionAutomation.TRIAL)
                return stepLabel();
            if (status() == PrecisionMachineEntity.Status.COLLECT)
                return Component.translatable(AUTO + "outlet." + outlet().name().toLowerCase(Locale.ROOT));
        }
        if (status() == PrecisionMachineEntity.Status.STRUCTURE) {
            var reason = PrecisionStation.Fault.values()[data.get(6)];
            String key = reason == PrecisionStation.Fault.BASE ? station.name : reason.name().toLowerCase(Locale.ROOT);
            return Component.translatable("precision.astratech.fault." + key);
        }
        return Component.translatable("precision.astratech.status." + status().name().toLowerCase(Locale.ROOT));
    }
    /** Only mark unconditional exclusions. Slot 5 on the aligner depends on the bath in slot 4. */
    public boolean usesInput(int i) {
        if (i < 0 || i >= station.inputs) return false;
        return switch (selection()) {
            case MASK -> i == 0 || i == 1 || i == 4;
            case DISH -> i < 5;
            default -> true;
        };
    }
    public Component jobHelp() {
        if (selection() == PrecisionAutomation.TRIAL) return Component.translatable(AUTO + "trial");
        boolean second = selection() == PrecisionAutomation.ARRAY || selection() == PrecisionAutomation.SATELLITE;
        return Component.translatable("precision.astratech.help." + station.name + (second ? ".second" : ""));
    }
    public Component inputLabel(int i) {
        if (automatic()) {
            if (!usesInput(i)) return Component.translatable(AUTO + "unused", i + 1);
            if (selection() != PrecisionAutomation.CRYSTAL && !(selection() == PrecisionAutomation.ARRAY && i >= 2))
                return Component.translatable(AUTO + "feed." + selection().program + "." + i);
        }
        return Component.translatable("precision.astratech.feed." + station.name + "." + i);
    }
}
