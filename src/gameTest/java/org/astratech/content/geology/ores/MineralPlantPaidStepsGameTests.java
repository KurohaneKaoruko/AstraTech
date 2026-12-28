package org.astratech.content.geology.ores;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.gametest.TestStackData;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** The last advertised mineral step commits the products and is itself paid. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MineralPlantPaidStepsGameTests {
    private static final BlockPos POS = new BlockPos(3, 2, 4);

    @GameTest(template = "empty", timeoutTicks = 160)
    public static void separatorReloadAndBlockedCommitUseExactly1920FE(GameTestHelper h) {
        h.setBlock(POS, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.SOUTH));
        h.setBlock(POS.east(), MineralProcessingContent.FINE_CHUTE.get());
        h.setBlock(POS.west(), MineralProcessingContent.COARSE_CHUTE.get());
        h.setBlock(POS.above(), MineralProcessingContent.SIZING_SCREEN.get());
        h.setBlock(POS.north(), Blocks.IRON_BLOCK);
        var crushed = crushedMalachite();
        check(h, crushed, MineralProcesses.sort(crushed), 120, 16, 1);
    }

    @GameTest(template = "empty", timeoutTicks = 240)
    public static void electricCalcinerReloadAndBlockedCommitUseExactly6400FE(GameTestHelper h) {
        for (var part : BlockPos.betweenClosed(POS.offset(-1, 0, -2), POS.offset(1, 2, 0))) {
            h.setBlock(part, ModContent.KILN_BRICKS.get());
        }
        h.setBlock(POS, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState()
                .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
        h.setBlock(POS.north().above(), Blocks.AIR);
        h.setBlock(POS.north().above(2), ChemistryContent.LIME_KILN_GAS_HOOD.get());
        var concentrate = MineralProcesses.sort(crushedMalachite()).products().get(0);
        check(h, concentrate, MineralProcesses.react(concentrate, ItemStack.EMPTY), 200, 32, 2);
    }

    private static ItemStack crushedMalachite() {
        var rock = MineralDeposits.deposits().stream().filter(d -> d.key().equals("malachite")).findFirst().orElseThrow();
        return MineralProcessingContent.findRecipe(rock.stack()).orElseThrow().products().get(0);
    }

    private static MineralPlantEntity reload(GameTestHelper h, MineralPlantEntity old, CompoundTag saved) {
        var pos = old.getBlockPos();
        var restored = (MineralPlantEntity) BlockEntity.loadStatic(pos, old.getBlockState(), saved);
        h.assertTrue(restored != null, "Registered mineral controller decodes its saved reservation");
        h.getLevel().removeBlockEntity(pos);
        h.getLevel().setBlockEntity(restored);
        h.assertTrue(restored.inspect().formed() && !old.power().canReceive() && old.power().receiveEnergy(1, false) == 0,
                "Only the reattached controller accepts FE");
        return restored;
    }

    private static void check(GameTestHelper h, ItemStack input, MineralProcesses.Plan plan, int steps, int cost, int firstOutput) {
        MineralPlantEntity plant = TestStackData.getBlockEntity(h, POS);
        h.assertTrue(plant.inspect().formed() && plan != null && plant.cost() == cost && plan.ticks() == steps
                && plan.definition().durationTicks() == steps - 1, "One advertised step is reserved for the atomic commit");
        h.assertTrue(plant.items().insertItem(0, input.copy(), false).isEmpty(), "Accept the real upstream batch");
        int total = steps * cost;
        // Use the energy port's actual 2000 FE/tick allowance, stopping exactly one FE short.
        for (int supplied = 0; supplied < total - 1; supplied += 2000) {
            int amount = Math.min(2000, total - 1 - supplied);
            h.runAfterDelay(supplied / 2000 + 1, () -> {
                int before = plant.power().getEnergyStored();
                h.assertTrue(plant.power().receiveEnergy(amount, true) == amount && plant.power().getEnergyStored() == before
                        && plant.power().receiveEnergy(amount, false) == amount, "Only a real transfer funds each process step");
            });
        }
        h.runAfterDelay(steps + 5, () -> {
            var saved = plant.saveWithFullMetadata();
            var batch = saved.getCompound("Batch");
            h.assertTrue(plant.progress() == steps - 1 && plant.power().getEnergyStored() == cost - 1
                    && batch.getInt("Progress") == batch.getInt("Duration") && batch.getInt("Duration") == steps - 1
                    && ItemStack.matches(input, plant.items().getStackInSlot(0)), "No early commit or partial debit with one missing FE");
            var products = plan.products();
            var slots = new ItemStackHandler(plant.items().getSlots());
            slots.deserializeNBT(saved.getCompound("Inventory"));
            var filler = new ItemStack(Items.COBBLESTONE, 64);
            // Leave exactly one too few output slots. The actual input and paid batch stay untouched.
            int blocked = firstOutput + products.size() - 1;
            for (int i = firstOutput; i < slots.getSlots(); i++) {
                h.assertTrue(slots.getStackInSlot(i).isEmpty(), "No early output at slot " + i);
                if (i >= blocked) slots.setStackInSlot(i, filler.copy());
            }
            saved.put("Inventory", slots.serializeNBT());
            var restored = reload(h, plant, saved);
            h.assertTrue(restored.power().receiveEnergy(1, false) == 1, "Supply only the last missing FE");
            h.runAfterDelay(4, () -> {
                var held = restored.saveWithFullMetadata();
                h.assertTrue(held.getCompound("Batch").equals(batch) && held.getCompound("Inventory").equals(saved.getCompound("Inventory"))
                        && restored.power().getEnergyStored() == cost, "A blocked commit cannot spend the final step or rewrite the batch");
                var resumed = reload(h, restored, held);
                h.assertTrue(ItemStack.matches(filler, resumed.items().extractItem(blocked, 64, false)), "Make space for the last product");
                MineralPlantEntity.tick(h.getLevel(), resumed.getBlockPos(), resumed.getBlockState(), resumed);
                h.assertTrue(resumed.progress() == steps - 1 && resumed.power().getEnergyStored() == cost,
                        "A same-tick reload cannot retry a blocked step");
                h.runAfterDelay(1, () -> {
                    h.assertTrue(resumed.progress() == 0 && resumed.power().getEnergyStored() == 0
                            && resumed.items().getStackInSlot(0).isEmpty() && resumed.saveWithoutMetadata().getCompound("Batch").isEmpty(),
                            "Exactly " + total + " FE completes the batch without an extra powered tick");
                    for (int i = 0; i < products.size(); i++) {
                        h.assertTrue(ItemStack.matches(products.get(i), resumed.items().extractItem(firstOutput + i, 1, false)),
                                "Expected actual product or tail lot " + i);
                    }
                    for (int i = blocked + 1; i < resumed.items().getSlots(); i++) {
                        h.assertTrue(ItemStack.matches(filler, resumed.items().getStackInSlot(i)), "Keep unrelated output " + i);
                    }
                    MineralPlantEntity.tick(h.getLevel(), resumed.getBlockPos(), resumed.getBlockState(), resumed);
                    h.assertTrue(resumed.items().getStackInSlot(firstOutput).isEmpty(), "One commit only");
                    h.succeed();
                });
            });
        });
    }
}
