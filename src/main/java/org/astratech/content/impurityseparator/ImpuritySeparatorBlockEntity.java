package org.astratech.content.impurityseparator;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.ProcessingInventory;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.content.processing.ProcessingTransaction;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialForms;
import org.astratech.material.MaterialLedger;

/** Separates ledger lots without changing their canonical identities; player operation remains available. */
public final class ImpuritySeparatorBlockEntity extends BlockEntity {
    public static final int INPUT = 0;
    public static final int OUTPUT_START = 1;
    public static final int OUTPUT_SLOTS = 36;
    private static final int OPERATION_INTERVAL = 20;

    private boolean committing;
    private final ProcessingInventory inventory = new ProcessingInventory(1, OUTPUT_SLOTS,
            stack -> ImpurityMaterials.contents(stack).filter(contents -> !contents.amountsMicrograms().isEmpty()
                    && !MaterialForms.containsMixedGases(contents)).isPresent(),
            this::inventoryChanged, this::accessible);
    private long lastOperation = Long.MIN_VALUE;
    private Status status = Status.INCOMPLETE;
    private ProcessingStructure.Inspection inspection = new ProcessingStructure.Inspection(
            ProcessingStructure.Failure.INVALID_CONTROLLER, BlockPos.ZERO, Component.empty());

    public ImpuritySeparatorBlockEntity(BlockPos pos, BlockState state) {
        super(ImpuritySeparatorContent.IMPURITY_SEPARATOR_ENTITY.get(), pos, state);
    }

    public IItemHandler automationInventory() {
        return inventory.automationInventory();
    }

    private boolean accessible() {
        return !committing && !isRemoved() && level instanceof ServerLevel && level.hasChunkAt(worldPosition)
                && level.getBlockEntity(worldPosition) == this && getBlockState().is(ImpuritySeparatorContent.IMPURITY_SEPARATOR.get());
    }

    private void inventoryChanged() {
        if (!committing) setChanged();
    }

    private boolean canUse(Player player) {
        return accessible() && player.level() == level && player.isAlive() && !player.isSpectator()
                && player.distanceToSqr(worldPosition.getCenter()) <= 64.0;
    }

    public Status status() {
        return status;
    }

    public ProcessingStructure.Inspection inspection() {
        return inspection;
    }

    public enum Status {
        INCOMPLETE,
        NEEDS_PACKET,
        OUTPUT_BLOCKED,
        INVALID_LEDGER,
        RATE_LIMITED,
        READY
    }

    public ProcessingStructure.Inspection inspect() {
        if (level == null) {
            return inspection;
        }
        Direction facing = getBlockState().getValue(ImpuritySeparatorBlock.FACING);
        inspection = ProcessingStructure.inspect(level, worldPosition, facing, structureRequirements());
        return inspection;
    }

    private List<ProcessingStructure.Requirement> structureRequirements() {
        Component barrel = Component.translatable("block.minecraft.barrel");
        Component sieve = Component.translatable("block.minecraft.oak_fence");
        Component tray = Component.translatable("block.minecraft.cauldron");
        Component support = Component.translatable("block.minecraft.oak_slab");
        return List.of(
                ProcessingStructure.Requirement.block(0, -1, 1, Blocks.BARREL, barrel),
                ProcessingStructure.Requirement.block(0, 0, 1, Blocks.OAK_FENCE, sieve),
                ProcessingStructure.Requirement.block(0, -1, 2, Blocks.CAULDRON, tray),
                ProcessingStructure.Requirement.block(-1, -1, 2, Blocks.BARREL, barrel),
                ProcessingStructure.Requirement.block(1, -1, 2, Blocks.BARREL, barrel),
                ProcessingStructure.Requirement.block(0, -1, 3, Blocks.OAK_SLAB, support));
    }

    public boolean insertFromPlayer(Player player, ItemStack held) {
        if (!canUse(player) || !inventory.menuInventory().isItemValid(INPUT, held)) {
            return false;
        }
        ItemStack remainder = inventory.menuInventory().insertItem(INPUT, held.copy(), false);
        int inserted = held.getCount() - remainder.getCount();
        if (inserted > 0 && !player.getAbilities().instabuild) {
            held.shrink(inserted);
        }
        return inserted > 0;
    }

    public void operate(Player player) {
        if (!canUse(player)) {
            return;
        }
        operateOnce();
        showStatus(player);
    }

    /** Local hand-off for a future power API; a positive budget permits one attempt without skipping the cooldown. */
    public void applyExternalWorkBudget(int workUnits) {
        if (workUnits <= 0 || !accessible()) {
            return;
        }
        operateOnce();
    }

    private void operateOnce() {
        if (!inspect().formed()) {
            status = Status.INCOMPLETE;
            return;
        }
        long now = level.getGameTime();
        if (lastOperation != Long.MIN_VALUE && now - lastOperation < OPERATION_INTERVAL) {
            status = Status.RATE_LIMITED;
            return;
        }
        ItemStack input = inventory.menuInventory().getStackInSlot(INPUT);
        if (input.isEmpty()) {
            status = Status.NEEDS_PACKET;
            return;
        }
        ProcessingTransaction.Prepared plan;
        try {
            var products = separate(input);
            plan = ProcessingTransaction.prepareProducts(inventory.menuInventory(),
                    List.of(new ProcessingTransaction.Consumption(INPUT, input, 1)), products, inventory::isOutput);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            status = Status.INVALID_LEDGER;
            return;
        }
        if (!plan.ready()) {
            status = plan.result() == ProcessingTransaction.Result.OUTPUT_BLOCKED ? Status.OUTPUT_BLOCKED : Status.INVALID_LEDGER;
            return;
        }
        committing = true;
        try {
            if (ProcessingTransaction.commit(plan) != ProcessingTransaction.Result.COMMITTED) {
                status = Status.INVALID_LEDGER;
                return;
            }
            lastOperation = now;
            status = Status.READY;
        } finally {
            committing = false;
        }
        setChanged();
        MaterialProcessRuntime.onAtomicCommit((ServerLevel) level, worldPosition, ProcessingTransaction.Result.COMMITTED);
    }

    /** Only separate the roots. A mixture or formula lot never exposes its constituents as feed. */
    private static List<ItemStack> separate(ItemStack stack) {
        MaterialLedger input = ImpurityMaterials.requireContents(stack);
        if (input.amountsMicrograms().isEmpty()) throw new IllegalArgumentException("Empty packet");
        if (MaterialForms.containsMixedGases(input)) throw new IllegalArgumentException("Mixed gas in a solids separator");
        var plan = MaterialStackPacking.prepareWholeStandardUnits(input);
        if (!plan.ready()) throw new IllegalArgumentException(plan.detail());
        List<ItemStack> products = new ArrayList<>();
        for (ItemStack product : plan.stacks()) {
            if (ImpurityMaterials.isImpurity(product.getItem())) {
                ImpurityMaterials.requireContents(product).amountsMicrograms().forEach((lot, mass) ->
                        products.add(ImpurityMaterials.create(MaterialLedger.of(lot, mass))));
            } else products.add(product);
        }
        if (!plan.remainder().amountsMicrograms().isEmpty() || stack.is(org.astratech.registry.ModContent.IMPURITY.get())) {
            products.add(ImpurityMaterials.create(plan.remainder()));
        }
        plan.reassemble(products, MaterialLedger.EMPTY);
        return products;
    }

    public void collectOutputs(Player player) {
        if (!canUse(player)) return;
        // Older saves can contain a gas batch in the normally non-extractable input slot.
        ItemStack retained = inventory.menuInventory().getStackInSlot(INPUT);
        if (mixedGas(retained)) {
            inventory.menuInventory().setStackInSlot(INPUT, ItemStack.EMPTY);
            player.addItem(retained);
            if (!retained.isEmpty()) player.drop(retained, false);
        }
        for (int slot = OUTPUT_START; slot < OUTPUT_START + OUTPUT_SLOTS; slot++) {
            ItemStack stack = inventory.menuInventory().extractItem(slot, 64, false);
            if (!stack.isEmpty() && !player.addItem(stack) && !stack.isEmpty()) {
                player.drop(stack, false);
            }
        }
    }

    private static boolean mixedGas(ItemStack stack) {
        return ImpurityMaterials.contents(stack).filter(MaterialForms::containsMixedGases).isPresent();
    }

    public void showStatus(Player player) {
        showStatus(player, ItemStack.EMPTY);
    }

    void showStatus(Player player, ItemStack rejected) {
        if (mixedGas(rejected) || mixedGas(inventory.menuInventory().getStackInSlot(INPUT))) {
            player.displayClientMessage(Component.translatable("message.astratech.mixed_gas_requires_separation"), true);
            return;
        }
        Component detail = status == Status.INCOMPLETE ? inspect().message()
                : Component.translatable("message.astratech.impurity_separator.status." + status.name().toLowerCase());
        player.displayClientMessage(detail, true);
    }

    public void dropContents() {
        if (level != null && !level.isClientSide) {
            for (int slot = 0; slot < inventory.menuInventory().getSlots(); slot++) {
                ItemStack stack = inventory.menuInventory().getStackInSlot(slot).copy();
                inventory.menuInventory().setStackInSlot(slot, ItemStack.EMPTY);
                Block.popResource(level, worldPosition, stack);
            }
        }
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        tag.put("Inventory", inventory.menuInventory().serializeNBT());
        tag.putLong("LastOperation", lastOperation);
        tag.putString("Status", status.name());
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        CompoundTag contents = tag.getCompound("Inventory").copy();
        contents.putInt("Size", 1 + OUTPUT_SLOTS);
        inventory.menuInventory().deserializeNBT(contents);
        lastOperation = tag.contains("LastOperation") ? tag.getLong("LastOperation") : Long.MIN_VALUE;
        try {
            status = Status.valueOf(tag.getString("Status"));
        } catch (IllegalArgumentException invalid) {
            status = Status.INCOMPLETE;
        }
    }
}
