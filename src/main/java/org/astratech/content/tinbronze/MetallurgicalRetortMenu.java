package org.astratech.content.tinbronze;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.SlotItemHandler;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.ProcessingStructure;

/** Authoritative player access and native short-packet synchronization for the furnace. */
public final class MetallurgicalRetortMenu extends AbstractContainerMenu {
    public static final int MACHINE_SLOTS = 8;
    public static final int PLAYER_START = MACHINE_SLOTS;
    public static final int HOTBAR_START = PLAYER_START + 27;
    public static final int PLAYER_END = HOTBAR_START + 9;
    private static final int PROGRESS_LOW = 0;
    private static final int ENERGY_LOW = 2;
    private static final int CAPACITY_LOW = 4;
    private static final int STATUS = 6;
    private static final int QUARANTINED = 7;
    private static final int STRUCTURE_FAILURE = 8;
    private static final int EXPECTED_COMPONENT = 9;
    private static final int STRUCTURE_X_LOW = 10;
    private static final int STRUCTURE_Y_LOW = 12;
    private static final int STRUCTURE_Z_LOW = 14;
    private static final int CASTING_FORM = 16;
    private static final int DATA_COUNT = 17;

    private final Level level;
    private final BlockPos controllerPos;
    private final MetallurgicalRetortBlockEntity furnace;
    private final ContainerData data = new SimpleContainerData(DATA_COUNT);

    /** The client inventory is populated by ordinary authoritative menu slot packets. */
    public MetallurgicalRetortMenu(int id, Inventory playerInventory, FriendlyByteBuf extraData) {
        this(id, playerInventory, extraData.readBlockPos(), null, new ItemStackHandler(MACHINE_SLOTS) {
            @Override public boolean isItemValid(int slot, ItemStack stack) {
                return slot < MetallurgicalRetortBlockEntity.OUTPUT_START && TinBronzeProcess.accepts(slot, stack);
            }
        });
    }

    public MetallurgicalRetortMenu(int id, Inventory playerInventory, MetallurgicalRetortBlockEntity furnace) {
        this(id, playerInventory, furnace.getBlockPos(), furnace, furnace.playerInventory());
    }

    private MetallurgicalRetortMenu(int id, Inventory playerInventory, BlockPos pos, MetallurgicalRetortBlockEntity furnace,
                              IItemHandlerModifiable machineInventory) {
        super(TinBronzeMenus.METALLURGICAL_RETORT.get(), id);
        this.level = playerInventory.player.level();
        this.controllerPos = pos.immutable();
        this.furnace = furnace;
        addMachineSlot(machineInventory, 0, 20, 39);
        addMachineSlot(machineInventory, 1, 68, 39);
        for (int index = 2; index < MACHINE_SLOTS; index++) {
            addMachineSlot(machineInventory, index, 124 + (index - 2) % 3 * 24, 34 + (index - 2) / 3 * 24);
        }
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(playerInventory, column + row * 9 + 9, 31 + column * 18, 131 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(playerInventory, column, 31 + column * 18, 189));
        }
        addDataSlots(data);
        data.set(STRUCTURE_FAILURE, ProcessingStructure.Failure.UNLOADED.ordinal());
        setInt(CAPACITY_LOW, MetallurgicalRetortBlockEntity.CAPACITY);
        setInt(STRUCTURE_X_LOW, controllerPos.getX());
        setInt(STRUCTURE_Y_LOW, controllerPos.getY());
        setInt(STRUCTURE_Z_LOW, controllerPos.getZ());
        refreshData();
    }

    public int castingForm() { return data.get(CASTING_FORM); }

    @Override public boolean clickMenuButton(Player player, int id) {
        if (!stillValid(player) || furnace == null || !furnace.selectCastingForm(id)) return false;
        refreshData();
        broadcastChanges();
        return true;
    }

    private void addMachineSlot(IItemHandlerModifiable inventory, int index, int x, int y) {
        addSlot(new SlotItemHandler(inventory, index, x, y) {
            @Override public boolean mayPlace(ItemStack stack) {
                return !quarantined() && index < MetallurgicalRetortBlockEntity.OUTPUT_START && super.mayPlace(stack);
            }

            @Override public boolean mayPickup(Player player) {
                return !quarantined() && super.mayPickup(player);
            }

            @Override public void setChanged() {
                if (furnace != null) furnace.setChanged();
            }
        });
    }

    @Override public boolean stillValid(Player player) {
        return player.level() == level && player.isAlive() && !player.isSpectator()
                && level.hasChunkAt(controllerPos) && level.getBlockState(controllerPos).is(TinBronzeContent.METALLURGICAL_RETORT.get())
                && player.distanceToSqr(controllerPos.getCenter()) <= 64.0
                && (level.isClientSide || furnace != null && !furnace.isRemoved()
                        && level.getBlockEntity(controllerPos) == furnace);
    }

    @Override public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (!level.isClientSide && !stillValid(player)) return;
        super.clicked(slotId, button, clickType, player);
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (!stillValid(player) || index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot source = slots.get(index);
        if (!source.hasItem() || !source.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack original = source.getItem().copy();
        // The BE view returns copies. All mutations, including partial transfers, pass through its setter.
        ItemStack remaining = original.copy();
        boolean moved;
        if (index < MACHINE_SLOTS) {
            moved = moveToSlots(remaining, PLAYER_START, PLAYER_END, true);
        } else if (slots.get(0).mayPlace(remaining)) {
            moved = moveToSlots(remaining, 0, 1, false);
        } else if (slots.get(1).mayPlace(remaining)) {
            moved = moveToSlots(remaining, 1, 2, false);
        } else if (index < HOTBAR_START) {
            moved = moveToSlots(remaining, HOTBAR_START, PLAYER_END, false);
        } else {
            moved = moveToSlots(remaining, PLAYER_START, HOTBAR_START, false);
        }
        if (!moved || remaining.getCount() == original.getCount()) return ItemStack.EMPTY;
        source.set(remaining.isEmpty() ? ItemStack.EMPTY : remaining);
        source.onTake(player, original.copyWithCount(original.getCount() - remaining.getCount()));
        return original;
    }

    /** Vanilla's merge path mutates getItem() in place; our guarded inventory deliberately returns copies. */
    private boolean moveToSlots(ItemStack remaining, int start, int end, boolean reverse) {
        int before = remaining.getCount();
        for (int pass = 0; pass < 2 && !remaining.isEmpty(); pass++) {
            for (int index = reverse ? end - 1 : start; index >= start && index < end && !remaining.isEmpty();
                    index += reverse ? -1 : 1) {
                Slot target = slots.get(index);
                ItemStack existing = target.getItem();
                if (!target.mayPlace(remaining) || (pass == 0 ? existing.isEmpty() : !existing.isEmpty())
                        || !existing.isEmpty() && !ItemStack.isSameItemSameTags(existing, remaining)) continue;
                int capacity = Math.min(target.getMaxStackSize(remaining), remaining.getMaxStackSize());
                int amount = Math.min(remaining.getCount(), capacity - existing.getCount());
                if (amount <= 0) continue;
                target.set(remaining.copyWithCount(existing.getCount() + amount));
                remaining.shrink(amount);
            }
        }
        return remaining.getCount() != before;
    }

    @Override public void broadcastChanges() {
        refreshData();
        super.broadcastChanges();
    }

    @Override public void broadcastFullState() {
        refreshData();
        super.broadcastFullState();
    }

    private void refreshData() {
        if (furnace == null || level.isClientSide || furnace.isRemoved() || !level.hasChunkAt(controllerPos)
                || level.getBlockEntity(controllerPos) != furnace) return;
        setInt(PROGRESS_LOW, furnace.progress());
        setInt(ENERGY_LOW, furnace.energyStorage().getEnergyStored());
        setInt(CAPACITY_LOW, furnace.energyStorage().getMaxEnergyStored());
        data.set(CASTING_FORM, furnace.castingForm());
        data.set(STATUS, furnace.result().ordinal());
        data.set(QUARANTINED, furnace.quarantined() ? 1 : 0);
        ProcessingStructure.Inspection inspection = furnace.inspection();
        data.set(STRUCTURE_FAILURE, inspection.failure().ordinal());
        data.set(EXPECTED_COMPONENT, expectedCode(inspection));
        setInt(STRUCTURE_X_LOW, inspection.position().getX());
        setInt(STRUCTURE_Y_LOW, inspection.position().getY());
        setInt(STRUCTURE_Z_LOW, inspection.position().getZ());
    }

    /** Only a finite set of structure messages exists; no text payload is required on each menu tick. */
    private static int expectedCode(ProcessingStructure.Inspection inspection) {
        if (inspection.formed()) return 0;
        Component expected = inspection.expected();
        if (expected.equals(Component.translatable("block.astratech.kiln_bricks"))) return 1;
        if (expected.equals(Component.translatable("message.astratech.processing.structure.expected_air"))) return 2;
        if (expected.equals(Component.translatable("block.astratech.lime_kiln_gas_hood"))) return 3;
        if (expected.equals(Component.translatable("block.astratech.metallurgical_retort"))) return 4;
        return 5;
    }

    private void setInt(int lowIndex, int value) {
        data.set(lowIndex, value & 0xFFFF);
        data.set(lowIndex + 1, value >>> 16);
    }

    private int intValue(int lowIndex) {
        return (data.get(lowIndex) & 0xFFFF) | (data.get(lowIndex + 1) & 0xFFFF) << 16;
    }

    public BlockPos controllerPos() { return controllerPos; }
    public int progressTicks() { return Math.max(0, intValue(PROGRESS_LOW)); }
    public int durationTicks() { return TinBronzeProcess.DURATION; }
    public int energyStored() { return Math.max(0, intValue(ENERGY_LOW)); }
    public int energyCapacity() { return Math.max(0, intValue(CAPACITY_LOW)); }
    public boolean quarantined() { return data.get(QUARANTINED) != 0; }
    public float progressFraction() { return net.minecraft.util.Mth.clamp((float) progressTicks() / durationTicks(), 0.0F, 1.0F); }
    public float energyFraction() {
        return energyCapacity() == 0 ? 0.0F : net.minecraft.util.Mth.clamp((float) energyStored() / energyCapacity(), 0.0F, 1.0F);
    }

    public MaterialProcessRuntime.Result result() {
        int id = data.get(STATUS);
        MaterialProcessRuntime.Result[] values = MaterialProcessRuntime.Result.values();
        return id >= 0 && id < values.length ? values[id] : MaterialProcessRuntime.Result.IDLE;
    }

    public ProcessingStructure.Inspection inspection() {
        int id = data.get(STRUCTURE_FAILURE);
        ProcessingStructure.Failure[] values = ProcessingStructure.Failure.values();
        ProcessingStructure.Failure failure = id >= 0 && id < values.length ? values[id] : ProcessingStructure.Failure.UNLOADED;
        Component expected = switch (data.get(EXPECTED_COMPONENT)) {
            case 1 -> Component.translatable("block.astratech.kiln_bricks");
            case 2 -> Component.translatable("message.astratech.processing.structure.expected_air");
            case 3 -> Component.translatable("block.astratech.lime_kiln_gas_hood");
            case 4 -> Component.translatable("block.astratech.metallurgical_retort");
            case 5 -> Component.translatable("gui.astratech.tin_bronze.structure.rating");
            default -> Component.empty();
        };
        return new ProcessingStructure.Inspection(failure, new BlockPos(intValue(STRUCTURE_X_LOW),
                intValue(STRUCTURE_Y_LOW), intValue(STRUCTURE_Z_LOW)), expected);
    }
}
