package org.astratech.content.steampower;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteamReservationGameTests {
    private static MaterialLedger water(long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(MaterialCatalog.WATER, mass), mass);
    }

    @GameTest(template = "empty", timeoutTicks = 50)
    public static void resumeProportionalHeatingWithoutResamplingItsWater(GameTestHelper h) {
        var pos = new BlockPos(2, 2, 2);
        h.setBlock(pos, LowPressureSteamEngineContent.ENGINE.get());
        org.astratech.gametest.TestStackData.buildSteamBoiler(h, pos, net.minecraft.core.Direction.NORTH);
        var engine = (SteamEngineBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(pos));
        var fuel = new ItemStack(Items.CHARCOAL);
        var dose = SteamEngineProcess.WATER_PER_CHARGE;
        var feed = ImpurityMaterials.create(water(dose).plus(water(3 * dose)));
        var old = SteamEngineProcess.prepare(fuel, feed, true);
        var next = SteamEngineProcess.prepare(fuel, feed);
        h.assertTrue(old != null && next != null && !old.internalWater().equals(next.internalWater())
                && next.internalWater().equals(water(dose)), "Two distinct valid splits of one real water inventory");
        engine.items().insertItem(SteamEngineBlockEntity.WATER, feed, false);
        engine.items().insertItem(SteamEngineBlockEntity.FUEL, fuel, false);
        engine.processTick();
        var tag = engine.saveWithFullMetadata();
        var saved = tag.getCompound(SteamEngineBlockEntity.STATE_KEY);
        saved.put("HeatingSnapshot", old.snapshot(h.getLevel().registryAccess()));
        var restored = (SteamEngineBlockEntity) BlockEntity.loadStatic(engine.getBlockPos(), engine.getBlockState(), tag);
        h.assertTrue(restored != null && restored.progress() == 1 && !restored.quarantined(), "Resume old heating");
        saved.getCompound("HeatingSnapshot").putInt("Work", 5);
        var invalid = (SteamEngineBlockEntity) BlockEntity.loadStatic(engine.getBlockPos(), engine.getBlockState(), tag);
        h.assertTrue(invalid != null && invalid.quarantined(), "Never accept an edited old reservation");
        h.getLevel().removeBlockEntity(engine.getBlockPos());
        h.getLevel().setBlockEntity(restored);
        h.runAfterDelay(22, () -> {
            h.assertTrue(restored.storedWork() == 4 && restored.internalWaterLedger().equals(old.internalWater())
                    && restored.importedAirLedger().equals(old.importedAir())
                    && ItemStack.matches(restored.items().getStackInSlot(SteamEngineBlockEntity.WATER), old.waterRemainder())
                    && ItemStack.matches(restored.items().getStackInSlot(SteamEngineBlockEntity.FUEL), old.fuelRemainder()),
                    "Pay the exact historical charge once and preserve both tails");
            h.succeed();
        });
    }
}
