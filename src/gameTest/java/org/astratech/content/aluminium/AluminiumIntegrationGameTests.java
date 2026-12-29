package org.astratech.content.aluminium;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Historical reservations use the unchanged real definition and exact original input snapshots. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class AluminiumIntegrationGameTests {
    private static final BlockPos POS = new BlockPos(3, 2, 3);
    private static final long G = 1_000_000L;
    private AluminiumIntegrationGameTests() { }

    private static MaterialLedger amount(MaterialIdentity identity, long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass);
    }
    private static ItemStack oxide() {
        return ImpurityMaterials.create(amount(MaterialCatalog.ALUMINIUM_OXIDE, 204 * G));
    }
    private static ItemStack carbon() {
        return ImpurityMaterials.create(amount(MaterialDefinitions.pureElement("carbon"), 36 * G));
    }
    private static void next(GameTestHelper h) {
        ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(h.getLevel().getGameTime() + 1);
    }
    private static MineralPlantEntity build(GameTestHelper h) {
        for (int x = -1; x <= 1; x++) for (int y = 0; y <= 2; y++) for (int z = -2; z <= 0; z++) {
            h.setBlock(POS.offset(x, y, z), ModContent.KILN_BRICKS.get());
        }
        h.setBlock(POS.north().above(), Blocks.AIR);
        h.setBlock(POS.north().above(2), ChemistryContent.LIME_KILN_GAS_HOOD.get());
        h.setBlock(POS, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState()
                .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
        MineralPlantEntity result = TestStackData.getBlockEntity(h, POS);
        h.assertTrue(result != null && result.inspect().formed(), "Independent historical furnace blueprint forms");
        return result;
    }
    private static IItemHandler items(GameTestHelper h, MineralPlantEntity furnace) {
        IItemHandler result = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER,
                furnace.getBlockPos(), Direction.NORTH);
        h.assertTrue(result != null, "The real registered item capability is available");
        return result;
    }
    private static IEnergyStorage power(GameTestHelper h, MineralPlantEntity furnace) {
        IEnergyStorage result = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY,
                furnace.getBlockPos(), Direction.NORTH);
        h.assertTrue(result != null, "The real registered energy capability is available");
        return result;
    }
    private static MineralProcesses.Plan reserveHistorical(GameTestHelper h, MineralPlantEntity furnace,
                                                            ItemStack feed, ItemStack reagent) {
        var plan = MineralProcesses.react(feed.copyWithCount(1), reagent.copyWithCount(1));
        h.assertTrue(plan != null && plan.method().equals("electrolysis") && plan.ticks() == 600
                        && plan.definition().durationTicks() == 599
                        && plan.definition().id().equals(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("astratech", "mineral/aluminium_oxide")),
                "Use the unchanged real historical aluminium recipe, including charcoal coproducts when applicable");
        CompoundTag snapshot = new CompoundTag();
        snapshot.put("Input0", feed.copyWithCount(1).save(new CompoundTag()));
        snapshot.put("Input1", reagent.copyWithCount(1).save(new CompoundTag()));
        ProcessingBatch batch = new ProcessingBatch();
        for (int step = 0; step < 100; step++) {
            h.assertTrue(batch.tickSnapshot(plan.definition().id(), plan.definition().fingerprint(), snapshot,
                            plan.definition().durationTicks(), true, true, true,
                            () -> { throw new AssertionError("The historical reservation cannot commit during setup"); })
                            == ProcessingBatch.TickResult.PROGRESSED,
                    "The constructed compatibility fixture retains 100 actual historical work steps");
        }
        ItemStackHandler inventory = new ItemStackHandler(10);
        inventory.setStackInSlot(0, feed.copy());
        inventory.setStackInSlot(1, reagent.copy());
        CompoundTag saved = furnace.saveWithFullMetadata();
        saved.put("Inventory", inventory.serializeNBT());
        saved.put("Batch", batch.save(h.getLevel().registryAccess()));
        saved.putInt("Energy", (plan.ticks() - 100) * furnace.cost());
        saved.putInt("ProcessMode", 0);
        saved.putInt("Received", 0);
        saved.putLong("ReceivedAt", h.getLevel().getGameTime());
        saved.putLong("WorkedAt", h.getLevel().getGameTime());
        furnace.loadCustomOnly(saved, h.getLevel().registryAccess());
        h.assertTrue(furnace.progress() == 100 && power(h, furnace).getEnergyStored() == 16_000,
                "Load a faithful compatibility fixture without altering the recipe, lots or paid duration");
        return plan;
    }
    private static void expired(GameTestHelper h, IItemHandler items, IEnergyStorage power, ItemStack feed) {
        h.assertTrue(items.getStackInSlot(0).isEmpty() && !items.isItemValid(0, feed)
                        && ItemStack.matches(items.insertItem(0, feed.copy(), true), feed)
                        && ItemStack.matches(items.insertItem(0, feed.copy(), false), feed)
                        && items.extractItem(2, 64, true).isEmpty() && items.extractItem(2, 64, false).isEmpty()
                        && !power.canReceive() && power.getEnergyStored() == 0
                        && power.receiveEnergy(32, true) == 0 && power.receiveEnergy(32, false) == 0,
                "A cached expired capability cannot read matter, insert, extract, simulate payment or pay a fresh batch");
    }
    private static List<ItemStack> outputs(IItemHandler inventory) {
        List<ItemStack> result = new ArrayList<>();
        for (int slot = 2; slot < inventory.getSlots(); slot++) {
            ItemStack stack = inventory.extractItem(slot, 64, false);
            if (!stack.isEmpty()) result.add(stack);
        }
        return result;
    }
    private static MaterialLedger total(List<ItemStack> stacks) {
        MaterialLedger result = MaterialLedger.EMPTY;
        for (ItemStack stack : stacks) if (!stack.isEmpty()) result = result.plus(AluminiumProcess.read(stack));
        return result;
    }
    private static void sameProducts(GameTestHelper h, List<ItemStack> actual, List<ItemStack> expected) {
        h.assertTrue(actual.size() == expected.size(), "All historical products and complementary tails remain present");
        for (int index = 0; index < expected.size(); index++) {
            h.assertTrue(ItemStack.matches(actual.get(index), expected.get(index)),
                    "The historical transaction preserves every exact product and source lot");
        }
    }

    @GameTest(template = "empty", batch = "aluminium_integration_legacy")
    public static void sameInstanceLegacyCharcoalReservationCannotReopenBeforeOrAfterCollection(GameTestHelper h) {
        long time = h.getLevel().getGameTime();
        try {
            var furnace = build(h);
            ItemStack feed = oxide();
            ItemStack queuedFuel = new ItemStack(Items.CHARCOAL, 2);
            var plan = reserveHistorical(h, furnace, feed, queuedFuel);
            IItemHandler liveItems = items(h, furnace);
            IEnergyStorage livePower = power(h, furnace);
            for (int step = 0; step < 500; step++) {
                next(h);
                MineralPlantEntity.tick(h.getLevel(), furnace.getBlockPos(), furnace.getBlockState(), furnace);
                int progress = furnace.progress();
                int energy = livePower.getEnergyStored();
                MineralPlantEntity.tick(h.getLevel(), furnace.getBlockPos(), furnace.getBlockState(), furnace);
                h.assertTrue(furnace.progress() == progress && livePower.getEnergyStored() == energy,
                        "Repeated calls in one real world tick cannot charge or commit the historical reservation twice");
            }
            h.assertTrue(furnace.progress() == 0 && livePower.getEnergyStored() == 0
                            && liveItems.getStackInSlot(0).isEmpty()
                            && ItemStack.matches(liveItems.getStackInSlot(1), new ItemStack(Items.CHARCOAL))
                            && furnace.saveWithFullMetadata().getCompound("Batch").isEmpty(),
                    "One real legacy run commits once and leaves its second ordinary charcoal unit queued");
            h.assertTrue(!liveItems.isItemValid(0, feed)
                            && ItemStack.matches(liveItems.insertItem(0, feed.copy(), true), feed)
                            && ItemStack.matches(liveItems.insertItem(0, feed.copy(), false), feed),
                    "With products still present, the same item handle cannot refill a completed legacy aluminium recipe");
            h.assertTrue(livePower.receiveEnergy(32, false) == 32, "The same live energy handle still accepts legitimate new FE");
            for (int step = 0; step < 3; step++) {
                next(h);
                MineralPlantEntity.tick(h.getLevel(), furnace.getBlockPos(), furnace.getBlockState(), furnace);
            }
            h.assertTrue(furnace.progress() == 0 && livePower.getEnergyStored() == 32,
                    "The former cached plan cannot restart against queued fuel after its reserved batch clears");
            var products = outputs(liveItems);
            sameProducts(h, products, plan.products());
            h.assertTrue(total(products).plus(AluminiumProcess.read(liveItems.getStackInSlot(1))).elementalComposition()
                            .equals(AluminiumProcess.read(feed).plus(AluminiumProcess.read(queuedFuel)).elementalComposition()),
                    "Original oxide, both charcoal units, coproducts and unconsumed queued fuel close the complete material account");
            h.assertTrue(ItemStack.matches(liveItems.insertItem(0, feed.copy(), false), feed),
                    "Collecting output does not reopen the legacy inlet on this same unreloaded block entity");
            next(h);
            MineralPlantEntity.tick(h.getLevel(), furnace.getBlockPos(), furnace.getBlockState(), furnace);
            h.assertTrue(furnace.progress() == 0 && livePower.getEnergyStored() == 32 && outputs(liveItems).isEmpty(),
                    "No new material or paid progress appears after collection, without a reload clearing the cache");
        } finally { ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(time); }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "aluminium_integration_legacy")
    public static void actualForgeReferencesExpireOnReloadAndRemovalAndCannotFundTheReplacement(GameTestHelper h) {
        long time = h.getLevel().getGameTime();
        try {
            var furnace = build(h);
            ItemStack feed = oxide(), reagent = carbon();
            reserveHistorical(h, furnace, feed, reagent);
            var itemOptional = furnace.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.NORTH);
            var energyOptional = furnace.getCapability(ForgeCapabilities.ENERGY, Direction.NORTH);
            IItemHandler oldItems = items(h, furnace);
            IEnergyStorage oldPower = power(h, furnace);
            CompoundTag saved = furnace.saveWithFullMetadata();
            furnace.loadCustomOnly(saved, h.getLevel().registryAccess());
            h.assertTrue(!itemOptional.isPresent() && !energyOptional.isPresent(), "In-place load invalidates actual Forge LazyOptionals");
            expired(h, oldItems, oldPower, feed);
            h.assertTrue(furnace.saveWithFullMetadata().equals(saved), "Expired references leave all restored material, FE and work unchanged");
            IItemHandler restoredItems = items(h, furnace);
            IEnergyStorage restoredPower = power(h, furnace);
            h.assertTrue(ItemStack.matches(restoredItems.getStackInSlot(0), feed)
                            && restoredPower.receiveEnergy(32, false) == 32, "Fresh Forge capabilities address the restored reservation");
            MineralPlantEntity.tick(h.getLevel(), furnace.getBlockPos(), furnace.getBlockState(), furnace);
            h.assertTrue(furnace.progress() == 100 && restoredPower.getEnergyStored() == 16_032,
                    "Restored WorkedAt prevents replay even through new handles");
            next(h);
            MineralPlantEntity.tick(h.getLevel(), furnace.getBlockPos(), furnace.getBlockState(), furnace);
            h.assertTrue(furnace.progress() == 101 && restoredPower.getEnergyStored() == 16_000,
                    "The original batch can still purchase its next legitimate step");
            var removedItems = furnace.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.NORTH);
            var removedPower = furnace.getCapability(ForgeCapabilities.ENERGY, Direction.NORTH);
            h.setBlock(POS, Blocks.AIR);
            expired(h, restoredItems, restoredPower, feed);
            h.assertTrue(!removedItems.isPresent() && !removedPower.isPresent(), "Real removal invalidates the restored Forge capabilities");
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(POS)).inflate(2));
            h.assertTrue(total(drops.stream().map(ItemEntity::getItem).toList())
                            .equals(AluminiumProcess.read(feed).plus(AluminiumProcess.read(reagent))),
                    "Removing a reserved old furnace returns each still-unconsumed input exactly once");
            drops.forEach(ItemEntity::discard);
            var replacement = build(h);
            expired(h, oldItems, oldPower, feed);
            expired(h, restoredItems, restoredPower, feed);
            var freshItems = items(h, replacement);
            var freshPower = power(h, replacement);
            h.assertTrue(freshItems.insertItem(0, feed.copy(), false).isEmpty()
                            && ItemStack.matches(freshItems.insertItem(1, reagent.copy(), false), reagent)
                            && freshPower.receiveEnergy(32, false) == 32,
                    "The replacement preserves offered carbon and never inherits a historical reservation from old handles");
            next(h);
            MineralPlantEntity.tick(h.getLevel(), replacement.getBlockPos(), replacement.getBlockState(), replacement);
            h.assertTrue(replacement.progress() == 0 && freshPower.getEnergyStored() == 32
                            && ItemStack.matches(freshItems.getStackInSlot(0), feed) && outputs(freshItems).isEmpty(),
                    "A newly installed furnace cannot restart historical aluminium processing or duplicate an old payment");
        } finally { ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(time); }
        h.succeed();
    }
}
