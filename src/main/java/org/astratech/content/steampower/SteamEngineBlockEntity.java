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

/** Finite closed steam charges: burning imports air once; accepted shaft strokes never consume water. */
public final class SteamEngineBlockEntity extends BlockEntity implements MechanicalWorkSource {
    public static final String STATE_KEY = "SteamEngineState";
    public static final int FUEL = 0;
    public static final int WATER = 1;
    public static final int FLUE = 2;
    public static final int ASH = 3;
    public static final int CONDENSATE = 4;
    public static final int SLOTS = 5;
    private static final Set<String> FIELDS = Set.of("Version", "Inventory", "Progress", "HeatingSnapshot",
            "LastProcessTick", "LastOutputTick", "ChargeBornTick", "WorkReserve", "InternalWater", "ImportedAir",
            "ChemicalHeat", "ShaftEnergy", "RejectedHeat");

    private int progress;
    private int workReserve;
    private long lastProcessTick = Long.MIN_VALUE;
    private long lastOutputTick = Long.MIN_VALUE;
    private long chargeBornTick = Long.MIN_VALUE;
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
    @Override public Direction facing() { return getBlockState().getValue(SteamEngineBlock.FACING); }

    private static void checkSlot(int slot) {
        if (slot < 0 || slot >= SLOTS) throw new IndexOutOfBoundsException(slot);
    }

    private void renewItems() {
        final long lease = ++generation;
        items = new IItemHandler() {
            private boolean live() { return lease == generation && available(); }
            @Override public int getSlots() { return SLOTS; }
            @Override public ItemStack getStackInSlot(int slot) {
                checkSlot(slot); return live() ? inventory.getStackInSlot(slot).copy() : ItemStack.EMPTY;
            }
            @Override public int getSlotLimit(int slot) { checkSlot(slot); return 1; }
            @Override public boolean isItemValid(int slot, ItemStack stack) {
                checkSlot(slot); return live() && inventory.isItemValid(slot, stack);
            }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                checkSlot(slot);
                return live() && slot < FLUE ? inventory.insertItem(slot, stack, simulate) : stack;
            }
            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
                checkSlot(slot);
                if (!live() || amount < 1) return ItemStack.EMPTY;
                // Feed can be recovered explicitly by hand; automation only removes complete outputs.
                return slot >= FLUE ? inventory.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
            }
        };
        if (level != null) invalidateCapabilities(worldPosition);
    }

    private boolean installed() {
        return !released && !isRemoved() && level instanceof ServerLevel server && server.getServer().isSameThread()
                && getBlockState().is(LowPressureSteamEngineContent.ENGINE.get())
                && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this;
    }
    private boolean futureClock() {
        return level != null && (lastProcessTick > level.getGameTime() || lastOutputTick > level.getGameTime()
                || chargeBornTick > level.getGameTime());
    }
    private boolean available() { return installed() && !busy && quarantine == null && !futureClock(); }
    @Override public boolean operational() { return available(); }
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
        return workReserve;
    }
    @Override public int remainingWorkOutput() {
        return operational() && lastOutputTick != level.getGameTime() ? 1 : 0;
    }

    /** Accepted work is debited before dirty/rotation callbacks; returning condensate is a later atomic operation. */
    @Override public void commitWorkOutput(int accepted) {
        if (accepted != 1 || !operational() || workReserve < 1 || expired() || level.getGameTime() <= chargeBornTick
                || lastOutputTick == level.getGameTime()) return;
        busy = true;
        try {
            long nextShaft = Math.addExact(shaftEnergy, SteamEngineProcess.SHAFT_PER_WORK_MJ);
            long nextRejected = Math.addExact(rejectedHeat, SteamEngineProcess.CONDENSER_REJECT_PER_WORK_MJ);
            workReserve--;
            shaftEnergy = nextShaft;
            rejectedHeat = nextRejected;
            lastOutputTick = level.getGameTime();
            loadedState = null;
            dirty = true;
            // Source and heat accounting is complete before motion or comparator observers can inspect it.
            flushChanged();
            BlockState state = getBlockState();
            level.setBlock(worldPosition, state.setValue(SteamEngineBlock.ROTATION,
                    (state.getValue(SteamEngineBlock.ROTATION) + 1) % 4), Block.UPDATE_CLIENTS);
        } finally {
            busy = false;
        }
    }

    private SteamEngineProcess.Plan plan() {
        return SteamEngineProcess.prepare(inventory.getStackInSlot(FUEL), inventory.getStackInSlot(WATER));
    }
    private boolean chargeOutputsFit(SteamEngineProcess.Plan plan) {
        return inventory.getStackInSlot(FLUE).isEmpty() && inventory.getStackInSlot(ASH).isEmpty()
                && inventory.getStackInSlot(CONDENSATE).isEmpty();
    }

    /** One live heating step/charge/condensation action per tick; no offline burn or work catch-up. */
    public void processTick() {
        if (busy || !installed()) return;
        checkClock();
        if (!available() || lastProcessTick == level.getGameTime()) return;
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
                    inventory.setStackInSlot(CONDENSATE, SteamEngineProcess.condensate(internalWater));
                    internalWater = MaterialLedger.EMPTY;
                    chargeBornTick = Long.MIN_VALUE;
                    lastProcessTick = now;
                    loadedState = null;
                    dirty = true;
                }
            } else {
                SteamEngineProcess.Plan candidate;
                try { candidate = plan(); }
                catch (IllegalArgumentException | ArithmeticException missingFeed) { candidate = null; }
                if (candidate == null) {
                    if (progress > 0) {
                        progress = 0;
                        heatingSnapshot = new CompoundTag();
                        lastProcessTick = now;
                        loadedState = null;
                        dirty = true;
                    }
                } else {
                    CompoundTag snapshot = candidate.snapshot(level.registryAccess());
                    if (progress > 0 && !heatingSnapshot.equals(snapshot)) {
                        progress = 0;
                        heatingSnapshot = new CompoundTag();
                        lastProcessTick = now;
                        loadedState = null;
                        dirty = true;
                    } else if (chargeOutputsFit(candidate)) {
                        if (progress == 0) heatingSnapshot = snapshot;
                        lastProcessTick = now;
                        loadedState = null;
                        dirty = true;
                        if (progress + 1 >= SteamEngineProcess.HEATING_TICKS) {
                            try { commitCharge(candidate, now); }
                            catch (IllegalArgumentException | ArithmeticException invalidCharge) {
                                // No inventory write occurs before all fallible heat/ledger calculations finish.
                                progress = 0;
                                heatingSnapshot = new CompoundTag();
                            }
                        } else progress++;
                    }
                }
            }
        } finally {
            try { flushChanged(); }
            finally { busy = false; }
        }
        if (availableWork() > 0) NativePowerNetwork.offer(this, 1, false);
    }

    private void commitCharge(SteamEngineProcess.Plan plan, long now) {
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
        inventory.setStackInSlot(FUEL, fuelTail);
        inventory.setStackInSlot(WATER, waterTail);
        inventory.setStackInSlot(FLUE, flue);
        inventory.setStackInSlot(ASH, ash);
        internalWater = chargeWater;
        importedAir = nextAir;
        chemicalHeat = nextChemical;
        rejectedHeat = nextRejected;
        workReserve = SteamEngineProcess.WORK_PER_CHARGE;
        chargeBornTick = now;
        progress = 0;
        heatingSnapshot = new CompoundTag();
    }

    public void interact(Player player, ItemStack held) {
        if (level == null || level.isClientSide || player.level() != level || !player.isAlive() || player.isSpectator()
                || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        if (available()) {
            if (held.isEmpty()) {
                int first = player.isShiftKeyDown() ? FUEL : FLUE;
                if (first == FUEL) { progress = 0; heatingSnapshot = new CompoundTag(); }
                for (int slot = first; slot < SLOTS; slot++) {
                    ItemStack stack = inventory.extractItem(slot, 1, false);
                    if (!stack.isEmpty() && !player.addItem(stack) && !stack.isEmpty()) player.drop(stack, false);
                }
            } else {
                for (int slot = FUEL; slot <= WATER && !held.isEmpty(); slot++) {
                    ItemStack remainder = items.insertItem(slot, held.copy(), false);
                    held.shrink(held.getCount() - remainder.getCount());
                }
            }
        }
        String status = quarantine != null ? "quarantined" : !internalWater.amountsMicrograms().isEmpty()
                ? workReserve == 0 || expired() ? "condensing" : condensateFits() ? "charged" : "output_blocked"
                : progress > 0 ? "heating" : "idle";
        player.displayClientMessage(Component.translatableWithFallback("message.astratech.steam_engine.status",
                "%s | %s/%s heating ticks | %s shaft work", Component.translatable("message.astratech.steam_engine." + status),
                progress, SteamEngineProcess.HEATING_TICKS, workReserve), true);
    }

    public void recoverOnRemoval() {
        if (busy || !installed()) return;
        checkClock();
        busy = true;
        try {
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
    @Override public void onLoad() { super.onLoad(); checkClock(); }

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
        state.putInt("Version", 1);
        state.put("Inventory", inventory.serializeNBT());
        state.putInt("Progress", progress);
        state.put("HeatingSnapshot", heatingSnapshot.copy());
        state.putLong("LastProcessTick", lastProcessTick);
        state.putLong("LastOutputTick", lastOutputTick);
        state.putLong("ChargeBornTick", chargeBornTick);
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
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        progress = workReserve = 0;
        lastProcessTick = lastOutputTick = chargeBornTick = Long.MIN_VALUE;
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
            if (!(raw instanceof CompoundTag state) || !state.getAllKeys().equals(FIELDS)
                    || !state.contains("Version", Tag.TAG_INT) || state.getInt("Version") != 1
                    || !state.contains("Inventory", Tag.TAG_COMPOUND) || !state.contains("HeatingSnapshot", Tag.TAG_COMPOUND)
                    || !state.contains("Progress", Tag.TAG_INT) || !state.contains("WorkReserve", Tag.TAG_INT)) {
                throw new IllegalArgumentException("Invalid steam-engine envelope");
            }
            for (String field : Set.of("LastProcessTick", "LastOutputTick", "ChargeBornTick", "ChemicalHeat", "ShaftEnergy", "RejectedHeat")) {
                if (!state.contains(field, Tag.TAG_LONG)) throw new IllegalArgumentException("Invalid steam clock/heat type");
            }
            decodeInventory(state.getCompound("Inventory"), registries);
            progress = state.getInt("Progress");
            workReserve = state.getInt("WorkReserve");
            lastProcessTick = state.getLong("LastProcessTick");
            lastOutputTick = state.getLong("LastOutputTick");
            chargeBornTick = state.getLong("ChargeBornTick");
            chemicalHeat = state.getLong("ChemicalHeat");
            shaftEnergy = state.getLong("ShaftEnergy");
            rejectedHeat = state.getLong("RejectedHeat");
            internalWater = decodeLedger(state.get("InternalWater"));
            importedAir = decodeLedger(state.get("ImportedAir"));
            heatingSnapshot = state.getCompound("HeatingSnapshot").copy();
            validateState(registries);
            if (!state(registries).equals(state)) throw new IllegalArgumentException("Noncanonical steam-engine state");
            if (progress > 0) heatingSnapshot = plan().snapshot(registries);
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
                case FLUE -> SteamEngineProcess.isFlue(stack);
                case ASH -> SteamEngineProcess.isAsh(stack);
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
                || workReserve > SteamEngineProcess.WORK_PER_CHARGE || chemicalHeat < 0 || shaftEnergy < 0 || rejectedHeat < 0
                || !validTick(lastProcessTick) || !validTick(lastOutputTick) || !validTick(chargeBornTick)
                || futureClock() || !SteamEngineProcess.validateCharge(internalWater, workReserve)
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
        long paidWork = Math.multiplyExact(paidCharges, SteamEngineProcess.WORK_PER_CHARGE);
        long acceptedWork = shaftEnergy / SteamEngineProcess.SHAFT_PER_WORK_MJ;
        if (chemicalHeat % chargeHeat != 0 || shaftEnergy % SteamEngineProcess.SHAFT_PER_WORK_MJ != 0
                || Math.addExact(acceptedWork, workReserve) > paidWork
                || !internalWater.amountsMicrograms().isEmpty() && paidCharges == 0
                || chemicalHeat != Math.addExact(Math.addExact(shaftEnergy, rejectedHeat),
                        Math.multiplyExact((long) workReserve, SteamEngineProcess.STEAM_HEAT_PER_WORK_MJ))
                || !importedAir.equals(SteamEngineProcess.importedAirPerCharge().times(paidCharges))) {
            throw new IllegalArgumentException("Steam heat or imported air does not reconstruct paid charges");
        }
        if (progress > 0 && (lastProcessTick == Long.MIN_VALUE
                || !org.astratech.material.MaterialForms.matchesReservation(heatingSnapshot, plan().snapshot(registries)))) {
            throw new IllegalArgumentException("Steam heating reservation changed");
        }
    }
    private static boolean validTick(long tick) { return tick == Long.MIN_VALUE || tick >= 0; }
}
