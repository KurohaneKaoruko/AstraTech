package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import org.astratech.AstraTech;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.element.ElementItems;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.tinbronze.MetallurgicalRetortBlock;
import org.astratech.content.tinbronze.MetallurgicalRetortBlockEntity;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.content.tinbronze.TinBronzeMaterials;
import org.astratech.content.tinbronze.TinBronzeProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MassShapedRecipe;
import net.minecraft.resources.ResourceLocation;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import org.astratech.registry.ModContent;

/** Focused thermal-contract checks: exact SnO2/C source tails and reviewed CuSn10 identity. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TinBronzeThermalGameTests {
    private static final MaterialIdentity CARBON = MaterialDefinitions.pureElement("carbon");
    private static final MaterialIdentity TIN = TinBronzeMaterials.TIN;
    private static final MaterialIdentity COPPER = TinBronzeMaterials.COPPER;

    private TinBronzeThermalGameTests() { }

    @GameTest(template = "empty")
    public static void reviewedCharcoalBaselineReturnsTinGasAshAndEveryTail(GameTestHelper helper) {
        ItemStack cassiterite = packet(MaterialCatalog.CASSITERITE, 271_278_000_000L);
        ItemStack charcoal = new ItemStack(Items.CHARCOAL);
        TinBronzeProcess.Plan plan = TinBronzeProcess.prepare(cassiterite, charcoal);
        helper.assertTrue(plan != null, "The reviewed charcoal route has enough SnO2 and carbon for its baseline batch");
        MaterialLedger actual = sum(plan.products());
        MaterialLedger expected = ledger(TIN, 112_000_000_000L)
                .plus(ledger(TIN, 101_678_000_000L))
                .plus(ledger(SiliconContent.CARBON_MONOXIDE, 100_800_000_000L))
                .plus(ledger(CARBON, 334_800_000_000L))
                .plus(ledger(MaterialCatalog.SILICON_DIOXIDE, 30_000_000_000L));
        helper.assertTrue(plan != null && plan.moles() == 1_800 && plan.products().size() == 5
                        && actual.equals(expected)
                        && actual.elementalComposition().equals(sum(List.of(cassiterite, charcoal)).elementalComposition()),
                "The reviewed 1800 mol charcoal route emits one 112 kg tin ingot, the exact tin tail, captured CO, carbon tail and silica ash");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void maximumMolesCapPreservesCassiteriteAndCarbonTails(GameTestHelper helper) {
        ItemStack cassiterite = packet(MaterialCatalog.CASSITERITE, 400_000_000_000L);
        ItemStack carbon = packet(CARBON, 100_000_000_007L);
        TinBronzeProcess.Plan plan = TinBronzeProcess.prepare(cassiterite, carbon);
        helper.assertTrue(plan != null, "The oversized source packets produce a capped thermal batch");
        MaterialLedger actual = sum(plan.products());
        MaterialLedger source = MaterialStackPacking.readCanonicalStack(cassiterite)
                .plus(MaterialStackPacking.readCanonicalStack(carbon));
        MaterialLedger expected = ledger(TIN, 224_000_000_000L)
                .plus(ledger(TIN, 13_420_000_000L))
                .plus(ledger(SiliconContent.CARBON_MONOXIDE, 112_000_000_000L))
                .plus(MaterialStackPacking.readCanonicalStack(cassiterite).partition(301_420_000_000L).remainder())
                .plus(MaterialStackPacking.readCanonicalStack(carbon).partition(48_000_000_000L).remainder());
        helper.assertTrue(plan != null && plan.moles() == TinBronzeProcess.MAX_MOLES
                        && actual.equals(expected) && actual.totalMicrograms() == source.totalMicrograms()
                        && actual.elementalComposition().equals(source.elementalComposition()),
                "A 2000 mol cap produces exactly two ingots plus a 13.42 kg tin tail and retains both exact source remainders");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void reviewedCuSn10AlloyProducesFourBlanksAndAnIdentityPreservingHeel(GameTestHelper helper) {
        ItemStack copper = packet(COPPER, 1_008_000_000_000L);
        ItemStack tin = packet(TIN, 112_000_000_000L);
        TinBronzeProcess.Plan plan = TinBronzeProcess.prepare(copper, tin);
        helper.assertTrue(plan != null && plan.mode() == TinBronzeProcess.Mode.ALLOYING_CASTING
                        && plan.stages().size() == 2 && plan.products().size() == 2
                        && plan.products().get(0).is(TinBronzeContent.BRONZE_ROD_BLANK.get())
                        && plan.products().get(0).getCount() == 4
                        && MaterialStackPacking.readCanonicalStack(plan.products().get(0))
                                .equals(TinBronzeMaterials.bronze(1_008_000_000_000L))
                        && MaterialStackPacking.readCanonicalStack(plan.products().get(1))
                                .equals(TinBronzeMaterials.bronze(112_000_000_000L)),
                "CuSn10 alloying first audits separate Cu/Sn inputs, then casts four 252 kg blanks while retaining the 112 kg reviewed bronze heel");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 450)
    public static void actualRetortBatchConsumes6400FeAndCommitsAllStreams(GameTestHelper helper) {
        MetallurgicalRetortBlockEntity retort = build(helper, Direction.NORTH);
        IItemHandler items = itemHandler(helper);
        insert(helper, items, 0, packet(MaterialCatalog.CASSITERITE, 271_278_000_000L));
        insert(helper, items, 1, new ItemStack(Items.CHARCOAL));
        IEnergyStorage energy = energy(helper);
        charge(helper, energy, TinBronzeProcess.FE_PER_TICK * TinBronzeProcess.DURATION);
        helper.runAfterDelay(410, () -> {
            MaterialLedger expected = ledger(TIN, 112_000_000_000L)
                    .plus(ledger(TIN, 101_678_000_000L))
                    .plus(ledger(SiliconContent.CARBON_MONOXIDE, 100_800_000_000L))
                    .plus(ledger(CARBON, 334_800_000_000L))
                    .plus(ledger(MaterialCatalog.SILICON_DIOXIDE, 30_000_000_000L));
            MaterialLedger actual = MaterialLedger.EMPTY;
            int occupied = 0;
            for (int slot = MetallurgicalRetortBlockEntity.OUTPUT_START; slot < MetallurgicalRetortBlockEntity.SLOTS; slot++) {
                ItemStack stack = items.getStackInSlot(slot);
                if (!stack.isEmpty()) { occupied++; actual = actual.plus(MaterialStackPacking.readCanonicalStack(stack)); }
            }
            helper.assertTrue(retort.progress() == 0 && energy.getEnergyStored() == 0
                            && items.getStackInSlot(0).isEmpty() && items.getStackInSlot(1).isEmpty()
                            && occupied == 5 && actual.equals(expected),
                    "The real retort ticker charges 16 FE for each of 400 progress ticks, commits on a free tick, and preserves all five streams");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void samplesLooseElementsAndAlteredIdentityCannotEnterThermalRoutes(GameTestHelper helper) {
        ItemStack legacyTin = ElementItems.legacyItem(50).toStack();
        ItemStack cassiterite = packet(MaterialCatalog.CASSITERITE, 150_710_000L);
        ItemStack carbon = packet(CARBON, 24_000_000L);
        ItemStack wrongReagent = packet(SiliconContent.CARBON_MONOXIDE, 28_000_000L);
        ItemStack looseBronze = ImpurityMaterials.create(ledger(COPPER, 9L).plus(ledger(TIN, 1L)));
        helper.assertTrue(!TinBronzeProcess.accepts(1, legacyTin)
                        && TinBronzeProcess.prepare(new ItemStack(Items.COPPER_INGOT), legacyTin) == null
                        && TinBronzeProcess.prepare(cassiterite, wrongReagent) == null
                        && TinBronzeProcess.prepare(looseBronze, ItemStack.EMPTY) == null
                        && TinBronzeProcess.prepare(cassiterite, carbon) != null,
                "The one gram reference tin sample, captured CO, and loose Cu/Sn vector cannot counterfeit reviewed thermal inputs");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void constructionRecipesRemainDistinctAtActualCraftingLookup(GameTestHelper helper) {
        List<ItemStack> grid = new ArrayList<>(List.of(EngineeringItems.IRON_PLATE.toStack(),
                EngineeringItems.IRON_PLATE.toStack(), ModContent.KILN_BRICKS.toStack(),
                new ItemStack(Items.IRON_INGOT), EngineeringItems.COPPER_WIRE.toStack(),
                new ItemStack(Items.IRON_INGOT), ItemStack.EMPTY, new ItemStack(Items.IRON_INGOT), ItemStack.EMPTY));
        CraftingInput retort = CraftingInput.of(3, 3, grid);
        var recipes = helper.getLevel().getRecipeManager();
        var actual = recipes.getRecipeFor(RecipeType.CRAFTING, retort, helper.getLevel()).orElseThrow();
        helper.assertTrue(actual.getId().equals(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "metallurgical_retort"))
                        && actual instanceof MassShapedRecipe
                        && actual.assemble(retort, helper.getLevel().registryAccess()).is(TinBronzeContent.METALLURGICAL_RETORT.asItem()),
                "PPB/RWR/_R_ must actually select the retort without being shadowed by the silicon furnace");
        ((MassShapedRecipe) actual).audit(helper.getLevel().registryAccess());
        grid.set(1, ModContent.KILN_BRICKS.toStack());
        grid.set(2, EngineeringItems.IRON_PLATE.toStack());
        CraftingInput silicon = CraftingInput.of(3, 3, grid);
        var other = recipes.getRecipeFor(RecipeType.CRAFTING, silicon, helper.getLevel()).orElseThrow();
        helper.assertTrue(other.getId().equals(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "silicon_reduction_furnace"))
                        && other.assemble(silicon, helper.getLevel().registryAccess()).is(SiliconContent.FURNACE.asItem()),
                "PBP/RWR/_R_ must still select the existing silicon controller with the same materials");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 450)
    public static void aBlockedFifthStreamPreservesAllFeedAndPaidWorkAcrossReload(GameTestHelper helper) {
        MetallurgicalRetortBlockEntity retort = build(helper, Direction.NORTH);
        insert(helper, retort.items(), 0, packet(MaterialCatalog.CASSITERITE, 271_278_000_000L));
        insert(helper, retort.items(), 1, new ItemStack(Items.CHARCOAL));
        charge(helper, retort.energyStorage(), 6400);
        retort.processTick();
        int progress = retort.progress();
        int paidEnergy = retort.energyStorage().getEnergyStored();
        for (int call = 0; call < 8; call++) retort.processTick();
        helper.assertTrue(progress == 1 && paidEnergy == 6384 && retort.progress() == progress
                        && retort.energyStorage().getEnergyStored() == paidEnergy,
                "Multiple callers share one real tick and exactly one 16 FE debit");
        CompoundTag saved = retort.saveWithFullMetadata();
        var entries = saved.getCompound("RetortState").getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        for (int slot : List.of(6, 7)) {
            CompoundTag blocker = TestStackData.save(new ItemStack(Items.DIRT, 64));
            blocker.putInt("Slot", slot);
            entries.add(blocker);
        }
        IItemHandler staleItems = retort.items();
        IEnergyStorage staleEnergy = retort.energyStorage();
        MetallurgicalRetortBlockEntity restored = reload(helper, retort, saved);
        helper.assertTrue(staleEnergy.receiveEnergy(16, false) == 0
                        && !staleItems.insertItem(1, new ItemStack(Items.CHARCOAL), false).isEmpty(),
                "Replacing a saved BE invalidates both old mutation entrances");
        helper.runAfterDelay(12, () -> {
            helper.assertTrue(restored.progress() == progress && restored.energyStorage().getEnergyStored() == paidEnergy
                            && restored.result() == MaterialProcessRuntime.Result.OUTPUT_BLOCKED
                            && restored.items().getStackInSlot(0).getCount() == 1
                            && restored.items().getStackInSlot(1).getCount() == 1
                            && restored.items().getStackInSlot(2).isEmpty(),
                    "Four free output slots cannot commit any part of the five-stream charcoal reaction or debit further FE");
            for (int slot : List.of(6, 7)) helper.assertTrue(restored.items().extractItem(slot, 64, false).getCount() == 64,
                    "Existing output blockers remain recoverable");
            helper.runAfterDelay(410, () -> {
                MaterialLedger expected = ledger(TIN, 213_678_000_000L)
                        .plus(ledger(SiliconContent.CARBON_MONOXIDE, 100_800_000_000L))
                        .plus(ledger(CARBON, 334_800_000_000L))
                        .plus(ledger(MaterialCatalog.SILICON_DIOXIDE, 30_000_000_000L));
                helper.assertTrue(outputLedger(restored).equals(expected) && restored.energyStorage().getEnergyStored() == 0
                                && restored.items().getStackInSlot(0).isEmpty() && restored.items().getStackInSlot(1).isEmpty(),
                        "Unblocking resumes the saved paid work and recovers the exact five-stream ledger for 6400 total FE");
                CompoundTag completed = restored.saveWithFullMetadata();
                MetallurgicalRetortBlockEntity finalState = reload(helper, restored, completed);
                finalState.processTick();
                helper.assertTrue(outputLedger(finalState).equals(expected), "Reloading completed products cannot repeat the reaction");
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty")
    public static void malformedInventoryAndBatchRemainOpaqueThroughRemoval(GameTestHelper helper) {
        MetallurgicalRetortBlockEntity retort = build(helper, Direction.NORTH);
        insert(helper, retort.items(), 0, packet(MaterialCatalog.CASSITERITE, 271_278_000_000L));
        insert(helper, retort.items(), 1, new ItemStack(Items.CHARCOAL));
        charge(helper, retort.energyStorage(), 6400);
        retort.processTick();
        CompoundTag valid = retort.saveWithFullMetadata();
        List<CompoundTag> invalid = new ArrayList<>();
        CompoundTag unknownVersion = valid.copy();
        unknownVersion.getCompound("RetortState").putInt("Version", 99);
        invalid.add(unknownVersion);
        CompoundTag duplicate = valid.copy();
        var entries = duplicate.getCompound("RetortState").getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        entries.add(entries.get(0).copy());
        invalid.add(duplicate);
        CompoundTag unknownComponent = valid.copy();
        unknownComponent.getCompound("RetortState").getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND)
                .getCompound(0).getCompound("tag").putString(AstraTech.MOD_ID + ":unknown_tin_component", "preserve");
        helper.assertTrue(!unknownComponent.equals(valid), "Unknown material NBT must change the actual saved packet");
        invalid.add(unknownComponent);
        CompoundTag wrongProgress = valid.copy();
        wrongProgress.getCompound("RetortState").getCompound("Batch").putInt("Progress", 401);
        invalid.add(wrongProgress);
        for (CompoundTag malformed : invalid) {
            Tag raw = malformed.get("RetortState").copy();
            retort.loadCustomOnly(malformed, helper.getLevel().registryAccess());
            retort.processTick();
            helper.assertTrue(retort.quarantined() && retort.energyStorage().receiveEnergy(16, false) == 0
                            && retort.saveWithoutMetadata(helper.getLevel().registryAccess()).get("RetortState").equals(raw),
                    "Invalid version, duplicate slots, unknown components and malformed work preserve the original raw payload");
            for (int slot = 0; slot < 8; slot++) helper.assertTrue(retort.items().getStackInSlot(slot).isEmpty(),
                    "No partially decoded stack escapes quarantine");
        }
        Tag raw = retort.saveWithoutMetadata(helper.getLevel().registryAccess()).get("RetortState").copy();
        AABB area = new AABB(retort.getBlockPos()).inflate(0.9);
        helper.getLevel().destroyBlock(retort.getBlockPos(), true);
        retort.recoverOnRemoval();
        var drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        helper.assertTrue(drops.size() == 1 && TestStackData.hasBlockEntityData(drops.get(0).getItem())
                        && TestStackData.blockEntityData(drops.get(0).getItem()).get("RetortState").equals(raw),
                "Repeated removal emits exactly one body containing the untouched quarantined inventory");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void carbonLimitedBatchesRetainEverySubMoleRemainder(GameTestHelper helper) {
        ItemStack ore = packet(MaterialCatalog.CASSITERITE, 150_710_007L);
        ItemStack carbon = packet(CARBON, 24_000_005L);
        var plan = TinBronzeProcess.prepare(ore, carbon);
        helper.assertTrue(plan != null && plan.moles() == 1
                        && sum(plan.products()).elementalComposition().equals(sum(List.of(ore, carbon)).elementalComposition())
                        && sum(plan.products()).equals(ledger(TIN, 118_710_000L)
                                .plus(ledger(SiliconContent.CARBON_MONOXIDE, 56_000_000L))
                                .plus(MaterialStackPacking.readCanonicalStack(ore).partition(150_710_000L).remainder())
                                .plus(ledger(CARBON, 5L)))
                        && TinBronzeProcess.prepare(ore, packet(CARBON, 23_999_999L)) == null
                        && TinBronzeProcess.prepare(packet(MaterialCatalog.CASSITERITE, 150_709_999L), carbon) == null,
                "Whole-mole reduction preserves complementary SnO2 and carbon tails and cannot round insufficient feed up");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 460)
    public static void oneSurvivalPlacedBodyResumesItsActualPaidWork(GameTestHelper helper) {
        MetallurgicalRetortBlockEntity retort = build(helper, Direction.NORTH);
        insert(helper, retort.items(), 0, new ItemStack(Items.COPPER_INGOT));
        insert(helper, retort.items(), 1, TinBronzeContent.TIN_INGOT.toStack());
        charge(helper, retort.energyStorage(), 6400);
        helper.runAfterDelay(20, () -> {
            int progress = retort.progress();
            int energy = retort.energyStorage().getEnergyStored();
            helper.assertTrue(progress > 0 && energy == 6400 - progress * 16,
                    "The body starts with actual paid thermal progress");
            IItemHandler oldItems = retort.items();
            IEnergyStorage oldEnergy = retort.energyStorage();
            AABB area = new AABB(retort.getBlockPos()).inflate(0.9);
            helper.getLevel().destroyBlock(retort.getBlockPos(), true);
            retort.recoverOnRemoval();
            var drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
            helper.assertTrue(drops.size() == 1 && oldItems.getStackInSlot(0).isEmpty() && oldEnergy.getEnergyStored() == 0
                            && oldEnergy.receiveEnergy(512, false) == 0, "A single saved body owns the live alloy charge and energy");
            ItemStack body = drops.get(0).getItem().copy();
            drops.get(0).discard();
            try (GameTestPlayers players = new GameTestPlayers(helper)) {
                var player = players.create();
                BlockPos support = retort.getBlockPos().below();
                player.setPos(support.getX() + 0.5, support.getY() + 1, support.getZ() - 2.5);
                player.setYRot(0);
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, body);
                var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(support).add(0, 0.5, 0),
                        Direction.UP, support, false);
                helper.assertTrue(((net.minecraft.world.item.BlockItem) body.getItem()).place(
                                new net.minecraft.world.item.context.BlockPlaceContext(player, net.minecraft.world.InteractionHand.MAIN_HAND, body, hit))
                                .consumesAction() && body.isEmpty(), "Ordinary survival placement consumes the one saved retort body");
            }
            MetallurgicalRetortBlockEntity restored = org.astratech.gametest.TestStackData.getBlockEntity(helper, POS);
            helper.assertTrue(restored != retort && restored.inspection().formed() && restored.progress() == progress
                            && restored.energyStorage().getEnergyStored() == energy, "Normal item component loading restores the same paid work and FE");
            helper.runAfterDelay(410, () -> {
                helper.assertTrue(restored.energyStorage().getEnergyStored() == 0 && restored.items().getStackInSlot(0).isEmpty()
                                && restored.items().getStackInSlot(1).isEmpty()
                                && restored.items().getStackInSlot(2).is(TinBronzeContent.BRONZE_ROD_BLANK.get())
                                && restored.items().getStackInSlot(2).getCount() == 4
                                && outputLedger(restored).equals(TinBronzeMaterials.bronze(1_120_000_000_000L)),
                        "The moved physical charge finishes once at 6400 total FE, preserving the four blanks and heel");
                helper.succeed();
            });
        });
    }

    private static MaterialLedger outputLedger(MetallurgicalRetortBlockEntity retort) {
        MaterialLedger total = MaterialLedger.EMPTY;
        for (int slot = 2; slot < 8; slot++) {
            ItemStack stack = retort.items().getStackInSlot(slot);
            if (!stack.isEmpty()) total = total.plus(MaterialStackPacking.readCanonicalStack(stack));
        }
        return total;
    }

    private static MetallurgicalRetortBlockEntity reload(GameTestHelper helper, MetallurgicalRetortBlockEntity current,
                                                         CompoundTag saved) {
        BlockEntity restored = BlockEntity.loadStatic(current.getBlockPos(), current.getBlockState(), saved);
        helper.assertTrue(restored instanceof MetallurgicalRetortBlockEntity, "The registered retort BE must restore its actual NBT");
        helper.getLevel().removeBlockEntity(current.getBlockPos());
        helper.getLevel().setBlockEntity(restored);
        return (MetallurgicalRetortBlockEntity) restored;
    }

    private static final BlockPos POS = new BlockPos(3, 2, 3);

    private static MetallurgicalRetortBlockEntity build(GameTestHelper helper, Direction front) {
        for (int up = -1; up <= 1; up++) {
            for (int depth = 0; depth <= 2; depth++) {
                for (int right = -1; right <= 1; right++) {
                    Block block = up == 0 && depth == 0 && right == 0 ? TinBronzeContent.METALLURGICAL_RETORT.get()
                            : up == 0 && depth == 1 && right == 0 ? Blocks.AIR
                            : up == 1 && depth == 1 && right == 0 ? ChemistryContent.LIME_KILN_GAS_HOOD.get()
                            : ModContent.KILN_BRICKS.get();
                    var state = block.defaultBlockState();
                    if (block == TinBronzeContent.METALLURGICAL_RETORT.get()) state = state.setValue(MetallurgicalRetortBlock.FACING, front);
                    helper.setBlock(local(front, right, up, depth), state);
                }
            }
        }
        MetallurgicalRetortBlockEntity retort = org.astratech.gametest.TestStackData.getBlockEntity(helper, POS);
        helper.assertTrue(retort != null && retort.inspection().formed(), "The retort accepts the existing kiln-brick lining bootstrap");
        return retort;
    }

    private static BlockPos local(Direction front, int right, int up, int depth) {
        return POS.relative(front.getClockWise(), right).above(up).relative(front.getOpposite(), depth);
    }

    private static IItemHandler itemHandler(GameTestHelper helper) {
        IItemHandler items = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(POS), Direction.UP);
        helper.assertTrue(items != null && items.getSlots() == MetallurgicalRetortBlockEntity.SLOTS, "The retort exposes two feed and six output slots");
        return items;
    }

    private static IEnergyStorage energy(GameTestHelper helper) {
        IEnergyStorage energy = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(POS), Direction.UP);
        helper.assertTrue(energy != null && energy.getMaxEnergyStored() == MetallurgicalRetortBlockEntity.CAPACITY, "The retort exposes its bounded FE buffer");
        return energy;
    }

    private static void insert(GameTestHelper helper, IItemHandler items, int slot, ItemStack stack) {
        helper.assertTrue(items.insertItem(slot, stack.copy(), true).isEmpty() && items.getStackInSlot(slot).isEmpty(), "Simulated insertion does not mutate the retort");
        helper.assertTrue(items.insertItem(slot, stack.copy(), false).isEmpty(), "The canonical thermal feed enters the retort");
    }

    private static void charge(GameTestHelper helper, IEnergyStorage energy, int amount) {
        int remaining = amount;
        while (remaining > 0) {
            int received = energy.receiveEnergy(remaining, false);
            helper.assertTrue(received > 0 && received <= 512 && received <= remaining, "The retort receive limit is 512 FE per transfer");
            remaining -= received;
        }
    }

    private static ItemStack packet(MaterialIdentity identity, long mass) {
        return ImpurityMaterials.create(ledger(identity, mass));
    }

    private static MaterialLedger ledger(MaterialIdentity identity, long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass);
    }

    private static MaterialLedger sum(List<ItemStack> stacks) {
        MaterialLedger result = MaterialLedger.EMPTY;
        for (ItemStack stack : stacks) result = result.plus(MaterialStackPacking.readCanonicalStack(stack));
        return result;
    }
}
