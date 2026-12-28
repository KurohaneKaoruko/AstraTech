package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.AstraTech;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingBlock;
import org.astratech.content.steel.SteelForgingBlockEntity;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.structure.StructuralMaterialRatings;
import org.astratech.content.structure.StructuralMaterialTier;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Real machine, survival removal/placement and final structural assembly; no synthetic recipe runner. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SteelForgingGameTests {
    private static final BlockPos POS = new BlockPos(3, 2, 3);
    private static final int BATCH_FE = SteelForgingProcess.BATCH_FE;
    private static final String STATE = SteelForgingBlockEntity.STATE_KEY;

    private SteelForgingGameTests() { }

    @GameTest(template = "empty")
    public static void forgingPreservesTheExactReviewedSteelLotAndRejectsComponentForgery(GameTestHelper helper) {
        ItemStack ingot = ingots(1);
        SteelForgingProcess.Plan plan = SteelForgingProcess.prepare(ingot);
        MaterialLedger expected = MaterialLedger.of(SteelMaterials.steelLot(), 875_000_000_000L);
        helper.assertTrue(plan != null && plan.definition().input().equals(expected)
                        && plan.definition().rule() == MaterialProcessAudit.Rule.IDENTITY_PRESERVING
                        && plan.definition().durationTicks() == 400 && BATCH_FE == 6400
                        && plan.products().size() == 1 && SteelForgingProcess.isProduct(plan.products().get(0))
                        && MaterialStackPacking.readCanonicalStack(plan.products().get(0)).equals(expected)
                        && expected.elementalComposition().equals(new MaterialComposition(Map.of(
                                "iron", 868_000_000_000L, "carbon", 7_000_000_000L))),
                "Closed hot forging changes shape only: one exact 875 kg steel lot remains 868 kg Fe plus 7 kg C");
        ItemStack renamed = ingot.copy();
        TestStackData.setCustomName(renamed, Component.literal("Forged Steel Frame"));
        ItemStack forgedMass = ingot.copy();
        MaterialStackData.set(forgedMass, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("iron", 875_000_000_000L)));
        ItemStack removedComponent = ingot.copy();
        removedComponent.getOrCreateTag().putBoolean("astratech:test_max_stack_patch", true);
        helper.assertTrue(!SteelForgingProcess.accepts(new ItemStack(Items.IRON_INGOT))
                        && !SteelForgingProcess.accepts(ImpurityMaterials.create(expected))
                        && !SteelForgingProcess.accepts(frames(1))
                        && !SteelForgingProcess.accepts(renamed) && !SteelForgingProcess.accepts(forgedMass)
                        && !SteelForgingProcess.accepts(removedComponent)
                        && SteelForgingProcess.accepts(ingots(64)),
                "Only ordinary calibrated steel ingots enter: matching masses, renamed items and component patches cannot impersonate them");
        // Caller-owned previews cannot mutate a later processing plan.
        plan.products().get(0).setCount(64);
        plan.snapshot().putString("Feed", "forged");
        helper.assertTrue(plan.products().get(0).getCount() == 1
                        && plan.snapshot().getString("Feed").equals("astratech:steel_ingot"),
                "Recipe previews expose copied products and locked input snapshots");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void actualFurnaceAssemblyConsumesFourPlatesTwoWiresAndThreeKilnBricks(GameTestHelper helper) {
        List<ItemStack> grid = new ArrayList<>(List.of(
                new ItemStack(EngineeringItems.IRON_PLATE.get()), new ItemStack(EngineeringItems.COPPER_WIRE.get()), new ItemStack(EngineeringItems.IRON_PLATE.get()),
                new ItemStack(EngineeringItems.IRON_PLATE.get()), new ItemStack(EngineeringItems.COPPER_WIRE.get()), new ItemStack(EngineeringItems.IRON_PLATE.get()),
                new ItemStack(ModContent.KILN_BRICKS.get()), new ItemStack(ModContent.KILN_BRICKS.get()), new ItemStack(ModContent.KILN_BRICKS.get())));
        Recipe<CraftingInput> recipe = craftingRecipe(helper, "steel_forging_furnace");
        MaterialRecipeAudit.auditRecipe(recipe, helper.getLevel().registryAccess());
        CraftingInput input = CraftingInput.of(3, 3, grid);
        ItemStack result = recipe.assemble(input, helper.getLevel().registryAccess());
        MaterialComposition expected = new MaterialComposition(Map.of("iron", 1_746_000_000_000L,
                "copper", 252_000_000_000L, "aluminium", 648_000_000_000L,
                "silicon", 2_940_000_000_000L, "oxygen", 3_936_000_000_000L));
        MaterialComposition source = new MaterialComposition(Map.of());
        for (ItemStack stack : grid) source = source.plus(MaterialProfiles.require(stack));
        helper.assertTrue(recipe.matches(input, helper.getLevel()) && result.is(SteelForgingContent.FURNACE_ITEM.get())
                        && result.getCount() == 1 && MaterialProfiles.require(result).equals(expected)
                        && source.equals(expected) && SteelForgingContent.FURNACE_BOM.equals(expected),
                "The loaded mass-shaped assembly accounts for every existing plate, wire and kiln-brick constituent");
        MaterialStackData.set(grid.get(0), MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("iron", 1L)));
        CraftingInput changed = CraftingInput.of(3, 3, grid);
        helper.assertTrue(!recipe.matches(changed, helper.getLevel())
                        && recipe.assemble(changed, helper.getLevel().registryAccess()).isEmpty(),
                "An item-ID match with a forged plate mass cannot create the hot forging furnace");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 450)
    public static void fullOutputPreflightSpendsNeitherFeedNorEnergyUntilRoomExists(GameTestHelper helper) {
        SteelForgingBlockEntity original = build(helper, POS, Direction.EAST);
        insert(helper, original, ingots(1));
        charge(helper, original, BATCH_FE);
        CompoundTag saved = save(helper, original);
        putOutput(helper, saved, frames(64));
        SteelForgingBlockEntity furnace = reload(helper, original, saved);
        helper.runAfterDelay(12, () -> {
            helper.assertTrue(furnace.result() == MaterialProcessRuntime.Result.OUTPUT_BLOCKED
                            && furnace.progress() == 0 && furnace.energyStorage().getEnergyStored() == BATCH_FE
                            && furnace.items().getStackInSlot(0).getCount() == 1
                            && furnace.items().getStackInSlot(1).getCount() == 64,
                    "Full output stalls the entire batch before paid work or input consumption");
            helper.assertTrue(furnace.items().extractItem(1, 1, true).getCount() == 1
                            && furnace.items().getStackInSlot(1).getCount() == 64,
                    "Simulated extraction cannot release capacity or consume the blocked stock");
            helper.assertTrue(furnace.items().extractItem(1, 1, false).getCount() == 1,
                    "Real extraction creates precisely one output space");
            helper.runAfterDelay(410, () -> {
                assertCompleted(helper, furnace, 64);
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 470)
    public static void partialPowerAndRealReloadPreservePaidWorkAndRejectRepeatedOrStaleTickers(GameTestHelper helper) {
        SteelForgingBlockEntity original = build(helper, POS, Direction.WEST);
        insert(helper, original, ingots(1));
        charge(helper, original, 40 * SteelForgingProcess.FE_PER_TICK);
        original.processTick();
        int first = original.progress();
        int firstEnergy = original.energyStorage().getEnergyStored();
        for (int index = 0; index < 30; index++) original.processTick();
        helper.assertTrue(first == 1 && original.progress() == 1 && original.energyStorage().getEnergyStored() == firstEnergy,
                "Repeated calls in the same logical tick pay for and advance only one work step");
        helper.runAfterDelay(50, () -> {
            helper.assertTrue(original.progress() == 40 && original.energyStorage().getEnergyStored() == 0
                            && original.items().getStackInSlot(0).getCount() == 1 && original.items().getStackInSlot(1).isEmpty(),
                    "Exactly forty funded work steps pause without consuming the pending steel ingot");
            original.processTick(); // Pin this exact logical tick before replacing the real block entity.
            IItemHandler staleItems = original.items();
            IEnergyStorage stalePower = original.energyStorage();
            SteelForgingBlockEntity restored = reload(helper, original, save(helper, original));
            charge(helper, restored, BATCH_FE - 40 * SteelForgingProcess.FE_PER_TICK);
            for (int index = 0; index < 30; index++) { original.processTick(); restored.processTick(); }
            helper.assertTrue(restored.progress() == 40
                            && restored.energyStorage().getEnergyStored() == BATCH_FE - 40 * SteelForgingProcess.FE_PER_TICK
                            && stalePower.getEnergyStored() == 0 && stalePower.receiveEnergy(512, false) == 0
                            && staleItems.getStackInSlot(0).isEmpty()
                            && !staleItems.insertItem(0, ingots(1), false).isEmpty()
                            && staleItems.extractItem(1, 64, false).isEmpty(),
                    "Saved tick identity prevents same-tick replay, and only the installed machine owns paid work and inventory");
            original.recoverOnRemoval();
            helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(original.getBlockPos()).inflate(0.9)).isEmpty(),
                    "A stale machine reference cannot emit a second body containing the saved batch");
            helper.runAfterDelay(370, () -> { assertCompleted(helper, restored, 1); helper.succeed(); });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 440)
    public static void fullyPaidSavedBatchWaitsForOutputAndCommitsWithoutAnExtraFeCharge(GameTestHelper helper) {
        SteelForgingBlockEntity original = build(helper, POS, Direction.SOUTH);
        insert(helper, original, ingots(1));
        charge(helper, original, BATCH_FE);
        boolean[] captured = {false};
        helper.onEachTick(() -> {
            if (captured[0] || original.progress() != SteelForgingProcess.DURATION) return;
            captured[0] = true;
            helper.assertTrue(original.energyStorage().getEnergyStored() == 0
                            && original.items().getStackInSlot(0).getCount() == 1
                            && original.items().getStackInSlot(1).isEmpty(),
                    "All 400 work steps cost exactly 6400 FE before the independent atomic commit");
            CompoundTag saved = save(helper, original);
            putOutput(helper, saved, frames(64));
            SteelForgingBlockEntity paid = reload(helper, original, saved);
            helper.runAfterDelay(8, () -> {
                helper.assertTrue(paid.progress() == 400 && paid.result() == MaterialProcessRuntime.Result.OUTPUT_BLOCKED
                                && paid.energyStorage().getEnergyStored() == 0 && paid.items().getStackInSlot(0).getCount() == 1,
                        "Reloaded fully-paid work stays reserved under output backpressure with zero FE");
                paid.items().extractItem(1, 1, false);
                helper.runAfterDelay(3, () -> {
                    assertCompleted(helper, paid, 64);
                    SteelForgingBlockEntity completed = reload(helper, paid, save(helper, paid));
                    helper.runAfterDelay(5, () -> { assertCompleted(helper, completed, 64); helper.succeed(); });
                });
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 880)
    public static void survivalDismantlingAndPlacementRetainFeedOutputFeAndPaidProgress(GameTestHelper helper) {
        SteelForgingBlockEntity original = build(helper, POS, Direction.NORTH);
        insert(helper, original, ingots(2));
        charge(helper, original, 2 * BATCH_FE);
        helper.runAfterDelay(430, () -> {
            int progress = original.progress();
            int storedEnergy = original.energyStorage().getEnergyStored();
            IItemHandler staleItems = original.items();
            IEnergyStorage stalePower = original.energyStorage();
            helper.assertTrue(progress > 0 && progress < 400 && original.items().getStackInSlot(0).getCount() == 1
                            && original.items().getStackInSlot(1).getCount() == 1
                            && storedEnergy == BATCH_FE - progress * SteelForgingProcess.FE_PER_TICK
                            && Block.getDrops(original.getBlockState(), helper.getLevel(), original.getBlockPos(), original).isEmpty(),
                    "A real second batch has paid partial work beside the first completed component, with no ordinary duplicate loot");
            AABB area = new AABB(original.getBlockPos()).inflate(0.9);
            helper.getLevel().destroyBlock(original.getBlockPos(), true);
            original.recoverOnRemoval();
            List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
            helper.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(SteelForgingContent.FURNACE_ITEM.get())
                            && drops.get(0).getItem().getCount() == 1 && TestStackData.hasBlockEntityData(drops.get(0).getItem())
                            && staleItems.getStackInSlot(0).isEmpty() && staleItems.getStackInSlot(1).isEmpty()
                            && stalePower.getEnergyStored() == 0 && stalePower.receiveEnergy(512, false) == 0,
                    "One saved body retains every pending input, produced component and paid work unit");
            ItemStack body = drops.get(0).getItem().copy();
            drops.get(0).discard();
            try (GameTestPlayers players = new GameTestPlayers(helper)) {
                var player = players.create();
                BlockPos support = original.getBlockPos().below();
                player.setPos(support.getX() + 0.5, support.getY() + 1.0, support.getZ() - 2.5);
                player.setYRot(0.0F);
                player.setItemInHand(InteractionHand.MAIN_HAND, body);
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
                helper.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player,
                                InteractionHand.MAIN_HAND, body, hit)).consumesAction() && body.isEmpty(),
                        "Normal survival placement consumes the sole saved furnace body");
            }
            SteelForgingBlockEntity restored = org.astratech.gametest.TestStackData.getBlockEntity(helper, POS);
            helper.assertTrue(restored != original && !restored.quarantined() && restored.progress() == progress
                            && restored.energyStorage().getEnergyStored() == storedEnergy
                            && restored.items().getStackInSlot(0).getCount() == 1
                            && restored.items().getStackInSlot(1).getCount() == 1,
                    "Vanilla block-item component loading restores the exact feed, output, FE and paid progress");
            helper.runAfterDelay(410, () -> { assertCompleted(helper, restored, 2); helper.succeed(); });
        });
    }

    @GameTest(template = "empty")
    public static void malformedAndUnknownInventoryStateRemainsOpaqueInOneRecoverableBody(GameTestHelper helper) {
        SteelForgingBlockEntity furnace = build(helper, POS, Direction.NORTH);
        insert(helper, furnace, ingots(1));
        charge(helper, furnace, BATCH_FE);
        furnace.processTick();
        CompoundTag baseline = save(helper, furnace);
        Tag lastRaw = null;
        for (int variant = 0; variant < 9; variant++) {
            CompoundTag saved = baseline.copy();
            CompoundTag state = saved.getCompound(STATE);
            CompoundTag inventory = state.getCompound("Inventory");
            switch (variant) {
                case 0 -> inventory.putString("FutureInventory", "retain");
                case 1 -> inventory.getList("Items", Tag.TAG_COMPOUND).getCompound(0).putString("FutureItem", "retain");
                case 2 -> { ListTag list = new ListTag(); list.add(StringTag.valueOf("future format")); inventory.put("Items", list); }
                case 3 -> inventory.getList("Items", Tag.TAG_COMPOUND).add(inventory.getList("Items", Tag.TAG_COMPOUND).getCompound(0).copy());
                case 4 -> putOutput(helper, saved, new ItemStack(Items.DIRT));
                case 5 -> { ItemStack changed = ingots(1); TestStackData.setCustomName(changed, Component.literal("Steel"));
                    CompoundTag entry = TestStackData.save(changed); entry.putInt("Slot", 0);
                    ListTag list = new ListTag(); list.add(entry); inventory.put("Items", list); }
                case 6 -> state.getCompound("Batch").putInt("Progress", 401);
                case 7 -> state.putLong("LastProcessTick", helper.getLevel().getGameTime() + 100);
                case 8 -> state.putString("FutureState", "retain this exact payload");
                default -> throw new AssertionError();
            }
            lastRaw = saved.get(STATE).copy();
            furnace.loadCustomOnly(saved, helper.getLevel().registryAccess());
            furnace.processTick();
            helper.assertTrue(furnace.quarantined() && furnace.progress() == 0
                            && furnace.energyStorage().getEnergyStored() == 0 && furnace.energyStorage().receiveEnergy(512, false) == 0
                            && furnace.items().getStackInSlot(0).isEmpty() && furnace.items().getStackInSlot(1).isEmpty()
                            && furnace.saveWithoutMetadata().get(STATE).equals(lastRaw),
                    "Invalid or unknown forging data is retained exactly, never partly decoded: variant " + variant);
        }
        AABB area = new AABB(furnace.getBlockPos()).inflate(0.9);
        helper.getLevel().destroyBlock(furnace.getBlockPos(), true);
        furnace.recoverOnRemoval();
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        helper.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(SteelForgingContent.FURNACE_ITEM.get())
                        && TestStackData.blockEntityData(drops.get(0).getItem()).get(STATE).equals(lastRaw),
                "Dismantling a quarantined furnace preserves the exact opaque source data in one body");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 430)
    public static void eightActuallyForgedComponentsAssembleTheExistingRatedSteelStructure(GameTestHelper helper) {
        List<SteelForgingBlockEntity> furnaces = new ArrayList<>();
        for (int z = 1; z <= 5; z += 2) {
            for (int x = 1; x <= 5; x += 2) {
                if (x == 3 && z == 3) continue;
                SteelForgingBlockEntity furnace = build(helper, new BlockPos(x, 2, z), Direction.NORTH);
                insert(helper, furnace, ingots(1));
                charge(helper, furnace, BATCH_FE);
                furnaces.add(furnace);
            }
        }
        helper.runAfterDelay(410, () -> {
            List<ItemStack> grid = new ArrayList<>();
            int index = 0;
            for (int slot = 0; slot < 9; slot++) {
                if (slot == 4) { grid.add(ItemStack.EMPTY); continue; }
                SteelForgingBlockEntity furnace = furnaces.get(index++);
                assertCompleted(helper, furnace, 1);
                grid.add(furnace.items().extractItem(1, 1, false));
            }
            Recipe<CraftingInput> recipe = craftingRecipe(helper, "structure_steel");
            MaterialRecipeAudit.auditRecipe(recipe, helper.getLevel().registryAccess());
            CraftingInput input = CraftingInput.of(3, 3, grid);
            ItemStack structure = recipe.assemble(input, helper.getLevel().registryAccess());
            helper.assertTrue(recipe.matches(input, helper.getLevel())
                            && structure.is(MaterialBlocks.STEEL_STRUCTURE_BLOCK.get().asItem()) && structure.getCount() == 1
                            && MaterialProfiles.require(structure).equals(SteelForgingProcess.unitLedger().elementalComposition().times(8))
                            && MaterialProfiles.require(structure).totalMicrograms() == 7_000_000_000_000L
                            && StructuralMaterialRatings.find(MaterialBlocks.STEEL_STRUCTURE_BLOCK.get().defaultBlockState()).orElseThrow()
                                    == StructuralMaterialTier.STEEL,
                    "Eight real 6400-FE hot-forging runs supply the 7000 kg structural block without changing its existing steel rating");
            List<ItemStack> unworked = grid.stream().map(stack -> stack.isEmpty() ? ItemStack.EMPTY : ingots(1)).toList();
            helper.assertTrue(!recipe.matches(CraftingInput.of(3, 3, unworked), helper.getLevel()),
                    "The structural consumer requires completed forged components rather than unworked steel ingots");
            helper.succeed();
        });
    }

    private static SteelForgingBlockEntity build(GameTestHelper helper, BlockPos pos, Direction facing) {
        helper.setBlock(pos.below(), Blocks.STONE);
        helper.setBlock(pos, SteelForgingContent.FURNACE.get().defaultBlockState().setValue(SteelForgingBlock.FACING, facing));
        SteelForgingBlockEntity furnace = org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
        IItemHandler items = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(pos), Direction.UP);
        IEnergyStorage energy = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(pos), Direction.DOWN);
        helper.assertTrue(furnace != null && items == furnace.items() && energy == furnace.energyStorage()
                        && items.getSlots() == 2 && energy.getMaxEnergyStored() == SteelForgingBlockEntity.CAPACITY,
                "The registered live furnace exposes its bounded energy input, steel feed and withdraw-only product slot");
        return furnace;
    }

    private static void insert(GameTestHelper helper, SteelForgingBlockEntity furnace, ItemStack feed) {
        helper.assertTrue(furnace.items().insertItem(0, feed.copy(), true).isEmpty()
                        && furnace.items().getStackInSlot(0).isEmpty()
                        && furnace.items().insertItem(0, feed.copy(), false).isEmpty()
                        && furnace.items().extractItem(0, 64, false).isEmpty()
                        && !furnace.items().insertItem(1, frames(1), false).isEmpty(),
                "Feed insertion respects simulation and automation cannot withdraw feed or insert forged outputs");
        ItemStack exposed = furnace.items().getStackInSlot(0);
        exposed.setCount(1);
        helper.assertTrue(furnace.items().getStackInSlot(0).getCount() == feed.getCount(),
                "Capability stack snapshots cannot mutate the internal feed inventory");
    }

    private static void charge(GameTestHelper helper, SteelForgingBlockEntity furnace, int amount) {
        IEnergyStorage power = furnace.energyStorage();
        int before = power.getEnergyStored();
        helper.assertTrue(power.receiveEnergy(amount, true) == Math.min(amount, Math.min(SteelForgingBlockEntity.MAX_RECEIVE,
                        SteelForgingBlockEntity.CAPACITY - before)) && power.getEnergyStored() == before,
                "Simulated energy transfer changes no FE");
        for (int remaining = amount; remaining > 0;) {
            int received = power.receiveEnergy(remaining, false);
            helper.assertTrue(received > 0 && received <= SteelForgingBlockEntity.MAX_RECEIVE, "FE transfers remain bounded");
            remaining -= received;
        }
        helper.assertTrue(power.extractEnergy(Integer.MAX_VALUE, false) == 0 && !power.canExtract(),
                "Heating and work input cannot be extracted as free power");
    }

    private static CompoundTag save(GameTestHelper helper, SteelForgingBlockEntity furnace) {
        return furnace.saveWithFullMetadata();
    }

    private static void putOutput(GameTestHelper helper, CompoundTag saved, ItemStack output) {
        CompoundTag entry = TestStackData.save(output);
        entry.putInt("Slot", 1);
        saved.getCompound(STATE).getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND).add(entry);
    }

    private static SteelForgingBlockEntity reload(GameTestHelper helper, SteelForgingBlockEntity old, CompoundTag saved) {
        BlockEntity decoded = BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), saved);
        helper.assertTrue(decoded instanceof SteelForgingBlockEntity, "Saved furnace resolves its registered block-entity type");
        helper.getLevel().removeBlockEntity(old.getBlockPos());
        helper.getLevel().setBlockEntity(decoded);
        SteelForgingBlockEntity restored = (SteelForgingBlockEntity) decoded;
        helper.assertTrue(!restored.quarantined(), "Canonical furnace state restores without quarantine");
        return restored;
    }

    private static void assertCompleted(GameTestHelper helper, SteelForgingBlockEntity furnace, int outputCount) {
        ItemStack output = furnace.items().getStackInSlot(1);
        helper.assertTrue(furnace.progress() == 0 && furnace.energyStorage().getEnergyStored() == 0
                        && furnace.items().getStackInSlot(0).isEmpty() && output.getCount() == outputCount
                        && SteelForgingProcess.isProduct(output)
                        && MaterialStackPacking.readCanonicalStack(output).equals(SteelForgingProcess.unitLedger().times(outputCount)),
                "Paid batches commit once with no pending feed, no residual FE and every exact original steel lot in the output");
    }

    @SuppressWarnings("unchecked")
    private static Recipe<CraftingInput> craftingRecipe(GameTestHelper helper, String path) {
        return (Recipe<CraftingInput>) helper.getLevel().getRecipeManager().byKey(SteelMaterials.id(path)).orElseThrow();
    }

    private static ItemStack ingots(int count) { return new ItemStack(SteelContent.STEEL_INGOT.get(), count); }
    private static ItemStack frames(int count) { return new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get(), count); }
}
