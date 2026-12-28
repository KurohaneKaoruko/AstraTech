package org.astratech.content.kiln;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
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
import org.astratech.registry.ModContent;

public final class KilnMenu extends AbstractContainerMenu {
    public static final int MACHINE_SLOTS = 4;
    public static final int PLAYER_START = MACHINE_SLOTS;
    public static final int HOTBAR_START = PLAYER_START + 27;
    public static final int PLAYER_END = HOTBAR_START + 9;
    private static final int DATA_COUNT = 12;
    private static final int PROGRESS_LOW = 0;
    private static final int DURATION_LOW = 2;
    private static final int STATUS = 4;
    private static final int STRUCTURE_FAILURE = 5;
    private static final int STRUCTURE_X_LOW = 6;
    private static final int STRUCTURE_Y_LOW = 8;
    private static final int STRUCTURE_Z_LOW = 10;

    private final Level level;
    private final BlockPos controllerPos;
    private final KilnBlockEntity kiln;
    private final ContainerData data = new SimpleContainerData(DATA_COUNT);

    /** Network constructor. The client has a temporary inventory populated by ordinary slot packets. */
    public KilnMenu(int containerId, Inventory playerInventory, FriendlyByteBuf extraData) {
        this(containerId, playerInventory, extraData.readBlockPos(), null,
                new ItemStackHandler(MACHINE_SLOTS) {
                    @Override
                    public boolean isItemValid(int slot, ItemStack stack) {
                        return KilnBlockEntity.acceptsItem(playerInventory.player.level(), slot, stack);
                    }
                });
    }

    public KilnMenu(int containerId, Inventory playerInventory, KilnBlockEntity kiln) {
        this(containerId, playerInventory, kiln.getBlockPos(), kiln, kiln.playerInventory());
    }

    private KilnMenu(int containerId, Inventory playerInventory, BlockPos pos, KilnBlockEntity kiln,
                     IItemHandlerModifiable machineInventory) {
        super(KilnMenus.REDUCTION_KILN.get(), containerId);
        this.level = playerInventory.player.level();
        this.controllerPos = pos.immutable();
        this.kiln = kiln;
        addMachineSlot(machineInventory, KilnBlockEntity.INPUT, 24);
        addMachineSlot(machineInventory, KilnBlockEntity.REDUCTANT, 76);
        addMachineSlot(machineInventory, KilnBlockEntity.OUTPUT, 136);
        addMachineSlot(machineInventory, KilnBlockEntity.RESIDUE, 188);
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(playerInventory, column + row * 9 + 9, 31 + column * 18, 104 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(playerInventory, column, 31 + column * 18, 160));
        }
        addDataSlots(data);
        data.set(STRUCTURE_FAILURE, KilnStructure.Failure.UNLOADED.ordinal());
        setInt(STRUCTURE_X_LOW, controllerPos.getX());
        setInt(STRUCTURE_Y_LOW, controllerPos.getY());
        setInt(STRUCTURE_Z_LOW, controllerPos.getZ());
        refreshData();
    }

    private void addMachineSlot(IItemHandlerModifiable inventory, int index, int x) {
        addSlot(new SlotItemHandler(inventory, index, x, 36) {
            @Override
            public void setChanged() {
                if (kiln != null) {
                    kiln.setChanged();
                }
            }
        });
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level() == level && level.hasChunkAt(controllerPos)
                && level.getBlockState(controllerPos).is(ModContent.REDUCTION_KILN.get())
                && player.distanceToSqr(controllerPos.getX() + 0.5, controllerPos.getY() + 0.5,
                        controllerPos.getZ() + 0.5) <= 64.0
                && (level.isClientSide || kiln != null && !kiln.isRemoved()
                        && level.getBlockEntity(controllerPos) == kiln);
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (!level.isClientSide && !stillValid(player)) {
            return;
        }
        super.clicked(slotId, button, clickType, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (!stillValid(player) || index < 0 || index >= slots.size()) {
            return ItemStack.EMPTY;
        }
        Slot source = slots.get(index);
        if (!source.hasItem() || !source.mayPickup(player)) {
            return ItemStack.EMPTY;
        }
        ItemStack original = source.getItem().copy();
        // Work on a copy so failed/partial transfers still go through the player's inventory view.
        ItemStack remaining = original.copy();
        boolean moved;
        if (index < MACHINE_SLOTS) {
            moved = moveItemStackTo(remaining, PLAYER_START, PLAYER_END, true);
        } else if (slots.get(KilnBlockEntity.INPUT).mayPlace(remaining)) {
            moved = moveItemStackTo(remaining, KilnBlockEntity.INPUT, KilnBlockEntity.INPUT + 1, false);
        } else if (slots.get(KilnBlockEntity.REDUCTANT).mayPlace(remaining)) {
            moved = moveItemStackTo(remaining, KilnBlockEntity.REDUCTANT, KilnBlockEntity.REDUCTANT + 1, false);
        } else if (index < HOTBAR_START) {
            moved = moveItemStackTo(remaining, HOTBAR_START, PLAYER_END, false);
        } else {
            moved = moveItemStackTo(remaining, PLAYER_START, HOTBAR_START, false);
        }
        if (!moved || remaining.getCount() == original.getCount()) {
            return ItemStack.EMPTY;
        }
        source.set(remaining.isEmpty() ? ItemStack.EMPTY : remaining);
        source.onTake(player, original.copyWithCount(original.getCount() - remaining.getCount()));
        return original;
    }

    @Override
    public void broadcastChanges() {
        refreshData();
        super.broadcastChanges();
    }

    @Override
    public void broadcastFullState() {
        refreshData();
        super.broadcastFullState();
    }

    private void refreshData() {
        if (kiln == null || level.isClientSide) {
            return;
        }
        // Container data packets carry signed shorts; preserve the recipe's full 0..72000 tick range.
        setInt(PROGRESS_LOW, kiln.progress());
        setInt(DURATION_LOW, kiln.duration());
        data.set(STATUS, kiln.status().ordinal());
        KilnStructure.Inspection inspection = kiln.inspection();
        data.set(STRUCTURE_FAILURE, inspection.failure().ordinal());
        setInt(STRUCTURE_X_LOW, inspection.position().getX());
        setInt(STRUCTURE_Y_LOW, inspection.position().getY());
        setInt(STRUCTURE_Z_LOW, inspection.position().getZ());
    }

    private void setInt(int lowIndex, int value) {
        data.set(lowIndex, value & 0xFFFF);
        data.set(lowIndex + 1, value >>> 16);
    }

    private int intValue(int lowIndex) {
        return (data.get(lowIndex) & 0xFFFF) | (data.get(lowIndex + 1) & 0xFFFF) << 16;
    }

    public int progressTicks() {
        return Math.max(0, intValue(PROGRESS_LOW));
    }

    public BlockPos controllerPos() {
        return controllerPos;
    }

    public int durationTicks() {
        return Math.max(0, intValue(DURATION_LOW));
    }

    public float progressFraction() {
        int duration = durationTicks();
        return duration == 0 ? 0.0F : net.minecraft.util.Mth.clamp((float) progressTicks() / duration, 0.0F, 1.0F);
    }

    public KilnBlockEntity.Status status() {
        return KilnBlockEntity.Status.fromId(data.get(STATUS));
    }

    public KilnStructure.Inspection inspection() {
        int id = data.get(STRUCTURE_FAILURE);
        KilnStructure.Failure[] failures = KilnStructure.Failure.values();
        KilnStructure.Failure failure = id >= 0 && id < failures.length ? failures[id] : KilnStructure.Failure.UNLOADED;
        return new KilnStructure.Inspection(failure, new BlockPos(intValue(STRUCTURE_X_LOW),
                intValue(STRUCTURE_Y_LOW), intValue(STRUCTURE_Z_LOW)));
    }
}
