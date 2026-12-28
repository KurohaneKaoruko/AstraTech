package org.astratech.content.orbital;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialBlocks;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class OrbitalMenuGameTests {
    private static final String BATCH = "orbital_dispatch_menu";
    private static final BlockPos SITE = new BlockPos(2, 2, 2);
    private OrbitalMenuGameTests() { }

    @GameTest(template = "empty", batch = BATCH)
    public static void dispatchRequiresLiveFlightAndReturnsTheActualMirrorOnce(GameTestHelper h) {
        isolated(h, (station, ledger, players) -> {
            var owner = player(players, station);
            var second = player(players, station);
            var bag = owner.getInventory();
            ItemStack dish = measuredDish();
            bag.setItem(3, new ItemStack(OrbitalContent.COLLECTOR_DISH.get()));
            bag.setItem(15, dish.copy());
            var menu = open(h, owner, station);
            h.assertTrue(menu.available() && !menu.canMount() && menu.free() == 0 && menu.fleet() == 0
                    && menu.state() == RectennaEntity.Guidance.UNASSIGNED && !menu.clickMenuButton(owner, menu.buttonId(3)),
                    "A ground instrument cannot manufacture a satellite");
            h.assertTrue(ledger.deploy(new UUID(925, 3), OrbitalFabrication.exampleSatellite(), false), "Missing fixture flight");
            menu.broadcastChanges();
            int first = menu.buttonId(1);
            h.assertTrue(menu.canMount() && menu.day() == 64 && menu.night() == 16 && menu.free() == 1
                    && menu.clickMenuButton(owner, first) && menu.selected() == 1 && !menu.clickMenuButton(owner, first),
                    "Current orbital stock or inclined selector did not synchronize");
            int fit = menu.buttonId(OrbitalMenu.FIT + 1);
            h.assertTrue(!menu.clickMenuButton(owner, -1) && !menu.clickMenuButton(owner, 80)
                    && !menu.clickMenuButton(owner, menu.buttonId(OrbitalMenu.FIT + 2))
                    && !menu.clickMenuButton(second, fit) && !menu.stillValid(second), "Wrong player, plane or command accepted");
            menu.setCarried(new ItemStack(Items.FLINT));
            menu.clicked(-999, 0, ClickType.PICKUP, owner);
            h.assertTrue(!menu.clickMenuButton(owner, fit) && menu.getCarried().is(Items.FLINT)
                    && menu.quickMoveStack(owner, 15).isEmpty(), "Cursor or quick move transferred through the chart");
            menu.setCarried(ItemStack.EMPTY);
            bag.setItem(8, bag.removeItemNoUpdate(15));
            h.assertTrue(!menu.clickMenuButton(owner, fit) && same(bag.getItem(8), dish) && !station.instrumentFitted(),
                    "A moved inventory slot was consumed by an old click");
            menu.broadcastChanges();
            h.setBlock(SITE.east(), Blocks.REDSTONE_BLOCK);
            h.assertTrue(!menu.clickMenuButton(owner, fit) && ledger.swarm().pending() == 0, "Late redstone stop admitted an order");
            menu.broadcastChanges();
            h.assertTrue(menu.state() == RectennaEntity.Guidance.PAUSED && !menu.canMount(), "Stop not visible on panel");
            h.setBlock(SITE.east(), Blocks.AIR);
            menu.broadcastChanges();
            var other = open(h, second, station);
            int stale = other.buttonId(2);
            h.assertTrue(menu.clickMenuButton(owner, fit) && !menu.clickMenuButton(owner, fit)
                    && !other.clickMenuButton(second, stale) && !menu.clickMenuButton(owner, menu.buttonId(2))
                    && menu.mounted() && !menu.available() && !menu.canMount() && menu.selected() == 1
                    && menu.fleet() == 1 && menu.free() == 0 && menu.pending(1) == 0 && menu.steps() == 0 && menu.paid() == 0
                    && bag.getItem(8).isEmpty() && !bag.getItem(3).hasTag() && bag.getItem(3).getCount() == 1
                    && same(station.trackingMirror(), dish) && ledger.swarm().pending() == 1, "Mount was not atomic");
            int remove = menu.buttonId(OrbitalMenu.REMOVE + 1);
            h.assertTrue(menu.clickMenuButton(owner, remove) && !menu.clickMenuButton(owner, remove) && !menu.mounted()
                    && menu.pending(1) == 0 && menu.canMount() && menu.free() == 0 && dishCount(owner, dish) == 1
                    && ledger.swarm().pending() == 1, "Returned instrument lost the pending order or duplicated a lot");
            h.assertTrue(menu.clickMenuButton(owner, menu.buttonId(OrbitalMenu.FIT + 1)) && dishCount(owner, dish) == 0
                    && ledger.swarm().pending() == 1, "Resume created another reservation");
            for (int i = 0; i < 36; ++i) if (bag.getItem(i).isEmpty()) bag.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
            remove = menu.buttonId(OrbitalMenu.REMOVE + 1);
            h.assertTrue(menu.clickMenuButton(owner, remove) && !menu.clickMenuButton(owner, remove)
                    && dishCount(owner, dish) == 0 && !station.instrumentFitted(), "A full bag swallowed a dish");
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(station.getBlockPos()).inflate(3),
                    e -> same(e.getItem(), dish));
            h.assertTrue(drops.size() == 1 && ledger.swarm().pending() == 1 && ledger.swarm().free() == 0,
                    "Full bag must spill the actual instrument exactly once and keep the orbital order");
            drops.forEach(ItemEntity::discard);
            System.out.println("ORBITAL_MENU_PASS screens=2 deployed=1 pending=1 mounted=2 returned=1 dropped=1 paid_FE=0");
        });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void dispatchLeasesExpireOnLogoutDistanceReloadAndReplacement(GameTestHelper h) {
        isolated(h, (station, ledger, players) -> {
            var owner = player(players, station);
            var dish = measuredDish();
            owner.setItemInHand(InteractionHand.OFF_HAND, dish.copy());
            var old = open(h, owner, station);
            h.assertTrue(!old.available() && !station.installTrackingSlot(owner, 40), "Menu reached off-hand equipment");
            owner.closeContainer();
            h.assertTrue(!old.clickMenuButton(owner, old.buttonId(2)), "Closed menu still accepted a command");
            var panel = open(h, owner, station);
            owner.setPos(station.getBlockPos().getCenter().add(9, 0, 0));
            h.assertTrue(!panel.stillValid(owner) && !panel.clickMenuButton(owner, panel.buttonId(1)), "Remote control out of reach");
            owner.setPos(station.getBlockPos().getCenter().add(1, 0, 0));
            owner.setGameMode(GameType.SPECTATOR);
            h.assertTrue(!panel.stillValid(owner) && !panel.clickMenuButton(owner, panel.buttonId(1)), "Spectator moved a plane");
            owner.setGameMode(GameType.SURVIVAL);
            panel = open(h, owner, station);
            station.onChunkUnloaded();
            h.assertTrue(!panel.stillValid(owner) && !panel.clickMenuButton(owner, panel.buttonId(1)), "Unloaded panel remained live");
            station.onLoad();
            h.assertTrue(!panel.stillValid(owner) && !panel.clickMenuButton(owner, panel.buttonId(1)), "Load renewed an old lease");
            panel = open(h, owner, station);
            var saved = station.saveWithFullMetadata();
            station.load(saved.copy());
            h.assertTrue(!panel.stillValid(owner) && !panel.clickMenuButton(owner, panel.buttonId(1))
                    && saved.equals(station.saveWithFullMetadata()), "Restored data kept a stale lease");
            panel = open(h, owner, station);
            h.setBlock(SITE, Blocks.AIR);
            h.setBlock(SITE, OrbitalContent.RECTENNA.get());
            var fresh = (RectennaEntity) h.getLevel().getBlockEntity(h.absolutePos(SITE));
            h.assertTrue(fresh != station && !panel.stillValid(owner) && !panel.clickMenuButton(owner, panel.buttonId(1))
                    && fresh.plane() == DysonSwarm.Plane.EQUATOR && same(owner.getOffhandItem(), dish), "Old panel followed a replacement");
            var next = open(h, owner, fresh);
            h.assertTrue(next.clickMenuButton(owner, next.buttonId(2)) && next.selected() == 2
                    && fresh.plane() == DysonSwarm.Plane.POLAR && ledger.swarm().pending() == 0, "Replacement does not accept a new panel");
        });
    }

    private interface Inspection {
        void run(RectennaEntity station, OrbitalLedger ledger, GameTestPlayers players);
    }
    private static void isolated(GameTestHelper h, Inspection test) {
        var world = h.getLevel();
        var prior = OrbitalLedger.get(world);
        var snapshot = prior.save(new CompoundTag());
        try (var players = new GameTestPlayers(h)) {
            world.getDataStorage().set(OrbitalLedger.DATA_NAME, new OrbitalLedger());
            h.setBlock(SITE.below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            h.setBlock(SITE, OrbitalContent.RECTENNA.get());
            test.run((RectennaEntity) world.getBlockEntity(h.absolutePos(SITE)), OrbitalLedger.get(world), players);
        } finally {
            try { h.setBlock(SITE, Blocks.AIR); }
            finally { world.getDataStorage().set(OrbitalLedger.DATA_NAME, prior); }
        }
        h.assertTrue(OrbitalLedger.get(world) == prior && snapshot.equals(prior.save(new CompoundTag())), "Original orbital ledger changed");
        h.succeed();
    }
    private static ServerPlayer player(GameTestPlayers group, RectennaEntity station) {
        var player = group.create();
        player.getInventory().clearContent();
        player.setPos(station.getBlockPos().getCenter().add(1, 0, 0));
        return player;
    }
    private static OrbitalMenu open(GameTestHelper h, ServerPlayer player, RectennaEntity station) {
        var p = station.getBlockPos();
        var result = station.getBlockState().use(h.getLevel(), player, InteractionHand.MAIN_HAND,
                new BlockHitResult(p.getCenter(), Direction.UP, p, false));
        h.assertTrue(result.consumesAction() && player.containerMenu instanceof OrbitalMenu && player.containerMenu.stillValid(player),
                "Empty-hand interaction did not open a live orbital panel");
        return (OrbitalMenu) player.containerMenu;
    }
    private static int dishCount(ServerPlayer player, ItemStack dish) {
        int count = 0;
        for (int i = 0; i < 36; ++i) if (same(player.getInventory().getItem(i), dish)) count++;
        return count;
    }
    private static boolean same(ItemStack a, ItemStack b) {
        return !a.isEmpty() && a.getCount() == 1 && a.save(new CompoundTag()).equals(b.save(new CompoundTag()));
    }
    private static ItemStack measuredDish() {
        var water = NaturalWaterProfiles.sampleVariant(0, 1000).planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING);
        var steel = SteelForgingProcess.prepare(new ItemStack(SteelContent.STEEL_INGOT.get())).products().get(0);
        return OrbitalFabrication.prepare(List.of(new ItemStack(EngineeringComponentContent.GLASS_BLANK.get()),
                StandardMaterials.kilogram(MaterialDefinitions.pureElement("silver")),
                StandardMaterials.kilogram(MaterialDefinitions.pureElement("titanium")),
                ImpurityMaterials.create(water.pureWater()), steel, ItemStack.EMPTY)).outputs().get(0);
    }
}
