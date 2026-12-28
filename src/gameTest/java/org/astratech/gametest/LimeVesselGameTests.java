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
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.chemistry.CalciteLimeReaction;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.chemistry.LimeVesselBlockEntity;
import org.astratech.content.chemistry.LimeVesselProcess;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.MaterialBlocks;
import org.astratech.content.engineering.EngineeringItems;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class LimeVesselGameTests {
    private static final BlockPos POS = new BlockPos(2, 2, 2);

    private LimeVesselGameTests() { }

    @GameTest(template = "empty")
    public static void wholeMoleReactionKeepsSubMoleTailsAndAllElements(GameTestHelper helper) {
        var plan = LimeVesselProcess.prepare(List.of(packet(MaterialCatalog.CALCIUM_OXIDE, 56_000_007L),
                packet(MaterialCatalog.WATER, 36_000_009L), ItemStack.EMPTY));
        helper.assertTrue(plan != null && plan.products().size() == 3, "Product and both exact tails must be represented");
        MaterialLedger output = sum(plan.products());
        helper.assertTrue(output.equals(LimeVesselProcess.ledger(MaterialCatalog.CALCIUM_HYDROXIDE, 74_000_000L)
                        .plus(LimeVesselProcess.ledger(MaterialCatalog.CALCIUM_OXIDE, 7L))
                        .plus(LimeVesselProcess.ledger(MaterialCatalog.WATER, 18_000_009L))),
                "Only one whole mole reacts; not even a microgram of excess feed disappears");
        helper.assertTrue(output.elementalComposition().equals(plan.definition().input().elementalComposition()),
                "Slaking must conserve the complete elemental vector");
        helper.assertTrue(LimeVesselProcess.accepts(0, plan.products().get(1))
                        && LimeVesselProcess.accepts(1, plan.products().get(2)),
                "Exact sampled tails retain valid compound identities for later reuse");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 260)
    public static void registeredServerTickerActuallyRunsTheReaction(GameTestHelper helper) {
        LimeVesselBlockEntity vessel = vessel(helper);
        insert(helper, items(helper), 0, packet(MaterialCatalog.CALCIUM_OXIDE, 56_000_000L));
        insert(helper, items(helper), 1, packet(MaterialCatalog.WATER, 18_000_000L));
        helper.runAfterDelay(210, () -> {
            helper.assertTrue(sumOutputs(items(helper)).equals(LimeVesselProcess.ledger(MaterialCatalog.CALCIUM_HYDROXIDE,
                            74_000_000L)) && vessel.progress() == 0,
                    "The real registered block ticker, without direct work injection, completes exactly one batch");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void packetsNeedActualIdentitiesAndSufficientStoichiometry(GameTestHelper helper) {
        ItemStack lime = packet(MaterialCatalog.CALCIUM_OXIDE, 56_000_000L);
        ItemStack water = packet(MaterialCatalog.WATER, 18_000_000L);
        ItemStack fake = new ItemStack(Items.STONE);
        MaterialStackData.set(fake, MaterialComponents.COMPOSITION, MaterialProfiles.require(lime));
        helper.assertTrue(!LimeVesselProcess.accepts(0, fake)
                        && !LimeVesselProcess.accepts(0, packet(MaterialCatalog.CALCIUM_CARBONATE, 100_000_000L))
                        && !LimeVesselProcess.accepts(1, new ItemStack(Items.WATER_BUCKET))
                        && LimeVesselProcess.prepare(List.of(lime, packet(MaterialCatalog.WATER, 17_999_991L), ItemStack.EMPTY)) == null
                        && LimeVesselProcess.prepare(List.of(lime, water, packet(MaterialCatalog.QUARTZ, 60_000_000L))) == null,
                "Names, elemental vectors, buckets, insufficient water and unrelated third feed cannot manufacture hydrated lime");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void actualVesselResumesSavedWorkAndDoesNotRepeatCompletedReaction(GameTestHelper helper) {
        LimeVesselBlockEntity vessel = vessel(helper);
        IItemHandler items = items(helper);
        // This solid is the actual product ledger produced by the pre-existing limestone reaction.
        MaterialLedger quicklime = CalciteLimeReaction.batch(10_000L).products().get(0);
        insert(helper, items, 0, ImpurityMaterials.create(quicklime));
        insert(helper, items, 1, packet(MaterialCatalog.WATER, 180_000_000_000L));
        helper.assertTrue(items.extractItem(0, 1, false).isEmpty(), "Automation cannot steal a reserved reactant");
        work(vessel, 90);
        CompoundTag saved = vessel.saveWithoutMetadata();
        vessel.loadCustomOnly(saved, helper.getLevel().registryAccess());
        helper.assertTrue(vessel.progress() == 90, "Valid saved progress resumes at the same reaction extent");
        work(vessel, 111);
        helper.assertTrue(items.getStackInSlot(0).isEmpty() && items.getStackInSlot(1).isEmpty()
                        && sumOutputs(items).equals(LimeVesselProcess.ledger(MaterialCatalog.CALCIUM_HYDROXIDE, 740_000_000_000L)),
                "One completed batch consumes both reactants and emits exactly 740 kg hydrated lime");
        saved = vessel.saveWithoutMetadata();
        vessel.loadCustomOnly(saved, helper.getLevel().registryAccess());
        work(vessel, 220);
        helper.assertTrue(sumOutputs(items).equals(LimeVesselProcess.ledger(MaterialCatalog.CALCIUM_HYDROXIDE, 740_000_000_000L)),
                "Reloading a committed batch must not repeat product creation");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void carbonationMakesUsableMasonryAndReturnsWaterAndExcess(GameTestHelper helper) {
        LimeVesselBlockEntity vessel = vessel(helper);
        IItemHandler items = items(helper);
        insert(helper, items, 0, packet(MaterialCatalog.CALCIUM_HYDROXIDE, 740_000_000_000L));
        insert(helper, items, 1, packet(MaterialCatalog.CARBON_DIOXIDE, 880_000_000_000L));
        insert(helper, items, 2, packet(MaterialCatalog.QUARTZ, 1_860_000_000_000L));
        MaterialComposition before = sumAll(items).elementalComposition();
        work(vessel, 601);
        MaterialLedger result = sumOutputs(items);
        helper.assertTrue(items.getStackInSlot(3).is(ChemistryContent.CARBONATED_LIME_MORTAR.get().asItem())
                        && result.equals(MaterialStackPacking.readCanonicalStack(new ItemStack(ChemistryContent.CARBONATED_LIME_MORTAR.get()))
                        .plus(LimeVesselProcess.ledger(MaterialCatalog.WATER, 180_000_000_000L))
                        .plus(LimeVesselProcess.ledger(MaterialCatalog.CARBON_DIOXIDE, 880_000_000_000L)
                                .partition(440_000_000_000L).remainder())
                        .plus(LimeVesselProcess.ledger(MaterialCatalog.QUARTZ, 1_860_000_000_000L)
                                .partition(1_800_000_000_000L).remainder()))
                        && before.equals(result.elementalComposition()),
                "Carbonation commits one 2800 kg block, 180 kg water and the complete excess gas/aggregate");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void fullOutputsPauseWithoutConsumingReactantsAndResumeWhenCleared(GameTestHelper helper) {
        LimeVesselBlockEntity vessel = vessel(helper);
        IItemHandler items = items(helper);
        insert(helper, items, 0, packet(MaterialCatalog.CALCIUM_OXIDE, 56_000_000L));
        insert(helper, items, 1, packet(MaterialCatalog.WATER, 18_000_000L));
        CompoundTag saved = vessel.saveWithoutMetadata();
        var entries = saved.getCompound("LimeState").getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        for (int slot = 3; slot < 9; slot++) {
            CompoundTag stack = TestStackData.save(new ItemStack(Items.DIRT, 64));
            stack.putInt("Slot", slot);
            entries.add(stack);
        }
        vessel.loadCustomOnly(saved, helper.getLevel().registryAccess());
        work(vessel, 220);
        helper.assertTrue(vessel.result() == MaterialProcessRuntime.Result.OUTPUT_BLOCKED && vessel.progress() == 0
                        && !items.getStackInSlot(0).isEmpty() && !items.getStackInSlot(1).isEmpty(),
                "Every product and tail must have space before any work or consumption");
        for (int slot = 3; slot < 9; slot++) items.extractItem(slot, 64, false);
        work(vessel, 201);
        helper.assertTrue(sumOutputs(items).equals(LimeVesselProcess.ledger(MaterialCatalog.CALCIUM_HYDROXIDE, 74_000_000L)),
                "Clearing outputs allows one exact batch, with no duplicate result from the paused interval");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void malformedInventoryIsQuarantinedWithAllOriginalBytesRetained(GameTestHelper helper) {
        LimeVesselBlockEntity vessel = vessel(helper);
        IItemHandler items = items(helper);
        insert(helper, items, 0, packet(MaterialCatalog.CALCIUM_OXIDE, 56_000_000L));
        CompoundTag saved = vessel.saveWithoutMetadata();
        var entries = saved.getCompound("LimeState").getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        entries.add(entries.getCompound(0).copy());
        Tag original = saved.get("LimeState").copy();
        vessel.loadCustomOnly(saved, helper.getLevel().registryAccess());
        work(vessel, 300);
        helper.assertTrue(vessel.quarantined() && vessel.saveWithoutMetadata().get("LimeState").equals(original)
                        && items.getStackInSlot(0).isEmpty()
                        && !items.insertItem(1, packet(MaterialCatalog.WATER, 18_000_000L), false).isEmpty(),
                "Duplicate or corrupt slots cannot load partial inventory or become a new input path");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void dismantlingReleasesOneSavedBodyAndDisablesOldCapability(GameTestHelper helper) {
        LimeVesselBlockEntity vessel = vessel(helper);
        IItemHandler items = items(helper);
        ItemStack input = packet(MaterialCatalog.CALCIUM_OXIDE, 56_000_000L);
        insert(helper, items, 0, input);
        helper.assertTrue(Block.getDrops(vessel.getBlockState(), helper.getLevel(), vessel.getBlockPos(), vessel).isEmpty(),
                "Ordinary loot must not supply an additional empty body");
        AABB area = new AABB(vessel.getBlockPos()).inflate(0.9);
        helper.getLevel().destroyBlock(vessel.getBlockPos(), true);
        vessel.recoverOnRemoval();
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        helper.assertTrue(drops.size() == 1 && drops.get(0).getItem().getCount() == 1
                        && TestStackData.hasBlockEntityData(drops.get(0).getItem())
                        && items.getStackInSlot(0).isEmpty() && !items.insertItem(0, input.copy(), false).isEmpty(),
                "A single body owns all stored feed, and the stale capability cannot recreate it");
        ItemStack body = drops.get(0).getItem().copy();
        drops.get(0).discard();
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            var player = players.create();
            BlockPos support = vessel.getBlockPos().below();
            player.setPos(support.getX() + 0.5, support.getY() + 1.0, support.getZ() + 2.5);
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
            helper.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player,
                            InteractionHand.MAIN_HAND, body, hit)).consumesAction() && body.isEmpty(),
                    "Normal survival placement must consume the one body and restore its actual component payload");
            helper.assertTrue(ItemStack.matches(items(helper).getStackInSlot(0), input),
                    "The normal BlockItem path restores the exact original stored batch");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void playerCanInsertCollectAndRecoverUnconsumedInputs(GameTestHelper helper) {
        LimeVesselBlockEntity vessel = vessel(helper);
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            var player = players.create();
            player.setPos(vessel.getBlockPos().getX() + 0.5, vessel.getBlockPos().getY(), vessel.getBlockPos().getZ() + 2.5);
            ItemStack lime = packet(MaterialCatalog.CALCIUM_OXIDE, 56_000_000L);
            ItemStack water = packet(MaterialCatalog.WATER, 18_000_000L);
            vessel.interact(player, lime);
            vessel.interact(player, water);
            helper.assertTrue(lime.isEmpty() && water.isEmpty(), "Player insertion moves the actual held stacks into the vessel");
            work(vessel, 201);
            vessel.interact(player, ItemStack.EMPTY);
            helper.assertTrue(sumOutputs(items(helper)).equals(MaterialLedger.EMPTY)
                            && player.getInventory().items.stream().anyMatch(stack -> !stack.isEmpty()
                            && ImpurityMaterials.contents(stack).orElse(MaterialLedger.EMPTY)
                            .equals(LimeVesselProcess.ledger(MaterialCatalog.CALCIUM_HYDROXIDE, 74_000_000L))),
                    "Empty hand transfers the real reaction product into player inventory");
            vessel.interact(player, packet(MaterialCatalog.CALCIUM_OXIDE, 56_000_000L));
            player.setShiftKeyDown(true);
            vessel.interact(player, ItemStack.EMPTY);
            helper.assertTrue(items(helper).getStackInSlot(0).isEmpty(), "Sneaking also recovers unused feed without dismantling");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void vesselCraftingUsesExactFormedPartsAndRejectsAlteredMass(GameTestHelper helper) {
        List<ItemStack> grid = new ArrayList<>(List.of(new ItemStack(EngineeringItems.IRON_PLATE.get()), ItemStack.EMPTY,
                new ItemStack(EngineeringItems.IRON_PLATE.get()), new ItemStack(EngineeringItems.IRON_PLATE.get()),
                new ItemStack(EngineeringItems.COPPER_PLATE.get()), new ItemStack(EngineeringItems.IRON_PLATE.get()),
                new ItemStack(EngineeringItems.IRON_ROD.get()), ItemStack.EMPTY, new ItemStack(EngineeringItems.IRON_ROD.get())));
        var recipe = helper.getLevel().getRecipeManager().byKey(ResourceLocation.parse("astratech:chemical_vessel")).orElseThrow();
        @SuppressWarnings("unchecked") var craft = (net.minecraft.world.item.crafting.Recipe<CraftingInput>) recipe;
        CraftingInput input = CraftingInput.of(3, 3, grid);
        ItemStack result = craft.assemble(input, helper.getLevel().registryAccess());
        helper.assertTrue(craft.matches(input, helper.getLevel()) && result.is(MaterialBlocks.CHEMICAL_VESSEL.get().asItem())
                        && MaterialProfiles.require(result).equals(new MaterialComposition(Map.of("iron", 2_182_500_000_000L,
                                "copper", 504_000_000_000L))), "Construction must consume the reviewed formed-part BOM");
        MaterialStackData.set(grid.get(0), MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("iron", 1L)));
        input = CraftingInput.of(3, 3, grid);
        helper.assertTrue(!craft.matches(input, helper.getLevel()) && craft.assemble(input, helper.getLevel().registryAccess()).isEmpty(),
                "Item IDs alone must not let altered components bypass the machine's construction mass");
        helper.succeed();
    }

    private static LimeVesselBlockEntity vessel(GameTestHelper helper) {
        helper.setBlock(POS.below(), Blocks.STONE);
        helper.setBlock(POS, MaterialBlocks.CHEMICAL_VESSEL.get());
        return (LimeVesselBlockEntity) org.astratech.gametest.TestStackData.getBlockEntity(helper, POS);
    }
    private static IItemHandler items(GameTestHelper helper) {
        return org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(POS), null);
    }
    private static void insert(GameTestHelper helper, IItemHandler inventory, int slot, ItemStack stack) {
        helper.assertTrue(inventory.insertItem(slot, stack.copy(), true).isEmpty()
                        && inventory.getStackInSlot(slot).isEmpty(), "Simulation must not mutate feed");
        helper.assertTrue(inventory.insertItem(slot, stack.copy(), false).isEmpty(), "Actual input must be accepted");
    }
    private static void work(LimeVesselBlockEntity vessel, int ticks) {
        for (int tick = 0; tick < ticks; tick++) vessel.processTick();
    }
    private static ItemStack packet(MaterialIdentity identity, long mass) {
        return ImpurityMaterials.create(LimeVesselProcess.ledger(identity, mass));
    }
    private static MaterialLedger sum(List<ItemStack> stacks) {
        MaterialLedger sum = MaterialLedger.EMPTY;
        for (ItemStack stack : stacks) sum = sum.plus(MaterialStackPacking.readCanonicalStack(stack));
        return sum;
    }
    private static MaterialLedger sumOutputs(IItemHandler inventory) {
        List<ItemStack> stacks = new ArrayList<>();
        for (int slot = 3; slot < 9; slot++) if (!inventory.getStackInSlot(slot).isEmpty()) stacks.add(inventory.getStackInSlot(slot));
        return sum(stacks);
    }
    private static MaterialLedger sumAll(IItemHandler inventory) {
        List<ItemStack> stacks = new ArrayList<>();
        for (int slot = 0; slot < 9; slot++) if (!inventory.getStackInSlot(slot).isEmpty()) stacks.add(inventory.getStackInSlot(slot));
        return sum(stacks);
    }
}
