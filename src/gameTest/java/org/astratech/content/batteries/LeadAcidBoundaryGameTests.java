package org.astratech.content.batteries;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.ProcessingTransaction;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.StandardMaterials;

/** Manufacture boundaries for actual lots, paid transactions and saved products. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class LeadAcidBoundaryGameTests {
    private static final long G = LeadAcidMaterials.G;
    private static MaterialLedger amount(MaterialIdentity identity, long mass) { return LeadAcidMaterials.amount(identity, mass); }
    private static ItemStack packet(MaterialLedger actual) { return ImpurityMaterials.create(actual); }
    private static ItemStack packet(MaterialIdentity identity, long mass) { return packet(amount(identity, mass)); }
    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static MaterialLedger elements(Map<String, Long> masses) {
        var values = new LinkedHashMap<MaterialLot, Long>();
        masses.forEach((element, mass) -> values.put(MaterialLot.fixed(MaterialDefinitions.pureElement(element)), mass));
        return new MaterialLedger(values);
    }
    private static MaterialLedger total(List<ItemStack> stacks) {
        var actual = MaterialLedger.EMPTY;
        for (var stack : stacks) if (!stack.isEmpty()) actual = actual.plus(read(stack));
        return actual;
    }
    private static ItemStack product(GameTestHelper h, EngineeringComponentProcess.Plan plan, MaterialIdentity identity) {
        h.assertTrue(plan != null, "The required preceding manufacturing stage produces an audited plan");
        return plan.products().stream().filter(stack -> {
            var actual = read(stack);
            return !actual.amountsMicrograms().isEmpty()
                    && actual.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(identity));
        }).findFirst().orElseThrow();
    }
    private static EngineeringComponentProcess.Plan plan(GameTestHelper h, EngineeringComponentProcess.Mode mode,
            ItemStack first, ItemStack second, ItemStack third) {
        return EngineeringComponentProcess.prepare(mode, first, second, third, h.getLevel().registryAccess());
    }
    private static EngineeringComponentProcess.Plan one(GameTestHelper h, EngineeringComponentProcess.Mode mode, ItemStack feed) {
        return plan(h, mode, feed, ItemStack.EMPTY, ItemStack.EMPTY);
    }
    private static ItemStack grid(GameTestHelper h) {
        return product(h, one(h, EngineeringComponentProcess.Mode.LEAD_GRID_CAST,
                packet(LeadAcidMaterials.LEAD, LeadAcidMaterials.GRID_MASS)), LeadAcidMaterials.GRID);
    }
    private static EngineeringComponentProcess.Plan dry(GameTestHelper h, MaterialLedger actualWater) {
        var paste = product(h, plan(h, EngineeringComponentProcess.Mode.LEAD_PASTE_MIX,
                packet(LeadAcidMaterials.LEAD_OXIDE, LeadAcidMaterials.OXIDE_MASS),
                packet(LeadAcidMaterials.SULFURIC_ACID, LeadAcidMaterials.PASTE_ACID_MASS), packet(actualWater)), LeadAcidMaterials.WET_PASTE);
        var pasted = product(h, plan(h, EngineeringComponentProcess.Mode.LEAD_PLATE_PASTE, paste, grid(h), grid(h)),
                LeadAcidMaterials.WET_PLATES);
        var cured = product(h, one(h, EngineeringComponentProcess.Mode.LEAD_PLATE_CURE, pasted), LeadAcidMaterials.CURED_WET_PLATES);
        return one(h, EngineeringComponentProcess.Mode.LEAD_PLATE_DRY, cured);
    }
    private static ItemStack[] glass(GameTestHelper h) {
        var preform = product(h, one(h, EngineeringComponentProcess.Mode.BATTERY_GLASS_FUSE,
                packet(MaterialCatalog.QUARTZ, LeadAcidMaterials.SEPARATOR_MASS + LeadAcidMaterials.VESSEL_MASS)),
                LeadAcidMaterials.GLASS_PREFORM);
        var draw = one(h, EngineeringComponentProcess.Mode.SILICA_FIBER_DRAW, preform);
        var fiber = product(h, draw, LeadAcidMaterials.SILICA_FIBER);
        var separator = product(h, one(h, EngineeringComponentProcess.Mode.SILICA_SEPARATOR_FORM, fiber), LeadAcidMaterials.SEPARATOR);
        var remaining = product(h, draw, LeadAcidMaterials.GLASS_PREFORM);
        var vessel = product(h, one(h, EngineeringComponentProcess.Mode.BATTERY_VESSEL_FORM, remaining), LeadAcidMaterials.VESSEL);
        return new ItemStack[] { separator, vessel };
    }
    private static MaterialLedger roundedWater(long totalMass) {
        // The tiny source and the large source are both legal actual water lots. Their aggregate
        // deliberately differs from a regenerated default by one microgram of H and O.
        long large = totalMass - 1;
        long hydrogen = (large + 8) / 9;
        var largeLot = new MaterialLot(LeadAcidMaterials.WATER,
                elements(Map.of("hydrogen", hydrogen, "oxygen", large - hydrogen)));
        var tinyLot = new MaterialLot(LeadAcidMaterials.WATER, elements(Map.of("hydrogen", 1L)));
        return MaterialLedger.of(largeLot, large).plus(MaterialLedger.of(tinyLot, 1));
    }
    private static List<ProcessingTransaction.Consumption> reservations(EngineeringComponentProcess.Plan plan, ItemStackHandler items) {
        return plan.uses().stream().map(use -> new ProcessingTransaction.Consumption(use.slot(),
                items.getStackInSlot(use.slot()), use.count())).toList();
    }
    private static List<ItemStack> inventory(ItemStackHandler items) {
        var stacks = new ArrayList<ItemStack>();
        for (int slot = 0; slot < items.getSlots(); slot++) stacks.add(items.getStackInSlot(slot).copy());
        return stacks;
    }
    private static void sameInventory(GameTestHelper h, ItemStackHandler items, List<ItemStack> before) {
        h.assertTrue(items.getSlots() == before.size(), "Inventory slot count remains unchanged");
        for (int slot = 0; slot < before.size(); slot++)
            h.assertTrue(ItemStack.matches(before.get(slot), items.getStackInSlot(slot)), "A blocked transaction changes no inventory slot");
    }

    @GameTest(template = "empty", batch = "lead_acid_boundary")
    public static void fiftyTwoStandardLeadGramsReserveAll52AndReturnExact240Milligrams(GameTestHelper h) {
        var lead = StandardMaterials.gram(LeadAcidMaterials.LEAD).copyWithCount(52);
        var plan = one(h, EngineeringComponentProcess.Mode.LEAD_GRID_CAST, lead);
        h.assertTrue(plan != null && plan.uses().size() == 1 && plan.uses().get(0).count() == 52
                && plan.uses().get(0).ledger().equals(read(lead)), "The casting reservation covers all 52 standard gram items");
        h.assertTrue(plan.products().size() == 2 && total(plan.products()).totalMicrograms() == 52 * G,
                "Casting retains both its physical grid and exact subgram surplus");
        var grid = product(h, plan, LeadAcidMaterials.GRID);
        h.assertTrue(read(grid).totalMicrograms() == LeadAcidMaterials.GRID_MASS, "The actual grid weighs 51.76 grams");
        var surplus = plan.products().stream().filter(stack -> read(stack).amountsMicrograms().keySet().stream()
                .allMatch(lot -> lot.identity().equals(LeadAcidMaterials.LEAD))).findFirst().orElseThrow();
        h.assertTrue(read(surplus).totalMicrograms() == 240_000L, "The remaining 240 milligrams stay available as actual lead");
        var items = new ItemStackHandler(ComponentWorkstationBlockEntity.SLOTS);
        items.setStackInSlot(0, lead.copy());
        var prepared = ProcessingTransaction.prepareProducts(items, reservations(plan, items), plan.products(), slot -> slot >= 3);
        h.assertTrue(prepared.ready() && ProcessingTransaction.commitDetailed(prepared) == ProcessingTransaction.CommitStatus.COMMITTED,
                "The complete stack reservation commits atomically");
        h.assertTrue(items.getStackInSlot(0).isEmpty(), "The grid cannot be obtained while leaving 51 grams behind");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_boundary")
    public static void threeSurplusesAndPasteNeedAllFourOutputsAndNeverPartiallyCommit(GameTestHelper h) {
        var oxide = packet(LeadAcidMaterials.LEAD_OXIDE, LeadAcidMaterials.OXIDE_MASS + 1);
        var acid = packet(LeadAcidMaterials.SULFURIC_ACID, LeadAcidMaterials.PASTE_ACID_MASS + 1);
        var water = packet(LeadAcidMaterials.WATER, LeadAcidMaterials.PASTE_WATER_MASS + 1);
        var plan = plan(h, EngineeringComponentProcess.Mode.LEAD_PASTE_MIX, oxide, acid, water);
        h.assertTrue(plan != null && plan.products().size() == 4, "Three independent surpluses and one paste remain four actual outputs");
        h.assertTrue(total(plan.products()).elementalComposition().equals(total(List.of(oxide, acid, water)).elementalComposition()),
                "All four outputs retain every input element");
        for (var output : plan.products()) h.assertTrue(EngineeringComponentProcess.isProduct(output),
                "Every manufactured product and surplus can be read back from a saved workstation");
        var items = new ItemStackHandler(ComponentWorkstationBlockEntity.SLOTS);
        items.setStackInSlot(0, oxide.copy()); items.setStackInSlot(1, acid.copy()); items.setStackInSlot(2, water.copy());
        items.setStackInSlot(6, new ItemStack(Items.STONE, 64));
        var before = inventory(items);
        var blocked = ProcessingTransaction.prepareProducts(items, reservations(plan, items), plan.products(), slot -> slot >= 3);
        h.assertTrue(!blocked.ready() && blocked.result() == ProcessingTransaction.Result.OUTPUT_BLOCKED,
                "Three empty output slots cannot silently discard the fourth output");
        h.assertTrue(ProcessingTransaction.commitDetailed(blocked) == ProcessingTransaction.CommitStatus.OUTPUT_BLOCKED,
                "A blocked complete output list never commits a prefix");
        sameInventory(h, items, before);
        items.setStackInSlot(6, ItemStack.EMPTY);
        var ready = ProcessingTransaction.prepareProducts(items, reservations(plan, items), plan.products(), slot -> slot >= 3);
        h.assertTrue(ready.ready() && ProcessingTransaction.commitDetailed(ready) == ProcessingTransaction.CommitStatus.COMMITTED,
                "Freeing the fourth output allows the exact same batch to commit");
        h.assertTrue(items.getStackInSlot(0).isEmpty() && items.getStackInSlot(1).isEmpty() && items.getStackInSlot(2).isEmpty(),
                "The successful transaction consumes the three original packets exactly once");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_boundary")
    public static void wetPasteCuringAndDryingReturnActualNondefaultWaterLots(GameTestHelper h) {
        var actualWater = roundedWater(LeadAcidMaterials.PASTE_WATER_MASS);
        h.assertTrue(!actualWater.elementalComposition().equals(amount(LeadAcidMaterials.WATER, LeadAcidMaterials.PASTE_WATER_MASS)
                .elementalComposition()), "The forming water fixture has a real nondefault aggregate rounding");
        var dry = dry(h, actualWater);
        var recovered = product(h, dry, LeadAcidMaterials.WATER);
        h.assertTrue(read(recovered).equals(actualWater), "Drying returns the exact original root lots without default reconstruction");
        var cured = read(product(h, dry, LeadAcidMaterials.CURED_PLATES));
        var inside = LeadAcidManufacturing.unwrap(cured, LeadAcidMaterials.CURED_PLATES);
        h.assertTrue(LeadAcidManufacturing.select(inside, LeadAcidMaterials.TRIBASIC_LEAD_SULFATE).totalMicrograms() == 495_080_000L
                && LeadAcidManufacturing.select(inside, LeadAcidMaterials.LEAD_OXIDE).totalMicrograms() == 446_080_000L
                && LeadAcidManufacturing.select(inside, LeadAcidMaterials.WATER).equals(MaterialLedger.EMPTY),
                "The dry plates retain the prescribed two solid phases and no duplicated process water");
        for (var output : dry.products()) h.assertTrue(EngineeringComponentProcess.isProduct(output),
                "Recovered actual water and cured plate forms are recognized saved products");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_boundary")
    public static void fillingAndInstallationPreserveActualWaterAndFixedParts(GameTestHelper h) {
        var actualWater = roundedWater(LeadAcidMaterials.FILL_WATER_MASS);
        var cured = product(h, dry(h, amount(LeadAcidMaterials.WATER, LeadAcidMaterials.PASTE_WATER_MASS)), LeadAcidMaterials.CURED_PLATES);
        var filled = product(h, plan(h, EngineeringComponentProcess.Mode.LEAD_CELL_FILL, cured,
                packet(LeadAcidMaterials.SULFURIC_ACID, LeadAcidMaterials.FILL_ACID_MASS), packet(actualWater)), LeadAcidMaterials.FILLED_PLATES);
        var actual = LeadAcidManufacturing.unwrap(read(filled), LeadAcidMaterials.FILLED_PLATES);
        var expectedWater = actualWater.plus(amount(LeadAcidMaterials.WATER, 72 * G));
        h.assertTrue(LeadAcidManufacturing.select(actual, LeadAcidMaterials.WATER).equals(expectedWater),
                "Immersion adds only its balanced reaction water to the actual incoming water lots");
        var glass = glass(h);
        var cell = product(h, plan(h, EngineeringComponentProcess.Mode.LEAD_CELL_ASSEMBLE, filled, glass[0], glass[1]), LeadAcidMaterials.CELL);
        var installed = LeadAcidManufacturing.install(cell);
        h.assertTrue(installed != null && LeadAcidManufacturing.validFixed(installed.fixed()),
                "A real manufactured cell installs with its physical grids, separator and vessel intact");
        h.assertTrue(installed.charge().phase(LeadAcidChargeState.Phase.WATER).equals(expectedWater),
                "Installation retains the actual manufactured electrolyte rather than a default batch");
        h.assertTrue(installed.charge().activeMaterial().plus(installed.fixed()).elementalComposition().equals(read(cell).elementalComposition()),
                "Active chemistry and inactive parts close against the whole physical cell");
        h.assertTrue(installed.charge().receiveEnergy(400_000L, false) == 400_000L && installed.charge().formed(),
                "The manufactured nondefault electrolyte can actually complete paid formation");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_boundary")
    public static void nestedCompoundWaterCannotBecomeAnUninstallableFinishedCell(GameTestHelper h) {
        var actualWater = amount(LeadAcidMaterials.WATER, LeadAcidMaterials.FILL_WATER_MASS);
        var nestedWater = MaterialLedger.of(new MaterialLot(LeadAcidMaterials.WATER, actualWater), LeadAcidMaterials.FILL_WATER_MASS);
        var cured = product(h, dry(h, amount(LeadAcidMaterials.WATER, LeadAcidMaterials.PASTE_WATER_MASS)), LeadAcidMaterials.CURED_PLATES);
        var feed = packet(nestedWater);
        var before = feed.copy();
        var fill = plan(h, EngineeringComponentProcess.Mode.LEAD_CELL_FILL, cured,
                packet(LeadAcidMaterials.SULFURIC_ACID, LeadAcidMaterials.FILL_ACID_MASS), feed);
        h.assertTrue(ItemStack.matches(before, feed), "Quoting a nested source cannot consume or rewrite that source");
        if (fill != null) {
            var filled = product(h, fill, LeadAcidMaterials.FILLED_PLATES);
            var glass = glass(h);
            var assembled = plan(h, EngineeringComponentProcess.Mode.LEAD_CELL_ASSEMBLE, filled, glass[0], glass[1]);
            if (assembled != null) {
                var cell = product(h, assembled, LeadAcidMaterials.CELL);
                h.assertTrue(LeadAcidManufacturing.install(cell) != null,
                        "Manufacture must reject unsupported source shapes before committing a finished unusable cell");
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_boundary")
    public static void twoRealAcidBatchesCannotBecomeAnUninstallableFinishedCell(GameTestHelper h) {
        // Both batches have exact formula vectors. A real 490 g lot and a real 49 g lot
        // retain different bases when combined. Removing 343 g splits both actual roots.
        var actualAcid = amount(LeadAcidMaterials.SULFURIC_ACID, 490 * G)
                .plus(amount(LeadAcidMaterials.SULFURIC_ACID, 49 * G));
        h.assertTrue(actualAcid.totalMicrograms() == LeadAcidMaterials.FILL_ACID_MASS
                && actualAcid.amountsMicrograms().size() == 2, "The fixture combines two legal real acid lots without rewriting their bases");
        var cured = product(h, dry(h, amount(LeadAcidMaterials.WATER, LeadAcidMaterials.PASTE_WATER_MASS)), LeadAcidMaterials.CURED_PLATES);
        var feed = packet(actualAcid);
        var before = feed.copy();
        var fill = plan(h, EngineeringComponentProcess.Mode.LEAD_CELL_FILL, cured, feed,
                packet(LeadAcidMaterials.WATER, LeadAcidMaterials.FILL_WATER_MASS));
        h.assertTrue(ItemStack.matches(before, feed), "Quoting actual acid batches cannot rewrite their contents");
        if (fill != null) {
            var filled = product(h, fill, LeadAcidMaterials.FILLED_PLATES);
            var glass = glass(h);
            var assembled = plan(h, EngineeringComponentProcess.Mode.LEAD_CELL_ASSEMBLE, filled, glass[0], glass[1]);
            if (assembled != null) {
                var cell = product(h, assembled, LeadAcidMaterials.CELL);
                h.assertTrue(LeadAcidManufacturing.install(cell) != null && EngineeringComponentProcess.isProduct(cell),
                        "A finished cell from real combined acid lots must install and survive saved-product validation");
            }
        }
        h.succeed();
    }

    private static void reloadCompletedWorkstation(GameTestHelper h, ComponentWorkstationBlockEntity machine) {
        var saved = machine.saveWithFullMetadata();
        var before = new ArrayList<ItemStack>();
        for (int slot = 0; slot < ComponentWorkstationBlockEntity.SLOTS; slot++)
            before.add(machine.items().getStackInSlot(slot).copy());
        machine.loadCustomOnly(saved.copy(), h.getLevel().registryAccess());
        h.assertTrue(!machine.quarantined() && saved.get(ComponentWorkstationBlockEntity.STATE_KEY)
                        .equals(machine.saveWithFullMetadata().get(ComponentWorkstationBlockEntity.STATE_KEY)),
                "Completed paid work reloads its exact physical outputs and energy without quarantine");
        for (int slot = 0; slot < before.size(); slot++)
            h.assertTrue(ItemStack.matches(before.get(slot), machine.items().getStackInSlot(slot)),
                    "Reload retains every completed-stage inventory slot");
    }

    private static List<ItemStack> extractCompletedProducts(GameTestHelper h, ComponentWorkstationBlockEntity machine) {
        var outputs = new ArrayList<ItemStack>();
        for (int slot = 0; slot < ComponentWorkstationBlockEntity.OUTPUT; slot++)
            h.assertTrue(machine.items().getStackInSlot(slot).isEmpty(), "Paid work consumes its reserved inputs exactly once");
        for (int slot = ComponentWorkstationBlockEntity.OUTPUT; slot < ComponentWorkstationBlockEntity.SLOTS; slot++) {
            var expected = machine.items().getStackInSlot(slot).copy();
            if (!expected.isEmpty()) h.assertTrue(EngineeringComponentProcess.isProduct(expected),
                    "Every actual paid product and physical tail is a supported saved product");
            var extracted = machine.items().extractItem(slot, 64, false);
            h.assertTrue(ItemStack.matches(expected, extracted) && machine.items().extractItem(slot, 64, false).isEmpty(),
                    "Each completed physical output is recovered exactly once");
            if (!extracted.isEmpty()) outputs.add(extracted);
        }
        return outputs;
    }

    private static ItemStack physicalProduct(List<ItemStack> outputs, MaterialIdentity identity) {
        return outputs.stream().filter(stack -> !read(stack).amountsMicrograms().isEmpty()
                        && read(stack).amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(identity)))
                .findFirst().orElseThrow();
    }

    @GameTest(template = "empty", batch = "lead_acid_boundary_natural", timeoutTicks = 500)
    public static void threeActualAcidRootsRemainUsableThroughPaidFillingAssemblyFormationAndReload(GameTestHelper h) {
        var acid = LeadAcidMaterials.SULFURIC_ACID;
        var acid49 = amount(acid, 98 * G).partition(49 * G).portion();
        var acid147 = amount(acid, 196 * G).partition(49 * G).remainder();
        var acid490 = amount(acid, 490 * G);
        var originalFeed = acid49.plus(acid147).plus(acid490);
        h.assertTrue(originalFeed.totalMicrograms() == 686 * G && originalFeed.amountsMicrograms().size() == 3,
                "Ordinary reaction products and actual metering form three different physical source roots");
        var setting = org.astratech.content.standardization.MeteringProgram.BATTERY_FILL_ACID;
        var feed = ItemStack.EMPTY;
        var accumulated = MaterialLedger.EMPTY;
        for (var source : List.of(acid49, acid147, acid490)) {
            var offered = packet(source);
            var before = offered.copy();
            feed = setting.accumulate(feed, offered);
            accumulated = accumulated.plus(source);
            h.assertTrue(!feed.isEmpty() && read(feed).equals(accumulated) && ItemStack.matches(offered, before),
                    "The real metering entry accepts each packet and preserves all source roots");
        }
        var returned = setting.returnFeed(feed);
        h.assertTrue(returned.size() == 1 && ItemStack.matches(returned.get(0), feed) && read(feed).equals(originalFeed),
                "The existing scale unload route returns the complete unprocessed 686 g feed");
        final var actualFeed = feed.copy();
        var cured = product(h, dry(h, amount(LeadAcidMaterials.WATER, LeadAcidMaterials.PASTE_WATER_MASS)),
                LeadAcidMaterials.CURED_PLATES);
        var water = packet(LeadAcidMaterials.WATER, LeadAcidMaterials.FILL_WATER_MASS);
        var glassParts = glass(h);
        var allInput = total(List.of(cured, actualFeed, water, glassParts[0], glassParts[1]));
        var fillPlan = plan(h, EngineeringComponentProcess.Mode.LEAD_CELL_FILL, cured, actualFeed, water);
        h.assertTrue(fillPlan != null && ItemStack.matches(feed, actualFeed),
                "The reachable three-root feed provides a real fill plan without changing its source");
        for (var output : fillPlan.products()) h.assertTrue(EngineeringComponentProcess.isProduct(output),
                "Every quoted fill product is persistable before paid progress");

        var taken343From490 = acid490.partition(343 * G);
        var expectedExternal147 = taken343From490.remainder();
        var expectedInternal196 = taken343From490.portion().partition(147 * G).remainder();
        h.assertTrue(expectedExternal147.totalMicrograms() == 147 * G && expectedInternal196.totalMicrograms() == 196 * G
                        && !expectedInternal196.equals(amount(acid, 196 * G)),
                "The expected internal reserve is an actual complementary root distinct from a regenerated fixed formula lot");
        var quotedFilled = product(h, fillPlan, LeadAcidMaterials.FILLED_PLATES);
        var quotedInside = LeadAcidManufacturing.unwrap(read(quotedFilled), LeadAcidMaterials.FILLED_PLATES);
        h.assertTrue(LeadAcidManufacturing.select(quotedInside, acid).equals(expectedInternal196),
                "The quoted 196 g electrolyte reserve retains its actual complementary source root");

        var position = new net.minecraft.core.BlockPos(3, 2, 3);
        h.setBlock(position, org.astratech.content.electrochemistry.engineering.EngineeringComponentContent.COMPONENT_WORKSTATION.get());
        var machine = (ComponentWorkstationBlockEntity) h.getBlockEntity(position);
        h.assertTrue(machine.selectMode(EngineeringComponentProcess.Mode.LEAD_CELL_FILL), "Select actual filling");
        int fillCost = EngineeringComponentProcess.Mode.LEAD_CELL_FILL.ticks * EngineeringComponentProcess.FE_PER_TICK;
        int assemblyCost = EngineeringComponentProcess.Mode.LEAD_CELL_ASSEMBLE.ticks * EngineeringComponentProcess.FE_PER_TICK;
        for (int supplied = 0; supplied < fillCost + assemblyCost;) {
            int accepted = machine.energyStorage().receiveEnergy(fillCost + assemblyCost - supplied, false);
            h.assertTrue(accepted > 0, "Fund exactly the real filling and assembly work");
            supplied += accepted;
        }
        h.assertTrue(machine.items().insertItem(0, cured.copy(), false).isEmpty()
                        && machine.items().insertItem(1, actualFeed.copy(), false).isEmpty()
                        && machine.items().insertItem(2, water.copy(), false).isEmpty(),
                "The actual workstation accepts all three physical fill inputs");
        int[] stage = { 0 };
        MaterialLedger[] recoveredAcid = { MaterialLedger.EMPTY };
        h.onEachTick(() -> {
            if (stage[0] >= 2 || machine.result() != org.astratech.content.processing.ProcessingBatch.TickResult.COMPLETED) return;
            if (stage[0] == 0) {
                h.assertTrue(machine.energyStorage().getEnergyStored() == assemblyCost && machine.progress() == 0,
                        "Natural filling spends exactly its paid work budget");
                reloadCompletedWorkstation(h, machine);
                var outputs = extractCompletedProducts(h, machine);
                h.assertTrue(outputs.size() == 2, "Filling returns physical plates and every gram of surplus acid");
                var actualFilled = physicalProduct(outputs, LeadAcidMaterials.FILLED_PLATES);
                recoveredAcid[0] = read(physicalProduct(outputs, acid));
                h.assertTrue(recoveredAcid[0].equals(expectedExternal147),
                        "All 147 g external surplus retains the actual complementary source ledger");
                var inside = LeadAcidManufacturing.unwrap(read(actualFilled), LeadAcidMaterials.FILLED_PLATES);
                h.assertTrue(LeadAcidManufacturing.select(inside, acid).equals(expectedInternal196),
                        "The paid plates retain the exact internal 196 g source tail");
                h.assertTrue(total(outputs).elementalComposition().equals(total(List.of(cured, actualFeed, water)).elementalComposition()),
                        "Paid filling preserves every input element across all physical outputs");
                var assembly = plan(h, EngineeringComponentProcess.Mode.LEAD_CELL_ASSEMBLE, actualFilled, glassParts[0], glassParts[1]);
                h.assertTrue(assembly != null, "The actual paid plates remain assemblable");
                for (var output : assembly.products()) h.assertTrue(EngineeringComponentProcess.isProduct(output),
                        "The completed cell is a supported saved product before assembly is paid");
                h.assertTrue(machine.selectMode(EngineeringComponentProcess.Mode.LEAD_CELL_ASSEMBLE), "Select actual assembly");
                h.assertTrue(machine.items().insertItem(0, actualFilled, false).isEmpty()
                                && machine.items().insertItem(1, glassParts[0].copy(), false).isEmpty()
                                && machine.items().insertItem(2, glassParts[1].copy(), false).isEmpty(),
                        "The paid plates, actual separator and vessel enter real assembly");
                stage[0] = 1;
                return;
            }
            h.assertTrue(machine.energyStorage().getEnergyStored() == 0 && machine.progress() == 0,
                    "Natural assembly spends the remaining exact work budget");
            reloadCompletedWorkstation(h, machine);
            var outputs = extractCompletedProducts(h, machine);
            h.assertTrue(outputs.size() == 1, "Assembly emits one complete physical cell");
            var cell = physicalProduct(outputs, LeadAcidMaterials.CELL);
            var installation = LeadAcidManufacturing.install(cell);
            h.assertTrue(installation != null && LeadAcidManufacturing.validFixed(installation.fixed()),
                    "The paid and reloaded cell installs with all actual fixed parts");
            var state = installation.charge();
            h.assertTrue(state.phase(LeadAcidChargeState.Phase.ACID).equals(expectedInternal196),
                    "Installation retains the actual 196 g acid reserve");
            h.assertTrue(state.activeMaterial().plus(installation.fixed()).plus(recoveredAcid[0]).elementalComposition()
                            .equals(allInput.elementalComposition())
                            && state.activeMaterial().totalMicrograms() + installation.fixed().totalMicrograms()
                                + recoveredAcid[0].totalMicrograms() == allInput.totalMicrograms(),
                    "The installed cell and external tail close every input element and microgram");
            var sourceReceipts = state.save().getCompound("Sources").copy();
            h.assertTrue(state.receiveEnergy(400_000L, false) == 400_000L && state.formed()
                            && state.chemicalFe() == LeadAcidChargeState.CHEMICAL_CAPACITY_FE
                            && state.storedFe() == LeadAcidChargeState.CAPACITY_FE,
                    "The actual three-root cell completes full paid formation and offers its usable capacity");
            h.assertTrue(state.save().getCompound("Sources").equals(sourceReceipts)
                            && state.activeMaterial().plus(installation.fixed()).plus(recoveredAcid[0]).elementalComposition()
                                .equals(allInput.elementalComposition()),
                    "Formation preserves original source receipts and every source element");
            var saved = state.save();
            var loaded = LeadAcidChargeState.load(saved);
            h.assertTrue(loaded.valid() && loaded.state().save().equals(saved)
                            && loaded.state().formed() && loaded.state().storedFe() == LeadAcidChargeState.CAPACITY_FE,
                    "Fully formed actual chemistry reloads canonically without rejected matter or energy");
            stage[0] = 2;
            h.succeed();
        });
    }

}
