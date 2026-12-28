package org.astratech.content.orbital;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.precision.OpticsProcess;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialStackData;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialBlocks;

/** Tests keep synthetic launch records isolated from the actual world ledger. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class OrbitalLedgerGameTests {
    private static final String KEY = OrbitalLedger.DATA_NAME;
    private OrbitalLedgerGameTests() { }

    @GameTest(template = "empty", batch = "orbital_ledger")
    public static void launchOrderIsIdempotentAndRetainsEachActualMirrorLot(GameTestHelper h) {
        var l = new OrbitalLedger();
        var empty = l.save(new CompoundTag());
        var payload = measuredSatellite();
        var specimen = OrbitalFabrication.exampleSatellite();
        var original = payload.save(new CompoundTag()).copy();
        h.assertTrue(l.stage() == OrbitalLedger.Stage.NONE && l.count() == 0 && !l.quarantined()
                        && !original.equals(specimen.save(new CompoundTag()))
                        && OrbitalFabrication.requireSatellite(payload).equals(OrbitalFabrication.requireSatellite(specimen)),
                "Fixture must preserve two different water histories with identical total composition");
        var order = new UUID(701, 1);
        h.assertTrue(!l.deploy(null, payload, false) && !l.deploy(order, new ItemStack(OrbitalContent.COLLECTOR_SATELLITE.get()), false)
                        && !l.deploy(order, payload.copyWithCount(2), false) && l.deploy(order, payload, true)
                        && !l.isDirty() && empty.equals(l.save(new CompoundTag())), "A dry run or invalid flight recorded a satellite");
        h.assertTrue(l.deploy(order, payload, false) && l.isDirty() && l.contains(order) && l.matches(order, payload)
                        && !l.matches(order, specimen) && !l.deploy(order, payload, true) && !l.deploy(order, specimen, false)
                        && l.count() == 1 && l.stage() == OrbitalLedger.Stage.SINGLE && original.equals(payload.save(new CompoundTag())),
                "An order accepted a duplicate, mixed up equal-mass lots or consumed the caller's stack");
        MaterialStackData.setCustomData(payload, null);
        MaterialStackData.setCustomData(l.satellite(order), null);
        h.assertTrue(original.equals(l.satellite(order).save(new CompoundTag())), "Launch data leaked a mutable stack");
        for (int i = 2; i <= 33; i++) {
            var next = new UUID(701, i);
            var expected = i < 8 ? OrbitalLedger.Stage.ARRAY : i < 32 ? OrbitalLedger.Stage.RING : OrbitalLedger.Stage.SWARM;
            h.assertTrue(l.deploy(next, specimen, false) && l.stage() == expected && l.count() == i,
                    "Wrong constellation milestone at flight " + i);
        }
        var encoded = l.save(new CompoundTag());
        h.assertTrue(encoded.getList("Payloads", Tag.TAG_COMPOUND).size() == 2
                        && encoded.getList("Flights", Tag.TAG_COMPOUND).size() == 33, "Different lots merged or repeated structures were duplicated");
        var after = OrbitalLedger.load(encoded);
        h.assertTrue(!after.quarantined() && !after.isDirty() && after.stage() == OrbitalLedger.Stage.SWARM
                        && encoded.equals(after.save(new CompoundTag())) && after.matches(order, ItemStack.of(original.copy()))
                        && !after.deploy(order, specimen, false) && after.matches(new UUID(701, 33), specimen),
                "Saving lost the deployment order, full measured payload or stage");
        encoded.getList("Payloads", Tag.TAG_COMPOUND).getCompound(0).remove("tag");
        h.assertTrue(original.equals(after.satellite(order).save(new CompoundTag())), "Saved payloads alias the input tag");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_ledger")
    public static void unknownOrContradictoryDataIsQuarantinedWithoutDroppingCargo(GameTestHelper h) {
        var l = new OrbitalLedger();
        var payload = OrbitalFabrication.exampleSatellite();
        h.assertTrue(l.deploy(new UUID(202, 1), payload, false) && l.deploy(new UUID(202, 2), payload, false),
                "Could not prepare two independent launch records");
        CompoundTag good = l.save(new CompoundTag());
        for (String field : List.of("Power", "Payloads", "Flights", "Version", "Count")) {
            var raw = good.copy();
            raw.remove(field);
            rejected(h, raw, payload);
        }
        var duplicate = good.copy();
        duplicate.getList("Flights", Tag.TAG_COMPOUND).getCompound(1).putUUID("Order", new UUID(202, 1));
        rejected(h, duplicate, payload);
        var missing = good.copy();
        missing.getList("Flights", Tag.TAG_COMPOUND).getCompound(0).putInt("Payload", 1);
        rejected(h, missing, payload);
        var badBody = good.copy();
        badBody.getList("Payloads", Tag.TAG_COMPOUND).getCompound(0).getCompound("tag").putString("Extra", "keep");
        rejected(h, badBody, payload);
        var unexpected = good.copy();
        unexpected.putLong("ReservedByLaterVersion", 1234L);
        rejected(h, unexpected, payload);
        var power = new OrbitalPower();
        power.receive(32, 2, 64, 45, 97, false);
        var charged = good.copy();
        charged.put("Power", power.save());
        h.assertTrue(charged.equals(OrbitalLedger.load(charged).save(new CompoundTag()))
                        && !OrbitalLedger.load(charged).quarantined(), "A valid energy account did not survive saving");
        charged.getCompound("Power").putInt("Delivered", 98);
        rejected(h, charged, payload);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_ledger")
    public static void oneTickLocksFleetWeatherUsageAndActualDisconnection(GameTestHelper h) {
        h.assertTrue(OrbitalPower.rate(0, false, false) == 64 && OrbitalPower.rate(11_999, true, false) == 32
                        && OrbitalPower.rate(12_000, false, false) == 16 && OrbitalPower.rate(23_999, true, false) == 8
                        && OrbitalPower.rate(18_000, true, true) == 4 && OrbitalPower.rate(24_000, true, true) == 16,
                "Daylight, eclipse or weather attenuation changed");
        var p = new OrbitalPower();
        var pristine = p.save();
        h.assertTrue(p.receive(99, 0, 64, 8, 100, false) == 0 && p.receive(99, 8, 64, 8, -1, false) == 0
                        && p.receive(99, 8, 64, 8, Integer.MAX_VALUE, true) == 256 && pristine.equals(p.save()),
                "Simulation registered demand or locked a future weather sample");
        h.assertTrue(p.receive(99, 2, 4, 1, 3, false) == 3 && p.capacity(99, 8, 64) == 8
                        && p.receive(99, 8, 64, 2, 100, false) == 5 && p.delivered(99) == 8 && p.disconnect(1),
                "Mid-tick launch or daylight change refilled a dark storm budget");
        p = OrbitalPower.load(p.save(), 8);
        h.assertTrue(p.receive(99, 8, 64, 1, 100, false) == 0 && p.receive(98, 8, 64, 1, 100, false) == 0
                        && p.receive(100, 8, 64, 1, 200, false) == 200 && p.disconnect(1)
                        && p.receive(100, 8, 64, 1, 200, false) == 56 && p.receive(100, 8, 64, 2, 999, false) == 256
                        && p.delivered(100) == 512, "Reconnecting, reloading or reversing time duplicated FE");
        h.assertTrue(p.receive(1000, 1, 16, 3, 999, false) == 16 && p.delivered(1000) == 16,
                "Unloaded time accumulated free power or retained stale demand");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_ledger")
    public static void depletedNetworkRotatesScarcePowerAndSharesLowDemand(GameTestHelper h) {
        int n = 13;
        int[] delivered = new int[n];
        var p = new OrbitalPower();
        for (int tick = 0; tick <= n; tick++) {
            for (int j = 0; j < n; j++) {
                int id = tick % 2 == 0 ? j : n - j - 1;
                int expected = p.receive(tick, 1, 4, id, 256, true);
                var grant = p.receive(tick, 1, 4, id, 256, false);
                h.assertTrue(expected == grant && p.receive(tick, 1, 4, id, 256, false) == 0, "Preview disagreed with bounded draw");
                if (tick > 0) delivered[id] += grant;
                if (j == 4) p = OrbitalPower.load(p.save(), 1);
            }
            h.assertTrue(p.delivered(tick) == 4, "A storm network created or lost total throughput");
        }
        for (int grant : delivered) h.assertTrue(grant == 4, "A continuously requesting antenna starved");
        h.assertTrue(p.receive(50, 1, 64, 10, 1, false) == 1 && p.receive(50, 1, 64, 11, 90, false) == 63
                        && p.receive(51, 1, 64, 11, 90, false) == 63 && p.receive(51, 1, 64, 10, 1, false) == 1
                        && p.receive(52, 1, 64, 11, 90, false) == 63 && p.disconnect(10)
                        && p.receive(52, 1, 64, 11, 90, false) == 1, "Small loads or disconnected antennas held unused shares");
        System.out.println("ORBITAL_SHARE_PASS receivers=13 ticks=13 storm_FE=52 each_FE=4 cap_FE=256");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_ledger")
    public static void realAntennaChecksSkyWorldAndStaleLedgerReferences(GameTestHelper h) {
        var level = h.getLevel();
        var storage = level.getDataStorage();
        var original = OrbitalLedger.get(level);
        var site = new BlockPos(2, 2, 2);
        var pos = h.absolutePos(site);
        var payload = measuredSatellite();
        try {
            storage.set(KEY, new OrbitalLedger());
            var active = OrbitalLedger.get(level);
            h.assertTrue(OrbitalLedger.supported(level) && active.capacity(level) == 0
                            && active.deploy(new UUID(17, 13), payload, false), "Overworld service unavailable");
            h.setBlock(site.below(), Blocks.STONE);
            h.setBlock(site, OrbitalContent.RECTENNA.get());
            h.assertTrue(active.receive(level, pos, 256, false) == 0 && active.delivered(level) == 0,
                    "A missing steel base should never draw from the network");
            h.setBlock(site.below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            h.assertTrue(OrbitalLedger.openSky(level, pos) && level.getBlockEntity(pos) != null,
                    "Expected a loaded, uncovered receiver in the fixture");
            int expected = OrbitalPower.rate(level.getDayTime(), level.isRaining(), level.isThundering());
            var start = active.save(new CompoundTag());
            h.assertTrue(active.capacity(level) == expected && active.receive(level, pos, 256, true) == expected
                            && start.equals(active.save(new CompoundTag())), "An ordinary antenna preview spent FE");
            h.setBlock(site.above(2), Blocks.GLASS);
            h.assertTrue(!OrbitalLedger.openSky(level, pos) && active.receive(level, pos, 256, false) == 0,
                    "A glass roof passed the antenna signal");
            h.setBlock(site.above(2), Blocks.AIR);
            h.assertTrue(active.receive(level, pos, 2, false) == 2 && active.delivered(level) == 2,
                    "An unroofed receiver failed to resume");
            storage.set(KEY, OrbitalLedger.load(active.save(new CompoundTag())));
            var restored = OrbitalLedger.get(level);
            h.assertTrue(active.receive(level, pos, 256, false) == 0 && !active.deploy(new UUID(17, 14), payload, false)
                            && restored.receive(level, pos, 256, false) == expected - 2 && restored.delivered(level) == expected,
                    "A stale saved-data reference or reloaded tick supplied extra power");
            var nether = level.getServer().getLevel(Level.NETHER);
            h.assertTrue(!OrbitalLedger.supported(nether) && !OrbitalLedger.openSky(nether, pos)
                            && restored.receive(nether, pos, 256, false) == 0 && restored.capacity(nether) == 0
                            && !OrbitalLedger.get(nether).deploy(new UUID(17, 15), payload, false),
                    "A matching coordinate in another dimension reached the Overworld service");
            h.setBlock(site, Blocks.AIR);
            h.assertTrue(restored.receive(level, pos, 256, true) == 0 && restored.delivered(level) == expected,
                    "An absent receiver accessed stored power");
        } finally {
            storage.set(KEY, original);
        }
        h.assertTrue(OrbitalLedger.get(level) == original, "World ledger was not restored");
        h.succeed();
    }

    private static ItemStack measuredSatellite() {
        var spring = NaturalWaterProfiles.sampleVariant(0, 1000).planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING);
        var steel = SteelForgingProcess.prepare(new ItemStack(SteelContent.STEEL_INGOT.get())).products().get(0);
        var mirror = OrbitalFabrication.prepare(List.of(new ItemStack(EngineeringComponentContent.GLASS_BLANK.get()),
                StandardMaterials.kilogram(MaterialDefinitions.pureElement("silver")),
                StandardMaterials.kilogram(MaterialDefinitions.pureElement("titanium")),
                ImpurityMaterials.create(spring.pureWater()), steel, ItemStack.EMPTY)).outputs().get(0);
        return OrbitalFabrication.prepare(List.of(mirror, OpticsProcess.exampleArray(),
                new ItemStack(LowPressureSteamEngineContent.ENGINE_ITEM.get()),
                new ItemStack(NativePowerContent.MECHANICAL_GENERATOR.get().asItem()),
                new ItemStack(EngineeringItems.GOLD_WIRE.get()), new ItemStack(EngineeringItems.COPPER_WIRE.get())))
                .outputs().get(0);
    }

    private static void rejected(GameTestHelper h, CompoundTag raw, ItemStack payload) {
        var before = raw.copy();
        var l = OrbitalLedger.load(raw);
        h.assertTrue(l.quarantined() && l.count() == 0 && !l.deploy(new UUID(202, 3), payload, true)
                        && !l.deploy(new UUID(202, 3), payload, false) && l.capacity(h.getLevel()) == 0
                        && before.equals(l.save(new CompoundTag())) && before.equals(raw),
                "Malformed orbital state was interpreted or its opaque contents were lost");
    }
}
