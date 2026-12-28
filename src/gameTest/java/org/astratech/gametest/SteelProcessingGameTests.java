package org.astratech.gametest;

import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.AstraTech;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.steel.SteelProcess;
import org.astratech.content.steel.SteelRetortBlock;
import org.astratech.content.steel.SteelRetortBlockEntity;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialManifest;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Conservation, product-grade and powered-run coverage for the real early iron/steel route. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SteelProcessingGameTests {
    private static final MaterialIdentity IRON = MaterialDefinitions.pureElement("iron");
    private static final MaterialIdentity CARBON = MaterialDefinitions.pureElement("carbon");
    private static final MaterialIdentity CARBON_MONOXIDE = SiliconContent.CARBON_MONOXIDE;

    private SteelProcessingGameTests() { }

    @GameTest(template = "empty")
    public static void hematiteReductionTracksCarbonCoAndEveryGangueStream(GameTestHelper helper) {
        ItemStack ore = new ItemStack(SteelContent.HEMATITE_ORE_ITEM.get());
        ItemStack charcoal = new ItemStack(Items.CHARCOAL);
        SteelProcess.Plan plan = SteelProcess.prepare(ore, charcoal);
        helper.assertTrue(plan != null && plan.mode() == SteelProcess.Mode.REDUCTION && plan.extent() == 10_000,
                "The calibrated 60 wt% hematite ore processes ten thousand whole mol within the batch limit");

        MaterialLedger input = MaterialStackPacking.readCanonicalStack(ore)
                .plus(MaterialStackPacking.readCanonicalStack(charcoal));
        MaterialLedger output = sum(plan.products());
        helper.assertTrue(output.totalMicrograms() == input.totalMicrograms()
                        && output.elementalComposition().equals(input.elementalComposition())
                        && containsIdentity(output, SteelMaterials.SPONGE_IRON)
                        && amountOf(output, CARBON_MONOXIDE) == 840_000_000_000L
                        && amountOf(output, CARBON) == 18_000_000_000L
                        && amountOfIncludingNested(output, MaterialCatalog.IRON_OXIDE) == 662_000_000_000L
                        && amountOfIncludingNested(output, MaterialCatalog.QUARTZ)
                                == SteelMaterials.QUARTZ_GANGUE_PER_ORE_MICROGRAMS
                                + MaterialManifest.CHARCOAL_SILICA_MICROGRAMS,
                "Three carbon atoms per Fe2O3 produce exact Fe/CO, while oxide, quartz and charcoal ash remain ledgered");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void carburizationProducesReviewedPointEightPercentCarbonSteel(GameTestHelper helper) {
        long ironMass = 1_120_000_000_000L;
        long carbonMass = 18_000_000_000L;
        MaterialLedger sponge = MaterialLedger.of(SteelMaterials.reducedIronLot(), ironMass);
        MaterialLedger carbon = MaterialLedger.of(MaterialLot.fixed(CARBON), carbonMass);
        ItemStack ironPacket = ImpurityMaterials.create(sponge);
        ItemStack carbonPacket = ImpurityMaterials.create(carbon);
        SteelProcess.Plan plan = SteelProcess.prepare(ironPacket, carbonPacket);
        MaterialLedger actual = sum(plan.products());
        MaterialLedger steel = identityPart(actual, SteelMaterials.PLAIN_CARBON_STEEL);
        var steelElements = steel.elementalComposition().elements();
        long steelCarbon = steelElements.getOrDefault("carbon", 0L);
        long steelIron = steelElements.getOrDefault("iron", 0L);
        long steelMass = steel.totalMicrograms();
        helper.assertTrue(plan != null && plan.mode() == SteelProcess.Mode.CARBURIZING
                        && actual.elementalComposition().equals(sponge.elementalComposition().plus(carbon.elementalComposition()))
                        && steelMass == 1_129_032_258_000L && steelCarbon * 125 == steelMass
                        && steelIron + steelCarbon == steelMass
                        && plan.products().stream().anyMatch(stack -> stack.is(SteelContent.STEEL_INGOT.get()))
                        && plan.products().stream().filter(stack -> stack.is(SteelContent.STEEL_INGOT.get()))
                                .mapToInt(ItemStack::getCount).sum() == 1,
                "Carburizing consumes only the measured carbon mass into the registered Fe124:C1 alloy and retains all tails");
        helper.assertTrue(actual.totalMicrograms() == ironMass + carbonMass,
                "Steel identity, ingot mass and unreacted carbon reconcile exactly");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 460)
    public static void poweredRetortCommitsAllReductionProductsAtomically(GameTestHelper helper) {
        SteelRetortBlockEntity retort = build(helper, Direction.NORTH);
        IItemHandler items = itemHandler(helper);
        ItemStack ore = new ItemStack(SteelContent.HEMATITE_ORE_ITEM.get());
        ItemStack charcoal = new ItemStack(Items.CHARCOAL);
        MaterialLedger input = MaterialStackPacking.readCanonicalStack(ore)
                .plus(MaterialStackPacking.readCanonicalStack(charcoal));
        insert(helper, items, 0, ore);
        insert(helper, items, 1, charcoal);
        IEnergyStorage energy = energy(helper);
        charge(helper, energy, SteelProcess.FE_PER_TICK * SteelProcess.DURATION);
        helper.runAfterDelay(410, () -> {
            MaterialLedger actual = MaterialLedger.EMPTY;
            int outputs = 0;
            for (int slot = SteelRetortBlockEntity.OUTPUT_START; slot < SteelRetortBlockEntity.SLOTS; slot++) {
                ItemStack stack = items.getStackInSlot(slot);
                if (!stack.isEmpty()) { outputs++; actual = actual.plus(MaterialStackPacking.readCanonicalStack(stack)); }
            }
            helper.assertTrue(items.getStackInSlot(0).isEmpty() && items.getStackInSlot(1).isEmpty()
                            && outputs == 4 && energy.getEnergyStored() == 0
                            && actual.elementalComposition().equals(input.elementalComposition())
                            && actual.totalMicrograms() == input.totalMicrograms(),
                    "The powered retort removes exactly one ore and charcoal item and atomically recovers four conserved streams");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void vanillaRawIronAndIronOreAreNotImplicitSteelFeeds(GameTestHelper helper) {
        helper.assertTrue(!SteelProcess.accepts(0, new ItemStack(Items.RAW_IRON))
                        && !SteelProcess.accepts(0, new ItemStack(Items.IRON_ORE))
                        && !SteelProcess.accepts(0, new ItemStack(Items.DEEPSLATE_IRON_ORE)),
                "The steel route uses its exact geological source and does not infer matter from vanilla item names");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void forgedSteelFeedsTheExistingStructuralConsumer(GameTestHelper helper) {
        var holder = helper.getLevel().getRecipeManager().byKey(
                ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "structure_steel")).orElse(null);
        helper.assertTrue(holder != null, "The steel structural consumer recipe must remain loaded");
        if (holder == null) return;

        MaterialRecipeAudit.auditRecipe(holder, helper.getLevel().registryAccess());
        ItemStack result = holder.getResultItem(helper.getLevel().registryAccess());
        var expected = MaterialProfiles.require(new ItemStack(
                org.astratech.content.steel.SteelForgingContent.FORGED_STEEL_FRAME.get())).times(8);
        long occupied = holder.getIngredients().stream().filter(ingredient -> !ingredient.isEmpty()).count();
        boolean steelOnly = holder.getIngredients().stream()
                .filter(ingredient -> !ingredient.isEmpty())
                .allMatch(ingredient -> ingredient.getItems().length == 1
                        && ingredient.getItems()[0].is(org.astratech.content.steel.SteelForgingContent.FORGED_STEEL_FRAME.get()));
        helper.assertTrue(result.getItem() == MaterialBlocks.STEEL_STRUCTURE_BLOCK.get().asItem()
                        && occupied == 8
                        && steelOnly
                        && MaterialProfiles.require(result).equals(expected),
                "The rated structural block consumes eight forged components retaining the exact original steel composition");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void doubledOrePacketRetainsBothCalibratedGangueBatches(GameTestHelper helper) {
        MaterialLedger feed = MaterialLedger.of(SteelMaterials.oreLot(),
                Math.multiplyExact(2, SteelMaterials.HEMATITE_ORE_MICROGRAMS));
        ItemStack ore = ImpurityMaterials.create(feed);
        ItemStack charcoal = new ItemStack(Items.CHARCOAL);
        SteelProcess.Plan plan = SteelProcess.prepare(ore, charcoal);
        MaterialLedger expected = feed.plus(MaterialStackPacking.readCanonicalStack(charcoal));
        helper.assertTrue(plan != null && plan.extent() == 10_000
                        && sum(plan.products()).elementalComposition().equals(expected.elementalComposition())
                        && sum(plan.products()).totalMicrograms() == expected.totalMicrograms()
                        && amountOfIncludingNested(sum(plan.products()), MaterialCatalog.IRON_OXIDE) == 2_924_000_000_000L
                        && amountOfIncludingNested(sum(plan.products()), MaterialCatalog.QUARTZ)
                                == 2 * SteelMaterials.QUARTZ_GANGUE_PER_ORE_MICROGRAMS
                                + MaterialManifest.CHARCOAL_SILICA_MICROGRAMS,
                "An ore packet holding two source batches keeps all oxide, quartz and ash beyond the reaction limit");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void largeSteelBatchUsesBoundedIngotStackAndExactRemainderPacket(GameTestHelper helper) {
        MaterialLedger iron = MaterialLedger.of(SteelMaterials.reducedIronLot(), 86_800_000_000_000L);
        MaterialLedger carbon = MaterialLedger.of(MaterialLot.fixed(CARBON), 700_000_000_000L);
        SteelProcess.Plan plan = SteelProcess.prepare(ImpurityMaterials.create(iron), ImpurityMaterials.create(carbon));
        helper.assertTrue(plan != null && plan.products().stream().allMatch(stack -> stack.getCount() <= stack.getMaxStackSize())
                        && plan.products().stream().filter(stack -> stack.is(SteelContent.STEEL_INGOT.get()))
                                .mapToInt(ItemStack::getCount).sum() == 64
                        && sum(plan.products()).equals(MaterialLedger.of(SteelMaterials.steelLot(), 87_500_000_000_000L))
                        && sum(plan.products()).elementalComposition().equals(iron.plus(carbon).elementalComposition()),
                "One hundred ingots of steel fit as a legal stack plus an exact alloy packet without overflow or matter loss");
        ItemStack remainder = plan.products().stream().filter(stack -> !stack.is(SteelContent.STEEL_INGOT.get()))
                .findFirst().orElseThrow();
        SteelProcess.Plan next = SteelProcess.prepare(remainder, ItemStack.EMPTY);
        helper.assertTrue(next != null && next.mode() == SteelProcess.Mode.RECASTING && next.inputs().size() == 1
                        && next.products().size() == 1 && next.products().get(0).is(SteelContent.STEEL_INGOT.get())
                        && next.products().get(0).getCount() == 36
                        && sum(next.products()).equals(MaterialStackPacking.readCanonicalStack(remainder)),
                "The excess from carburization is a usable 36-ingot casting charge without extra carbon");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 460)
    public static void blockedSteelOutputsPreserveFeedAndHeatThenCommitOnce(GameTestHelper helper) {
        SteelRetortBlockEntity original = build(helper, Direction.EAST);
        feed(helper);
        charge(helper, energy(helper), BATCH_FE);
        CompoundTag saved = original.saveWithFullMetadata();
        var entries = saved.getCompound("SteelState").getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        for (int slot = 2; slot < 8; slot++) {
            CompoundTag entry = TestStackData.save(new ItemStack(Items.DIRT, 64));
            entry.putInt("Slot", slot);
            entries.add(entry);
        }
        SteelRetortBlockEntity retort = reload(helper, original, saved);
        helper.runAfterDelay(12, () -> {
            helper.assertTrue(retort.result() == MaterialProcessRuntime.Result.OUTPUT_BLOCKED
                            && retort.progress() == 0 && energy(helper).getEnergyStored() == BATCH_FE
                            && !itemHandler(helper).getStackInSlot(0).isEmpty()
                            && !itemHandler(helper).getStackInSlot(1).isEmpty(),
                    "A full steel product inventory spends no heat and consumes neither reactant");
            for (int slot = 2; slot < 8; slot++) {
                helper.assertTrue(itemHandler(helper).extractItem(slot, 64, false).getCount() == 64,
                        "Blocked output items remain recoverable");
            }
            helper.runAfterDelay(410, () -> { assertCompleted(helper, retort); helper.succeed(); });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 510)
    public static void steelSaveReloadResumesPaidHeatAndCannotReplayCompletedBatch(GameTestHelper helper) {
        SteelRetortBlockEntity original = build(helper, Direction.WEST);
        feed(helper);
        charge(helper, energy(helper), BATCH_FE);
        helper.runAfterDelay(40, () -> {
            int paid = original.progress();
            int remaining = energy(helper).getEnergyStored();
            IItemHandler staleItems = itemHandler(helper);
            IEnergyStorage staleEnergy = energy(helper);
            SteelRetortBlockEntity restored = reload(helper, original,
                    original.saveWithFullMetadata());
            helper.assertTrue(paid > 0 && restored.progress() == paid && remaining == BATCH_FE - paid * SteelProcess.FE_PER_TICK
                            && energy(helper).getEnergyStored() == remaining
                            && staleEnergy.receiveEnergy(16, false) == 0
                            && !staleItems.insertItem(1, new ItemStack(Items.CHARCOAL), false).isEmpty(),
                    "Only the reinstalled retort owns the saved reactants and already-paid heat");
            original.recoverOnRemoval();
            helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                            new AABB(original.getBlockPos()).inflate(0.9)).isEmpty(),
                    "A stale entity reference cannot emit a duplicate saved retort body");
            helper.runAfterDelay(410, () -> {
                assertCompleted(helper, restored);
                SteelRetortBlockEntity completed = reload(helper, restored,
                        restored.saveWithFullMetadata());
                helper.runAfterDelay(10, () -> { assertCompleted(helper, completed); helper.succeed(); });
            });
        });
    }

    @GameTest(template = "empty")
    public static void malformedSteelStateIsQuarantinedAndOneBrokenBodyRetainsOriginalPayload(GameTestHelper helper) {
        SteelRetortBlockEntity retort = build(helper, Direction.NORTH);
        feed(helper);
        charge(helper, energy(helper), BATCH_FE);
        retort.processTick();
        CompoundTag saved = retort.saveWithFullMetadata();
        saved.getCompound("SteelState").getCompound("Batch").putInt("Progress", SteelProcess.DURATION + 1);
        Tag original = saved.get("SteelState").copy();
        retort.loadCustomOnly(saved, helper.getLevel().registryAccess());
        retort.processTick();
        helper.assertTrue(retort.quarantined() && retort.progress() == 0 && energy(helper).receiveEnergy(16, false) == 0
                        && retort.saveWithoutMetadata().get("SteelState").equals(original),
                "Invalid steel progress cannot spend FE or partially expose its opaque source state");
        AABB area = new AABB(retort.getBlockPos()).inflate(0.9);
        helper.getLevel().destroyBlock(retort.getBlockPos(), true);
        retort.recoverOnRemoval();
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        helper.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(SteelContent.STEEL_RETORT.get().asItem())
                        && TestStackData.hasBlockEntityData(drops.get(0).getItem())
                        && TestStackData.blockEntityData(drops.get(0).getItem()).get("SteelState").equals(original),
                "Breaking a quarantined retort once retains the complete original payload in exactly one body");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unknownNestedSteelInventoryDataIsPreservedInQuarantine(GameTestHelper helper) {
        SteelRetortBlockEntity retort = build(helper, Direction.SOUTH);
        feed(helper);
        charge(helper, energy(helper), BATCH_FE);
        CompoundTag baseline = retort.saveWithFullMetadata();
        for (int variant = 0; variant < 3; variant++) {
            CompoundTag saved = baseline.copy();
            CompoundTag inventory = saved.getCompound("SteelState").getCompound("Inventory");
            if (variant == 0) {
                ListTag unknownItems = new ListTag();
                unknownItems.add(StringTag.valueOf("future inventory format"));
                inventory.put("Items", unknownItems);
            } else if (variant == 1) {
                inventory.putString("FutureInventoryData", "retain this payload");
            } else {
                inventory.getList("Items", Tag.TAG_COMPOUND).getCompound(0)
                        .putString("FutureItemData", "retain this payload");
            }
            Tag original = saved.get("SteelState").copy();
            retort.loadCustomOnly(saved, helper.getLevel().registryAccess());
            retort.processTick();
            helper.assertTrue(retort.quarantined() && retort.progress() == 0
                            && energy(helper).receiveEnergy(16, false) == 0
                            && retort.items().getStackInSlot(0).isEmpty()
                            && retort.saveWithoutMetadata()
                                    .get("SteelState").equals(original),
                    "Unknown nested steel inventory data remains opaque and recoverable: variant " + variant);
        }
        helper.succeed();
    }

    private static final int BATCH_FE = SteelProcess.DURATION * SteelProcess.FE_PER_TICK;

    private static void feed(GameTestHelper helper) {
        insert(helper, itemHandler(helper), 0, new ItemStack(SteelContent.HEMATITE_ORE_ITEM.get()));
        insert(helper, itemHandler(helper), 1, new ItemStack(Items.CHARCOAL));
    }

    private static SteelRetortBlockEntity reload(GameTestHelper helper, SteelRetortBlockEntity old, CompoundTag saved) {
        BlockEntity decoded = BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), saved);
        helper.assertTrue(decoded instanceof SteelRetortBlockEntity, "Steel save decodes to the registered block entity");
        helper.getLevel().removeBlockEntity(old.getBlockPos());
        helper.getLevel().setBlockEntity(decoded);
        SteelRetortBlockEntity restored = (SteelRetortBlockEntity) decoded;
        helper.assertTrue(!restored.quarantined() && restored.inspection().formed(), "Valid steel state restores an operational retort");
        return restored;
    }

    private static void assertCompleted(GameTestHelper helper, SteelRetortBlockEntity retort) {
        List<ItemStack> outputs = new ArrayList<>();
        for (int slot = 2; slot < 8; slot++) {
            ItemStack stack = itemHandler(helper).getStackInSlot(slot);
            if (!stack.isEmpty()) outputs.add(stack);
        }
        MaterialLedger expected = MaterialStackPacking.readCanonicalStack(new ItemStack(SteelContent.HEMATITE_ORE_ITEM.get()))
                .plus(MaterialStackPacking.readCanonicalStack(new ItemStack(Items.CHARCOAL)));
        helper.assertTrue(retort.progress() == 0 && energy(helper).getEnergyStored() == 0
                        && itemHandler(helper).getStackInSlot(0).isEmpty() && itemHandler(helper).getStackInSlot(1).isEmpty()
                        && outputs.size() == 4 && sum(outputs).totalMicrograms() == expected.totalMicrograms()
                        && sum(outputs).elementalComposition().equals(expected.elementalComposition()),
                "One paid steel batch completes once with all four conserved output streams");
    }

    private static final BlockPos POS = new BlockPos(3, 2, 3);

    private static SteelRetortBlockEntity build(GameTestHelper helper, Direction front) {
        for (int up = -1; up <= 1; up++) {
            for (int depth = 0; depth <= 2; depth++) {
                for (int right = -1; right <= 1; right++) {
                    Block block = up == 0 && depth == 0 && right == 0 ? SteelContent.STEEL_RETORT.get()
                            : up == 0 && depth == 1 && right == 0 ? Blocks.AIR
                            : up == 1 && depth == 1 && right == 0 ? ChemistryContent.LIME_KILN_GAS_HOOD.get()
                            : ModContent.KILN_BRICKS.get();
                    var state = block.defaultBlockState();
                    if (block == SteelContent.STEEL_RETORT.get()) state = state.setValue(SteelRetortBlock.FACING, front);
                    helper.setBlock(local(front, right, up, depth), state);
                }
            }
        }
        SteelRetortBlockEntity retort = org.astratech.gametest.TestStackData.getBlockEntity(helper, POS);
        helper.assertTrue(retort != null && retort.inspection().formed(),
                "The retort forms from the existing kiln-brick, gas-hood and clear-chamber assembly");
        return retort;
    }

    private static BlockPos local(Direction front, int right, int up, int depth) {
        return POS.relative(front.getClockWise(), right).above(up).relative(front.getOpposite(), depth);
    }

    private static IItemHandler itemHandler(GameTestHelper helper) {
        IItemHandler items = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(POS), Direction.UP);
        helper.assertTrue(items != null && items.getSlots() == SteelRetortBlockEntity.SLOTS,
                "The steel retort exposes two feed and six withdraw-only product slots");
        return items;
    }

    private static IEnergyStorage energy(GameTestHelper helper) {
        IEnergyStorage energy = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(POS), Direction.UP);
        helper.assertTrue(energy != null && energy.getMaxEnergyStored() == SteelRetortBlockEntity.CAPACITY,
                "The steel retort exposes its bounded heat-work buffer");
        return energy;
    }

    private static void insert(GameTestHelper helper, IItemHandler items, int slot, ItemStack stack) {
        helper.assertTrue(items.insertItem(slot, stack.copy(), true).isEmpty()
                        && items.getStackInSlot(slot).isEmpty(), "Simulated steel feed insertion does not mutate the machine");
        helper.assertTrue(items.insertItem(slot, stack.copy(), false).isEmpty(), "The exact batch feed enters its retort slot");
    }

    private static void charge(GameTestHelper helper, IEnergyStorage energy, int amount) {
        int remaining = amount;
        while (remaining > 0) {
            int received = energy.receiveEnergy(remaining, false);
            helper.assertTrue(received > 0 && received <= SteelRetortBlockEntity.MAX_RECEIVE,
                    "The retort accepts bounded FE transfers");
            remaining -= received;
        }
    }

    private static MaterialLedger sum(List<ItemStack> stacks) {
        MaterialLedger ledger = MaterialLedger.EMPTY;
        for (ItemStack stack : stacks) ledger = ledger.plus(MaterialStackPacking.readCanonicalStack(stack));
        return ledger;
    }

    private static boolean containsIdentity(MaterialLedger ledger, MaterialIdentity identity) {
        return ledger.amountsMicrograms().keySet().stream().anyMatch(lot -> lot.identity().equals(identity));
    }

    private static long amountOf(MaterialLedger ledger, MaterialIdentity identity) {
        return ledger.amountsMicrograms().entrySet().stream().filter(entry -> entry.getKey().identity().equals(identity))
                .mapToLong(Map.Entry::getValue).sum();
    }

    private static long amountOfIncludingNested(MaterialLedger ledger, MaterialIdentity identity) {
        long total = 0;
        for (var entry : ledger.amountsMicrograms().entrySet()) {
            if (entry.getKey().identity().equals(identity)) total = Math.addExact(total, entry.getValue());
            total = Math.addExact(total, amountOfIncludingNested(entry.getKey().constituents(), identity));
        }
        return total;
    }

    private static MaterialLedger identityPart(MaterialLedger ledger, MaterialIdentity identity) {
        Map<MaterialLot, Long> matching = ledger.amountsMicrograms().entrySet().stream()
                .filter(entry -> entry.getKey().identity().equals(identity))
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return matching.isEmpty() ? MaterialLedger.EMPTY : MaterialLedger.of(matching);
    }
}
