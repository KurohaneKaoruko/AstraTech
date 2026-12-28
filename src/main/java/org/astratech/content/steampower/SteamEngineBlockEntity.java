package org.astratech.content.steampower;

import java.util.Arrays;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.nativepower.MechanicalWorkSource;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialForms;
import org.astratech.material.ImpurityMaterials;

/** Finite closed steam charges: burning imports air once; accepted shaft strokes never consume water. */
public final class SteamEngineBlockEntity extends BlockEntity implements MechanicalWorkSource {
    public static final String STATE_KEY = "SteamEngineState";
    public static final int FUEL = 0;
    public static final int WATER = 1;
    public static final int FLUE = 2;
    public static final int ASH = 3;
    public static final int CONDENSATE = 4;
    public static final int SLOTS = 5;
    public static final int EXHAUST_LIMIT = SteamExhaustBatch.LIMIT;
    private static final String EXHAUST = "Exhaust";
    private static final String RETURN_VALVE = "ReturnValve";
    private static final String COMPOUND = "Compound";
    private static final Set<String> FIELDS = Set.of("Version", "Inventory", "Progress", "HeatingSnapshot",
            "LastProcessTick", "LastOutputTick", "ChargeBornTick", "WorkReserve", "InternalWater", "ImportedAir",
            "ChemicalHeat", "ShaftEnergy", "RejectedHeat");

    private int progress;
    private int workReserve;
    private long lastProcessTick = Long.MIN_VALUE;
    private long lastOutputTick = Long.MIN_VALUE;
    private long chargeBornTick = Long.MIN_VALUE;
    private long lastValveTick = Long.MIN_VALUE;
    private boolean autoReturn;
    private int exhaustCharges;
    private boolean drainExhaust;
    private long chemicalHeat;
    private long shaftEnergy;
    private long rejectedHeat;
    private MaterialLedger internalWater = MaterialLedger.EMPTY;
    private MaterialLedger importedAir = MaterialLedger.EMPTY;
    private CompoundTag heatingSnapshot = new CompoundTag();
    private Tag quarantine;
    private Tag loadedState;
    private boolean released;
    private boolean busy;
    private boolean dirty;
    private long generation;
    private IItemHandler items;
    private NativePowerNetwork.Status driveStatus;
    private CompoundSteamCycle compound;
    private boolean unloaded;
    private boolean checkingLoad;

    private final ItemStackHandler inventory = new ItemStackHandler(SLOTS) {
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return slot == FUEL ? SteamEngineProcess.acceptsFuel(stack.is(Items.CHARCOAL)
                    && stack.getCount() >= 1 && stack.getCount() <= stack.getMaxStackSize() ? stack.copyWithCount(1) : stack)
                    : slot == WATER && SteamEngineProcess.acceptsWater(stack);
        }
        @Override public int getSlotLimit(int slot) { return 1; }
        @Override protected void onContentsChanged(int slot) { changed(); }
    };

    public SteamEngineBlockEntity(BlockPos pos, BlockState state) {
        super(LowPressureSteamEngineContent.ENTITY.get(), pos, state);
        renewItems();
    }

    @Override public Level mechanicalLevel() { return level; }
    @Override public BlockPos mechanicalPosition() { return worldPosition; }

    public IItemHandler items() { return items; }
    public int progress() { return progress; }
    public int storedWork() { return workReserve; }
    public MaterialLedger internalWaterLedger() { return internalWater; }
    public MaterialLedger importedAirLedger() { return importedAir; }
    public long rejectedHeatMilliJoules() { return rejectedHeat; }
    public long shaftWorkMilliJoules() { return shaftEnergy; }
    public long chemicalHeatMilliJoules() { return chemicalHeat; }
    public boolean quarantined() { return quarantine != null; }
    public long chargeBornTick() { return chargeBornTick; }
    public boolean autoReturn() { return autoReturn; }
    public int exhaustCharges() { return exhaustCharges; }
    public boolean compoundEnabled() { return compound != null && compound.enabled(); }
    public long retainedHeatMilliJoules() { return compoundEnabled() ? compound.shellHeat() : 0; }
    public long vaporHeatMilliJoules() {
        if (compoundEnabled()) return wet() ? CompoundSteamCycle.vaporHeat(workReserve) : 0;
        return workReserve * SteamEngineProcess.STEAM_HEAT_PER_WORK_MJ;
    }
    public int compoundPressureKPa() {
        return compoundEnabled() && wet() ? CompoundSteamCycle.pressure(workReserve) : 0;
    }
    private boolean wet() { return !internalWater.amountsMicrograms().isEmpty(); }
    public CompoundSteamStructure.Condition compoundCondition() {
        return installed() ? !structure().formed() ? CompoundSteamStructure.Condition.BASE
                : CompoundSteamStructure.inspect(level, worldPosition, facing())
                : CompoundSteamStructure.Condition.UNLOADED;
    }
    @Override public boolean generatorOnly() { return compoundEnabled(); }
    @Override public long offerGeneration() { return generation; }
    @Override public boolean payableAfterPreview(long lease, int offered) {
        return lease == generation && (!compoundEnabled()
                || offered <= remainingWorkOutput() && offered <= availableWork());
    }
    public boolean exhaustHood() {
        return installed() && SteamExhaustBatch.inspect(level, worldPosition) == SteamExhaustBatch.Chamber.READY;
    }
    @Override public Direction facing() { return getBlockState().getValue(SteamEngineBlock.FACING); }

    private static void checkSlot(int slot) {
        if (slot < 0 || slot >= SLOTS) throw new IndexOutOfBoundsException(slot);
    }

    private void renewItems() {
        final long lease = ++generation;
        items = new IItemHandler() {
            private boolean live() { return lease == generation && available() && !checkingLoad; }
            @Override public int getSlots() { return SLOTS; }
            @Override public ItemStack getStackInSlot(int slot) {
                checkSlot(slot); return live() ? inventory.getStackInSlot(slot).copy() : ItemStack.EMPTY;
            }
            @Override public int getSlotLimit(int slot) { checkSlot(slot); return 1; }
            @Override public boolean isItemValid(int slot, ItemStack stack) {
                checkSlot(slot); return live() && inventory.isItemValid(slot, stack) && permitted(slot, stack);
            }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                checkSlot(slot);
                return live() && slot < FLUE && permitted(slot, stack) ? inventory.insertItem(slot, stack, simulate) : stack;
            }
            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
                checkSlot(slot);
                if (!live() || amount < 1 || slot < FLUE || inventory.getStackInSlot(slot).isEmpty()) return ItemStack.EMPTY;
                // Feed can be recovered explicitly by hand; automation only removes complete outputs.
                if (slot != CONDENSATE && collectingExhaust() && !inventory.getStackInSlot(FUEL).isEmpty()
                        && (compoundEnabled() || exhaustHood())) return ItemStack.EMPTY;
                if (simulate) return inventory.extractItem(slot, amount, true);
                busy = true;
                try {
                    ItemStack product = inventory.extractItem(slot, amount, false);
                    finishExtraction();
                    return product;
                } finally {
                    try { flushChanged(); }
                    finally { busy = false; }
                }
            }
        };
        if (level != null) invalidateCapabilities(worldPosition);
    }

    private boolean permitted(int slot, ItemStack stack) {
        if (!compoundEnabled()) return true;
        if (slot == WATER && wet()) return false;
        return canonical(slot, stack);
    }

    private static boolean canonical(int slot, ItemStack stack) {
        if (slot == FUEL && stack.is(Items.CHARCOAL)) return !stack.hasTag();
        try {
            var contents = ImpurityMaterials.requireContents(stack);
            return stack.getCount() == 1 && ItemStack.matches(stack, ImpurityMaterials.create(contents));
        } catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }

    private boolean installed() {
        return !unloaded && !released && !isRemoved() && level instanceof ServerLevel server && server.getServer().isSameThread()
                && getBlockState().is(LowPressureSteamEngineContent.ENGINE.get())
                && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this;
    }
    private boolean futureClock() {
        return level != null && (lastProcessTick > level.getGameTime() || lastOutputTick > level.getGameTime()
                || chargeBornTick > level.getGameTime() || lastValveTick > level.getGameTime());
    }
    private boolean available() { return installed() && !busy && quarantine == null && !futureClock(); }
    public org.astratech.content.processing.ProcessingStructure.Inspection structure() {
        return SteamEngineStructure.inspect(level, worldPosition, facing());
    }
    @Override public boolean operational() { return available() && structure().formed(); }
    private boolean expired() {
        return chargeBornTick != Long.MIN_VALUE && level.getGameTime() - chargeBornTick >= SteamEngineProcess.MAX_HOT_TICKS;
    }
    private void changed() {
        if (busy) dirty = true;
        else super.setChanged();
    }
    private void flushChanged() {
        if (dirty) { dirty = false; super.setChanged(); }
    }

    private boolean condensateFits() {
        if (internalWater.amountsMicrograms().isEmpty()) return false;
        ItemStack water = SteamEngineProcess.condensate(internalWater);
        ItemStack output = inventory.getStackInSlot(CONDENSATE);
        return output.isEmpty() || ItemStack.isSameItemSameTags(output, water)
                && output.getCount() + water.getCount() <= Math.min(1, output.getMaxStackSize());
    }

    @Override public int availableWork() {
        if (!operational() || workReserve <= 0 || expired() || level.getGameTime() <= chargeBornTick || !condensateFits()) return 0;
        if (compoundEnabled() && compoundCondition() != CompoundSteamStructure.Condition.READY) return 0;
        return workReserve;
    }
    @Override public int remainingWorkOutput() {
        if (!operational() || lastOutputTick == level.getGameTime()) return 0;
        return compoundEnabled() ? CompoundSteamCycle.allowance(workReserve) : 1;
    }

    /** Accepted work is debited before dirty/rotation callbacks; returning condensate is a later atomic operation. */
    @Override public void commitWorkOutput(int accepted) {
        if (accepted < 1 || accepted > remainingWorkOutput() || !operational() || workReserve < accepted || expired() || level.getGameTime() <= chargeBornTick
                || lastOutputTick == level.getGameTime()) return;
        busy = true;
        try {
            long nextShaft = Math.addExact(shaftEnergy, SteamEngineProcess.SHAFT_PER_WORK_MJ * accepted);
            long nextRejected = Math.addExact(rejectedHeat, compoundEnabled()
                    ? CompoundSteamCycle.AUXILIARIES * accepted : SteamEngineProcess.CONDENSER_REJECT_PER_WORK_MJ);
            if (compoundEnabled()) compound = compound.expand(workReserve, accepted);
            workReserve -= accepted;
            shaftEnergy = nextShaft;
            rejectedHeat = nextRejected;
            lastOutputTick = level.getGameTime();
            loadedState = null;
            dirty = true;
            // Source and heat accounting is complete before motion or comparator observers can inspect it.
            flushChanged();
            BlockState state = getBlockState();
            int phase = (state.getValue(SteamEngineBlock.ROTATION) + 1) % 4;
            level.setBlock(worldPosition, state.setValue(SteamEngineBlock.ROTATION, phase), Block.UPDATE_CLIENTS);
            if (phase == 0 && level instanceof ServerLevel server) {
                server.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, worldPosition.getX() + .5,
                        worldPosition.getY() + 1.02, worldPosition.getZ() + .5, 3, .06, .05, .06, .025);
                server.playSound(null, worldPosition, net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH,
                        net.minecraft.sounds.SoundSource.BLOCKS, .12F, 1.6F);
            }
        } finally {
            busy = false;
        }
    }

    private SteamEngineProcess.Plan plan() {
        return SteamEngineProcess.prepare(inventory.getStackInSlot(FUEL), inventory.getStackInSlot(WATER));
    }
    private SteamEngineProcess.Plan reservedPlan(RegistryAccess registries) {
        SteamEngineProcess.Plan candidate = plan();
        if (progress == 0 || candidate != null && MaterialForms.matchesReservation(heatingSnapshot, candidate.snapshot(registries))) {
            return candidate;
        }
        SteamEngineProcess.Plan previous = SteamEngineProcess.prepare(inventory.getStackInSlot(FUEL),
                inventory.getStackInSlot(WATER), true);
        return previous != null && MaterialForms.matchesReservation(heatingSnapshot, previous.snapshot(registries))
                ? previous : null;
    }

    private boolean emptyExhaust() {
        return inventory.getStackInSlot(FLUE).isEmpty() && inventory.getStackInSlot(ASH).isEmpty();
    }

    private boolean collectingExhaust() {
        // Once either product leaves, keep the other accessible even if the hood is replaced or the valve reopened.
        return autoReturn && !drainExhaust && exhaustCharges > 0 && exhaustCharges < EXHAUST_LIMIT
                && !inventory.getStackInSlot(FLUE).isEmpty() && !inventory.getStackInSlot(ASH).isEmpty()
                && inventory.getStackInSlot(CONDENSATE).isEmpty();
    }

    private void finishExtraction() {
        loadedState = null;
        if (emptyExhaust()) {
            exhaustCharges = 0;
            drainExhaust = false;
        }
    }

    private boolean chargeOutputsFit(SteamExhaustBatch.Chamber chamber) {
        return chamber != SteamExhaustBatch.Chamber.BLOCKED && inventory.getStackInSlot(CONDENSATE).isEmpty()
                && (emptyExhaust() || chamber == SteamExhaustBatch.Chamber.READY && collectingExhaust());
    }

    /** One live heating step/charge/condensation action per tick; no offline burn or work catch-up. */
    public void processTick() {
        if (busy || checkingLoad || !installed()) return;
        checkClock();
        if (!available() || lastProcessTick == level.getGameTime()) return;
        if (compoundEnabled()) {
            compoundTick();
            return;
        }
        busy = true;
        try {
            long now = level.getGameTime();
            if (!internalWater.amountsMicrograms().isEmpty()) {
                if (workReserve > 0 && expired()) {
                    rejectedHeat = Math.addExact(rejectedHeat,
                            Math.multiplyExact((long) workReserve, SteamEngineProcess.STEAM_HEAT_PER_WORK_MJ));
                    workReserve = 0;
                    lastProcessTick = now;
                    loadedState = null;
                    dirty = true;
                }
                if (workReserve == 0 && lastOutputTick != now && condensateFits()) {
                    // Plan the whole return before exposing either slot to automation. An unmergeable charge stays collectible.
                    ItemStack dose = SteamEngineProcess.condensate(internalWater);
                    ItemStack returned = autoReturn ? SteamCondensateReturn.prepare(inventory.getStackInSlot(WATER), dose)
                            : ItemStack.EMPTY;
                    if (returned.isEmpty()) {
                        inventory.setStackInSlot(CONDENSATE, dose);
                        // Taking just the water must not allow the next charge to hide a failed return.
                        if (exhaustCharges > 0) drainExhaust = true;
                    } else inventory.setStackInSlot(WATER, returned);
                    internalWater = MaterialLedger.EMPTY;
                    chargeBornTick = Long.MIN_VALUE;
                    lastProcessTick = now;
                    loadedState = null;
                    dirty = true;
                }
            } else if (!level.hasNeighborSignal(worldPosition) && structure().formed()) {
                SteamExhaustBatch.Chamber chamber = SteamExhaustBatch.inspect(level, worldPosition);
                if (!chargeOutputsFit(chamber)) return;
                SteamEngineProcess.Plan candidate;
                try { candidate = reservedPlan(level.registryAccess()); }
                catch (IllegalArgumentException | ArithmeticException missingFeed) { candidate = null; }
                if (candidate == null) {
                    if (progress > 0 || exhaustCharges > 0) {
                        if (exhaustCharges > 0) drainExhaust = true;
                        progress = 0;
                        heatingSnapshot = new CompoundTag();
                        lastProcessTick = now;
                        loadedState = null;
                        dirty = true;
                    }
                } else {
                    if (progress == 0) heatingSnapshot = candidate.snapshot(level.registryAccess());
                    lastProcessTick = now;
                    loadedState = null;
                    dirty = true;
                    if (progress + 1 >= SteamEngineProcess.HEATING_TICKS) {
                        try { commitCharge(candidate, now, autoReturn && chamber == SteamExhaustBatch.Chamber.READY); }
                        catch (IllegalArgumentException | ArithmeticException invalidCharge) {
                            // All fallible heat and ledger calculations precede inventory writes.
                            if (exhaustCharges > 0) drainExhaust = true; // Keep the unpaid reservation for a fresh pair.
                            else {
                                progress = 0;
                                heatingSnapshot = new CompoundTag();
                            }
                        }
                    } else progress++;
                }
            }
        } finally {
            try { flushChanged(); }
            finally { busy = false; }
        }
        if (availableWork() > 0) driveStatus = NativePowerNetwork.offer(this, 1, false).status();
    }

    private void commitCharge(SteamEngineProcess.Plan plan, long now, boolean batch) {
        // Calculate every fallible ledger/heat operation before the callback-free inventory/state writes.
        MaterialLedger nextAir = importedAir.plus(plan.importedAir());
        long nextChemical = Math.addExact(chemicalHeat,
                Math.multiplyExact((long) SteamEngineProcess.WORK_PER_CHARGE, SteamEngineProcess.CHEMICAL_HEAT_PER_WORK_MJ));
        long nextRejected = Math.addExact(rejectedHeat,
                Math.multiplyExact((long) SteamEngineProcess.WORK_PER_CHARGE, SteamEngineProcess.BOILER_REJECT_PER_WORK_MJ));
        ItemStack fuelTail = plan.fuelRemainder();
        ItemStack waterTail = plan.waterRemainder();
        ItemStack flue = plan.flue();
        ItemStack ash = plan.ash();
        MaterialLedger chargeWater = plan.internalWater();
        if (!SteamEngineProcess.validateCharge(chargeWater, SteamEngineProcess.WORK_PER_CHARGE)) {
            throw new IllegalArgumentException("Invalid closed steam charge");
        }
        if (batch) {
            SteamExhaustBatch.Products products = SteamExhaustBatch.append(exhaustCharges,
                    inventory.getStackInSlot(FLUE), inventory.getStackInSlot(ASH), plan);
            flue = products.flue();
            ash = products.ash();
        }
        if (compoundEnabled()) {
            // Release the previous warm jacket into the condenser before retaining this charge's heat.
            nextRejected = Math.subtractExact(Math.addExact(nextRejected, compound.shellHeat()), CompoundSteamCycle.RETAINED);
            compound = compound.fire(now);
        }
        inventory.setStackInSlot(FUEL, fuelTail);
        inventory.setStackInSlot(WATER, waterTail);
        inventory.setStackInSlot(FLUE, flue);
        inventory.setStackInSlot(ASH, ash);
        if (batch) exhaustCharges++;
        internalWater = chargeWater;
        driveStatus = null;
        importedAir = nextAir;
        chemicalHeat = nextChemical;
        rejectedHeat = nextRejected;
        workReserve = compoundEnabled() ? CompoundSteamCycle.STROKES : SteamEngineProcess.WORK_PER_CHARGE;
        chargeBornTick = now;
        progress = 0;
        heatingSnapshot = new CompoundTag();
    }

    private void clearReservation() {
        progress = 0;
        heatingSnapshot = new CompoundTag();
    }

    private void recordStep(long now) {
        lastProcessTick = now;
        loadedState = null;
        dirty = true;
    }

    /** Loss of vacuum dumps the remaining vapor into the closed receiver, never into another work bank. */
    private void coolCompound(long now, boolean trip) {
        if (wet()) {
            ItemStack dose = SteamEngineProcess.condensate(internalWater);
            ItemStack returned = SteamCondensateReturn.prepare(inventory.getStackInSlot(WATER), dose);
            if (returned.isEmpty() && !inventory.getStackInSlot(CONDENSATE).isEmpty()) return;
            boolean retain = !trip && !returned.isEmpty() && workReserve == 0;
            long releasedHeat = Math.addExact(CompoundSteamCycle.vaporHeat(workReserve), retain ? 0 : compound.shellHeat());
            long nextRejected = Math.addExact(rejectedHeat, releasedHeat);
            var settled = compound.settle(workReserve, retain ? now : CompoundSteamCycle.COLD);
            if (returned.isEmpty()) {
                inventory.setStackInSlot(CONDENSATE, dose);
                if (exhaustCharges > 0) drainExhaust = true;
            } else inventory.setStackInSlot(WATER, returned);
            compound = settled;
            rejectedHeat = nextRejected;
            workReserve = 0;
            internalWater = MaterialLedger.EMPTY;
            chargeBornTick = Long.MIN_VALUE;
            recordStep(now);
        } else if (compound.shellHeat() != 0 || progress != 0) {
            rejectedHeat = Math.addExact(rejectedHeat, compound.shellHeat());
            compound = compound.settle(0, CompoundSteamCycle.COLD);
            clearReservation();
            recordStep(now);
        }
    }

    private boolean canonicalStoredFeed() {
        for (int slot = FUEL; slot <= WATER; ++slot) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (!stack.isEmpty() && !canonical(slot, stack)) return false;
        }
        return true;
    }

    private boolean compoundFuelReady() {
        return !inventory.getStackInSlot(FUEL).isEmpty() && !inventory.getStackInSlot(WATER).isEmpty()
                && chargeOutputsFit(SteamExhaustBatch.Chamber.READY);
    }

    /** Demand is a preview outside the inventory lock. Revalidate body, lease, clock and structure afterwards. */
    private void compoundTick() {
        long now = level.getGameTime();
        long lease = generation;
        var condition = compoundCondition();
        boolean safe = condition == CompoundSteamStructure.Condition.READY;
        boolean expiring = wet() && expired();
        busy = true;
        try {
            if (!safe || expiring) {
                coolCompound(now, true);
                driveStatus = null;
                return;
            }
            if (wet() && workReserve == 0 && lastOutputTick != now) coolCompound(now, false);
            if (!wet() && compound.shellHeat() > 0 && !compound.warm(now)) coolCompound(now, true);
        } finally {
            try { flushChanged(); } finally { busy = false; }
        }
        if (!available() || lease != generation || !compoundEnabled()) return;
        if (wet()) {
            if (availableWork() > 0 && remainingWorkOutput() > 0) {
                // Stamp before external code. A synchronous reload cannot replay this dispatch.
                lastProcessTick = now;
                loadedState = null;
                changed();
                driveStatus = NativePowerNetwork.offer(this, CompoundSteamCycle.RATE, false).status();
            }
            return;
        }
        if (!compoundFuelReady()) return;
        NativePowerNetwork.Result demand;
        checkingLoad = true;
        try { demand = NativePowerNetwork.generatorDemand(this, CompoundSteamCycle.RATE); }
        finally { checkingLoad = false; }
        if (lease != generation || !available() || !compoundEnabled() || wet() || now != level.getGameTime()
                || !compoundFuelReady() || compoundCondition() != CompoundSteamStructure.Condition.READY) return;
        driveStatus = demand.status();
        if (demand.accepted() <= 0) return;
        busy = true;
        try {
            var candidate = canonicalStoredFeed() ? reservedPlan(level.registryAccess()) : null;
            if (candidate == null || SteamCondensateReturn.prepare(candidate.waterRemainder(),
                    SteamEngineProcess.condensate(candidate.internalWater())).isEmpty()) {
                if (progress > 0 || exhaustCharges > 0 && !drainExhaust) {
                    clearReservation();
                    if (exhaustCharges > 0) drainExhaust = true;
                    recordStep(now);
                }
                return;
            }
            recordStep(now);
            if (compound.warm(now) || progress + 1 >= SteamEngineProcess.HEATING_TICKS) {
                commitCharge(candidate, now, true);
            } else {
                if (progress == 0) heatingSnapshot = candidate.snapshot(level.registryAccess());
                ++progress;
            }
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            clearReservation();
            if (exhaustCharges > 0) drainExhaust = true;
            recordStep(now);
        } finally {
            try { flushChanged(); } finally { busy = false; }
        }
    }

    private String compoundFault(CompoundSteamStructure.Condition condition) {
        return "compound_" + condition.name().toLowerCase(java.util.Locale.ROOT);
    }

    private String toggleCompound() {
        long now = level.getGameTime();
        if (compound != null && compound.switched() == now || lastValveTick == now) return "compound_wait";
        if (wet() || progress != 0 || !emptyExhaust() || !inventory.getStackInSlot(CONDENSATE).isEmpty())
            return "compound_clear";
        boolean leaving = compoundEnabled();
        if (!leaving) {
            var condition = compoundCondition();
            if (condition != CompoundSteamStructure.Condition.READY) return compoundFault(condition);
        }
        busy = true;
        try {
            var next = compound == null ? CompoundSteamCycle.open(autoReturn, now) : compound.switchMode(autoReturn, now);
            var previous = compound;
            compound = next;
            if (!leaving && !canonicalStoredFeed()) {
                compound = previous;
                return "compound_feed";
            }
            if (leaving) rejectedHeat = Math.addExact(rejectedHeat, previous.shellHeat());
            autoReturn = !leaving || previous.previousReturn();
            lastValveTick = now;
            driveStatus = null;
            recordStep(now);
            renewItems();
            return leaving ? "compound_off" : "compound_on";
        } finally {
            try { flushChanged(); } finally { busy = false; }
        }
    }

    private String toggleReturnValve() {
        if (compoundEnabled()) return "compound_auto";
        long now = level.getGameTime();
        if (lastValveTick != now) {
            lastValveTick = now;
            autoReturn = !autoReturn;
            loadedState = null;
            changed();
        }
        return autoReturn ? "auto_on" : "auto_off";
    }

    private String returnCondensate() {
        ItemStack output = inventory.getStackInSlot(CONDENSATE);
        if (output.isEmpty()) return status();
        if (progress != 0) return "return_blocked";
        ItemStack merged = SteamCondensateReturn.prepare(inventory.getStackInSlot(WATER), output);
        if (merged.isEmpty()) return "return_blocked";
        busy = true;
        try {
            inventory.setStackInSlot(WATER, merged);
            inventory.setStackInSlot(CONDENSATE, ItemStack.EMPTY);
            loadedState = null;
        } finally {
            try { flushChanged(); }
            finally { busy = false; }
        }
        return emptyExhaust() ? "returned" : "returned_collect";
    }

    private String status() {
        if (quarantine != null || futureClock()) return "quarantined";
        if (!structure().formed()) return "needs_structure";
        if (compoundEnabled()) {
            var condition = compoundCondition();
            if (condition != CompoundSteamStructure.Condition.READY) return compoundFault(condition);
            if (!wet() && compoundFuelReady() && driveStatus != null && driveStatus != NativePowerNetwork.Status.READY)
                return driveStatus == NativePowerNetwork.Status.WRONG_DIRECTION ? "alignment"
                        : driveStatus == NativePowerNetwork.Status.TOO_LONG ? "shaft_length" : "no_load";
        }
        if (!internalWater.amountsMicrograms().isEmpty()) {
            if (!condensateFits()) return "output_blocked";
            if (workReserve == 0 || expired()) return "condensing";
            if (driveStatus == NativePowerNetwork.Status.WRONG_DIRECTION) return "alignment";
            if (driveStatus == NativePowerNetwork.Status.TOO_LONG) return "shaft_length";
            if (driveStatus == NativePowerNetwork.Status.NO_TARGET || driveStatus == NativePowerNetwork.Status.UNLOADED
                    || driveStatus == NativePowerNetwork.Status.STOPPED || driveStatus == NativePowerNetwork.Status.OUTPUT_FULL
                    || driveStatus == NativePowerNetwork.Status.INVALID_DATA) return "no_load";
            if (driveStatus == NativePowerNetwork.Status.WAITING_WORK && (lastOutputTick < chargeBornTick
                    || level.getGameTime() - lastOutputTick > 4)) return "no_load";
            return "charged";
        }
        ItemStack output = inventory.getStackInSlot(CONDENSATE);
        if (!output.isEmpty()) return SteamCondensateReturn.prepare(inventory.getStackInSlot(WATER), output).isEmpty()
                ? "return_blocked" : "return_ready";
        SteamExhaustBatch.Chamber chamber = SteamExhaustBatch.inspect(level, worldPosition);
        if (chamber == SteamExhaustBatch.Chamber.BLOCKED) return "chamber_blocked";
        if (!chargeOutputsFit(chamber)) return "collect_outputs";
        if (level.hasNeighborSignal(worldPosition)) return "stopped";
        if (inventory.getStackInSlot(FUEL).isEmpty()) return "need_fuel";
        if (inventory.getStackInSlot(WATER).isEmpty()) return "need_water";
        if (progress > 0) return "heating";
        return plan() == null ? "insufficient" : "idle";
    }

    public void interact(Player player, ItemStack held) {
        if (level == null || level.isClientSide || player.level() != level || !player.isAlive() || player.isSpectator()
                || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        String feedback = null;
        if (available() && !checkingLoad) {
            if (held.is(Items.TRIPWIRE_HOOK) && player.isShiftKeyDown()) {
                feedback = toggleCompound();
            } else if (held.is(Items.LEVER)) {
                feedback = player.isShiftKeyDown() ? toggleReturnValve() : returnCondensate();
            } else if (held.isEmpty()) {
                int first = player.isShiftKeyDown() ? FUEL : FLUE;
                ItemStack[] collected = new ItemStack[SLOTS];
                busy = true;
                try {
                    if (first == FUEL) { progress = 0; heatingSnapshot = new CompoundTag(); }
                    for (int slot = first; slot < SLOTS; slot++) collected[slot] = inventory.extractItem(slot, 1, false);
                    finishExtraction();
                } finally {
                    try { flushChanged(); }
                    finally { busy = false; }
                }
                for (int slot = first; slot < SLOTS; slot++) {
                    ItemStack stack = collected[slot];
                    if (!stack.isEmpty() && !player.addItem(stack) && !stack.isEmpty()) player.drop(stack, false);
                }
            } else {
                for (int slot = FUEL; slot <= WATER && !held.isEmpty(); slot++) {
                    ItemStack remainder = items.insertItem(slot, held.copy(), false);
                    held.shrink(held.getCount() - remainder.getCount());
                }
            }
        }
        String status = feedback == null ? status() : feedback;
        if (compoundEnabled() && !quarantined() && !futureClock()) {
            player.displayClientMessage(Component.translatable("message.astratech.steam_engine.compound_status",
                    Component.translatable("message.astratech.steam_engine." + status),
                    compoundPressureKPa(), workReserve, exhaustCharges, EXHAUST_LIMIT), true);
            return;
        }
        boolean showAuto = autoReturn && !status.equals("auto_on");
        if (showAuto && (exhaustCharges > 0 || exhaustHood())) {
            player.displayClientMessage(Component.translatableWithFallback("message.astratech.steam_engine.batch_status",
                    "Auto · %s · Heat %s/%s · Strokes %s · Batch %s/%s",
                    Component.translatable("message.astratech.steam_engine." + status), progress,
                    SteamEngineProcess.HEATING_TICKS, workReserve, exhaustCharges, EXHAUST_LIMIT), true);
            return;
        }
        player.displayClientMessage(Component.translatableWithFallback("message.astratech.steam_engine."
                + (showAuto ? "auto_status" : "status"),
                "%s | %s/%s heating ticks | %s shaft work", Component.translatable("message.astratech.steam_engine." + status),
                progress, SteamEngineProcess.HEATING_TICKS, workReserve), true);
    }

    public void recoverOnRemoval() {
        if (busy || !installed()) return;
        checkClock();
        busy = true;
        try {
            if (compoundEnabled()) coolCompound(level.getGameTime(), true);
            ItemStack body = new ItemStack(LowPressureSteamEngineContent.ENGINE_ITEM.get());
            saveToItem(body);
            released = true;
            generation++;
            invalidateCapabilities(worldPosition);
            clearState();
            Block.popResource(level, worldPosition, body);
            dirty = true;
        } finally {
            try { flushChanged(); }
            finally { busy = false; }
        }
    }

    @Override public void setRemoved() { generation++; super.setRemoved(); }
    @Override public void onChunkUnloaded() {
        unloaded = true;
        generation++;
        super.onChunkUnloaded();
    }
    @Override public void onLoad() {
        super.onLoad();
        if (unloaded) { unloaded = false; renewItems(); }
        checkClock();
    }

    private void checkClock() {
        if (quarantine == null && installed() && futureClock()) {
            Tag raw = loadedState == null ? state(level.registryAccess()) : loadedState;
            quarantine(raw);
        }
    }
    private void quarantine(Tag raw) {
        quarantine = raw.copy();
        boolean oldBusy = busy;
        busy = true;
        try {
            clearState();
            generation++;
            if (level != null) invalidateCapabilities(worldPosition);
            dirty = true;
            flushChanged();
        } finally { busy = oldBusy; }
    }

    private CompoundTag state(RegistryAccess registries) {
        CompoundTag state = new CompoundTag();
        state.putInt("Version", compound == null ? 1 : 2);
        if (compound != null) state.put(COMPOUND, compound.save(wet(), workReserve));
        state.put("Inventory", inventory.serializeNBT());
        state.putInt("Progress", progress);
        state.put("HeatingSnapshot", heatingSnapshot.copy());
        state.putLong("LastProcessTick", lastProcessTick);
        state.putLong("LastOutputTick", lastOutputTick);
        state.putLong("ChargeBornTick", chargeBornTick);
        // Keep untouched engines byte-compatible with the manual-only format.
        if (lastValveTick != Long.MIN_VALUE) {
            CompoundTag valve = new CompoundTag();
            valve.putBoolean("Enabled", autoReturn);
            valve.putLong("LastToggle", lastValveTick);
            state.put(RETURN_VALVE, valve);
        }
        if (exhaustCharges > 0) {
            CompoundTag exhaust = new CompoundTag();
            exhaust.putInt("Charges", exhaustCharges);
            exhaust.putBoolean("Drain", drainExhaust);
            state.put(EXHAUST, exhaust);
        }
        state.putInt("WorkReserve", workReserve);
        state.put("InternalWater", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, internalWater).result().orElseThrow());
        state.put("ImportedAir", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, importedAir).result().orElseThrow());
        state.putLong("ChemicalHeat", chemicalHeat);
        state.putLong("ShaftEnergy", shaftEnergy);
        state.putLong("RejectedHeat", rejectedHeat);
        return state;
    }
    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        tag.put(STATE_KEY, quarantine == null ? state(registries) : quarantine.copy());
    }

    private void clearState() {
        driveStatus = null;
        compound = null;
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        progress = workReserve = 0;
        lastProcessTick = lastOutputTick = chargeBornTick = Long.MIN_VALUE;
        lastValveTick = Long.MIN_VALUE;
        autoReturn = false;
        exhaustCharges = 0;
        drainExhaust = false;
        chemicalHeat = shaftEnergy = rejectedHeat = 0;
        internalWater = importedAir = MaterialLedger.EMPTY;
        heatingSnapshot = new CompoundTag();
        loadedState = null;
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        busy = true;
        released = false;
        quarantine = null;
        clearState();
        Tag raw = tag.get(STATE_KEY);
        loadedState = raw == null ? null : raw.copy();
        try {
            if (raw == null) return;
            if (!(raw instanceof CompoundTag state) || !state.getAllKeys().containsAll(FIELDS)
                    || state.getAllKeys().size() != FIELDS.size() + (state.contains(RETURN_VALVE) ? 1 : 0)
                            + (state.contains(EXHAUST) ? 1 : 0) + (state.contains(COMPOUND) ? 1 : 0)
                    || !state.contains("Version", Tag.TAG_INT) || state.getInt("Version") != (state.contains(COMPOUND) ? 2 : 1)
                    || !state.contains("Inventory", Tag.TAG_COMPOUND) || !state.contains("HeatingSnapshot", Tag.TAG_COMPOUND)
                    || !state.contains("Progress", Tag.TAG_INT) || !state.contains("WorkReserve", Tag.TAG_INT)) {
                throw new IllegalArgumentException("Invalid steam-engine envelope");
            }
            for (String field : Set.of("LastProcessTick", "LastOutputTick", "ChargeBornTick", "ChemicalHeat", "ShaftEnergy", "RejectedHeat")) {
                if (!state.contains(field, Tag.TAG_LONG)) throw new IllegalArgumentException("Invalid steam clock/heat type");
            }
            if (state.contains(EXHAUST)) {
                CompoundTag exhaust = state.getCompound(EXHAUST);
                exhaustCharges = exhaust.getInt("Charges");
                drainExhaust = exhaust.getBoolean("Drain");
                if (!state.contains(RETURN_VALVE) || !exhaust.contains("Charges", Tag.TAG_INT)
                        || !exhaust.contains("Drain", Tag.TAG_BYTE) || exhaustCharges < 1
                        || exhaustCharges > EXHAUST_LIMIT) {
                    throw new IllegalArgumentException("Invalid steam collector state");
                }
            }
            if (state.contains(COMPOUND)) compound = CompoundSteamCycle.read(state.getCompound(COMPOUND));
            decodeInventory(state.getCompound("Inventory"), registries);
            progress = state.getInt("Progress");
            workReserve = state.getInt("WorkReserve");
            lastProcessTick = state.getLong("LastProcessTick");
            lastOutputTick = state.getLong("LastOutputTick");
            chargeBornTick = state.getLong("ChargeBornTick");
            if (state.contains(RETURN_VALVE)) {
                CompoundTag valve = state.getCompound(RETURN_VALVE);
                lastValveTick = valve.getLong("LastToggle");
                autoReturn = valve.getBoolean("Enabled");
                if (lastValveTick < 0 || !valve.contains("LastToggle", Tag.TAG_LONG) || !valve.contains("Enabled", Tag.TAG_BYTE)) {
                    throw new IllegalArgumentException("Invalid condensate return valve");
                }
            }
            chemicalHeat = state.getLong("ChemicalHeat");
            shaftEnergy = state.getLong("ShaftEnergy");
            rejectedHeat = state.getLong("RejectedHeat");
            internalWater = decodeLedger(state.get("InternalWater"));
            importedAir = decodeLedger(state.get("ImportedAir"));
            heatingSnapshot = state.getCompound("HeatingSnapshot").copy();
            validateState(registries);
            if (!state(registries).equals(state)) throw new IllegalArgumentException("Noncanonical steam-engine state");
            if (progress > 0) heatingSnapshot = reservedPlan(registries).snapshot(registries);
        } catch (RuntimeException invalid) {
            quarantine = raw == null ? tag.copy() : raw.copy();
            clearState();
        } finally {
            renewItems();
            dirty = false;
            busy = false;
        }
    }

    private static MaterialLedger decodeLedger(Tag raw) {
        if (raw == null) throw new IllegalArgumentException("Missing steam ledger");
        MaterialLedger ledger = MaterialLedger.CODEC.parse(NbtOps.INSTANCE, raw).result().orElseThrow();
        if (!MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, ledger).result().orElseThrow().equals(raw)) {
            throw new IllegalArgumentException("Noncanonical steam ledger");
        }
        return ledger;
    }

    private void decodeInventory(CompoundTag stored, RegistryAccess registries) {
        if (!stored.getAllKeys().equals(Set.of("Size", "Items")) || !stored.contains("Size", Tag.TAG_INT)
                || stored.getInt("Size") != SLOTS || !(stored.get("Items") instanceof ListTag entries)
                || entries.getElementType() != Tag.TAG_END && entries.getElementType() != Tag.TAG_COMPOUND
                || entries.size() > SLOTS) throw new IllegalArgumentException("Invalid steam inventory");
        ItemStack[] decoded = new ItemStack[SLOTS];
        Arrays.fill(decoded, ItemStack.EMPTY);
        for (int index = 0; index < entries.size(); index++) {
            CompoundTag entry = entries.getCompound(index);
            int slot = entry.getInt("Slot");
            if (!entry.contains("Slot", Tag.TAG_INT) || slot < 0 || slot >= SLOTS || !decoded[slot].isEmpty()) {
                throw new IllegalArgumentException("Duplicate or invalid steam inventory slot");
            }
            ItemStack stack = ItemStack.of(entry);
            if (stack.getCount() != 1 || !switch (slot) {
                case FUEL -> SteamEngineProcess.acceptsFuel(stack);
                case WATER -> SteamEngineProcess.acceptsWater(stack);
                case FLUE -> SteamExhaustBatch.validFlue(stack, exhaustCharges);
                case ASH -> SteamExhaustBatch.validAsh(stack, exhaustCharges);
                case CONDENSATE -> SteamEngineProcess.isCondensate(stack);
                default -> false;
            }) throw new IllegalArgumentException("Noncanonical steam inventory item");
            decoded[slot] = stack;
        }
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, decoded[slot]);
        if (!inventory.serializeNBT().equals(stored)) throw new IllegalArgumentException("Unknown steam item payload");
    }

    private void validateState(RegistryAccess registries) {
        if (progress < 0 || progress >= SteamEngineProcess.HEATING_TICKS || workReserve < 0
                || workReserve > (compoundEnabled() ? CompoundSteamCycle.STROKES : SteamEngineProcess.WORK_PER_CHARGE)
                || chemicalHeat < 0 || shaftEnergy < 0 || rejectedHeat < 0
                || !validTick(lastProcessTick) || !validTick(lastOutputTick) || !validTick(chargeBornTick)
                || futureClock() || !SteamEngineProcess.validateCharge(internalWater, compoundEnabled() ? 0 : workReserve)
                || !internalWater.amountsMicrograms().isEmpty() && (chargeBornTick == Long.MIN_VALUE || progress != 0)
                || internalWater.amountsMicrograms().isEmpty() && (workReserve != 0 || chargeBornTick != Long.MIN_VALUE)
                || progress == 0 != heatingSnapshot.isEmpty()
                || lastOutputTick != Long.MIN_VALUE && shaftEnergy == 0
                || shaftEnergy > 0 && lastOutputTick == Long.MIN_VALUE
                || chargeBornTick != Long.MIN_VALUE && lastProcessTick < chargeBornTick) {
            throw new IllegalArgumentException("Invalid steam work/clock/water contract");
        }
        long chargeHeat = Math.multiplyExact((long) SteamEngineProcess.WORK_PER_CHARGE, SteamEngineProcess.CHEMICAL_HEAT_PER_WORK_MJ);
        long paidCharges = chemicalHeat / chargeHeat;
        if (exhaustCharges > 0 && (exhaustCharges > paidCharges || emptyExhaust()
                || !inventory.getStackInSlot(CONDENSATE).isEmpty() && !drainExhaust
                || drainExhaust && !internalWater.amountsMicrograms().isEmpty()
                || exhaustCharges == EXHAUST_LIMIT && progress > 0)) {
            throw new IllegalArgumentException("Steam collector does not match paid output");
        }
        long paidWork = Math.multiplyExact(paidCharges, SteamEngineProcess.WORK_PER_CHARGE);
        long acceptedWork = shaftEnergy / SteamEngineProcess.SHAFT_PER_WORK_MJ;
        long residual = compound == null ? 0 : compound.validate(paidCharges, acceptedWork, workReserve, wet(), progress,
                chargeBornTick, lastProcessTick, lastOutputTick, lastValveTick, autoReturn);
        if (compoundEnabled()) {
            if (!emptyExhaust() && exhaustCharges == 0 || wet() && !inventory.getStackInSlot(CONDENSATE).isEmpty()
                    || !canonicalStoredFeed()) throw new IllegalArgumentException("Invalid compound feed or receiver");
        } else residual = Math.addExact(residual, Math.multiplyExact((long) workReserve, SteamEngineProcess.STEAM_HEAT_PER_WORK_MJ));
        if (chemicalHeat % chargeHeat != 0 || shaftEnergy % SteamEngineProcess.SHAFT_PER_WORK_MJ != 0
                || compound == null && Math.addExact(acceptedWork, workReserve) > paidWork
                || !internalWater.amountsMicrograms().isEmpty() && paidCharges == 0
                || chemicalHeat != Math.addExact(Math.addExact(shaftEnergy, rejectedHeat), residual)
                || !importedAir.equals(SteamEngineProcess.importedAirPerCharge().times(paidCharges))) {
            throw new IllegalArgumentException("Steam heat or imported air does not reconstruct paid charges");
        }
        if (progress > 0 && (lastProcessTick == Long.MIN_VALUE || reservedPlan(registries) == null)) {
            throw new IllegalArgumentException("Steam heating reservation changed");
        }
    }
    private static boolean validTick(long tick) { return tick == Long.MIN_VALUE || tick >= 0; }
}
