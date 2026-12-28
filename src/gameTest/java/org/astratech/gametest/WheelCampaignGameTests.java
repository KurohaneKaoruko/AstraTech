package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.steel.SteelRetortBlockEntity;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** Actual dual watercourses, two generators, buffer, loaded retort, and survival access via the top hood. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class WheelCampaignGameTests {
    private WheelCampaignGameTests() { }

    @GameTest(template = "empty", batch = "water_steel_campaign", timeoutTicks = 2110)
    public static void sevenOreCampaignRestartsOnTwentyFourNaturalWatercourses(GameTestHelper h) {
        new Campaign(h).start(2020);
    }

    private static final class Campaign extends WheelLineGameTests.Run {
        final BlockPos center = new BlockPos(3, 24, 3);
        final BlockPos hood = center.south(2).above();
        final ItemStack ore = new ItemStack(SteelContent.HEMATITE_ORE_ITEM.get(), 7);
        final ItemStack charcoal = new ItemStack(Items.CHARCOAL, 7);
        final MaterialLedger inputs = read(ore).plus(read(charcoal));
        WheelLineGameTests.Row a, b;
        NativePowerBlockEntity buffer;
        SteelRetortBlockEntity furnace;
        int previous, paid, stalls, commits, fullRate, completedAt;

        Campaign(GameTestHelper h) { super(h); }

        @Override void build() {
            a = deck.row(center, Direction.EAST, 12, false);
            b = deck.row(center, Direction.WEST, 12, false);
            furnace = deck.retort(center.south());
        }

        private void use(ServerPlayer player, ItemStack held) {
            var world = h.absolutePos(hood);
            var hit = new BlockHitResult(Vec3.atCenterOf(world).add(0, 0.5, 0), Direction.UP, world, false);
            player.setItemInHand(InteractionHand.MAIN_HAND, held);
            h.assertTrue(h.getBlockState(center).is(NativePowerContent.POWER_BUFFER.get())
                            && player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                            .consumesAction(), "Use the actual top hatch while the only controller face is occupied by power");
        }

        private ServerPlayer operator(GameTestPlayers actors) {
            var actor = actors.create();
            var roof = h.absolutePos(hood.north());
            actor.teleportTo(h.getLevel(), roof.getX() + .5, roof.getY() + 1.0, roof.getZ() + .5, 0, 60);
            return actor;
        }

        private void startCold() {
            a.checkFlow(true);
            b.checkFlow(true);
            buffer = deck.buffer(center, Direction.SOUTH);
            var previousItems = furnace.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.NORTH).orElseThrow(IllegalStateException::new);
            var previousEnergy = furnace.getCapability(ForgeCapabilities.ENERGY, Direction.NORTH).orElseThrow(IllegalStateException::new);
            try (var actors = new GameTestPlayers(h)) {
                var actor = operator(actors);
                var string = new ItemStack(Items.STRING);
                use(actor, string);
                h.assertTrue(furnace.campaignMode() && string.getCount() == 1 && !previousEnergy.canReceive()
                                && !previousItems.isItemValid(0, ore), "Switch the empty retort before loading and revoke prior ports");
                actor.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                actor.setItemInHand(InteractionHand.OFF_HAND, string);
                use(actor, ore);
                use(actor, charcoal);
                h.assertTrue(ore.isEmpty() && charcoal.isEmpty() && actor.getOffhandItem().is(Items.STRING)
                                && furnace.items().getStackInSlot(0).getCount() == 7 && furnace.items().getStackInSlot(1).getCount() == 7
                                && furnace.energyStorage().getEnergyStored() == 0 && buffer.storedEnergy() == 0,
                        "Two genuine survival deposits and no initial power reserve");
            }
        }

        private void reloadAtOutage() {
            h.assertTrue(previous == 450 && paid == 450 && furnace.energyStorage().getEnergyStored() == 0
                            && buffer.storedEnergy() == 0 && a.residual() + b.residual() == 0,
                    "The 400 generating ticks fully paid 450 heating ticks before the interruption");
            var old = furnace;
            var oldPower = old.energyStorage();
            var oldItems = old.items();
            var tag = old.saveWithFullMetadata();
            h.assertTrue(tag.getCompound("SteelState").getInt("CampaignPaidFE") == 28_800,
                    "Real saving preserves the 28,800 FE receipt");
            var replacement = BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), tag);
            h.assertTrue(replacement instanceof SteelRetortBlockEntity, "Decode the registered retort");
            h.getLevel().removeBlockEntity(old.getBlockPos());
            h.getLevel().setBlockEntity(replacement);
            furnace = (SteelRetortBlockEntity) replacement;
            h.assertTrue(!furnace.quarantined() && furnace.campaignMode() && furnace.progress() == 450 && furnace.inspection().formed()
                            && !oldPower.canReceive() && oldPower.receiveEnergy(64, false) == 0 && oldItems.getStackInSlot(0).isEmpty(),
                    "Exactly one attached paid campaign survives the shutdown");
        }

        @Override void sample() {
            int turns = a.sample(tick) + b.sample(tick);
            if (tick <= 65 || tick > 465 && tick <= 580) h.assertTrue(turns == 0, "No unloaded or shut-in charge");
            if (tick == 65) startCold();
            if (tick == 465) {
                h.assertTrue((a.turns + b.turns) * 12 == 28_800, "Exactly 400 ticks of two 36 FE/t wheel lines");
                a.gate(true);
                b.gate(true);
            }
            if (tick == 550) reloadAtOutage();
            if (tick == 580) {
                a.checkFlow(false);
                b.checkFlow(false);
                h.assertTrue(paid == 450 && stalls >= 36, "Progress cannot decay or advance when power is absent");
                a.gate(false);
                b.gate(false);
            }
            if (tick >= 70 && tick <= 465 || tick >= 638) {
                h.assertTrue(turns == 6 && a.generator.recentOutputFE() == 36 && b.generator.recentOutputFE() == 36,
                        "Both actual generators must supply full steady demand at " + tick);
                fullRate++;
            }
            int progress = furnace.progress();
            if (furnace.result() == MaterialProcessRuntime.Result.COMPLETED) {
                commits++;
                completedAt = tick;
                h.assertTrue(commits == 1 && previous == 1800 && progress == 0 && paid == 1800,
                        "Only one fully paid campaign may commit");
            } else {
                int step = progress - previous;
                h.assertTrue(step == 0 || step == 1, "Never erase paid work or run two steps at once");
                paid += step;
                if (progress > 0 && furnace.result() == MaterialProcessRuntime.Result.NEEDS_HEAT) stalls++;
            }
            previous = progress;
            int recoverable = (buffer == null ? 0 : buffer.storedEnergy()) + a.residual() + b.residual()
                    + furnace.energyStorage().getEnergyStored();
            h.assertTrue((a.turns + b.turns) * 12 == paid * 64 + recoverable,
                    "Every accepted FE is heat, stored shaft work or retained electrical energy at " + tick);
        }

        private MaterialLedger silicaFrom(MaterialIdentity source, long perCharge) {
            var feed = inputs.amountsMicrograms().entrySet().stream()
                    .filter(e -> e.getKey().identity().equals(source)).findFirst().orElseThrow();
            var lot = feed.getKey();
            h.assertTrue(feed.getValue() == 7 * lot.basisMicrograms(), "Require seven original lots of " + source.key());
            var silica = lot.constituents().amountsMicrograms().entrySet().stream()
                    .filter(e -> e.getKey().identity().equals(MaterialCatalog.QUARTZ)).findFirst().orElseThrow();
            h.assertTrue(silica.getValue() == perCharge, "Unexpected silica mass in " + source.key());
            return MaterialLedger.of(silica.getKey(), perCharge);
        }

        private List<MaterialLedger> expected() {
            // Ore gangue has a rounded elemental lot. Fuel ash is independently representable.
            var silica = silicaFrom(SteelMaterials.IRON_ORE, 1_508_000_000_000L)
                    .plus(silicaFrom(MaterialCatalog.CHARCOAL_MIX, 30_000_000_000L));
            var pooled = MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.QUARTZ), 1_538_000_000_000L);
            h.assertTrue(silica.amountsMicrograms().size() == 2 && !silica.equals(pooled)
                            && silica.elementalComposition().equals(pooled.elementalComposition()),
                    "Pooling gangue and ash would lose source lots even when elemental accounting balances");
            var gangue = MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.IRON_OXIDE), 662_000_000_000L)
                    .plus(silica);
            var outputs = new ArrayList<>(List.of(MaterialLedger.of(SteelMaterials.steelLot(), 1_136_000_000_000L),
                    MaterialLedger.of(MaterialLot.fixed(SiliconContent.CARBON_MONOXIDE), 5_880_000_000_000L),
                    MaterialLedger.of(MaterialLot.mixture(SteelMaterials.IRON_TAILINGS, gangue), 15_400_000_000_000L),
                    MaterialLedger.of(SteelMaterials.steelLot(), 4_475_806_000L),
                    MaterialLedger.of(SteelMaterials.reducedIronLot(), 448L),
                    MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement("carbon")), 62_774_193_552L)));
            for (int i = 0; i < 6; i++) outputs.add(MaterialLedger.of(SteelMaterials.steelLot(),
                    17_750_000_000L * (i == 5 ? 61 : 64)));
            return List.copyOf(outputs);
        }

        private void collect() {
            var outputs = expected();
            var pending = new ArrayList<>(outputs);
            for (int i = 0; i < outputs.size(); i++) {
                var item = furnace.items().getStackInSlot(i + 2);
                h.assertTrue(!item.isEmpty(), "Missing output in slot " + (i + 2));
                var actual = read(item);
                var expected = outputs.get(i);
                h.assertTrue(actual.equals(expected), "Check the exact output lot in slot " + (i + 2)
                        + ": expected " + expected + ", received " + actual);
            }
            try (var actors = new GameTestPlayers(h)) {
                var actor = operator(actors);
                use(actor, ItemStack.EMPTY);
                int ingots = 0;
                var all = MaterialLedger.EMPTY;
                for (var stack : actor.getInventory().items) {
                    if (stack.isEmpty()) continue;
                    if (stack.is(SteelContent.STEEL_INGOT.get())) ingots += stack.getCount();
                    else if (!ImpurityMaterials.isImpurity(stack.getItem())) continue;
                    var actual = read(stack);
                    h.assertTrue(pending.remove(actual), "No duplicated, altered or merged product in the operator inventory");
                    all = all.plus(actual);
                }
                h.assertTrue(ingots == 445 && pending.isEmpty() && all.totalMicrograms() == inputs.totalMicrograms()
                                && all.elementalComposition().equals(inputs.elementalComposition()),
                        "445 calibrated ingots and the five distinct lots reach a survival operator via a single hatch withdrawal");
            }
            for (int i = 0; i < SteelRetortBlockEntity.SLOTS; i++) h.assertTrue(furnace.items().getStackInSlot(i).isEmpty(), "Drain every campaign slot");
        }

        @Override void finish() {
            a.checkFlow(true);
            b.checkFlow(true);
            h.assertTrue(commits == 1 && paid == 1800 && previous == 0 && stalls >= 36 && fullRate == 1779,
                    "The dual row sustains 64 FE steps after an actual interruption");
            collect();
            int generated = (a.turns + b.turns) * 12;
            System.out.println("WHEEL_CAMPAIGN_PASS ticks=" + tick + " wheels=24 peak=72 full_ticks=" + fullRate
                    + " outage=" + stalls + " restored_paid=450 complete=" + completedAt + " heat_FE=" + paid * 64
                    + " emitted_FE=" + generated + " reserve_FE=" + (generated - paid * 64)
                    + " ingots=445 packets=5 ug=" + inputs.totalMicrograms());
        }
    }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
}
