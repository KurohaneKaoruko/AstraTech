package org.astratech.content.electrochemistry;


import org.astratech.material.MaterialStackData;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Plan;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.GasBatchPackets.Species;
import org.astratech.content.electrochemistry.brine.BrineSeparation;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.content.processing.ProcessingTransaction;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/**
 * Fixed-stage, closed six-port machine. The pure model validates the complete actual stacks including gas evidence;
 * a single ProcessingTransaction reserves every feed, restores its exact remainder and commits all separate products.
 * The cell's insulated ideal heater spends FE on a persisted thermal state; heat loss and lifetime are not simulated.
 */
public final class ElectrochemistryMachineBlockEntity extends BlockEntity {
    public static final String STATE_KEY = "ElectrochemistryMachineState";
    private static final Set<String> STATE_FIELDS = Set.of("Version", "Stage", "Energy", "TemperatureMilliKelvin",
            "LastProcessTick", "ReceiveTick", "ReceivedThisTick", "Inventory", "Batch");
    private static final Set<String> CELL_STATE_FIELDS = Set.of("Version", "Model", "Stage", "Energy", "TemperatureMilliKelvin",
            "LastProcessTick", "ReceiveTick", "ReceivedThisTick", "Inventory", "Batch");
    private static final Set<String> ABSORBER_STATE_FIELDS = Set.of("Version", "Model", "Controlled", "Armed", "Stage", "Energy",
            "TemperatureMilliKelvin", "LastProcessTick", "ReceiveTick", "ReceivedThisTick", "Inventory", "Batch");
    public static final int INPUT_0 = 0, INPUT_1 = 1, INPUT_2 = 2;
    public static final int PRODUCT_0 = 3, PRODUCT_1 = 4, PRODUCT_2 = 5;
    private static final int ABSORBER_COOLANT = PRODUCT_1, ABSORBER_WARM_WATER = PRODUCT_2;
    public static final int SLOTS = 6;
    public static final int CAPACITY = 1_200;
    public static final int MAX_RECEIVE = 48;
    public static final int AMBIENT_TEMPERATURE_MILLIKELVIN = 293_150;
    public static final int OPERATING_TEMPERATURE_MILLIKELVIN = 353_150;
    public static final int HEATING_MILLIKELVIN_PER_STEP = 1_000;
    public static final int HEATING_FE_PER_STEP = 12;
    public static final int INITIAL_HEATING_FE = 720;
    public static final int ABSORBER_CONTROL_CAPACITY = ControlledAbsorptionProcess.CONTROL_FE;
    public static final int COOLING_TICKS = 80;
    public enum Result { IDLE, INVALID_INPUT, HEATING, NEEDS_FE, NEEDS_BASE, NEEDS_MANIFOLD, NEEDS_FILTER, NEEDS_AIR, PROGRESSED, OUTPUT_BLOCKED, COMPLETED,
        INVALIDATED, INPUT_CHANGED, INVENTORY_CHANGED, INVALID_TRANSACTION, COMMIT_FAILED,
        NEEDS_SIDE_FILTER, NEEDS_GAS_LINES, BLOCKED_VENT, SHARED_PART, JOINED_LINES, LINE_TOO_LONG, UNLOADED_LINE,
        NEEDS_CONTACT, NEEDS_DEMISTER, BLOCKED_DEMISTER, CONTACT_TOO_LONG }

    private final Stage stage;
    private final int[] productSlots;
    private final ProcessingBatch batch = new ProcessingBatch();
    private final ItemStackHandler inventory = new ItemStackHandler(SLOTS) {
        @Override public int getSlotLimit(int slot) {
            checkSlot(slot);
            if (stage == Stage.SYNTHESIZE_AND_ABSORB
                    && (slot == INPUT_0 || slot == INPUT_1 || slot == PRODUCT_0
                    || slot == ABSORBER_COOLANT || slot == ABSORBER_WARM_WATER)) return 1;
            return 64;
        }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return acceptsInput(slot, stack); }
        @Override protected void onContentsChanged(int slot) { changed(); }
    };
    private int energy;
    private int temperature = AMBIENT_TEMPERATURE_MILLIKELVIN;
    private long lastProcessTick = Long.MIN_VALUE;
    private long receiveTick = Long.MIN_VALUE;
    private int receivedThisTick;
    private long generation;
    private boolean released, busy, dirty, capabilitiesDirty, notifying;
    private boolean absorberArmed;
    private Tag quarantine;
    private Tag loadedState;
    private Result result = Result.IDLE;
    private IItemHandler items;
    private IItemHandler bottom;
    private IEnergyStorage power;

    public ElectrochemistryMachineBlockEntity(BlockPos pos, BlockState state) {
        super(ElectrochemistryMachineContent.ENTITY.get(), pos, state);
        if (!(state.getBlock() instanceof ElectrochemistryMachineBlock block)) throw new IllegalArgumentException("Unknown chemical station block");
        stage = block.stage();
        productSlots = productSlots(stage);
        renewCapabilities();
    }
    public Stage stage() { return stage; }
    public IItemHandler items() { return items; }
    IItemHandler items(Direction side) { return side == Direction.DOWN ? bottom : items; }
    public IEnergyStorage energyStorage() { return power; }
    public int progress() { return batch.progress(); }
    public int temperatureMilliKelvin() { return temperature; }
    public Result result() { return result; }
    public boolean quarantined() { return quarantine != null; }
    private static void checkSlot(int slot) { if (slot < 0 || slot >= SLOTS) throw new IllegalArgumentException("Invalid chemical port"); }
    private int[] inputSlots() {
        return switch (stage) {
            case PREPARE_BRINE, ACID_DIGEST_CALCITE, PRECIPITATE_CALCITE -> new int[]{INPUT_0, INPUT_1};
            case ABSORB_CARBON_DIOXIDE -> new int[]{INPUT_0, INPUT_1, INPUT_2};
            case ELECTROLYZE, CONCENTRATE_BRINE -> new int[]{INPUT_0};
            case SYNTHESIZE_AND_ABSORB -> ControlledAbsorptionProcess.INPUT_CHANNELS.stream().mapToInt(Integer::intValue).toArray();
        };
    }
    private static int[] productSlots(Stage stage) {
        return switch (stage) {
            case PREPARE_BRINE, ACID_DIGEST_CALCITE, PRECIPITATE_CALCITE, CONCENTRATE_BRINE -> new int[]{PRODUCT_0, PRODUCT_1};
            case ELECTROLYZE -> new int[]{PRODUCT_0, PRODUCT_1, PRODUCT_2};
            case SYNTHESIZE_AND_ABSORB -> ControlledAbsorptionProcess.PRODUCT_CHANNELS.stream().mapToInt(Integer::intValue).toArray();
            case ABSORB_CARBON_DIOXIDE -> new int[]{PRODUCT_0, PRODUCT_1};
        };
    }
    private boolean isInputSlot(int slot) {
        for (int input : inputSlots()) if (input == slot) return true;
        return false;
    }
    private boolean isProductSlot(int slot) {
        for (int product : productSlots) if (product == slot) return true;
        return false;
    }
    private static int energyCapacity(Stage stage) {
        return switch (stage) {
            case ELECTROLYZE, PRECIPITATE_CALCITE, CONCENTRATE_BRINE -> CAPACITY;
            case SYNTHESIZE_AND_ABSORB -> ABSORBER_CONTROL_CAPACITY;
            case ABSORB_CARBON_DIOXIDE -> SteamFlueContactProcess.REQUIRED_FE;
            default -> 0;
        };
    }
    private boolean hasEnergyPort() { return energyCapacity(stage) > 0; }
    private boolean contactsFlue() {
        return stage == Stage.ABSORB_CARBON_DIOXIDE && !inventory.getStackInSlot(INPUT_2).isEmpty();
    }
    private int receiveRoom() {
        if (stage != Stage.ABSORB_CARBON_DIOXIDE) return energyCapacity(stage) - energy;
        // Do not pull power for a pure-gas run, or charge another batch before this one commits.
        return contactsFlue() ? Math.max(0, SteamFlueContactProcess.REQUIRED_FE
                - batch.progress() * SteamFlueContactProcess.FE_PER_TICK - energy) : 0;
    }
    private void cancelWork() {
        batch.cancel();
        absorberArmed = false;
    }
    private boolean installed() {
        return !released && !isRemoved() && level instanceof ServerLevel server && server.getServer().isSameThread()
                && getBlockState().is(ElectrochemistryMachineContent.block(stage))
                && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this;
    }
    private boolean futureClock() {
        return level != null && (lastProcessTick > level.getGameTime() || receiveTick > level.getGameTime());
    }
    private boolean available() { return installed() && !busy && quarantine == null && !futureClock(); }
    private void changed() {
        loadedState = null;
        if (busy) dirty = true;
        else super.setChanged();
    }
    private void flushChanged() {
        if (busy || notifying) return;
        // NeoForge iterates a mutable listener set. A callback may recover or reload this
        // coherent machine, but must not recursively invalidate that same listener set.
        // Drain any new notification only after the current iteration has returned.
        notifying = true;
        try {
            while (capabilitiesDirty || dirty) {
                if (capabilitiesDirty) {
                    capabilitiesDirty = false;
                    if (level != null) invalidateCapabilities(worldPosition);
                }
                if (dirty) { dirty = false; super.setChanged(); }
            }
        } finally { notifying = false; }
    }
    private void checkClock() {
        if (quarantine == null && installed() && futureClock()) {
            quarantine(loadedState == null ? state(level.registryAccess()) : loadedState);
            if (!busy) flushChanged();
        }
    }
    /** Keep the six physical addresses. Slot 4, for example, is coolant input on the absorber. */
    private IItemHandler itemView(long lease, boolean productsOnly) {
        return new IItemHandler() {
            private boolean live() { return lease == generation && available(); }
            private boolean visible(int slot) { return !productsOnly || isProductSlot(slot); }
            @Override public int getSlots() { return SLOTS; }
            @Override public int getSlotLimit(int slot) { return inventory.getSlotLimit(slot); }
            @Override public ItemStack getStackInSlot(int slot) {
                checkSlot(slot);
                return visible(slot) && live() ? inventory.getStackInSlot(slot).copy() : ItemStack.EMPTY;
            }
            @Override public boolean isItemValid(int slot, ItemStack stack) {
                checkSlot(slot);
                return !productsOnly && live() && acceptsInput(slot, stack);
            }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                checkSlot(slot);
                if (productsOnly || !live() || !isInputSlot(slot)) return stack;
                if (simulate) return inventory.insertItem(slot, stack, true);
                busy = true;
                try { return inventory.insertItem(slot, stack, false); }
                finally { busy = false; flushChanged(); }
            }
            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
                checkSlot(slot);
                if (amount <= 0 || !visible(slot) || !live()) return ItemStack.EMPTY;
                if (simulate) return inventory.extractItem(slot, amount, true).copy();
                busy = true;
                try {
                    ItemStack taken = inventory.extractItem(slot, amount, false);
                    if (isInputSlot(slot) && !taken.isEmpty()) cancelWork();
                    return taken;
                } finally { busy = false; flushChanged(); }
            }
        };
    }
    /** Each capability lease expires on load/removal; old references never attach themselves to restored inventory. */
    private void renewCapabilities() {
        final long lease = ++generation;
        items = itemView(lease, false);
        bottom = itemView(lease, true);
        power = new IEnergyStorage() {
            private boolean live() { return lease == generation && hasEnergyPort() && available(); }
            @Override public int receiveEnergy(int maximum, boolean simulate) {
                if (!live() || maximum <= 0) return 0;
                long now = level.getGameTime();
                int used = receiveTick == now ? receivedThisTick : 0;
                int received = Math.min(Math.min(maximum, MAX_RECEIVE - used), receiveRoom());
                if (!simulate && received > 0) {
                    busy = true;
                    try {
                        energy += received;
                        receiveTick = now;
                        receivedThisTick = used + received;
                        changed();
                    } finally { busy = false; flushChanged(); }
                }
                return received;
            }
            @Override public int extractEnergy(int maximum, boolean simulate) { return 0; }
            @Override public int getEnergyStored() { return live() ? energy : 0; }
            @Override public int getMaxEnergyStored() { return energyCapacity(stage); }
            @Override public boolean canExtract() { return false; }
            @Override public boolean canReceive() { return live() && (stage != Stage.ABSORB_CARBON_DIOXIDE || contactsFlue()); }
        };
        if (level != null) capabilitiesDirty = true;
    }
    private static boolean pure(ItemStack stack, MaterialIdentity identity) {
        if (stack == null || stack.isEmpty() || MaterialStackData.hasCustomData(stack)) return false;
        MaterialLedger ledger = ElectrochemistryProcess.read(stack);
        return !ledger.amountsMicrograms().isEmpty() && ledger.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(identity));
    }
    private static boolean wetGas(ItemStack stack, Species species) { WetGasBatchPackets.require(stack, species); return true; }
    private static boolean gas(ItemStack stack, Species species) { GasBatchPackets.require(stack, species); return true; }
    private boolean acceptsInput(int slot, ItemStack stack) {
        if (slot < 0 || slot >= SLOTS || !isInputSlot(slot)) return false;
        try {
            return switch (stage) {
                case PREPARE_BRINE -> slot == INPUT_0 ? BrineSeparation.acceptsSaltFeed(stack) : pure(stack, MaterialCatalog.WATER);
                case ELECTROLYZE -> pure(stack, ElectrochemistryMaterials.PREPARED_BRINE);
                case SYNTHESIZE_AND_ABSORB -> switch (slot) {
                    case INPUT_0 -> wetGas(stack, Species.HYDROGEN);
                    case INPUT_1 -> wetGas(stack, Species.CHLORINE);
                    case INPUT_2 -> pure(stack, MaterialCatalog.WATER);
                    case ABSORBER_COOLANT -> { ThermalWaterPackets.requireColdWater(stack); yield true; }
                    default -> false;
                };
                case ACID_DIGEST_CALCITE -> pure(stack, slot == INPUT_0 ? ElectrochemistryMaterials.HYDROCHLORIC_ACID_SOLUTION : MaterialCatalog.CALCIUM_CARBONATE);
                case ABSORB_CARBON_DIOXIDE -> switch (slot) {
                    case INPUT_0 -> pure(stack, ElectrochemistryMaterials.CELL_LIQUOR);
                    case INPUT_1 -> !contactsFlue() && (MaterialStackData.hasCustomData(stack)
                            ? gas(stack, Species.CARBON_DIOXIDE) : pure(stack, MaterialCatalog.CARBON_DIOXIDE));
                    case INPUT_2 -> inventory.getStackInSlot(INPUT_1).isEmpty() && SteamFlueContactProcess.accepts(stack);
                    default -> false;
                };
                case PRECIPITATE_CALCITE -> slot == INPUT_0
                        ? ElectrochemistryProcess.validSolution(stack, ElectrochemistryMaterials.CALCIUM_CHLORIDE_SOLUTION,
                                ElectrochemistryProcess.calciumLiquorContents())
                        : ElectrochemistryProcess.validSolution(stack, ElectrochemistryMaterials.CARBONATED_CELL_LIQUOR,
                                ElectrochemistryProcess.carbonatedCellLiquorContents());
                case CONCENTRATE_BRINE -> {
                    if (ThermalWaterPackets.isPacket(stack)) {
                        ThermalWaterPackets.require(stack);
                        yield true;
                    }
                    yield ElectrochemistryProcess.validSolution(stack, ElectrochemistryMaterials.RETURN_BRINE,
                            ElectrochemistryProcess.returnBrineContents());
                }
            };
        } catch (IllegalArgumentException | ArithmeticException | IllegalStateException invalid) { return false; }
    }
    private boolean acceptsProduct(int slot, ItemStack stack) {
        if (slot < 0 || slot >= SLOTS || !isProductSlot(slot)) return false;
        try {
            return switch (stage) {
                case PREPARE_BRINE -> slot == PRODUCT_0 ? preparedBrineProduct(stack) : BrineSeparation.isFilterCake(stack);
                case ELECTROLYZE -> slot == PRODUCT_0 ? solutionProduct(stack, ElectrochemistryMaterials.CELL_LIQUOR, ElectrochemistryProcess.cellLiquorContents())
                        : wetGasProduct(stack, slot == PRODUCT_1 ? Species.CHLORINE : Species.HYDROGEN,
                                slot == PRODUCT_1 ? 71_000L : 2_000L);
                case SYNTHESIZE_AND_ABSORB -> {
                    if (slot == PRODUCT_0) yield solutionProduct(stack, ElectrochemistryMaterials.HYDROCHLORIC_ACID_SOLUTION, ElectrochemistryProcess.acidContents());
                    ThermalWaterPackets.require(stack);
                    yield true;
                }
                case ACID_DIGEST_CALCITE -> slot == PRODUCT_0 ? solutionProduct(stack, ElectrochemistryMaterials.CALCIUM_CHLORIDE_SOLUTION,
                        compound(ElectrochemistryMaterials.CALCIUM_CHLORIDE, 111_000L).plus(compound(MaterialCatalog.WATER, 216_000L)))
                        : gasProduct(stack, Species.CARBON_DIOXIDE, 44_000L, GasBatchPackets.CALCITE_ACID_DIGESTION);
                case ABSORB_CARBON_DIOXIDE -> slot == PRODUCT_0
                        ? solutionProduct(stack, ElectrochemistryMaterials.CARBONATED_CELL_LIQUOR,
                                ElectrochemistryProcess.carbonatedCellLiquorContents())
                        : SteamFlueContactProcess.isTail(stack);
                case PRECIPITATE_CALCITE -> slot == PRODUCT_0
                        ? org.astratech.material.ImpurityMaterials.requireContents(stack).equals(compound(MaterialCatalog.CALCIUM_CARBONATE, 100_000L))
                        : solutionProduct(stack, ElectrochemistryMaterials.RETURN_BRINE, ElectrochemistryProcess.returnBrineContents());
                case CONCENTRATE_BRINE -> slot == PRODUCT_0 ? preparedBrineProduct(stack)
                        : pure(stack, MaterialCatalog.WATER) && (ElectrochemistryProcess.read(stack).totalMicrograms() == 166_356L
                                || ThermalWaterPackets.requireColdWater(stack).totalMicrograms() == ThermalWaterPackets.COOLANT_MICROGRAMS);
            };
        } catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }
    private static MaterialLedger compound(MaterialIdentity identity, long mass) { return ElectrochemistryMaterials.compoundLedger(identity, mass); }
    private static boolean preparedBrineProduct(ItemStack stack) {
        return solutionProduct(stack, ElectrochemistryMaterials.PREPARED_BRINE, ElectrochemistryProcess.brineContents());
    }
    private static boolean solutionProduct(ItemStack stack, MaterialIdentity identity, MaterialLedger expected) {
        if (!pure(stack, identity)) return false;
        MaterialLedger actual = ElectrochemistryProcess.solutionContents(ElectrochemistryProcess.read(stack), identity);
        actual.elementalComposition();
        return assay(actual).equals(assay(expected));
    }
    private static Map<MaterialIdentity, Long> assay(MaterialLedger actual) {
        Map<MaterialIdentity, Long> amounts = new HashMap<>();
        actual.amountsMicrograms().forEach((lot, mass) -> amounts.merge(lot.identity(), mass, Math::addExact));
        return amounts;
    }
    private static boolean wetGasProduct(ItemStack stack, Species species, long gasMass) {
        WetGasBatchPackets.Batch gas = WetGasBatchPackets.require(stack, species);
        return gas.gasMicrograms() == gasMass && gas.waterMicrograms() == WetGasBatchPackets.WATER_PER_GAS_DOSE;
    }
    private static boolean gasProduct(ItemStack stack, Species species, long mass, net.minecraft.resources.ResourceLocation producer) {
        GasBatchPackets.Batch gas = GasBatchPackets.require(stack, species);
        return gas.massMicrograms() == mass && gas.producer().equals(producer);
    }
    private Plan legacyPlan() {
        ItemStack a = inventory.getStackInSlot(INPUT_0), b = inventory.getStackInSlot(INPUT_1), c = inventory.getStackInSlot(INPUT_2);
        return switch (stage) {
            case PREPARE_BRINE -> ElectrochemistryProcess.prepareBrine(a, b);
            case ELECTROLYZE -> ElectrochemistryProcess.electrolyze(a, OPERATING_TEMPERATURE_MILLIKELVIN);
            case SYNTHESIZE_AND_ABSORB -> ElectrochemistryProcess.synthesizeAndAbsorb(a, b, c);
            case ACID_DIGEST_CALCITE -> ElectrochemistryProcess.acidDigestCalcite(a, b);
            case ABSORB_CARBON_DIOXIDE -> ElectrochemistryProcess.absorbCarbonDioxide(a, b);
            case PRECIPITATE_CALCITE -> ElectrochemistryProcess.precipitate(a, b);
            case CONCENTRATE_BRINE -> ElectrochemistryProcess.concentrate(a);
        };
    }
    private record MachinePlan(MaterialProcessDefinition definition, List<ItemStack> inputs, List<ItemStack> products,
                               List<ItemStack> remainders, int workTicks, int controlFe, int stepFe, CompoundTag snapshot) { }

    private MachinePlan coolWater(ItemStack warm, RegistryAccess registries) {
        var thermal = ThermalWaterPackets.require(warm);
        var water = thermal.sourceLedger();
        var definition = new MaterialProcessDefinition(ElectrochemistryMaterials.id("cool_absorber_water"),
                water, List.of(water), MaterialProcessAudit.Rule.IDENTITY_PRESERVING, COOLING_TICKS);
        CompoundTag snapshot = new CompoundTag();
        snapshot.put("ThermalInput", warm.save(new net.minecraft.nbt.CompoundTag()));
        snapshot.putLong("RejectedHeatMilliJoules", thermal.heatAbsorbedMilliJoules());
        snapshot.putInt("RequiredFe", COOLING_TICKS);
        return new MachinePlan(definition, List.of(warm.copy()), List.of(ItemStack.EMPTY, ImpurityMaterials.create(water)),
                List.of(ItemStack.EMPTY), COOLING_TICKS, 0, 1, snapshot);
    }

    private MachinePlan plan(RegistryAccess registries) {
        ItemStack feed = inventory.getStackInSlot(INPUT_0);
        if (contactsFlue()) {
            var plan = SteamFlueContactProcess.prepare(feed, inventory.getStackInSlot(INPUT_2));
            return new MachinePlan(plan.definition(), plan.inputs(), plan.products(), plan.remainders(),
                    SteamFlueContactProcess.WORK_TICKS, 0, SteamFlueContactProcess.FE_PER_TICK, plan.snapshot());
        }
        if (stage == Stage.CONCENTRATE_BRINE && ThermalWaterPackets.isPacket(feed)) return coolWater(feed, registries);
        if (stage == Stage.SYNTHESIZE_AND_ABSORB) {
            ControlledAbsorptionProcess.Plan plan = ControlledAbsorptionProcess.synthesizeAndAbsorb(
                    inventory.getStackInSlot(INPUT_0), inventory.getStackInSlot(INPUT_1),
                    inventory.getStackInSlot(INPUT_2), inventory.getStackInSlot(ABSORBER_COOLANT));
            return new MachinePlan(plan.definition(), plan.inputs(), plan.products(), plan.remainders(),
                    plan.workTicks(), plan.controlFe(), 0, plan.snapshot(registries));
        }
        Plan plan = legacyPlan();
        return new MachinePlan(plan.definition(), plan.inputs(), plan.products(), plan.remainders(),
                plan.workTicks(), 0, stage.stepCost(), plan.snapshot(registries));
    }

    private ProcessingTransaction.Prepared transaction(MachinePlan plan) {
        List<ProcessingTransaction.Consumption> inputs = new ArrayList<>();
        List<ProcessingTransaction.Production> outputs = new ArrayList<>();
        int[] inputSlots = stage == Stage.ABSORB_CARBON_DIOXIDE
                ? new int[]{INPUT_0, contactsFlue() ? INPUT_2 : INPUT_1} : inputSlots();
        if (plan.inputs().size() != inputSlots.length || plan.remainders().size() != inputSlots.length
                || plan.products().size() > productSlots.length) {
            throw new IllegalArgumentException("Process plan does not fit this machine stage's ports");
        }
        for (int index = 0; index < inputSlots.length; index++) {
            int slot = inputSlots[index];
            ItemStack expected = plan.inputs().get(index);
            if (!expected.isEmpty()) inputs.add(new ProcessingTransaction.Consumption(slot, expected, expected.getCount()));
            ItemStack remainder = plan.remainders().get(index);
            if (!remainder.isEmpty()) outputs.add(new ProcessingTransaction.Production(slot, remainder));
        }
        for (int index = 0; index < productSlots.length; index++) {
            if (index >= plan.products().size()) break;
            ItemStack product = plan.products().get(index);
            if (!product.isEmpty()) outputs.add(new ProcessingTransaction.Production(productSlots[index], product));
        }
        return ProcessingTransaction.prepare(inventory, inputs, outputs, slot -> isInputSlot(slot) || isProductSlot(slot));
    }
    private Result structureFault() {
        if (stage == Stage.PREPARE_BRINE || stage == Stage.ELECTROLYZE) {
            return ElectrochemistryConnections.inspect(level, worldPosition, stage).fault();
        }
        if (!stage.recovery() && stage != Stage.ACID_DIGEST_CALCITE && stage != Stage.ABSORB_CARBON_DIOXIDE) return null;
        if (!level.getBlockState(worldPosition.below()).is(ModContent.KILN_BRICKS.get())) return Result.NEEDS_BASE;
        BlockState head = level.getBlockState(worldPosition.above());
        if (stage == Stage.PRECIPITATE_CALCITE) return head.is(MaterialBlocks.FILTER_HOUSING.get()) ? null : Result.NEEDS_FILTER;
        if (!head.is(MaterialBlocks.CHEMICAL_MANIFOLD.get())) return Result.NEEDS_MANIFOLD;
        if (contactsFlue()) return SteamFlueContactStructure.fault(level, worldPosition.above());
        if (stage == Stage.CONCENTRATE_BRINE && (!level.getBlockState(worldPosition.above(2)).isAir()
                || level.dimensionType().ultraWarm())) return Result.NEEDS_AIR;
        return null;
    }

    /** One paid heating/work step or one atomic commit per world tick, including through save/reload. */
    public void processTick() {
        if (busy || !installed()) return;
        boolean committed = false;
        busy = true;
        try {
            checkClock();
            if (quarantine != null || lastProcessTick == level.getGameTime()) return;
            if (inventory.getStackInSlot(INPUT_0).isEmpty() && batch.activeRecipe() == null) {
                result = Result.IDLE;
                return;
            }
            Result fault = structureFault();
            if (fault != null) { result = fault; return; }
            lastProcessTick = level.getGameTime();
            changed();
            MachinePlan plan = plan(level.registryAccess());
            ProcessingTransaction.Prepared prepared = transaction(plan);
            if (!prepared.ready()) { result = Result.OUTPUT_BLOCKED; return; }
            if (stage == Stage.ELECTROLYZE && temperature < OPERATING_TEMPERATURE_MILLIKELVIN) {
                if (energy < HEATING_FE_PER_STEP) result = Result.NEEDS_FE;
                else {
                    energy -= HEATING_FE_PER_STEP;
                    temperature += HEATING_MILLIKELVIN_PER_STEP;
                    result = Result.HEATING;
                }
            } else {
                boolean paid = batch.progress() >= plan.workTicks();
                boolean powered = stage == Stage.SYNTHESIZE_AND_ABSORB ? absorberArmed || energy >= plan.controlFe()
                        : paid || energy >= plan.stepFe();
                ProcessingBatch.TickResult tick = batch.tickSnapshotTransactional(plan.definition().id(), plan.definition().fingerprint(),
                        plan.snapshot(), plan.workTicks(), true, powered, true,
                        () -> ProcessingTransaction.commitDetailed(prepared));
                result = switch (tick) {
                    case NEEDS_HEAT -> Result.NEEDS_FE;
                    case NEEDS_STRUCTURE -> Result.INVALID_INPUT;
                    default -> Result.valueOf(tick.name());
                };
                if (tick == ProcessingBatch.TickResult.PROGRESSED) energy -= plan.stepFe();
                if (tick == ProcessingBatch.TickResult.PROGRESSED && stage == Stage.SYNTHESIZE_AND_ABSORB && !absorberArmed) {
                    energy -= plan.controlFe();
                    absorberArmed = true;
                }
                if (stage == Stage.SYNTHESIZE_AND_ABSORB && (tick == ProcessingBatch.TickResult.IDLE
                        || tick == ProcessingBatch.TickResult.NEEDS_STRUCTURE || tick == ProcessingBatch.TickResult.INVALIDATED
                        || tick == ProcessingBatch.TickResult.INPUT_CHANGED || tick == ProcessingBatch.TickResult.COMPLETED)) {
                    absorberArmed = false;
                }
                committed = tick == ProcessingBatch.TickResult.COMPLETED;
            }
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            cancelWork();
            result = inventory.getStackInSlot(INPUT_0).isEmpty() ? Result.IDLE : Result.INVALID_INPUT;
        } finally {
            busy = false;
            flushChanged();
        }
        if (committed) MaterialProcessRuntime.onAtomicCommit((ServerLevel) level, worldPosition, ProcessingTransaction.Result.COMMITTED);
    }
    public void interact(Player player, ItemStack held) {
        if (level == null || level.isClientSide || player.level() != level || player.isSpectator() || !player.isAlive()
                || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        List<ItemStack> collected = new ArrayList<>();
        if (!busy && installed()) {
            busy = true;
            try {
                checkClock();
                if (quarantine == null) {
                    if (held.isEmpty()) {
                        for (int slot = 0; slot < SLOTS; slot++) {
                            if (!player.isShiftKeyDown() && !isProductSlot(slot)) continue;
                            ItemStack taken = inventory.extractItem(slot, 64, false);
                            if (isInputSlot(slot) && !taken.isEmpty()) cancelWork();
                            if (!taken.isEmpty()) collected.add(taken);
                        }
                    } else {
                        ItemStack remaining = held.copy();
                        int[] slots = inputSlots();
                        if (stage == Stage.SYNTHESIZE_AND_ABSORB && acceptsInput(INPUT_2, held)) {
                            boolean coolant = player.isShiftKeyDown() || !inventory.getStackInSlot(INPUT_2).isEmpty()
                                    || ElectrochemistryProcess.read(held).totalMicrograms() == ThermalWaterPackets.COOLANT_MICROGRAMS;
                            slots = new int[]{coolant ? ABSORBER_COOLANT : INPUT_2};
                        }
                        for (int slot : slots) {
                            if (!remaining.isEmpty()) remaining = inventory.insertItem(slot, remaining, false);
                        }
                        held.shrink(held.getCount() - remaining.getCount());
                    }
                }
            } finally { busy = false; flushChanged(); }
        }
        for (ItemStack taken : collected) if (!player.addItem(taken) && !taken.isEmpty()) player.drop(taken, false);
        Component status = quarantine == null ? Component.translatableWithFallback("message.astratech.electrochemistry_machine." + result.name().toLowerCase(Locale.ROOT), result.name())
                : Component.translatableWithFallback("message.astratech.electrochemistry_machine.quarantined", "Unknown saved data sealed; dismantle to retain it");
        if (quarantine == null && (stage == Stage.PREPARE_BRINE || stage == Stage.ELECTROLYZE || contactsFlue()
                || result != Result.COMPLETED && result != Result.OUTPUT_BLOCKED)) {
            Result fault = structureFault();
            if (fault != null) status = Component.translatable("message.astratech.electrochemistry_machine." + fault.name().toLowerCase(Locale.ROOT));
            else if (ElectrochemistryConnections.Status.wasFault(result) || result == Result.NEEDS_CONTACT
                    || result == Result.NEEDS_DEMISTER || result == Result.BLOCKED_DEMISTER || result == Result.CONTACT_TOO_LONG)
                status = Component.translatable("message.astratech.electrochemistry_machine.lines_ready");
            else if (stage == Stage.SYNTHESIZE_AND_ABSORB && inventory.getStackInSlot(INPUT_2).isEmpty())
                status = Component.translatable("message.astratech.electrochemistry_machine.needs_solvent");
            else if (stage == Stage.SYNTHESIZE_AND_ABSORB && inventory.getStackInSlot(ABSORBER_COOLANT).isEmpty())
                status = Component.translatable("message.astratech.electrochemistry_machine.needs_coolant");
        }
        player.displayClientMessage(Component.translatable("message.astratech.electrochemistry_machine.status",
                status, progress(), energy, (temperature - 273_150) / 1000), true);
    }
    public void recoverOnRemoval() {
        if (busy || !installed()) return;
        busy = true;
        try {
            checkClock();
            ItemStack body = new ItemStack(ElectrochemistryMachineContent.item(stage));
            saveToItem(body);
            released = true;
            generation++;
            clearLiveState();
            capabilitiesDirty = true;
            Block.popResource(level, worldPosition, body);
            dirty = true;
        } finally { busy = false; flushChanged(); }
    }
    @Override public void setRemoved() { generation++; super.setRemoved(); }
    @Override public void onLoad() { super.onLoad(); checkClock(); }
    private CompoundTag state(RegistryAccess registries) {
        CompoundTag state = new CompoundTag();
        boolean contact = stage == Stage.ABSORB_CARBON_DIOXIDE && (contactsFlue()
                || !inventory.getStackInSlot(PRODUCT_1).isEmpty() || receiveTick != Long.MIN_VALUE);
        state.putInt("Version", stage == Stage.ELECTROLYZE || stage == Stage.SYNTHESIZE_AND_ABSORB || contact ? 2 : 1);
        if (contact) state.putString("Model", SteamFlueContactProcess.MODEL);
        if (stage == Stage.ELECTROLYZE) state.putString("Model", WetGasBatchPackets.MODEL);
        if (stage == Stage.SYNTHESIZE_AND_ABSORB) {
            state.putString("Model", ControlledAbsorptionProcess.MODEL);
            state.putBoolean("Controlled", true);
            state.putBoolean("Armed", absorberArmed);
        }
        state.putString("Stage", stage.name());
        state.putInt("Energy", energy);
        state.putInt("TemperatureMilliKelvin", temperature);
        state.putLong("LastProcessTick", lastProcessTick);
        state.putLong("ReceiveTick", receiveTick);
        state.putInt("ReceivedThisTick", receivedThisTick);
        state.put("Inventory", inventory.serializeNBT());
        state.put("Batch", batch.save(registries));
        return state;
    }
    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        tag.put(STATE_KEY, quarantine == null ? state(registries) : quarantine.copy());
    }
    private void clearLiveState() {
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        batch.cancel();
        absorberArmed = false;
        energy = 0;
        temperature = AMBIENT_TEMPERATURE_MILLIKELVIN;
        lastProcessTick = receiveTick = Long.MIN_VALUE;
        receivedThisTick = 0;
        loadedState = null;
        result = Result.IDLE;
    }
    private void quarantine(Tag raw) {
        boolean oldBusy = busy;
        busy = true;
        try {
            quarantine = raw.copy();
            generation++;
            clearLiveState();
            if (level != null) capabilitiesDirty = true;
            dirty = true;
        } finally { busy = oldBusy; }
    }
    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        busy = true;
        generation++;
        Tag raw = tag.get(STATE_KEY);
        try {
            super.loadAdditional(tag, registries);
            released = false;
            quarantine = null;
            clearLiveState();
            if (raw == null) return;
            boolean cell = stage == Stage.ELECTROLYZE;
            boolean absorber = stage == Stage.SYNTHESIZE_AND_ABSORB;
            boolean contact = stage == Stage.ABSORB_CARBON_DIOXIDE && raw instanceof CompoundTag data && data.getInt("Version") == 2;
            Set<String> expectedFields = cell || contact ? CELL_STATE_FIELDS : absorber ? ABSORBER_STATE_FIELDS : STATE_FIELDS;
            int expectedVersion = cell || absorber || contact ? 2 : 1;
            if (!(raw instanceof CompoundTag stored)
                    || !stored.getAllKeys().equals(expectedFields)
                    || !stored.contains("Version", Tag.TAG_INT) || stored.getInt("Version") != expectedVersion
                    || contact && !SteamFlueContactProcess.MODEL.equals(stored.getString("Model"))
                    || cell && (!stored.contains("Model", Tag.TAG_STRING)
                    || !stored.getString("Model").equals(WetGasBatchPackets.MODEL))
                    || absorber && (!stored.contains("Model", Tag.TAG_STRING)
                    || !stored.getString("Model").equals(ControlledAbsorptionProcess.MODEL)
                    || !stored.contains("Controlled", Tag.TAG_BYTE) || !stored.getBoolean("Controlled")
                    || !stored.contains("Armed", Tag.TAG_BYTE))
                    || !stored.contains("Stage", Tag.TAG_STRING) || !stored.getString("Stage").equals(stage.name())
                    || !stored.contains("Energy", Tag.TAG_INT) || stored.getInt("Energy") < 0
                    || stored.getInt("Energy") > energyCapacity(stage)
                    || !stored.contains("TemperatureMilliKelvin", Tag.TAG_INT)
                    || stored.getInt("TemperatureMilliKelvin") < AMBIENT_TEMPERATURE_MILLIKELVIN
                    || stored.getInt("TemperatureMilliKelvin") > OPERATING_TEMPERATURE_MILLIKELVIN
                    || (stored.getInt("TemperatureMilliKelvin") - AMBIENT_TEMPERATURE_MILLIKELVIN) % HEATING_MILLIKELVIN_PER_STEP != 0
                    || stage != Stage.ELECTROLYZE && stored.getInt("TemperatureMilliKelvin") != AMBIENT_TEMPERATURE_MILLIKELVIN
                    || !validClock(stored, "LastProcessTick") || !validClock(stored, "ReceiveTick")
                    || !stored.contains("ReceivedThisTick", Tag.TAG_INT) || stored.getInt("ReceivedThisTick") < 0
                    || stored.getInt("ReceivedThisTick") > MAX_RECEIVE
                    || (stored.getLong("ReceiveTick") == Long.MIN_VALUE) != (stored.getInt("ReceivedThisTick") == 0)
                    || !hasEnergyPort() && stored.getLong("ReceiveTick") != Long.MIN_VALUE
                    || !stored.contains("Inventory", Tag.TAG_COMPOUND) || !stored.contains("Batch", Tag.TAG_COMPOUND)) {
                throw new IllegalArgumentException("Unknown chemical station state");
            }
            CompoundTag savedInventory = stored.getCompound("Inventory");
            if (!savedInventory.getAllKeys().equals(Set.of("Size", "Items"))
                    || !savedInventory.contains("Size", Tag.TAG_INT) || savedInventory.getInt("Size") != SLOTS
                    || !(savedInventory.get("Items") instanceof ListTag entries)
                    || entries.getElementType() != Tag.TAG_END && entries.getElementType() != Tag.TAG_COMPOUND
                    || entries.size() > SLOTS) throw new IllegalArgumentException("Unknown chemical station inventory");
            ItemStack[] decoded = new ItemStack[SLOTS];
            Arrays.fill(decoded, ItemStack.EMPTY);
            for (int index = 0; index < entries.size(); index++) {
                CompoundTag entry = entries.getCompound(index);
                int slot = entry.getInt("Slot");
                if (!entry.contains("Slot", Tag.TAG_INT) || slot < 0 || slot >= SLOTS || !decoded[slot].isEmpty()) throw new IllegalArgumentException("Duplicate chemical port");
                ItemStack stack = ItemStack.of(entry);
                if (stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()
                        || !(isInputSlot(slot) ? acceptsInput(slot, stack) : isProductSlot(slot) && acceptsProduct(slot, stack))) {
                    throw new IllegalArgumentException("Unapproved saved port contents");
                }
                decoded[slot] = stack;
            }
            if (stage == Stage.ABSORB_CARBON_DIOXIDE && !decoded[INPUT_1].isEmpty() && !decoded[INPUT_2].isEmpty()) {
                throw new IllegalArgumentException("Pure carbon dioxide and flue gas cannot share an intake");
            }
            for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, decoded[slot]);
            if (!inventory.serializeNBT().equals(savedInventory)) throw new IllegalArgumentException("Unknown nested item data");
            batch.load(stored.getCompound("Batch"), registries);
            if (!batch.save(registries).equals(stored.getCompound("Batch"))) throw new IllegalArgumentException("Unknown paid work data");
            if (absorber && (batch.progress() > 0) != stored.getBoolean("Armed")) {
                throw new IllegalArgumentException("Controlled absorber arming state does not match saved work");
            }
            CompoundTag migrated = null;
            if (!stored.getCompound("Batch").isEmpty()) {
                MachinePlan plan = plan(registries);
                CompoundTag savedBatch = stored.getCompound("Batch");
                if (!plan.definition().id().equals(batch.activeRecipe()) || batch.duration() != plan.workTicks()
                        || !savedBatch.getCompound("Definition").equals(plan.definition().fingerprint())
                        || !org.astratech.material.MaterialForms.matchesReservation(savedBatch.getCompound("InputSnapshot"), plan.snapshot())
                        || stored.getLong("LastProcessTick") == Long.MIN_VALUE
                        || stage == Stage.ELECTROLYZE && stored.getInt("TemperatureMilliKelvin") != OPERATING_TEMPERATURE_MILLIKELVIN) {
                    throw new IllegalArgumentException("Paid work no longer matches actual inputs");
                }
                if (!savedBatch.getCompound("InputSnapshot").equals(plan.snapshot())) {
                    migrated = savedBatch.copy();
                    migrated.put("InputSnapshot", plan.snapshot());
                }
            }
            energy = stored.getInt("Energy");
            temperature = stored.getInt("TemperatureMilliKelvin");
            lastProcessTick = stored.getLong("LastProcessTick");
            receiveTick = stored.getLong("ReceiveTick");
            receivedThisTick = stored.getInt("ReceivedThisTick");
            if (stage == Stage.ABSORB_CARBON_DIOXIDE && (energy > 0 && receiveTick == Long.MIN_VALUE
                    || contactsFlue() && (energy + batch.progress() * SteamFlueContactProcess.FE_PER_TICK > SteamFlueContactProcess.REQUIRED_FE
                    || batch.progress() > 0 && receiveTick == Long.MIN_VALUE))) {
                throw new IllegalArgumentException("Invalid contactor power reservation");
            }
            absorberArmed = absorber && stored.getBoolean("Armed");
            if (futureClock() || !state(registries).equals(stored)) throw new IllegalArgumentException("Noncanonical chemical station state");
            if (migrated != null) batch.load(migrated, registries);
            loadedState = raw.copy();
        } catch (RuntimeException invalid) {
            quarantine = raw == null ? tag.copy() : raw.copy();
            clearLiveState();
        } finally {
            try { renewCapabilities(); }
            finally { dirty = false; busy = false; flushChanged(); }
        }
    }
    private static boolean validClock(CompoundTag stored, String key) {
        return stored.contains(key, Tag.TAG_LONG) && (stored.getLong(key) >= 0 || stored.getLong(key) == Long.MIN_VALUE);
    }
}
