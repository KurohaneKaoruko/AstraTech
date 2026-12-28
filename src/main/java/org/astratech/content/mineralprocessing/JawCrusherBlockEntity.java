package org.astratech.content.mineralprocessing;

import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.engineering.FormingTools;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.content.processing.ProcessingInventory;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.integration.power.LimitedEnergyStorage;
import org.astratech.integration.power.PowerBudget;
import org.astratech.integration.power.PowerCapabilityRegistration;
import org.astratech.integration.power.PowerWorkService;
import org.astratech.integration.power.WorkConversion;
import org.astratech.material.MaterialProfiles;

/** Hand-cranked controller; recipes are registered by the later process-linking phase. */
public final class JawCrusherBlockEntity extends BlockEntity {
    public static final int INPUT = 0;
    public static final int OUTPUT_START = 1;
    public static final int OUTPUT_SLOTS = 32;
    public static final int INVENTORY_SLOTS = OUTPUT_START + OUTPUT_SLOTS;
    public static final int STROKES_PER_BATCH = 48;
    /** Game calibration: 20 NeoForge FE per accepted work tick; 48 strokes + the runtime commit tick cost 980 FE. */
    public static final int FE_PER_POWERED_STROKE = 20;
    public static final int FE_CAPACITY = 10_000;
    private static final int MAX_FE_RECEIVE_PER_TICK = 1_000;

    private final PowerWorkService power = new PowerWorkService(FE_CAPACITY,
            new WorkConversion(FE_PER_POWERED_STROKE, 1, 1));
    // Delegate FE operations to the core; keep the world-tick receive budget and dirty tracking here.
    private final IEnergyStorage energyStorage = new IEnergyStorage() {
        private final IEnergyStorage delegate = new LimitedEnergyStorage(
                PowerCapabilityRegistration.energyStorage(power), MAX_FE_RECEIVE_PER_TICK, 0);

        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            if (!accessible()) {
                return 0;
            }
            int request = Math.min(maxReceive, remainingFeReceiveBudget());
            int accepted = delegate.receiveEnergy(request, simulate);
            if (accepted > 0 && !simulate) {
                long now = level.getGameTime();
                feReceivedThisTick = (now == lastFeReceiveTick ? feReceivedThisTick : 0) + accepted;
                lastFeReceiveTick = now;
                setChanged();
            }
            return accepted;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            return delegate.extractEnergy(maxExtract, simulate);
        }

        @Override
        public int getEnergyStored() {
            return delegate.getEnergyStored();
        }

        @Override
        public int getMaxEnergyStored() {
            return delegate.getMaxEnergyStored();
        }

        @Override
        public boolean canExtract() {
            return delegate.canExtract();
        }

        @Override
        public boolean canReceive() {
            return accessible()
                    && remainingFeReceiveBudget() > 0 && delegate.canReceive();
        }
    };
    private long lastFeReceiveTick = Long.MIN_VALUE;
    private int feReceivedThisTick;
    private final ProcessingBatch batch = new ProcessingBatch();
    private boolean released;
    private MaterialProcessRuntime.Result lastResult = MaterialProcessRuntime.Result.IDLE;
    private long lastPoweredWorkTick = Long.MIN_VALUE;
    private final ProcessingInventory inventory = new ProcessingInventory(1, OUTPUT_SLOTS,
            JawCrusherBlockEntity::isExplicitMaterial, this::setChanged, this::accessible);

    public JawCrusherBlockEntity(BlockPos pos, BlockState state) {
        super(MineralProcessingContent.HAND_JAW_CRUSHER_ENTITY.get(), pos, state);
    }

    public IItemHandler automationInventory() {
        return inventory.automationInventory();
    }

    private boolean accessible() {
        return !released && !isRemoved() && level instanceof ServerLevel && level.hasChunkAt(worldPosition)
                && level.getBlockEntity(worldPosition) == this;
    }

    public IEnergyStorage energyStorage() {
        return energyStorage;
    }

    private int remainingFeReceiveBudget() {
        if (level == null) {
            return 0;
        }
        return level.getGameTime() == lastFeReceiveTick
                ? Math.max(0, MAX_FE_RECEIVE_PER_TICK - feReceivedThisTick) : MAX_FE_RECEIVE_PER_TICK;
    }

    public ItemStackHandler menuInventory() {
        return inventory.menuInventory();
    }

    public int progress() {
        return batch.progress();
    }

    public boolean acceptsInput(ItemStack stack) {
        return isExplicitMaterial(stack);
    }

    public JawCrusherStatus status() {
        if (!structureInspection().formed()) {
            return JawCrusherStatus.INCOMPLETE_STRUCTURE;
        }
        ItemStack feed = inventory.menuInventory().getStackInSlot(INPUT);
        if (feed.isEmpty()) {
            return JawCrusherStatus.WAITING_FOR_FEED;
        }
        Optional<MineralProcessingRecipe> recipe = MineralProcessingContent.findRecipe(feed);
        if (recipe.isEmpty()) {
            return JawCrusherStatus.NO_REGISTERED_PROCESS;
        }
        if (lastResult == MaterialProcessRuntime.Result.OUTPUT_BLOCKED) {
            return JawCrusherStatus.OUTPUT_BLOCKED;
        }
        if (lastResult == MaterialProcessRuntime.Result.NEEDS_HEAT) {
            return JawCrusherStatus.NEEDS_CRANK;
        }
        if (lastResult == MaterialProcessRuntime.Result.INVALID_INPUT
                || lastResult == MaterialProcessRuntime.Result.INVALID_OUTPUT) {
            return JawCrusherStatus.INVALID_MATERIAL;
        }
        return batch.progress() > 0 ? JawCrusherStatus.RUNNING : JawCrusherStatus.READY;
    }

    public ProcessingStructure.Inspection structureInspection() {
        if (level == null) {
            return new ProcessingStructure.Inspection(ProcessingStructure.Failure.UNLOADED,
                    worldPosition, Component.empty());
        }
        return JawCrusherStructure.inspect(level, worldPosition,
                getBlockState().getValue(JawCrusherBlock.FACING));
    }

    public void insertFromPlayer(Player player, ItemStack held) {
        if (!acceptsInput(held)) {
            return;
        }
        ItemStack remainder = inventory.menuInventory().insertItem(INPUT, held.copy(), false);
        int inserted = held.getCount() - remainder.getCount();
        if (inserted > 0 && !player.getAbilities().instabuild) {
            held.shrink(inserted);
        }
    }

    public void stroke(Player player) {
        ItemStack crank = player.getOffhandItem();
        if (!crank.is(FormingTools.FORMING_CRANK.get()) || FormingTools.strokeMultiplier(crank) != 2) {
            lastResult = MaterialProcessRuntime.Result.NEEDS_HEAT;
            setChanged();
            return;
        }
        runStrokes(2);
    }

    /** Local hand-off for a future power API; each supplied unit uses the same guarded stroke path. */
    public void applyExternalWorkBudget(int workUnits) {
        if (workUnits <= 0 || !(level instanceof ServerLevel)) {
            return;
        }
        runStrokes(Math.min(workUnits, STROKES_PER_BATCH));
    }

    public static void tick(Level level, BlockPos pos, BlockState state, JawCrusherBlockEntity crusher) {
        if (level instanceof ServerLevel serverLevel && !crusher.isRemoved() && level.getBlockEntity(pos) == crusher) {
            crusher.tickPowered(serverLevel);
        }
    }

    /** Runs at most one guarded work unit per server tick; failed preflights never consume FE. */
    private void tickPowered(ServerLevel serverLevel) {
        long now = serverLevel.getGameTime();
        if (lastPoweredWorkTick == now || power.availableWork() < 1) {
            return;
        }
        MaterialProcessRuntime.Result result = runStroke();
        lastPoweredWorkTick = now;
        if (result == MaterialProcessRuntime.Result.PROGRESSED
                || result == MaterialProcessRuntime.Result.COMPLETED) {
            if (power.consumePowerForWork(1).work() != 1) {
                throw new IllegalStateException("Validated crusher work lost its reserved FE");
            }
        }
        setChanged();
    }

    private void runStrokes(int strokes) {
        for (int count = 0; count < strokes; count++) {
            runStroke();
            if (lastResult == MaterialProcessRuntime.Result.OUTPUT_BLOCKED
                    || lastResult == MaterialProcessRuntime.Result.NEEDS_STRUCTURE
                    || lastResult == MaterialProcessRuntime.Result.INVALID_INPUT
                    || lastResult == MaterialProcessRuntime.Result.INVALID_OUTPUT
                    || lastResult == MaterialProcessRuntime.Result.INVALIDATED
                    || lastResult == MaterialProcessRuntime.Result.IDLE) {
                break;
            }
        }
    }

    public void collect(Player player) {
        ItemStackHandler handler = inventory.menuInventory();
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            if (slot != INPUT && handler.getStackInSlot(slot).isEmpty()) {
                continue;
            }
            ItemStack stack = handler.getStackInSlot(slot).copy();
            handler.setStackInSlot(slot, ItemStack.EMPTY);
            if (!player.addItem(stack) && !stack.isEmpty()) {
                player.drop(stack, false);
            }
        }
        batch.cancel();
        setChanged();
    }

    public void showStatus(Player player) {
        ProcessingStructure.Inspection structure = structureInspection();
        if (!structure.formed()) {
            player.displayClientMessage(structure.message(), true);
            return;
        }
        player.displayClientMessage(Component.translatable(status().translationKey(), batch.progress(),
                batch.duration() == 0 ? STROKES_PER_BATCH : batch.duration()), true);
    }

    public void dropContents() {
        if (!released && level instanceof ServerLevel) {
            released = true;
            ItemStackHandler handler = inventory.menuInventory();
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                Block.popResource(level, worldPosition, handler.getStackInSlot(slot).copy());
                handler.setStackInSlot(slot, ItemStack.EMPTY);
            }
        }
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        tag.put("Inventory", inventory.menuInventory().serializeNBT());
        tag.put("Batch", batch.save(registries));
        tag.putLong("StoredFE", power.availablePower());
        if (lastFeReceiveTick != Long.MIN_VALUE) {
            tag.putLong("LastFEReceiveTick", lastFeReceiveTick);
            tag.putInt("FEReceivedThisTick", feReceivedThisTick);
        }
        if (lastPoweredWorkTick != Long.MIN_VALUE) {
            tag.putLong("LastPoweredWorkTick", lastPoweredWorkTick);
        }
        tag.putString("LastResultName", lastResult.name());
        tag.putInt("LastResult", lastResult.ordinal());
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        power.restore(new PowerBudget.Snapshot(FE_CAPACITY,
                Math.max(0L, Math.min((long) FE_CAPACITY, tag.getLong("StoredFE")))));
        lastFeReceiveTick = tag.contains("LastFEReceiveTick") ? tag.getLong("LastFEReceiveTick") : Long.MIN_VALUE;
        feReceivedThisTick = net.minecraft.util.Mth.clamp(tag.getInt("FEReceivedThisTick"), 0, MAX_FE_RECEIVE_PER_TICK);
        inventory.menuInventory().deserializeNBT(tag.getCompound("Inventory"));
        batch.load(tag.getCompound("Batch"), registries);
        lastPoweredWorkTick = tag.contains("LastPoweredWorkTick")
                ? tag.getLong("LastPoweredWorkTick") : Long.MIN_VALUE;
        try {
            lastResult = MaterialProcessRuntime.Result.valueOf(tag.getString("LastResultName"));
        } catch (IllegalArgumentException missingOrInvalidName) {
            int result = tag.getInt("LastResult");
            MaterialProcessRuntime.Result[] values = MaterialProcessRuntime.Result.values();
            lastResult = result >= 0 && result < values.length ? values[result] : MaterialProcessRuntime.Result.IDLE;
        }
    }

    private MaterialProcessRuntime.Result runStroke() {
        if (!(level instanceof ServerLevel serverLevel) || !accessible()) {
            lastResult = MaterialProcessRuntime.Result.IDLE;
            return lastResult;
        }
        var inspection = JawCrusherStructure.inspect(serverLevel, worldPosition,
                getBlockState().getValue(JawCrusherBlock.FACING));
        if (!inspection.formed()) {
            batch.cancel();
            lastResult = MaterialProcessRuntime.Result.NEEDS_STRUCTURE;
            setChanged();
            return lastResult;
        }
        ItemStack feed = inventory.menuInventory().getStackInSlot(INPUT);
        Optional<MineralProcessingRecipe> recipe = MineralProcessingContent.findRecipe(feed);
        if (recipe.isEmpty()) {
            batch.cancel();
            lastResult = feed.isEmpty() ? MaterialProcessRuntime.Result.IDLE
                    : MaterialProcessRuntime.Result.INVALID_INPUT;
            setChanged();
            return lastResult;
        }
        MineralProcessingRecipe selected = recipe.orElseThrow();
        CompoundTag inputSnapshot = inputSnapshot(feed);
        boolean[] outputSlots = new boolean[INVENTORY_SLOTS];
        for (int slot = OUTPUT_START; slot < outputSlots.length; slot++) {
            outputSlots[slot] = true;
        }
        lastResult = MaterialProcessRuntime.tick(serverLevel, worldPosition, selected.definition(), batch,
                inventory.menuInventory(),
                List.of(new MaterialProcessRuntime.SlotInput(INPUT, feed.copy(), 1)), selected.products(),
                inputSnapshot, true, true, outputSlots);
        setChanged();
        return lastResult;
    }

    private static boolean isExplicitMaterial(ItemStack stack) {
        if (stack == null || stack.isEmpty() || MaterialProfiles.refiningLot(stack).isEmpty()) {
            return false;
        }
        try {
            MaterialStackPacking.readCanonicalStack(stack.copyWithCount(1));
            return true;
        } catch (IllegalArgumentException | ArithmeticException invalidMaterial) {
            return false;
        }
    }

    private static CompoundTag inputSnapshot(ItemStack feed) {
        CompoundTag snapshot = new CompoundTag();
        snapshot.putString("Item", net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(feed.getItem()).toString());
        snapshot.putInt("Count", feed.getCount());
        snapshot.putString("Components", feed.getTag() == null ? "" : feed.getTag().toString());
        return snapshot;
    }

    public enum JawCrusherStatus {
        INCOMPLETE_STRUCTURE("incomplete_structure"),
        WAITING_FOR_FEED("waiting_for_feed"),
        NO_REGISTERED_PROCESS("no_registered_process"),
        INVALID_MATERIAL("invalid_material"),
        NEEDS_CRANK("needs_crank"),
        READY("ready"),
        RUNNING("running"),
        OUTPUT_BLOCKED("output_blocked");

        private final String key;

        JawCrusherStatus(String name) {
            key = "gui.astratech.mineral_processing.status." + name;
        }

        public String translationKey() {
            return key;
        }
    }
}
