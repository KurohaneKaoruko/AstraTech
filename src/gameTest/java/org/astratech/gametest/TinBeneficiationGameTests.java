package org.astratech.gametest;

import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.tinbeneficiation.GravitySeparationBenchBlockEntity;
import org.astratech.content.tinbeneficiation.TinBeneficiationContent;
import org.astratech.content.tinbeneficiation.TinBeneficiationMaterials;
import org.astratech.content.tinbeneficiation.TinBeneficiationProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class TinBeneficiationGameTests {
    private static final BlockPos BENCH_POS = new BlockPos(3, 1, 3);

    private TinBeneficiationGameTests() { }

    @GameTest(template = "empty")
    public static void cassiteriteRunOfMineHasExactTenNinetyLedger(GameTestHelper helper) {
        TinBeneficiationMaterials.registerProfiles();
        var source = TinBeneficiationMaterials.source();
        MaterialLedger declared = MaterialLedger.of(Map.of(
                MaterialLot.fixed(MaterialCatalog.CASSITERITE), TinBeneficiationMaterials.CASSITERITE_MICROGRAMS,
                MaterialLot.fixed(MaterialCatalog.QUARTZ), TinBeneficiationMaterials.QUARTZ_MICROGRAMS));
        helper.assertTrue(source.itemMassMicrograms() == TinBeneficiationMaterials.ORE_MICROGRAMS
                        && source.gradeBasisPoints() == 1_000
                        && source.targetMineral().equals(MaterialCatalog.CASSITERITE)
                        && source.gangue().equals(MaterialCatalog.QUARTZ)
                        && source.targetMineralMicrograms() == TinBeneficiationMaterials.CASSITERITE_MICROGRAMS
                        && source.gangueMicrograms() == TinBeneficiationMaterials.QUARTZ_MICROGRAMS
                        && source.oreLot().constituents().equals(declared)
                        && source.materialLedger(1).totalMicrograms() == TinBeneficiationMaterials.ORE_MICROGRAMS,
                "One cassiterite ore batch must retain its explicit 10/90 grade and exact parent/child masses");
        helper.assertTrue(declared.elementalComposition().equals(
                        TinBeneficiationMaterials.crushedLedger().elementalComposition()),
                "Crushing may change the batch identity but must preserve the full cassiterite/quartz element vector");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void gravitySeparationKeepsAllQuartzAndAuditsTheNinetyPercentCassiteriteRecovery(GameTestHelper helper) {
        TinBeneficiationMaterials.registerProfiles();
        ItemStack feed = TinBeneficiationMaterials.crushedPacket();
        List<ItemStack> products = TinBeneficiationProcess.products();
        helper.assertTrue(products.size() == 2 && TinBeneficiationProcess.accepts(feed)
                        && !TinBeneficiationProcess.accepts(new ItemStack(Items.STONE))
                        && !TinBeneficiationProcess.accepts(ImpurityMaterials.create(TinBeneficiationMaterials.source().materialLedger(1))),
                "Only the canonical crushed cassiterite batch may enter this explicitly defined gravity separation");

        MaterialLedger concentrate = ImpurityMaterials.contents(products.get(0)).orElseThrow();
        MaterialLedger tailings = ImpurityMaterials.contents(products.get(1)).orElseThrow();
        MaterialLedger expectedConcentrate = MaterialLedger.of(
                MaterialLot.fixed(MaterialCatalog.CASSITERITE), TinBeneficiationMaterials.CONCENTRATE_MICROGRAMS);
        MaterialLedger expectedTailingsConstituents = MaterialLedger.of(Map.of(
                MaterialLot.fixed(MaterialCatalog.CASSITERITE), TinBeneficiationMaterials.LOST_CASSITERITE_MICROGRAMS,
                MaterialLot.fixed(MaterialCatalog.QUARTZ), TinBeneficiationMaterials.QUARTZ_MICROGRAMS));
        MaterialLedger expectedTailings = TinBeneficiationMaterials.tailingsLedger();
        MaterialProcessAudit.requireConserved(TinBeneficiationMaterials.crushedLedger(),
                List.of(concentrate, tailings), MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        helper.assertTrue(concentrate.equals(expectedConcentrate) && tailings.equals(expectedTailings)
                        && TinBeneficiationMaterials.tailingsLot().constituents().equals(expectedTailingsConstituents)
                        && concentrate.totalMicrograms() == TinBeneficiationMaterials.CONCENTRATE_MICROGRAMS
                        && tailings.totalMicrograms() == TinBeneficiationMaterials.TAILINGS_MICROGRAMS,
                "The reviewed output contract must recover 90% of cassiterite, with every quartz microgram in tailings");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20)
    public static void gravityBenchEnforcesFourTickStrokeRateAndRestoresUnpaidWork(GameTestHelper helper) {
        GravitySeparationBenchBlockEntity original = buildBench(helper);
        feed(original);
        Player player = operator(helper, BENCH_POS);

        original.stroke(player);
        helper.assertTrue(original.progress() == 1
                        && original.items().getStackInSlot(GravitySeparationBenchBlockEntity.INPUT).getCount() == 1
                        && original.items().getStackInSlot(GravitySeparationBenchBlockEntity.CONCENTRATE).isEmpty()
                        && original.items().getStackInSlot(GravitySeparationBenchBlockEntity.TAILINGS).isEmpty(),
                "An unpaid stroke must leave feed and both products untouched");

        GravitySeparationBenchBlockEntity restored = restore(helper, original,
                original.saveWithFullMetadata());
        restored.stroke(player);
        helper.assertTrue(restored.progress() == 1 && restored.status() == GravitySeparationBenchBlockEntity.Status.RATE_LIMITED,
                "Restoring work in the same tick must not reset the four-tick stroke limiter");
        helper.runAfterDelay(GravitySeparationBenchBlockEntity.STROKE_INTERVAL - 1, () -> {
            restored.stroke(player);
            helper.assertTrue(restored.progress() == 1
                            && restored.status() == GravitySeparationBenchBlockEntity.Status.RATE_LIMITED,
                    "A manual request one tick early must not add work");
        });
        helper.runAfterDelay(GravitySeparationBenchBlockEntity.STROKE_INTERVAL, () -> {
            restored.stroke(player);
            helper.assertTrue(restored.progress() == 2
                            && restored.status() == GravitySeparationBenchBlockEntity.Status.WORKING,
                    "A stroke must be accepted when the full interval has elapsed");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 75)
    public static void gravityBenchWaitsForBothOutputsThenCommitsTheWholeBatch(GameTestHelper helper) {
        GravitySeparationBenchBlockEntity bench = restoreWithBlockedConcentrate(helper, buildBench(helper));
        feed(bench);
        Player player = operator(helper, BENCH_POS);

        bench.stroke(player);
        helper.assertTrue(bench.progress() == 0 && bench.status() == GravitySeparationBenchBlockEntity.Status.OUTPUT_BLOCKED
                        && bench.items().getStackInSlot(GravitySeparationBenchBlockEntity.INPUT).getCount() == 1
                        && bench.items().getStackInSlot(GravitySeparationBenchBlockEntity.CONCENTRATE).getCount() == 64
                        && bench.items().getStackInSlot(GravitySeparationBenchBlockEntity.TAILINGS).isEmpty(),
                "A blocked coproduct slot must preserve feed, work, and every existing output");
        helper.assertTrue(bench.items().extractItem(GravitySeparationBenchBlockEntity.CONCENTRATE, 64, false).getCount() == 64,
                "The output blocker must be removable through the item capability");

        bench.stroke(player);
        helper.assertTrue(bench.progress() == 1, "Clearing the blocker must permit the first manual stroke");
        for (int stroke = 1; stroke < TinBeneficiationProcess.STROKES; stroke++) {
            int expectedProgress = stroke + 1;
            helper.runAfterDelay(stroke * GravitySeparationBenchBlockEntity.STROKE_INTERVAL, () -> {
                bench.stroke(player);
                if (expectedProgress < TinBeneficiationProcess.STROKES) {
                    helper.assertTrue(bench.progress() == expectedProgress
                                    && bench.items().getStackInSlot(GravitySeparationBenchBlockEntity.INPUT).getCount() == 1
                                    && bench.items().getStackInSlot(GravitySeparationBenchBlockEntity.CONCENTRATE).isEmpty()
                                    && bench.items().getStackInSlot(GravitySeparationBenchBlockEntity.TAILINGS).isEmpty(),
                            "Before the final stroke, no feed or output may be committed");
                } else {
                    List<ItemStack> products = TinBeneficiationProcess.products();
                    helper.assertTrue(bench.progress() == 0
                                    && bench.status() == GravitySeparationBenchBlockEntity.Status.COMPLETED
                                    && bench.items().getStackInSlot(GravitySeparationBenchBlockEntity.INPUT).isEmpty()
                                    && ItemStack.matches(bench.items().getStackInSlot(GravitySeparationBenchBlockEntity.CONCENTRATE), products.get(0))
                                    && ItemStack.matches(bench.items().getStackInSlot(GravitySeparationBenchBlockEntity.TAILINGS), products.get(1)),
                            "The final stroke must atomically consume the feed and commit both audited products");
                    helper.succeed();
                }
            });
        }
    }

    @GameTest(template = "empty")
    public static void rejectedTopUpRetainsWorkAndRemovalHasOneOwner(GameTestHelper helper) {
        GravitySeparationBenchBlockEntity bench = buildBench(helper);
        feed(bench);
        Player player = operator(helper, BENCH_POS);
        bench.stroke(player);
        ItemStack extra = TinBeneficiationMaterials.crushedPacket();
        bench.interact(player, extra);
        helper.assertTrue(extra.getCount() == 1 && bench.progress() == 1 && bench.items().getStackInSlot(0).getCount() == 1,
                "A full single-packet slot returns the extra batch while retaining its already earned work");
        var stale = bench.items();
        AABB area = new AABB(bench.getBlockPos()).inflate(0.9);
        helper.getLevel().destroyBlock(bench.getBlockPos(), true);
        bench.recoverOnRemoval();
        var drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        helper.assertTrue(drops.size() == 1 && TestStackData.hasBlockEntityData(drops.get(0).getItem())
                        && stale.getStackInSlot(0).isEmpty()
                        && !stale.insertItem(0, TinBeneficiationMaterials.crushedPacket(), false).isEmpty(),
                "Only one saved body owns the feed and manual work after repeated removal");
        CompoundTag body = TestStackData.blockEntityData(drops.get(0).getItem());
        helper.assertTrue(body.getCompound("GravityState").getInt("Progress") == 1
                        && body.getCompound("GravityState").getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND)
                                .getCompound(0).getInt("Count") == 1,
                "The saved body retains its one actual feed and the one earned stroke");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unknownComponentsAndDuplicateSlotsKeepTheUnmodifiedSavedPayload(GameTestHelper helper) {
        GravitySeparationBenchBlockEntity bench = buildBench(helper);
        feed(bench);
        bench.stroke(operator(helper, BENCH_POS));
        CompoundTag valid = bench.saveWithoutMetadata(helper.getLevel().registryAccess());
        CompoundTag duplicate = valid.copy();
        var entries = duplicate.getCompound("GravityState").getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        entries.add(entries.get(0).copy());
        CompoundTag unknown = valid.copy();
        unknown.getCompound("GravityState").getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND)
                .getCompound(0).getCompound("tag").putString("astratech:unknown_gravity_component", "keep");
        helper.assertTrue(!unknown.equals(valid), "Unknown material NBT must change the actual saved packet");
        for (CompoundTag malformed : List.of(duplicate, unknown)) {
            Tag raw = malformed.get("GravityState").copy();
            bench.loadCustomOnly(malformed, helper.getLevel().registryAccess());
            bench.stroke(operator(helper, BENCH_POS));
            helper.assertTrue(bench.quarantined() && bench.progress() == 0
                            && bench.saveWithoutMetadata(helper.getLevel().registryAccess()).get("GravityState").equals(raw)
                            && bench.items().getStackInSlot(0).isEmpty(),
                    "A partially decodable packet or repeated slot remains opaque and preserves every original NBT value");
        }
        helper.succeed();
    }

    private static GravitySeparationBenchBlockEntity buildBench(GameTestHelper helper) {
        helper.setBlock(BENCH_POS, TinBeneficiationContent.BENCH.get());
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH_POS);
    }

    private static void feed(GravitySeparationBenchBlockEntity bench) {
        ItemStack remainder = bench.items().insertItem(GravitySeparationBenchBlockEntity.INPUT,
                TinBeneficiationMaterials.crushedPacket(), false);
        if (!remainder.isEmpty()) throw new IllegalStateException("Canonical cassiterite feed did not fit");
    }

    private static Player operator(GameTestHelper helper, BlockPos pos) {
        Player player = helper.makeMockPlayer();
        BlockPos absolute = helper.absolutePos(pos);
        player.setPos(absolute.getX() + 0.5, absolute.getY() + 1, absolute.getZ() + 0.5);
        return player;
    }

    private static GravitySeparationBenchBlockEntity restore(GameTestHelper helper,
            GravitySeparationBenchBlockEntity current, CompoundTag saved) {
        BlockEntity loaded = BlockEntity.loadStatic(helper.absolutePos(BENCH_POS), current.getBlockState(), saved);
        helper.assertTrue(loaded instanceof GravitySeparationBenchBlockEntity,
                "The registered gravity bench must deserialize its saved work state");
        helper.getLevel().removeBlockEntity(helper.absolutePos(BENCH_POS));
        helper.getLevel().setBlockEntity(loaded);
        return (GravitySeparationBenchBlockEntity) loaded;
    }

    private static GravitySeparationBenchBlockEntity restoreWithBlockedConcentrate(GameTestHelper helper,
            GravitySeparationBenchBlockEntity bench) {
        CompoundTag saved = bench.saveWithFullMetadata();
        ItemStackHandler inventory = new ItemStackHandler(GravitySeparationBenchBlockEntity.SLOTS);
        inventory.setStackInSlot(GravitySeparationBenchBlockEntity.CONCENTRATE, new ItemStack(Items.STONE, 64));
        saved.getCompound("GravityState").put("Inventory", inventory.serializeNBT());
        return restore(helper, bench, saved);
    }
}
