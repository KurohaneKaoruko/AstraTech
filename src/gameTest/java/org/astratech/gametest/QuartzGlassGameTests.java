package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.electrochemistry.engineering.QuartzGlassProcess;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.NaturalFeedstockProcessing;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.content.standardization.MeteringProgram;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;

/** Quartz is useful only after actual separation; every leftover remains a mineral lot. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class QuartzGlassGameTests {
    private static final BlockPos POS = new BlockPos(3, 2, 3);
    private static final String STATE = ComponentWorkstationBlockEntity.STATE_KEY;
    private static final long KG = EngineeringComponentMaterials.KG;

    private QuartzGlassGameTests() { }

    @GameTest(template = "empty", batch = "quartz_glass_contract")
    public static void quartzChargeUsesSeparatedMineralsAndPreservesExactSampledTails(GameTestHelper h) {
        var gravel = NaturalFeedstockProcessing.feedstocks().stream()
                .filter(source -> source.item().getPath().equals("gravel")).findFirst().orElseThrow();
        var quartz = gravel.contents().amountsMicrograms().entrySet().stream()
                .filter(entry -> entry.getKey().identity().equals(MaterialCatalog.QUARTZ)).findFirst().orElseThrow();
        var one = ImpurityMaterials.create(MaterialLedger.of(quartz.getKey(), quartz.getValue()));
        var two = ImpurityMaterials.create(ImpurityMaterials.mergeContents(List.of(one, one.copy())));
        var plan = EngineeringComponentProcess.prepare(Mode.QUARTZ_GLASS, two, ItemStack.EMPTY, ItemStack.EMPTY,
                h.getLevel().registryAccess());
        h.assertTrue(plan != null && plan.uses().size() == 1 && plan.uses().get(0).count() == 1
                        && plan.products().get(0).is(EngineeringComponentContent.GLASS_BLANK.get())
                        && read(plan.products().get(1)).equals(read(two).partition(1620 * KG).remainder())
                        && read(plan.products().get(1)).totalMicrograms() == 1380 * KG
                        && plan.definition().input().equals(read(two))
                        && sum(plan.products()).elementalComposition().equals(read(two).elementalComposition()),
                "Two separated gravel quartz lots yield one 1620 kg blank plus all 1380 kg of original quartz");
        var tagged = two.copy(); tagged.getOrCreateTag().putBoolean("Unknown", true);
        var named = two.copy(); TestStackData.setCustomName(named, Component.literal("Quartz"));
        var mixed = ImpurityMaterials.create(read(two).plus(EngineeringComponentMaterials.water(18)));
        for (var invalid : List.of(one, new ItemStack(Items.GRAVEL), new ItemStack(Items.GLASS),
                new ItemStack(Items.QUARTZ), tagged, named, mixed,
                ImpurityMaterials.create(gravel.contents()), new ItemStack(EngineeringComponentContent.GLASS_COOLER.get()))) {
            var before = TestStackData.save(invalid);
            h.assertTrue(QuartzGlassProcess.prepare(invalid) == null && TestStackData.save(invalid).equals(before),
                    "An insufficient, mixed, structural or patched feed must remain untouched");
        }
        h.assertTrue(EngineeringComponentProcess.prepare(Mode.QUARTZ_GLASS, two,
                        new ItemStack(EngineeringComponentContent.SUGAR_BINDER.get()), ItemStack.EMPTY, h.getLevel().registryAccess()) == null
                        && EngineeringComponentProcess.prepare(Mode.QUARTZ_GLASS, two, ItemStack.EMPTY,
                        ImpurityMaterials.create(EngineeringComponentMaterials.water(KG)), h.getLevel().registryAccess()) == null,
                "Unused binder and water cannot be consumed or disguised by a glass program");
        for (long tail = 1; tail <= 60; tail++) {
            var sampled = EngineeringComponentMaterials.ledger(MaterialCatalog.QUARTZ, 2120 * KG + tail);
            var packet = ImpurityMaterials.create(sampled);
            var before = TestStackData.save(packet);
            var charge = QuartzGlassProcess.prepare(packet);
            if (charge != null) h.assertTrue(charge.source().equals(sampled)
                            && charge.remainder().equals(sampled.partition(1620 * KG).remainder())
                            && charge.remainder().elementalComposition().plus(EngineeringComponentMaterials.COOLER)
                            .equals(sampled.elementalComposition()),
                    "Representable aliquots preserve the actual integer rounding remainder");
            h.assertTrue(TestStackData.save(packet).equals(before), "Charge preview changed its sampled source");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "quartz_glass_reload")
    public static void meltingPausesWithoutPowerAndReloadKeepsExactlyThePaidTicksAndTail(GameTestHelper h) {
        var machine = build(h);
        var feed = ImpurityMaterials.create(EngineeringComponentMaterials.ledger(MaterialCatalog.QUARTZ, 2120 * KG));
        load(h, machine, feed, 111 * 16);
        step(h, machine, 112);
        h.assertTrue(machine.progress() == 111 && machine.energyStorage().getEnergyStored() == 0
                        && ItemStack.matches(machine.items().getStackInSlot(0), feed),
                "No FE means no work and no early quartz consumption");
        var old = machine.items(); var power = machine.energyStorage();
        machine.loadCustomOnly(machine.saveWithFullMetadata(), h.getLevel().registryAccess());
        machine.processTick();
        h.assertTrue(!machine.quarantined() && machine.progress() == 111 && old.getStackInSlot(0).isEmpty()
                        && power.receiveEnergy(512, false) == 0, "Reload keeps progress and expires old item/FE leases");
        supply(h, machine, 209 * 16);
        step(h, machine, 210);
        h.assertTrue(machine.progress() == 0 && machine.energyStorage().getEnergyStored() == 0
                        && machine.items().getStackInSlot(0).isEmpty(), "Exactly 5120 FE completes one glass melt");
        machine.loadCustomOnly(machine.saveWithFullMetadata(), h.getLevel().registryAccess());
        h.assertTrue(!machine.quarantined(), "A completed glass blank and mineral remainder must both survive reload");
        var products = drain(machine);
        h.assertTrue(products.size() == 2 && products.get(0).is(EngineeringComponentContent.GLASS_BLANK.get())
                        && read(products.get(1)).equals(read(feed).partition(1620 * KG).remainder())
                        && read(products.get(1)).totalMicrograms() == 500 * KG
                        && sum(products).elementalComposition().equals(read(feed).elementalComposition()),
                "Reload cannot duplicate glass or reset the actual partitioned mineral remainder");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "quartz_glass_blocked")
    public static void blankAndRemainderNeedSpaceTogetherBeforeAnyWorkIsPaid(GameTestHelper h) {
        var machine = build(h);
        var feed = ImpurityMaterials.create(EngineeringComponentMaterials.ledger(MaterialCatalog.QUARTZ, 2120 * KG));
        load(h, machine, feed, 5120);
        var saved = machine.saveWithFullMetadata();
        for (int slot = 3; slot < 7; slot++) {
            var entry = TestStackData.save(new ItemStack(EngineeringComponentContent.BAKED_CARBON_ANODE.get(), 64));
            entry.putInt("Slot", slot);
            saved.getCompound(STATE).getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND).add(entry);
        }
        machine.loadCustomOnly(saved, h.getLevel().registryAccess());
        step(h, machine, 1);
        machine.items().extractItem(3, 64, false);
        step(h, machine, 1);
        h.assertTrue(machine.result() == ProcessingBatch.TickResult.OUTPUT_BLOCKED && machine.progress() == 0
                        && machine.energyStorage().getEnergyStored() == 5120 && ItemStack.matches(machine.items().getStackInSlot(0), feed),
                "Space for the blank alone must not lose the quartz tail or pay any work");
        machine.items().extractItem(4, 64, false);
        step(h, machine, 321);
        var products = drain(machine).stream().filter(stack -> !stack.is(EngineeringComponentContent.BAKED_CARBON_ANODE.get())).toList();
        h.assertTrue(machine.energyStorage().getEnergyStored() == 0 && products.size() == 2
                        && products.stream().anyMatch(stack -> stack.is(EngineeringComponentContent.GLASS_BLANK.get()))
                        && products.stream().anyMatch(stack -> read(stack).equals(read(feed).partition(1620 * KG).remainder()))
                        && sum(products).elementalComposition().equals(read(feed).elementalComposition()),
                "Once both products fit, one atomic commit preserves the entire source");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "quartz_glass_removal")
    public static void normalRemovalAndSurvivalPlacementResumeOnlyOnePaidGlassBatch(GameTestHelper h) {
        var machine = build(h);
        var feed = ImpurityMaterials.create(EngineeringComponentMaterials.ledger(MaterialCatalog.QUARTZ, 2120 * KG));
        load(h, machine, feed, 5120);
        step(h, machine, 37);
        int progress = machine.progress(), energy = machine.energyStorage().getEnergyStored();
        var items = machine.items(); var power = machine.energyStorage();
        var area = new AABB(machine.getBlockPos()).inflate(.9);
        h.getLevel().destroyBlock(machine.getBlockPos(), true);
        machine.recoverOnRemoval();
        var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        h.assertTrue(drops.size() == 1 && items.getStackInSlot(0).isEmpty()
                        && !items.insertItem(0, feed.copy(), false).isEmpty() && power.receiveEnergy(512, false) == 0,
                "Dismantling yields one saved body and no live input or FE handle");
        var body = drops.get(0).getItem().copy(); drops.get(0).discard();
        try (var players = new GameTestPlayers(h)) {
            var player = players.create(); var support = machine.getBlockPos().below();
            player.setPos(support.getCenter().add(0, 1, -2));
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, .5, 0), Direction.UP, support, false);
            h.assertTrue(!player.getAbilities().instabuild && ((BlockItem) body.getItem()).place(
                    new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body, hit)).consumesAction() && body.isEmpty(),
                    "Ordinary survival placement consumes the sole paid body");
        }
        ComponentWorkstationBlockEntity restored = TestStackData.getBlockEntity(h, POS);
        h.assertTrue(!restored.quarantined() && restored.mode() == Mode.QUARTZ_GLASS && restored.progress() == progress
                        && restored.energyStorage().getEnergyStored() == energy, "The new program resumes its saved paid progress");
        step(h, restored, 321 - progress);
        var products = drain(restored);
        h.assertTrue(restored.energyStorage().getEnergyStored() == 0 && products.size() == 2
                        && products.stream().anyMatch(stack -> stack.is(EngineeringComponentContent.GLASS_BLANK.get()))
                        && products.stream().anyMatch(stack -> read(stack).equals(read(feed).partition(1620 * KG).remainder()))
                        && sum(products).elementalComposition().equals(read(feed).elementalComposition()),
                "The restored body completes exactly once without replacement FE");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "quartz_glass_metering")
    public static void realScaleAccumulatesTwoNaturalQuartzBatchesAndReturnsTheActualTail(GameTestHelper h) {
        h.setBlock(POS, MaterialBlocks.PROCESS_SCALE.get());
        h.setBlock(POS.above(), MaterialBlocks.PORTIONING_UNIT.get());
        ProcessScaleEntity scale = TestStackData.getBlockEntity(h, POS);
        var gravel = NaturalFeedstockProcessing.feedstocks().stream()
                .filter(source -> source.item().getPath().equals("gravel")).findFirst().orElseThrow();
        var quartz = gravel.contents().amountsMicrograms().entrySet().stream()
                .filter(entry -> entry.getKey().identity().equals(MaterialCatalog.QUARTZ)).findFirst().orElseThrow();
        var packet = ImpurityMaterials.create(MaterialLedger.of(quartz.getKey(), quartz.getValue()));
        try (var players = new GameTestPlayers(h)) {
            var player = players.create(); player.setPos(scale.getBlockPos().getCenter().add(0, 0, 2));
            for (int index = 0; index < MeteringProgram.GLASS_QUARTZ.ordinal(); index++) scale.select(player);
            h.assertTrue(scale.items(null).insertItem(0, packet.copy(), false).isEmpty() && scale.signal() == 3,
                    "One natural 1500 kg quartz lot remains short of a glass charge");
            var before = scale.saveWithFullMetadata();
            h.assertTrue(scale.items(null).insertItem(0, packet.copy(), true).isEmpty()
                            && before.equals(scale.saveWithFullMetadata())
                            && scale.items(null).insertItem(0, packet.copy(), false).isEmpty() && scale.signal() == 15,
                    "Actual scale accumulation accepts the second lot; simulation cannot change it");
            var combined = read(scale.items(null).getStackInSlot(0));
            var old = scale.items(null);
            scale.loadCustomOnly(scale.saveWithFullMetadata(), h.getLevel().registryAccess());
            h.assertTrue(old.getStackInSlot(0).isEmpty() && scale.signal() == 15,
                    "Accumulated glass quartz survives reload and expires the prior scale lease");
            scale.interact(player, ItemStack.EMPTY);
            var dose = scale.items(Direction.DOWN).extractItem(1, 1, false);
            h.assertTrue(read(dose).totalMicrograms() == 1620 * KG
                            && read(dose).equals(combined.partition(1620 * KG).portion()),
                    "One actual hand action produces the exact glass charge through the bottom port");
            player.setShiftKeyDown(true); scale.interact(player, ItemStack.EMPTY); player.setShiftKeyDown(false);
            ItemStack tail = ItemStack.EMPTY;
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                var stack = player.getInventory().getItem(slot);
                if (!stack.isEmpty() && ImpurityMaterials.contents(stack).isPresent()
                        && read(stack).equals(combined.partition(1620 * KG).remainder())) {
                    tail = player.getInventory().removeItem(slot, 1); break;
                }
            }
            h.assertTrue(!tail.isEmpty() && read(tail).totalMicrograms() == 1380 * KG
                            && scale.items(null).getStackInSlot(0).isEmpty(),
                    "Normal sneak-unload returns the sole actual 1380 kg tail to the player");
            BlockPos factoryPos = POS.east(2);
            h.setBlock(factoryPos, EngineeringComponentContent.COMPONENT_WORKSTATION.get());
            ComponentWorkstationBlockEntity factory = TestStackData.getBlockEntity(h, factoryPos);
            load(h, factory, dose, 5120); step(h, factory, 321);
            var products = drain(factory);
            h.assertTrue(products.size() == 1 && products.get(0).is(EngineeringComponentContent.GLASS_BLANK.get())
                            && sum(products).plus(read(tail)).elementalComposition().equals(combined.elementalComposition())
                            && factory.energyStorage().getEnergyStored() == 0,
                    "The real metered dose feeds the real melting program without inventing a merge recipe or losing its tail");
        }
        h.succeed();
    }

    static Recovery recoverQuartz(GameTestHelper h) {
        var crusher = JawCrusherModuleGameTests.buildCrusher(h, new BlockPos(3, 8, 6), Direction.SOUTH);
        var ore = new ItemStack(GeologyContent.QUARTZ_ORE_ITEM.get());
        h.assertTrue(crusher.automationInventory().insertItem(0, ore.copy(), false).isEmpty(), "Actual quartz ore enters the crusher");
        crusher.applyExternalWorkBudget(48); crusher.applyExternalWorkBudget(1);
        var retained = new ArrayList<ItemStack>();
        ItemStack quartz = ItemStack.EMPTY;
        for (int slot = 1; slot < crusher.automationInventory().getSlots(); slot++) {
            var output = crusher.automationInventory().extractItem(slot, 64, false);
            if (output.isEmpty()) continue;
            if (QuartzGlassProcess.quartz(read(output))) quartz = output;
            else retained.add(output);
        }
        h.assertTrue(!quartz.isEmpty() && read(quartz).totalMicrograms() == 2120 * KG
                        && sum(retained).plus(read(quartz)).elementalComposition().equals(read(ore).elementalComposition()),
                "Actual crushing recovers quartz and all 530 kg of calcite gangue");
        return new Recovery(quartz, read(ore), retained);
    }

    record Recovery(ItemStack quartz, MaterialLedger source, List<ItemStack> retained) { }

    private static ComponentWorkstationBlockEntity build(GameTestHelper h) {
        h.setBlock(POS.below(), Blocks.STONE); h.setBlock(POS, EngineeringComponentContent.COMPONENT_WORKSTATION.get());
        return TestStackData.getBlockEntity(h, POS);
    }

    private static void load(GameTestHelper h, ComponentWorkstationBlockEntity machine, ItemStack feed, int fe) {
        var before = machine.saveWithFullMetadata();
        h.assertTrue(machine.selectMode(Mode.QUARTZ_GLASS), "Idle station selects glass melting");
        before = machine.saveWithFullMetadata();
        h.assertTrue(machine.items().insertItem(0, feed.copy(), true).isEmpty() && before.equals(machine.saveWithFullMetadata())
                        && machine.items().insertItem(0, feed.copy(), false).isEmpty(), "Simulation is inert; exact quartz is accepted");
        supply(h, machine, fe);
    }

    private static void supply(GameTestHelper h, ComponentWorkstationBlockEntity machine, int fe) {
        int start = machine.energyStorage().getEnergyStored();
        h.assertTrue(machine.energyStorage().receiveEnergy(fe, true) == Math.min(fe, 512)
                        && machine.energyStorage().getEnergyStored() == start, "Simulated FE is inert");
        for (int left = fe; left > 0;) {
            int received = machine.energyStorage().receiveEnergy(left, false);
            h.assertTrue(received > 0 && received <= 512, "Bounded FE reception"); left -= received;
        }
    }

    private static void step(GameTestHelper h, ComponentWorkstationBlockEntity machine, int ticks) {
        for (int tick = 0; tick < ticks; tick++) {
            WetElectrolysisSurvivalGameTests.advance(h); machine.processTick();
            int progress = machine.progress(), energy = machine.energyStorage().getEnergyStored();
            machine.processTick();
            h.assertTrue(machine.progress() == progress && machine.energyStorage().getEnergyStored() == energy,
                    "A second call in one world tick cannot pay or commit again");
        }
    }

    private static List<ItemStack> drain(ComponentWorkstationBlockEntity machine) {
        var products = new ArrayList<ItemStack>();
        for (int slot = 3; slot < 7; slot++) {
            var stack = machine.items().extractItem(slot, 64, false); if (!stack.isEmpty()) products.add(stack);
        }
        return products;
    }
    private static MaterialLedger read(ItemStack stack) { return EngineeringComponentProcess.read(stack); }
    private static MaterialLedger sum(List<ItemStack> stacks) {
        return stacks.stream().map(QuartzGlassGameTests::read).reduce(MaterialLedger.EMPTY, MaterialLedger::plus);
    }
}
