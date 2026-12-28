package org.astratech.content.electrochemistry.solar;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLedger;

/** One pinned ambient batch; only actual clear loaded daylight pays its finite evaporation heat. */
public final class SolarCrystallizationBlockEntity extends BlockEntity {
    public static final String STATE_KEY = "SolarCrystallizationState";
    public static final int INPUT = 0, CRYSTALS = 1, MOTHER_LIQUOR = 2, SLOTS = 3;
    private static final Set<String> FIELDS = Set.of("Version", "Inventory", "Progress", "InputSnapshot",
            "Definition", "LastProcessTick");
    public enum Result { IDLE, NEEDS_SUN, OUTPUT_BLOCKED, EMISSION_BLOCKED, PROGRESSED, COMPLETED,
        INVALID_INPUT, QUARANTINED }

    private int progress;
    private long lastProcessTick = Long.MIN_VALUE;
    private CompoundTag inputSnapshot = new CompoundTag();
    private CompoundTag definition = new CompoundTag();
    private SolarCrystallizationProcess.Plan activePlan;
    private Tag quarantine;
    private Tag loadedState;
    private boolean released, busy, dirty;
    private long generation;
    private Result result = Result.IDLE;
    private IItemHandler items;
    private final ItemStackHandler inventory = new ItemStackHandler(SLOTS) {
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return slot == INPUT && SolarCrystallizationProcess.accepts(stack);
        }
        @Override public int getSlotLimit(int slot) { return 1; }
        @Override protected void onContentsChanged(int slot) { changed(); }
    };

    public SolarCrystallizationBlockEntity(BlockPos pos, BlockState state) {
        super(SolarCrystallizationContent.ENTITY.get(), pos, state);
        renewItems();
    }
    public IItemHandler items() { return items; }
    public int progress() { return progress; }
    public long absorbedHeatMilliJoules() {
        return Math.multiplyExact((long) progress, SolarCrystallizationProcess.HEAT_PER_TICK_MILLIJOULES);
    }
    public Result result() { return quarantined() ? Result.QUARANTINED : result; }
    public boolean quarantined() { return quarantine != null; }

    private static void checkSlot(int slot) {
        if (slot < 0 || slot >= SLOTS) throw new IndexOutOfBoundsException(slot);
    }
    private boolean installed() {
        return !released && !isRemoved() && level instanceof ServerLevel server && server.getServer().isSameThread()
                && getBlockState().is(SolarCrystallizationContent.TRAY.get())
                && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this;
    }
    private boolean futureClock() { return level != null && lastProcessTick > level.getGameTime(); }
    private boolean available() { return installed() && !busy && quarantine == null && !futureClock(); }
    private boolean effectiveSun(ServerLevel server) {
        return server.dimensionType().hasSkyLight() && !server.dimensionType().hasCeiling()
                && server.isDay() && !server.isRaining() && !server.isThundering()
                && server.canSeeSky(worldPosition.above())
                && server.getHeight(Heightmap.Types.WORLD_SURFACE, worldPosition.getX(), worldPosition.getZ())
                <= worldPosition.above().getY();
    }
    private void changed() {
        loadedState = null;
        if (busy) dirty = true;
        else super.setChanged();
    }
    private void flushChanged() {
        if (dirty) { dirty = false; super.setChanged(); }
    }
    private void renewItems() {
        final long lease = ++generation;
        items = new IItemHandler() {
            private boolean live() { return lease == generation && available(); }
            @Override public int getSlots() { return SLOTS; }
            @Override public int getSlotLimit(int slot) { checkSlot(slot); return 1; }
            @Override public ItemStack getStackInSlot(int slot) {
                checkSlot(slot); return live() ? inventory.getStackInSlot(slot).copy() : ItemStack.EMPTY;
            }
            @Override public boolean isItemValid(int slot, ItemStack stack) {
                checkSlot(slot); return live() && progress == 0 && inventory.isItemValid(slot, stack);
            }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                checkSlot(slot);
                return live() && slot == INPUT && progress == 0 ? inventory.insertItem(slot, stack, simulate) : stack;
            }
            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
                checkSlot(slot);
                return live() && amount > 0 && (slot != INPUT || progress == 0)
                        ? inventory.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
            }
        };
        if (level != null) invalidateCapabilities(worldPosition);
    }

    private SolarCrystallizationProcess.Plan plan() { return SolarCrystallizationProcess.plan(inventory.getStackInSlot(INPUT)); }
    private boolean outputsFit() {
        // Exact packets have max count one; an occupied output cannot hold a second actual batch.
        return inventory.getStackInSlot(CRYSTALS).isEmpty() && inventory.getStackInSlot(MOTHER_LIQUOR).isEmpty();
    }
    private boolean pinned(SolarCrystallizationProcess.Plan plan, RegistryAccess registries) {
        return inputSnapshot.equals(plan.snapshot(registries)) && definition.equals(plan.definition());
    }

    /** Full output and dimension-ledger capacity are preflighted before each one-tick heat payment. */
    public void processTick() {
        if (busy || !installed()) return;
        checkClock();
        if (!available() || lastProcessTick == level.getGameTime()) return;
        ServerLevel server = (ServerLevel) level;
        busy = true;
        try {
            SolarCrystallizationProcess.Plan plan;
            // The private input is immutable throughout paid work. Rebuild only at first payment or strict load.
            try { plan = progress > 0 ? activePlan : plan(); }
            catch (IllegalArgumentException | ArithmeticException invalid) { plan = null; }
            if (plan == null) {
                if (progress > 0) quarantine(state(server.registryAccess()));
                else result = inventory.getStackInSlot(INPUT).isEmpty() ? Result.IDLE : Result.INVALID_INPUT;
                return;
            }
            if (!outputsFit()) { result = Result.OUTPUT_BLOCKED; return; }
            var ledger = SolarEvaporationLedger.get(server);
            if (ledger.quarantined()) { result = Result.EMISSION_BLOCKED; return; }
            // Preparing only calculates immutable next values; no vapor/heat exists in SavedData before commit.
            var receipt = ledger.prepare(plan.emittedWater(), SolarCrystallizationProcess.HEAT_MILLIJOULES);
            if (!receipt.ready()) { result = Result.EMISSION_BLOCKED; return; }
            if (!effectiveSun(server)) { result = Result.NEEDS_SUN; return; }
            if (progress < SolarCrystallizationProcess.WORK_TICKS) {
                if (progress == 0) {
                    inputSnapshot = plan.snapshot(server.registryAccess());
                    definition = plan.definition();
                    activePlan = plan;
                }
                progress++;
                result = Result.PROGRESSED;
            } else {
                // Copy all products before the last preflight. From here assignments have no external callbacks.
                ItemStack tail = plan.remainder(), crystals = plan.crystals(), mother = plan.motherLiquor();
                if (!receipt.ready()) { result = Result.EMISSION_BLOCKED; return; }
                receipt.commit();
                inventory.setStackInSlot(INPUT, tail);
                inventory.setStackInSlot(CRYSTALS, crystals);
                inventory.setStackInSlot(MOTHER_LIQUOR, mother);
                progress = 0;
                inputSnapshot = new CompoundTag();
                definition = new CompoundTag();
                activePlan = null;
                result = Result.COMPLETED;
            }
            lastProcessTick = server.getGameTime();
            loadedState = null;
            dirty = true;
        } catch (IllegalArgumentException | ArithmeticException emissionCapacity) {
            result = Result.EMISSION_BLOCKED;
        } finally {
            busy = false;
            // Observers may now recover/collect the completely committed state, never an intermediate ledger.
            flushChanged();
        }
    }

    public void interact(Player player, ItemStack held) {
        if (level == null || level.isClientSide || player.level() != level || !player.isAlive() || player.isSpectator()
                || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        if (available()) {
            if (held.isEmpty()) {
                for (int slot = player.isShiftKeyDown() && progress == 0 ? INPUT : CRYSTALS; slot < SLOTS; slot++) {
                    ItemStack taken = items.extractItem(slot, 1, false);
                    if (!taken.isEmpty() && !player.addItem(taken) && !taken.isEmpty()) player.drop(taken, false);
                }
            } else {
                ItemStack remainder = items.insertItem(INPUT, held.copy(), false);
                held.shrink(held.getCount() - remainder.getCount());
            }
        }
        String key = result().name().toLowerCase(Locale.ROOT);
        player.displayClientMessage(Component.translatableWithFallback("message.astratech.solar_crystallization.status",
                "%s | %s/%s solar ticks | %s mJ", Component.translatable("message.astratech.solar_crystallization." + key),
                progress, SolarCrystallizationProcess.WORK_TICKS, absorbedHeatMilliJoules()), true);
    }

    public void recoverOnRemoval() {
        if (busy || !installed()) return;
        checkClock();
        busy = true;
        try {
            ItemStack body = new ItemStack(SolarCrystallizationContent.TRAY_ITEM.get());
            saveToItem(body);
            released = true;
            generation++;
            clearState();
            invalidateCapabilities(worldPosition);
            Block.popResource(level, worldPosition, body);
            dirty = true;
        } finally {
            busy = false;
            flushChanged();
        }
    }
    @Override public void setRemoved() { generation++; super.setRemoved(); }
    @Override public void onLoad() { super.onLoad(); checkClock(); }
    private void checkClock() {
        if (quarantine == null && installed() && futureClock()) {
            quarantine(loadedState == null ? state(level.registryAccess()) : loadedState);
            if (!busy) flushChanged();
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
            result = Result.QUARANTINED;
        } finally { busy = oldBusy; }
    }
    private void clearState() {
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        progress = 0;
        lastProcessTick = Long.MIN_VALUE;
        inputSnapshot = new CompoundTag();
        definition = new CompoundTag();
        activePlan = null;
        loadedState = null;
        result = Result.IDLE;
    }
    private CompoundTag state(RegistryAccess registries) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", 1);
        tag.put("Inventory", inventory.serializeNBT());
        tag.putInt("Progress", progress);
        tag.put("InputSnapshot", inputSnapshot.copy());
        tag.put("Definition", definition.copy());
        tag.putLong("LastProcessTick", lastProcessTick);
        return tag;
    }
    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        tag.put(STATE_KEY, quarantine == null ? state(registries) : quarantine.copy());
    }
    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        busy = true;
        released = false;
        quarantine = null;
        clearState();
        Tag raw = tag.get(STATE_KEY);
        try {
            if (raw == null) return;
            if (!(raw instanceof CompoundTag stored) || !stored.getAllKeys().equals(FIELDS)
                    || !stored.contains("Version", Tag.TAG_INT) || stored.getInt("Version") != 1
                    || !stored.contains("Inventory", Tag.TAG_COMPOUND) || !stored.contains("Progress", Tag.TAG_INT)
                    || !stored.contains("InputSnapshot", Tag.TAG_COMPOUND) || !stored.contains("Definition", Tag.TAG_COMPOUND)
                    || !stored.contains("LastProcessTick", Tag.TAG_LONG)) throw new IllegalArgumentException("Invalid solar tray envelope");
            decodeInventory(stored.getCompound("Inventory"), registries);
            progress = stored.getInt("Progress");
            inputSnapshot = stored.getCompound("InputSnapshot").copy();
            definition = stored.getCompound("Definition").copy();
            lastProcessTick = stored.getLong("LastProcessTick");
            if (progress > 0) activePlan = plan();
            if (progress < 0 || progress > SolarCrystallizationProcess.WORK_TICKS
                    || lastProcessTick != Long.MIN_VALUE && lastProcessTick < 0 || futureClock()
                    || progress == 0 && (!inputSnapshot.isEmpty() || !definition.isEmpty())
                    || progress > 0 && (lastProcessTick == Long.MIN_VALUE || activePlan == null || !definition.equals(activePlan.definition())
                    || !org.astratech.material.MaterialForms.matchesReservation(inputSnapshot, activePlan.snapshot(registries)))) {
                throw new IllegalArgumentException("Invalid solar tray paid reservation");
            }
            if (!state(registries).equals(stored)) throw new IllegalArgumentException("Noncanonical solar tray state");
            if (progress > 0) inputSnapshot = activePlan.snapshot(registries);
            loadedState = raw.copy();
        } catch (RuntimeException invalid) {
            quarantine = raw == null ? tag.copy() : raw.copy();
            clearState();
        } finally {
            renewItems();
            dirty = false;
            busy = false;
        }
    }

    private void decodeInventory(CompoundTag stored, RegistryAccess registries) {
        if (!stored.getAllKeys().equals(Set.of("Size", "Items")) || !stored.contains("Size", Tag.TAG_INT)
                || stored.getInt("Size") != SLOTS || !(stored.get("Items") instanceof ListTag entries)
                || entries.getElementType() != Tag.TAG_END && entries.getElementType() != Tag.TAG_COMPOUND
                || entries.size() > SLOTS) throw new IllegalArgumentException("Invalid solar tray inventory");
        ItemStack[] decoded = new ItemStack[SLOTS];
        Arrays.fill(decoded, ItemStack.EMPTY);
        for (int index = 0; index < entries.size(); index++) {
            CompoundTag entry = entries.getCompound(index);
            int slot = entry.getInt("Slot");
            if (!entry.contains("Slot", Tag.TAG_INT) || slot < 0 || slot >= SLOTS || !decoded[slot].isEmpty()) {
                throw new IllegalArgumentException("Duplicate or invalid solar tray slot");
            }
            ItemStack stack = ItemStack.of(entry);
            if (stack.getCount() != 1 || !switch (slot) {
                case INPUT -> SolarCrystallizationProcess.accepts(stack);
                case CRYSTALS -> crystals(stack);
                case MOTHER_LIQUOR -> motherLiquor(stack);
                default -> false;
            }) throw new IllegalArgumentException("Invalid actual solar tray item");
            decoded[slot] = stack;
        }
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, decoded[slot]);
        if (!inventory.serializeNBT().equals(stored)) throw new IllegalArgumentException("Unknown solar tray item payload");
    }
    private static boolean crystals(ItemStack stack) {
        MaterialLedger ledger = ImpurityMaterials.requireContents(stack);
        return ledger.totalMicrograms() == 117_000L && ledger.amountsMicrograms().keySet().stream()
                .allMatch(lot -> lot.identity().equals(MaterialCatalog.SODIUM_CHLORIDE));
    }
    private static boolean motherLiquor(ItemStack stack) {
        return SolarCrystallizationProcess.accepts(stack) && ElectrochemistryProcess.solutionContents(
                ImpurityMaterials.requireContents(stack), ElectrochemistryMaterials.PREPARED_BRINE).totalMicrograms() == 450_000L;
    }
}
