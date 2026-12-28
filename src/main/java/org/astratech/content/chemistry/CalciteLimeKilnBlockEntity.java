package org.astratech.content.chemistry;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.content.processing.ProcessingInventory;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;

/** Batch controller for the exact calcite-to-lime reaction. */
public final class CalciteLimeKilnBlockEntity extends BlockEntity {
    public static final int FEED_PRIMARY = 0;
    public static final int FEED_SECONDARY = 1;
    public static final int INPUT_SLOTS = 2;
    public static final int OUTPUT_START = INPUT_SLOTS;
    public static final int OUTPUT_SLOTS = 24;
    private static final int BATCH_DURATION_TICKS = 200;
    private static final ResourceLocation PROCESS_ID =
            ResourceLocation.fromNamespaceAndPath("astratech", "calcite_lime_kiln");

    private final ProcessingInventory inventory = new ProcessingInventory(INPUT_SLOTS, OUTPUT_SLOTS,
            CalciteLimeKilnBlockEntity::validCanonicalFeed, this::setChanged);
    private final ProcessingBatch batch = new ProcessingBatch();
    private Status status = Status.INCOMPLETE;
    private MaterialProcessRuntime.Result lastResult = MaterialProcessRuntime.Result.IDLE;

    public CalciteLimeKilnBlockEntity(BlockPos pos, BlockState state) {
        super(ChemistryContent.CALCITE_LIME_KILN_ENTITY.get(), pos, state);
    }

    private static boolean validCanonicalFeed(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        try {
            // Packet permission is kiln-local and depends on the complete lot ledger, never the packet item alone.
            return CalciteLimeReaction.isPureCanonicalCalcite(MaterialStackPacking.readCanonicalStack(stack));
        } catch (IllegalArgumentException | ArithmeticException invalidMaterial) {
            return false;
        }
    }

    /** Future automation may move explicitly allowlisted material through these slots; it never builds the structure. */
    public IItemHandler automationInventory() {
        return inventory.automationInventory();
    }

    public int progress() {
        return batch.progress();
    }

    public int duration() {
        return batch.duration() == 0 ? BATCH_DURATION_TICKS : batch.duration();
    }

    public Status status() {
        return status;
    }

    public enum Status {
        INCOMPLETE,
        NEEDS_HEAT,
        NEEDS_FEED,
        NEEDS_MOLES,
        INVALID_FEED,
        OUTPUT_BLOCKED,
        OUTPUT_UNAVAILABLE,
        RUNNING,
        READY,
        RESTART_REQUIRED,
        TRANSACTION_RETRY,
        TRANSACTION_FAILED
    }

    public static void tick(Level level, BlockPos pos, BlockState state, CalciteLimeKilnBlockEntity kiln) {
        if (!(level instanceof ServerLevel serverLevel) || level.getGameTime() % 2 != 0) {
            return;
        }
        kiln.advanceWork(serverLevel, 1);
    }

    /** Local hand-off for a future power API; each unit is an additional transactional process tick. */
    public void applyExternalWorkBudget(int workUnits) {
        if (workUnits <= 0 || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        advanceWork(serverLevel, Math.min(workUnits, BATCH_DURATION_TICKS));
    }

    private void advanceWork(ServerLevel serverLevel, int workUnits) {
        for (int work = 0; work < workUnits; work++) {
            ProcessingStructure.Inspection inspection = inspection();
            if (!inspection.formed()) {
                boolean hadWork = batch.activeRecipe() != null;
                batch.cancel();
                updateStatus(Status.INCOMPLETE, MaterialProcessRuntime.Result.NEEDS_STRUCTURE);
                if (hadWork) {
                    setChanged();
                }
                return;
            }

            PlanResult prepared = preparePlan();
            if (prepared.status() != Status.READY) {
                boolean hadWork = batch.activeRecipe() != null;
                batch.cancel();
                updateStatus(prepared.status(), MaterialProcessRuntime.Result.IDLE);
                if (hadWork) {
                    setChanged();
                }
                return;
            }

            BatchPlan plan = prepared.plan();
            boolean[] outputSlots = new boolean[INPUT_SLOTS + OUTPUT_SLOTS];
            for (int slot = OUTPUT_START; slot < outputSlots.length; slot++) {
                outputSlots[slot] = true;
            }
            lastResult = MaterialProcessRuntime.tick(serverLevel, worldPosition, plan.definition(), batch,
                    inventory.menuInventory(), plan.inputs(), plan.products(), plan.inputSnapshot(), inspection.formed(),
                    CalciteLimeKilnStructure.hasHeat(level, worldPosition,
                            getBlockState().getValue(CalciteLimeKilnBlock.FACING)), outputSlots);
            status = statusFor(lastResult);
            setChanged();
            if (lastResult != MaterialProcessRuntime.Result.PROGRESSED
                    && lastResult != MaterialProcessRuntime.Result.COMPLETED) {
                return;
            }
        }
    }

    private static Status statusFor(MaterialProcessRuntime.Result result) {
        return switch (result) {
            case IDLE -> Status.NEEDS_FEED;
            case PROGRESSED -> Status.RUNNING;
            case NEEDS_STRUCTURE -> Status.INCOMPLETE;
            case NEEDS_HEAT -> Status.NEEDS_HEAT;
            case OUTPUT_BLOCKED -> Status.OUTPUT_BLOCKED;
            case COMPLETED -> Status.READY;
            case INVALID_INPUT -> Status.INVALID_FEED;
            case INVALID_OUTPUT -> Status.OUTPUT_UNAVAILABLE;
            case INVALIDATED -> Status.RESTART_REQUIRED;
            case INPUT_CHANGED -> Status.RESTART_REQUIRED;
            case INVENTORY_CHANGED, COMMIT_FAILED -> Status.TRANSACTION_RETRY;
            case INVALID_TRANSACTION -> Status.TRANSACTION_FAILED;
        };
    }

    public ProcessingStructure.Inspection inspection() {
        Direction front = getBlockState().getValue(CalciteLimeKilnBlock.FACING);
        return CalciteLimeKilnStructure.inspect(level, worldPosition, front);
    }

    public boolean insertFromPlayer(Player player, ItemStack held) {
        if (!validCanonicalFeed(held)) {
            status = Status.INVALID_FEED;
            setChanged();
            return false;
        }
        for (int slot = FEED_PRIMARY; slot <= FEED_SECONDARY; slot++) {
            ItemStack remainder = inventory.menuInventory().insertItem(slot, held.copy(), false);
            int inserted = held.getCount() - remainder.getCount();
            if (inserted > 0) {
                if (!player.getAbilities().instabuild) {
                    held.shrink(inserted);
                }
                return true;
            }
        }
        return false;
    }

    public void collectOutputs(Player player) {
        for (int slot = OUTPUT_START; slot < OUTPUT_START + OUTPUT_SLOTS; slot++) {
            ItemStack stack = inventory.menuInventory().extractItem(slot, 64, false);
            if (!stack.isEmpty() && !player.addItem(stack) && !stack.isEmpty()) {
                player.drop(stack, false);
            }
        }
    }

    public void showStatus(Player player) {
        ProcessingStructure.Inspection inspection = inspection();
        Component message = !inspection.formed()
                ? Component.translatable("message.astratech.calcite_lime_kiln.incomplete",
                        inspection.position().toShortString())
                : switch (status) {
                    case NEEDS_HEAT -> Component.translatable("message.astratech.calcite_lime_kiln.needs_heat");
                    case NEEDS_FEED -> Component.translatable("message.astratech.calcite_lime_kiln.needs_feed");
                    case NEEDS_MOLES -> Component.translatable("message.astratech.calcite_lime_kiln.needs_moles");
                    case INVALID_FEED -> Component.translatable("message.astratech.calcite_lime_kiln.invalid_feed");
                    case OUTPUT_BLOCKED -> Component.translatable("message.astratech.calcite_lime_kiln.output_blocked");
                    case OUTPUT_UNAVAILABLE -> Component.translatable("message.astratech.calcite_lime_kiln.output_unavailable");
                    case RUNNING -> Component.translatable("message.astratech.calcite_lime_kiln.running",
                            progress(), duration());
                    case READY -> Component.translatable("message.astratech.calcite_lime_kiln.ready");
                    case RESTART_REQUIRED -> Component.translatable("message.astratech.calcite_lime_kiln.restart_required");
                    case TRANSACTION_RETRY -> Component.translatable("message.astratech.calcite_lime_kiln.transaction_retry");
                    case TRANSACTION_FAILED -> Component.translatable("message.astratech.calcite_lime_kiln.transaction_failed");
                    default -> Component.translatable("message.astratech.calcite_lime_kiln.idle");
                };
        player.displayClientMessage(message, true);
    }

    public void dropContents() {
        if (level != null && !level.isClientSide) {
            batch.cancel();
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
        tag.put("Batch", batch.save(registries));
        tag.putString("Status", status.name());
        tag.putInt("LastResult", lastResult.ordinal());
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        CompoundTag saved = tag.getCompound("Inventory").copy();
        saved.putInt("Size", INPUT_SLOTS + OUTPUT_SLOTS);
        inventory.menuInventory().deserializeNBT(saved);
        batch.load(tag.getCompound("Batch"), registries);
        try {
            status = Status.valueOf(tag.getString("Status"));
        } catch (IllegalArgumentException invalid) {
            status = Status.INCOMPLETE;
        }
        int result = tag.getInt("LastResult");
        MaterialProcessRuntime.Result[] results = MaterialProcessRuntime.Result.values();
        lastResult = result >= 0 && result < results.length ? results[result] : MaterialProcessRuntime.Result.IDLE;
    }

    private PlanResult preparePlan() {
        ItemStackHandler handler = inventory.menuInventory();
        FeedUnit primary = readFeedUnit(handler.getStackInSlot(FEED_PRIMARY));
        FeedUnit secondary = readFeedUnit(handler.getStackInSlot(FEED_SECONDARY));
        if ((primary == null && !handler.getStackInSlot(FEED_PRIMARY).isEmpty())
                || (secondary == null && !handler.getStackInSlot(FEED_SECONDARY).isEmpty())) {
            return new PlanResult(Status.INVALID_FEED, null);
        }
        if (primary == null && secondary == null) {
            return new PlanResult(Status.NEEDS_FEED, null);
        }

        int primaryCount = primary == null ? 0 : primary.stack().getCount();
        int secondaryCount = secondary == null ? 0 : secondary.stack().getCount();
        long selectedMass = Long.MAX_VALUE;
        int selectedPrimary = 0;
        int selectedSecondary = 0;
        for (int primaryUnits = 0; primaryUnits <= primaryCount; primaryUnits++) {
            for (int secondaryUnits = 0; secondaryUnits <= secondaryCount; secondaryUnits++) {
                if (primaryUnits == 0 && secondaryUnits == 0) {
                    continue;
                }
                long amount;
                try {
                    long primaryMass = primary == null ? 0L
                            : Math.multiplyExact(primary.unit().totalMicrograms(), primaryUnits);
                    long secondaryMass = secondary == null ? 0L
                            : Math.multiplyExact(secondary.unit().totalMicrograms(), secondaryUnits);
                    amount = Math.addExact(primaryMass, secondaryMass);
                } catch (ArithmeticException overflow) {
                    continue;
                }
                int units = primaryUnits + secondaryUnits;
                int selectedUnits = selectedPrimary + selectedSecondary;
                if (amount <= 0 || amount % CalciteLimeReaction.MICROGRAMS_PER_MOLE != 0
                        || amount > selectedMass || amount == selectedMass && units >= selectedUnits) {
                    continue;
                }
                selectedMass = amount;
                selectedPrimary = primaryUnits;
                selectedSecondary = secondaryUnits;
            }
        }
        if (selectedMass == Long.MAX_VALUE) {
            return new PlanResult(Status.NEEDS_MOLES, null);
        }

        MaterialLedger consumed = MaterialLedger.EMPTY;
        List<MaterialProcessRuntime.SlotInput> inputs = new ArrayList<>(2);
        if (selectedPrimary > 0) {
            consumed = consumed.plus(primary.unit().times(selectedPrimary));
            inputs.add(new MaterialProcessRuntime.SlotInput(FEED_PRIMARY, primary.stack(), selectedPrimary));
        }
        if (selectedSecondary > 0) {
            consumed = consumed.plus(secondary.unit().times(selectedSecondary));
            inputs.add(new MaterialProcessRuntime.SlotInput(FEED_SECONDARY, secondary.stack(), selectedSecondary));
        }
        return createPlan(consumed, inputs);
    }

    private static PlanResult createPlan(MaterialLedger consumed,
                                         List<MaterialProcessRuntime.SlotInput> inputs) {
        final CalciteLimeReaction.Batch reaction;
        try {
            reaction = CalciteLimeReaction.batch(consumed);
        } catch (IllegalArgumentException | ArithmeticException invalidReaction) {
            return new PlanResult(Status.INVALID_FEED, null);
        }

        List<ItemStack> products = new ArrayList<>();
        try {
            for (MaterialLedger product : reaction.products()) {
                // Preserve each complete solid/gas batch, including a full vanilla block's calibrated mass.
                products.add(ImpurityMaterials.create(product));
            }
            MaterialProcessDefinition definition = new MaterialProcessDefinition(PROCESS_ID, reaction.reactants(),
                    reaction.products(), MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, BATCH_DURATION_TICKS);
            return new PlanResult(Status.READY,
                    new BatchPlan(List.copyOf(inputs), inputSnapshot(inputs), definition, List.copyOf(products)));
        } catch (IllegalArgumentException | ArithmeticException unavailableOutput) {
            // The input remains untouched. The next tick can retry after a valid output container is available.
            return new PlanResult(Status.OUTPUT_UNAVAILABLE, null);
        }
    }

    private static FeedUnit readFeedUnit(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !validCanonicalFeed(stack)) {
            return null;
        }
        try {
            ItemStack unitStack = stack.copyWithCount(1);
            MaterialLedger unit = MaterialStackPacking.readCanonicalStack(unitStack);
            return new FeedUnit(stack.copy(), unit);
        } catch (IllegalArgumentException | ArithmeticException invalidMaterial) {
            return null;
        }
    }

    private static CompoundTag inputSnapshot(List<MaterialProcessRuntime.SlotInput> inputs) {
        CompoundTag snapshot = new CompoundTag();
        for (MaterialProcessRuntime.SlotInput input : inputs) {
            ItemStack stack = input.expected();
            CompoundTag slot = new CompoundTag();
            slot.putString("Item", net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            slot.putInt("Count", stack.getCount());
            slot.putString("Components", stack.getTag() == null ? "" : stack.getTag().toString());
            slot.putInt("Consume", input.amount());
            snapshot.put("Slot" + input.slot(), slot);
        }
        return snapshot;
    }

    private record FeedUnit(ItemStack stack, MaterialLedger unit) {
        private FeedUnit {
            stack = stack.copy();
        }

        @Override
        public ItemStack stack() {
            return stack.copy();
        }
    }

    private record BatchPlan(List<MaterialProcessRuntime.SlotInput> inputs, CompoundTag inputSnapshot,
                             MaterialProcessDefinition definition, List<ItemStack> products) {
    }

    private record PlanResult(Status status, BatchPlan plan) {
    }

    private void updateStatus(Status nextStatus, MaterialProcessRuntime.Result result) {
        if (status != nextStatus || lastResult != result) {
            status = nextStatus;
            lastResult = result;
            setChanged();
        }
    }
}
