package org.astratech.gametest;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.element.ElementItems;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.uraniumfuel.UraniumBeneficiationProcess;
import org.astratech.content.uraniumfuel.UraniumFuelContent;
import org.astratech.content.uraniumfuel.UraniumFuelMaterials;
import org.astratech.content.uraniumfuel.UraniumSeparationBenchBlockEntity;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class UraniumBeneficiationGameTests {
    private static final BlockPos BENCH_POS = new BlockPos(3, 1, 3);
    private UraniumBeneficiationGameTests() { }

    @GameTest(template = "empty")
    public static void gravitySeparationAuditsConcentrateAndCompleteTailings(GameTestHelper helper) {
        UraniumFuelMaterials.registerProfiles();
        ItemStack feed = UraniumFuelMaterials.crushedPacket();
        List<ItemStack> products = UraniumBeneficiationProcess.products();
        helper.assertTrue(UraniumBeneficiationProcess.accepts(feed)
                        && !UraniumBeneficiationProcess.accepts(new ItemStack(net.minecraft.world.item.Items.STONE))
                        && !UraniumBeneficiationProcess.accepts(new ItemStack(ElementItems.legacyItem(92).get()))
                        && !UraniumBeneficiationProcess.accepts(ImpurityMaterials.create(UraniumFuelMaterials.sourceLedger()))
                        && !UraniumBeneficiationProcess.accepts(ImpurityMaterials.create(UraniumFuelMaterials.crushedLedger().times(2)))
                        && !UraniumBeneficiationProcess.accepts(UraniumFuelMaterials.tailingsPacket()),
                "Only the canonical crushed run-of-mine uranium batch may enter the gravity process");

        MaterialLedger concentrate = ImpurityMaterials.requireContents(products.get(0));
        MaterialLedger tailings = ImpurityMaterials.requireContents(products.get(1));
        MaterialLedger expectedConcentrate = UraniumFuelMaterials.concentrateLedger();
        MaterialLedger expectedTailings = UraniumFuelMaterials.tailingsLedger();
        MaterialLedger.Partition recovered = MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.URANIUM_DIOXIDE),
                UraniumFuelMaterials.URANIUM_DIOXIDE_MICROGRAMS)
                .partition(UraniumFuelMaterials.CONCENTRATE_URANIUM_DIOXIDE_MICROGRAMS);
        MaterialLedger expectedTailingsConstituents = recovered.remainder().plus(MaterialLedger.of(
                MaterialLot.fixed(MaterialCatalog.QUARTZ), UraniumFuelMaterials.TAILINGS_QUARTZ_MICROGRAMS));
        MaterialProcessAudit.requireConserved(UraniumFuelMaterials.crushedLedger(),
                List.of(concentrate, tailings), MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        var concentrateLot = MaterialDefinitions.defaultLot(UraniumFuelMaterials.CONCENTRATE).orElseThrow();
        var tailingsLot = MaterialDefinitions.defaultLot(UraniumFuelMaterials.TAILINGS).orElseThrow();
        helper.assertTrue(concentrate.equals(expectedConcentrate) && tailings.equals(expectedTailings)
                        && concentrateLot.constituents().equals(recovered.portion())
                        && tailingsLot.constituents().equals(expectedTailingsConstituents)
                        && concentrate.totalMicrograms() == 27_000_000_000L
                        && tailings.totalMicrograms() == 2_973_000_000_000L,
                "The 90% UO2 recovery must emit 27 kg concentrate and retain 3 kg UO2 plus all 2,970 kg quartz in tailings");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 75)
    public static void separationBenchCommitsBothProductsOnlyOnFinalStroke(GameTestHelper helper) {
        helper.setBlock(BENCH_POS, UraniumFuelContent.SEPARATION_BENCH.get());
        UraniumSeparationBenchBlockEntity bench = org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH_POS);
        ItemStack remainder = bench.items().insertItem(UraniumSeparationBenchBlockEntity.INPUT,
                UraniumFuelMaterials.crushedPacket(), false);
        helper.assertTrue(remainder.isEmpty(), "The bench must accept the exact crushed ore packet");
        Player player = helper.makeMockPlayer();
        BlockPos absolute = helper.absolutePos(BENCH_POS);
        player.setPos(absolute.getX() + 0.5, absolute.getY() + 1, absolute.getZ() + 0.5);

        bench.stroke(player);
        helper.assertTrue(bench.progress() == 1
                        && bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.INPUT).getCount() == 1
                        && bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.CONCENTRATE).isEmpty()
                        && bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.TAILINGS).isEmpty(),
                "Unpaid manual work must not consume feed or expose either product");
        for (int stroke = 1; stroke < UraniumBeneficiationProcess.STROKES; stroke++) {
            int expected = stroke + 1;
            helper.runAfterDelay(stroke * UraniumSeparationBenchBlockEntity.STROKE_INTERVAL, () -> {
                bench.stroke(player);
                if (expected < UraniumBeneficiationProcess.STROKES) {
                    helper.assertTrue(bench.progress() == expected
                                    && bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.INPUT).getCount() == 1
                                    && bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.CONCENTRATE).isEmpty()
                                    && bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.TAILINGS).isEmpty(),
                            "No feed or output may commit before the last gravity stroke");
                } else {
                    List<ItemStack> products = UraniumBeneficiationProcess.products();
                    helper.assertTrue(bench.progress() == 0
                                    && bench.status() == UraniumSeparationBenchBlockEntity.Status.COMPLETED
                                    && bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.INPUT).isEmpty()
                                    && ItemStack.matches(bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.CONCENTRATE), products.get(0))
                                    && ItemStack.matches(bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.TAILINGS), products.get(1)),
                            "The final work unit must atomically commit the concentrate and tailings ledgers");
                    helper.succeed();
                }
            });
        }
    }

    @GameTest(template = "empty")
    public static void eitherBlockedOutputPreservesTheWholeUraniumBatch(GameTestHelper helper) {
        helper.setBlock(BENCH_POS, UraniumFuelContent.SEPARATION_BENCH.get());
        UraniumSeparationBenchBlockEntity bench = org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH_POS);
        Player player = operator(helper);
        CompoundTag empty = bench.saveWithoutMetadata();
        for (int blockedSlot = UraniumSeparationBenchBlockEntity.CONCENTRATE;
                blockedSlot <= UraniumSeparationBenchBlockEntity.TAILINGS; blockedSlot++) {
            CompoundTag saved = empty.copy();
            ItemStackHandler stored = new ItemStackHandler(UraniumSeparationBenchBlockEntity.SLOTS);
            stored.setStackInSlot(UraniumSeparationBenchBlockEntity.INPUT, UraniumFuelMaterials.crushedPacket());
            ItemStack product = UraniumBeneficiationProcess.products().get(blockedSlot - 1);
            ItemStack blocker = product.copyWithCount(product.getMaxStackSize());
            stored.setStackInSlot(blockedSlot, blocker);
            saved.getCompound("UraniumSeparationState").put("Inventory",
                    stored.serializeNBT());
            bench.loadCustomOnly(saved, helper.getLevel().registryAccess());
            helper.assertTrue(bench.status() != UraniumSeparationBenchBlockEntity.Status.QUARANTINED,
                    "A legal full-output fixture must load: " + blockageDetails(bench, blockedSlot, blocker));
            bench.stroke(player);
            helper.assertTrue(bench.status() == UraniumSeparationBenchBlockEntity.Status.OUTPUT_BLOCKED
                            && bench.progress() == 0
                            && ItemStack.matches(bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.INPUT),
                                    UraniumFuelMaterials.crushedPacket())
                            && ItemStack.matches(bench.items().getStackInSlot(blockedSlot), blocker),
                    "Either full output must block all work and preserve the exact feed and existing products: "
                            + blockageDetails(bench, blockedSlot, blocker));
            bench.items().extractItem(blockedSlot, 64, false);
            bench.stroke(player);
            helper.assertTrue(bench.progress() == 1, "Clearing the full output must resume the same untouched feed");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20)
    public static void separationWorkAndRateLimitSurviveSaveRestore(GameTestHelper helper) {
        helper.setBlock(BENCH_POS, UraniumFuelContent.SEPARATION_BENCH.get());
        UraniumSeparationBenchBlockEntity bench = org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH_POS);
        bench.items().insertItem(UraniumSeparationBenchBlockEntity.INPUT, UraniumFuelMaterials.crushedPacket(), false);
        Player player = operator(helper);
        bench.stroke(player);
        CompoundTag saved = bench.saveWithoutMetadata();
        bench.loadCustomOnly(saved, helper.getLevel().registryAccess());
        bench.stroke(player);
        helper.assertTrue(bench.progress() == 1
                        && bench.status() == UraniumSeparationBenchBlockEntity.Status.RATE_LIMITED,
                "Reloading partial work must preserve the unpaid stroke and the same-tick rate limit");
        helper.runAfterDelay(UraniumSeparationBenchBlockEntity.STROKE_INTERVAL, () -> {
            bench.stroke(player);
            helper.assertTrue(bench.progress() == 2
                            && bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.INPUT).getCount() == 1
                            && bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.CONCENTRATE).isEmpty()
                            && bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.TAILINGS).isEmpty(),
                    "Restored work resumes without consuming feed or exposing partial products");
            bench.collect(player);
            helper.assertTrue(bench.progress() == 0
                            && bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.INPUT).isEmpty()
                            && player.getInventory().items.stream().filter(stack -> !stack.isEmpty()).count() == 1
                            && player.getInventory().items.stream().anyMatch(stack ->
                                    ItemStack.matches(stack, UraniumFuelMaterials.crushedPacket())),
                    "Cancelling through collection must return the unconsumed batch and cancel unpaid work");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void malformedUraniumStateIsQuarantinedWithoutDiscardingItsBytes(GameTestHelper helper) {
        helper.setBlock(BENCH_POS, UraniumFuelContent.SEPARATION_BENCH.get());
        UraniumSeparationBenchBlockEntity bench = org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH_POS);
        bench.items().insertItem(UraniumSeparationBenchBlockEntity.INPUT, UraniumFuelMaterials.crushedPacket(), false);
        CompoundTag saved = bench.saveWithoutMetadata();
        var entries = saved.getCompound("UraniumSeparationState").getCompound("Inventory")
                .getList("Items", Tag.TAG_COMPOUND);
        entries.add(entries.getCompound(0).copy());
        Tag original = saved.get("UraniumSeparationState").copy();
        bench.loadCustomOnly(saved, helper.getLevel().registryAccess());
        bench.stroke(operator(helper));
        helper.assertTrue(bench.status() == UraniumSeparationBenchBlockEntity.Status.QUARANTINED
                        && bench.saveWithoutMetadata()
                                .get("UraniumSeparationState").equals(original)
                        && !bench.items().insertItem(UraniumSeparationBenchBlockEntity.INPUT,
                                UraniumFuelMaterials.crushedPacket(), false).isEmpty(),
                "Duplicate saved slots must retain the original ledger bytes and disable processing");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void dismantlingKeepsOneSavedBodyAndDisablesOldCapability(GameTestHelper helper) {
        helper.setBlock(BENCH_POS.below(), Blocks.STONE);
        helper.setBlock(BENCH_POS, UraniumFuelContent.SEPARATION_BENCH.get());
        UraniumSeparationBenchBlockEntity bench = org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH_POS);
        ItemStack feed = UraniumFuelMaterials.crushedPacket();
        bench.items().insertItem(UraniumSeparationBenchBlockEntity.INPUT, feed, false);
        bench.stroke(operator(helper));
        CompoundTag expected = bench.saveWithoutMetadata()
                .getCompound("UraniumSeparationState").copy();
        helper.assertTrue(Block.getDrops(bench.getBlockState(), helper.getLevel(), bench.getBlockPos(), bench).isEmpty(),
                "Ordinary loot must not supply a second empty machine body");
        AABB area = new AABB(bench.getBlockPos()).inflate(0.9);
        helper.getLevel().destroyBlock(bench.getBlockPos(), true);
        bench.recoverOnRemoval();
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        helper.assertTrue(drops.size() == 1 && drops.get(0).getItem().getCount() == 1
                        && TestStackData.hasBlockEntityData(drops.get(0).getItem())
                        && TestStackData.blockEntityData(drops.get(0).getItem())
                                .getCompound("UraniumSeparationState").equals(expected)
                        && bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.INPUT).isEmpty()
                        && !bench.items().insertItem(UraniumSeparationBenchBlockEntity.INPUT, feed.copy(), false).isEmpty(),
                "Dismantling must release exactly one saved body with the complete batch and disable stale item access");
        ItemStack body = drops.get(0).getItem().copy();
        drops.get(0).discard();
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            var player = players.create();
            BlockPos support = bench.getBlockPos().below();
            player.setPos(support.getX() + 0.5, support.getY() + 1, support.getZ() + 2.5);
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0),
                    Direction.UP, support, false);
            helper.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player,
                            InteractionHand.MAIN_HAND, body, hit)).consumesAction() && body.isEmpty(),
                    "Normal survival placement must consume the saved body exactly once");
            UraniumSeparationBenchBlockEntity restored = org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH_POS);
            helper.assertTrue(restored != bench && restored.progress() == 1
                            && restored.saveWithoutMetadata()
                                    .getCompound("UraniumSeparationState").equals(expected)
                            && ItemStack.matches(restored.items().getStackInSlot(UraniumSeparationBenchBlockEntity.INPUT), feed),
                    "Real BlockItem placement must restore the original batch, work, fingerprint and cooldown");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void replacedEntityCannotReleaseTheLiveMachinesSavedBody(GameTestHelper helper) {
        helper.setBlock(BENCH_POS, UraniumFuelContent.SEPARATION_BENCH.get());
        UraniumSeparationBenchBlockEntity old = org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH_POS);
        old.items().insertItem(UraniumSeparationBenchBlockEntity.INPUT, UraniumFuelMaterials.crushedPacket(), false);
        old.stroke(operator(helper));
        CompoundTag saved = old.saveWithFullMetadata();
        UraniumSeparationBenchBlockEntity restored = (UraniumSeparationBenchBlockEntity) BlockEntity.loadStatic(
                old.getBlockPos(), old.getBlockState(), saved);
        helper.assertTrue(restored != null, "The saved machine must be decodable as a replacement entity");
        helper.getLevel().removeBlockEntity(old.getBlockPos());
        helper.getLevel().setBlockEntity(restored);
        old.recoverOnRemoval();
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                                new AABB(old.getBlockPos()).inflate(0.9)).isEmpty()
                        && old.items().extractItem(UraniumSeparationBenchBlockEntity.CONCENTRATE, 64, false).isEmpty()
                        && !old.items().insertItem(UraniumSeparationBenchBlockEntity.INPUT,
                                UraniumFuelMaterials.crushedPacket(), false).isEmpty()
                        && restored.progress() == 1
                        && ItemStack.matches(restored.items().getStackInSlot(UraniumSeparationBenchBlockEntity.INPUT),
                                UraniumFuelMaterials.crushedPacket()),
                "Only the live owner may recover a body; a stale entity cannot duplicate its persisted feed");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 15)
    public static void eitherLateOutputBlockerPreservesPaidWorkUntilAtomicCommit(GameTestHelper helper) {
        helper.setBlock(BENCH_POS, UraniumFuelContent.SEPARATION_BENCH.get());
        UraniumSeparationBenchBlockEntity bench = org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH_POS);
        bench.items().insertItem(UraniumSeparationBenchBlockEntity.INPUT, UraniumFuelMaterials.crushedPacket(), false);
        Player player = operator(helper);
        bench.stroke(player);
        CompoundTag saved = bench.saveWithoutMetadata();
        saved.getCompound("UraniumSeparationState").putInt("Progress", UraniumBeneficiationProcess.STROKES - 1);
        helper.runAfterDelay(UraniumSeparationBenchBlockEntity.STROKE_INTERVAL, () -> {
            for (int slot = UraniumSeparationBenchBlockEntity.CONCENTRATE;
                    slot <= UraniumSeparationBenchBlockEntity.TAILINGS; slot++) {
                CompoundTag blocked = saved.copy();
                ItemStackHandler stored = new ItemStackHandler(UraniumSeparationBenchBlockEntity.SLOTS);
                stored.deserializeNBT(blocked.getCompound("UraniumSeparationState").getCompound("Inventory"));
                ItemStack product = UraniumBeneficiationProcess.products().get(slot - 1);
                ItemStack blocker = product.copyWithCount(product.getMaxStackSize());
                stored.setStackInSlot(slot, blocker);
                blocked.getCompound("UraniumSeparationState").put("Inventory",
                        stored.serializeNBT());
                bench.loadCustomOnly(blocked, helper.getLevel().registryAccess());
                helper.assertTrue(bench.status() != UraniumSeparationBenchBlockEntity.Status.QUARANTINED,
                        "A legal late-output fixture must load: " + blockageDetails(bench, slot, blocker));
                bench.stroke(player);
                helper.assertTrue(bench.progress() == UraniumBeneficiationProcess.STROKES - 1
                                && bench.status() == UraniumSeparationBenchBlockEntity.Status.OUTPUT_BLOCKED
                                && ItemStack.matches(bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.INPUT),
                                        UraniumFuelMaterials.crushedPacket())
                                && ItemStack.matches(bench.items().getStackInSlot(slot), blocker)
                                && bench.items().getStackInSlot(3 - slot).isEmpty(),
                        "Either late blocker must preserve unpaid feed, completed work and both output boundaries: "
                                + blockageDetails(bench, slot, blocker));
                bench.items().extractItem(slot, 64, false);
                bench.stroke(player);
                helper.assertTrue(bench.progress() == 0
                                && bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.INPUT).isEmpty()
                                && ItemStack.matches(bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.CONCENTRATE),
                                        UraniumFuelMaterials.concentratePacket())
                                && ItemStack.matches(bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.TAILINGS),
                                        UraniumFuelMaterials.tailingsPacket()),
                        "Removing either late blocker must complete the same batch in one atomic commit");
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void unknownInventoryBytesAndInvalidWorkClockRemainQuarantined(GameTestHelper helper) {
        helper.setBlock(BENCH_POS, UraniumFuelContent.SEPARATION_BENCH.get());
        UraniumSeparationBenchBlockEntity bench = org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH_POS);
        bench.items().insertItem(UraniumSeparationBenchBlockEntity.INPUT, UraniumFuelMaterials.crushedPacket(), false);
        bench.stroke(operator(helper));
        CompoundTag valid = bench.saveWithoutMetadata();
        for (int corruption = 0; corruption < 4; corruption++) {
            CompoundTag bad = valid.copy();
            CompoundTag state = bad.getCompound("UraniumSeparationState");
            switch (corruption) {
                case 0 -> state.getCompound("Inventory").putString("FuturePayload", "retain me");
                case 1 -> state.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND)
                        .getCompound(0).putString("FuturePayload", "retain me too");
                case 2 -> state.getCompound("Snapshot").putString("FuturePayload", "retain snapshot");
                case 3 -> state.putLong("LastStroke", Long.MIN_VALUE);
                default -> throw new AssertionError();
            }
            Tag original = state.copy();
            bench.loadCustomOnly(bad, helper.getLevel().registryAccess());
            helper.assertTrue(bench.status() == UraniumSeparationBenchBlockEntity.Status.QUARANTINED
                            && bench.saveWithoutMetadata()
                                    .get("UraniumSeparationState").equals(original),
                    "Unknown nested bytes and impossible active cooldowns must be retained intact for recovery");
        }
        helper.succeed();
    }

    private static Player operator(GameTestHelper helper) {
        Player player = helper.makeMockPlayer();
        BlockPos absolute = helper.absolutePos(BENCH_POS);
        player.setPos(absolute.getX() + 0.5, absolute.getY() + 1, absolute.getZ() + 0.5);
        return player;
    }

    private static String blockageDetails(UraniumSeparationBenchBlockEntity bench, int slot, ItemStack blocker) {
        return "status=" + bench.status() + ", progress=" + bench.progress() + ", blockedSlot=" + slot
                + ", actualCount=" + bench.items().getStackInSlot(slot).getCount()
                + ", fixtureCount=" + blocker.getCount() + ", maxStackSize=" + blocker.getMaxStackSize()
                + ", inputCount=" + bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.INPUT).getCount()
                + ", otherOutputCount=" + bench.items().getStackInSlot(3 - slot).getCount();
    }
}
