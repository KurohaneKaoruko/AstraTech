package org.astratech.content.aluminium;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.ceramics.CeramicsContent;
import org.astratech.content.electricgrid.ElectricGridContent;
import org.astratech.content.electricgrid.EnergyLinkBlock;
import org.astratech.content.electricgrid.EnergyLinkEntity;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.gametest.TestStackData;
import org.astratech.material.MaterialProfiles;

/** A real aluminium conductor supplies a real drawing consumer through registered Forge capabilities. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class AluminiumConduitGameTests {
    private static final BlockPos LINE = new BlockPos(2, 2, 2);
    private static final EngineeringComponentProcess.Mode MODE = EngineeringComponentProcess.Mode.ALUMINIUM_DRAW;
    private static final int WORK_FE = 2_560;
    private static final int SUPPLIED_FE = 2_657;
    private AluminiumConduitGameTests() { }

    @GameTest(template = "empty", batch = "aluminium_conduit_supplemental", timeoutTicks = 240)
    public static void actualAluminiumConduitNaturallyPowersCalibratedWireDrawing(GameTestHelper h) {
        h.setBlock(LINE.below(), Blocks.STONE);
        h.setBlock(LINE.east().below(), Blocks.STONE);
        h.setBlock(LINE, ElectricGridContent.ALUMINIUM_CONDUIT.get().defaultBlockState()
                .setValue(EnergyLinkBlock.FACING, Direction.EAST));
        h.setBlock(LINE.east(), EngineeringComponentContent.COMPONENT_WORKSTATION.get());
        EnergyLinkEntity line = TestStackData.getBlockEntity(h, LINE);
        ComponentWorkstationBlockEntity station = TestStackData.getBlockEntity(h, LINE.east());
        h.assertTrue(line != null && station != null && !line.junction()
                        && BuiltInRegistries.BLOCK.getKey(line.getBlockState().getBlock()).toString()
                                .equals("astratech:porcelain_aluminium_conduit")
                        && !line.getBlockState().is(ElectricGridContent.CONDUIT.get()),
                "Place the actual registered aluminium block, independently of the copper fixture");

        IEnergyStorage inlet = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY,
                line.getBlockPos(), Direction.WEST);
        IEnergyStorage consumer = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY,
                station.getBlockPos(), Direction.WEST);
        IItemHandler inventory = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER,
                station.getBlockPos(), Direction.UP);
        h.assertTrue(inlet != null && inlet == line.port(Direction.WEST)
                        && consumer != null && consumer == station.energyStorage()
                        && inventory != null && inventory == station.items()
                        && inlet.canReceive() && !inlet.canExtract(),
                "Both real placed blocks expose their registered live Forge capabilities");
        var rod = new ItemStack(AluminiumContent.WIRE_ROD.get());
        var original = AluminiumProcess.read(rod);
        h.assertTrue(original.totalMicrograms() == 108_000_000L
                        && MaterialProfiles.require(rod).equals(MaterialProfiles.require(
                                new ItemStack(AluminiumContent.WIRE.get())).times(4))
                        && MaterialProfiles.require(new ItemStack(ElectricGridContent.ALUMINIUM_CONDUIT.get()))
                                .equals(MaterialProfiles.require(new ItemStack(CeramicsContent.PORCELAIN_INSULATOR.get()))
                                        .plus(MaterialProfiles.require(new ItemStack(AluminiumContent.WIRE.get()))))
                        && MODE.ticks == 160 && MODE.ticks * EngineeringComponentProcess.FE_PER_TICK == WORK_FE,
                "Use the calibrated 108 g rod, four 27 g wires and the complete porcelain-and-wire conductor BOM");
        h.assertTrue(station.selectMode(MODE) && inventory.insertItem(0, rod.copy(), false).isEmpty()
                        && consumer.getEnergyStored() == 0 && line.stored() == 0,
                "Load one ordinary calibrated rod without directly charging the workstation");
        CompoundTag uncharged = line.saveWithoutMetadata();
        h.assertTrue(inlet.receiveEnergy(SUPPLIED_FE, true) == 128
                        && uncharged.equals(line.saveWithoutMetadata()),
                "The actual aluminium inlet quotes 128 FE without changing its account");

        class Circuit {
            int elapsed, supplied, delivered, heat, paidSteps, previousProgress, seenSent, seenHeat;
            long observedBudget = Long.MIN_VALUE;

            void observe() {
                // Read persisted counters before funding can roll the per-tick budget forward.
                // This also observes the preceding tick when GameTest callbacks precede block-entity ticks.
                CompoundTag account = line.saveWithoutMetadata().getCompound(EnergyLinkEntity.STATE);
                long budget = account.getLong("BudgetTick");
                if (budget != observedBudget) { observedBudget = budget; seenSent = seenHeat = 0; }
                int sentNow = account.getInt("Sent"), heatNow = account.getInt("Heat");
                h.assertTrue(sentNow >= seenSent && heatNow >= seenHeat, "Live per-tick counters never retreat");
                delivered += sentNow - seenSent; heat += heatNow - seenHeat;
                seenSent = sentNow; seenHeat = heatNow;
                int progress = station.progress();
                if (progress > previousProgress) {
                    h.assertTrue(progress == previousProgress + 1, "Natural ticks purchase at most one drawing step");
                    paidSteps++;
                } else if (progress < previousProgress) {
                    h.assertTrue(previousProgress == MODE.ticks && progress == 0
                                    && inventory.getStackInSlot(3).is(AluminiumContent.WIRE.get()),
                            "Only the fully paid drawing reservation clears into real wires");
                }
                previousProgress = progress;
                h.assertTrue(!line.quarantined() && !station.quarantined()
                                && supplied == line.stored() + delivered + heat
                                && delivered == consumer.getEnergyStored() + paidSteps * EngineeringComponentProcess.FE_PER_TICK
                                && heat == delivered / 32 && line.lossRemainder() == delivered % 32,
                        "Actual accepted FE closes into line reserve, consumer reserve, paid work and explicit heating");
            }

            void tick() {
                observe();
                if (supplied < SUPPLIED_FE) {
                    int accepted = inlet.receiveEnergy(SUPPLIED_FE - supplied, false);
                    h.assertTrue(accepted > 0 && accepted <= 128, "Fund only the registered aluminium inlet within its real tick limit");
                    supplied += accepted;
                    h.assertTrue(supplied == line.stored() + delivered + heat, "The accepted source payment immediately closes");
                }
                if (++elapsed < 200) { h.runAfterDelay(1, this::tick); return; }
                ItemStack wires = inventory.getStackInSlot(3);
                h.assertTrue(supplied == SUPPLIED_FE && delivered == 2_577 && heat == 80
                                && line.stored() == 0 && line.lossRemainder() == 17
                                && paidSteps == 160 && paidSteps * EngineeringComponentProcess.FE_PER_TICK == WORK_FE
                                && consumer.getEnergyStored() == 17 && station.progress() == 0,
                        "2657 source FE becomes 2560 drawing work, 80 line heat and 17 consumer reserve; fractional loss retains 17");
                for (int slot = 0; slot < ComponentWorkstationBlockEntity.OUTPUT; slot++)
                    h.assertTrue(inventory.getStackInSlot(slot).isEmpty(), "Consume exactly the one supplied rod");
                h.assertTrue(wires.is(AluminiumContent.WIRE.get()) && wires.getCount() == 4
                                && AluminiumProcess.read(wires).totalMicrograms() == original.totalMicrograms()
                                && AluminiumProcess.read(wires).elementalComposition().equals(original.elementalComposition()),
                        "The naturally ticking consumer returns exactly four calibrated wires with the complete original aluminium mass");
                for (int slot = 4; slot < inventory.getSlots(); slot++)
                    h.assertTrue(inventory.getStackInSlot(slot).isEmpty(), "No duplicate products or invented coproducts");
                h.succeed();
            }
        }
        // Registered block tickers perform all transfer, work and commit. No tick or world-clock calls are made here.
        new Circuit().tick();
    }
}
