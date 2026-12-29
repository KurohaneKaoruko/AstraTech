package org.astratech.content.standardization;

import java.util.List;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.gametest.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import org.astratech.content.ceramics.*;
import org.astratech.content.geology.NaturalFeedstockProcessing;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.*;
import org.astratech.registry.MaterialBlocks;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class PorcelainMeteringGameTests {
    private static final BlockPos POS=new BlockPos(2,2,2);
    private static ProcessScaleEntity place(GameTestHelper h,BlockPos p) {
        h.setBlock(p.below(),Blocks.STONE);
        h.setBlock(p,MaterialBlocks.PROCESS_SCALE.get().defaultBlockState().setValue(ProcessScaleBlock.FACING,Direction.NORTH));
        h.setBlock(p.above(),MaterialBlocks.PORTIONING_UNIT.get());
        return (ProcessScaleEntity)h.getLevel().getBlockEntity(h.absolutePos(p));
    }
    private static String program(ProcessScaleEntity scale) {return scale.saveWithoutMetadata().getCompound("ProcessScale").getString("Program");}
    @GameTest(template="empty",batch="porcelain_scale")
    public static void repeatedSamplesSelectSmallDosesAndSneakingReversesWithoutConsumingTheSample(GameTestHelper h) {
        var scale=place(h,POS);var kaolin=ImpurityMaterials.create(MineralDeposits.amount("kaolinite",774_000_000L));var original=kaolin.copy();
        try(var players=new GameTestPlayers(h)) {
            var p=players.create();p.setPos(scale.getBlockPos().getCenter());scale.select(p,kaolin);
            h.assertTrue(program(scale).equals("CERAMIC_KAOLINITE"),"First sample keeps the established refractory dose");
            scale.select(p,kaolin);h.assertTrue(program(scale).equals("PORCELAIN_KAOLIN"),"Repeat sample selects the real 774 g electrical-porcelain dose");
            p.setShiftKeyDown(true);scale.select(p,kaolin);h.assertTrue(program(scale).equals("CERAMIC_KAOLINITE")&&ItemStack.matches(kaolin,original),"Reverse returns to the large dose and never consumes or rewrites the actual sample");
        }h.succeed();
    }
    @GameTest(template="empty",batch="porcelain_scale")
    public static void washedGraniteAndSoilMeterActualSmallDosesAndKeepOriginalTails(GameTestHelper h) {
        var water=ImpurityMaterials.create(CeramicProcess.water(CeramicProcess.WASH_WATER));
        var source=NaturalFeedstockProcessing.feedstocks().stream().filter(s->s.item().getPath().equals("granite")).findFirst().orElseThrow();
        var wash=CeramicProcess.prepare(CeramicProcess.Mode.WASH,List.of(ImpurityMaterials.create(source.contents()),water,ItemStack.EMPTY));
        var species=List.of("kaolinite","silicon_dioxide","orthoclase");var expected=List.of("PORCELAIN_KAOLIN","PORCELAIN_QUARTZ","PORCELAIN_FELDSPAR");
        long[] masses={774_000_000L,360_000_000L,278_000_000L};
        try(var players=new GameTestPlayers(h)) {
            var p=players.create();
            for(int i=0;i<3;i++) {
                final var phase=MineralDeposits.phase(species.get(i));
                var feed=wash.products().stream().filter(s->CeramicProcess.packet(s).amountsMicrograms().keySet().stream().allMatch(l->l.identity().equals(phase))).filter(s->!CeramicProcess.packet(s).equals(MaterialLedger.EMPTY)).findFirst().orElseThrow();
                var scale=place(h,POS.east(i*3));p.setPos(scale.getBlockPos().getCenter());
                scale.select(p,feed);if(!program(scale).equals(expected.get(i)))scale.select(p,feed);
                h.assertTrue(program(scale).equals(expected.get(i)),"Select small real dose from a washed phase");
                h.assertTrue(scale.items(Direction.NORTH).insertItem(0,feed,false).isEmpty()&&scale.signal()==15,"Load an actual washed lot");
                CompoundTag before=scale.saveWithoutMetadata();h.assertTrue(scale.receiveWork(1,Direction.SOUTH,true)==1&&before.equals(scale.saveWithoutMetadata()),"Meter preview is free");
                h.assertTrue(scale.receiveWork(1,Direction.SOUTH,false)==1,"Pay one real metering stroke");
                var cut=scale.items(Direction.DOWN).extractItem(1,1,false);var tail=scale.items(Direction.NORTH).getStackInSlot(0);
                var expectedCut=CeramicProcess.packet(feed).partition(masses[i]);
                h.assertTrue(CeramicProcess.packet(cut).equals(expectedCut.portion())&&CeramicProcess.packet(tail).equals(expectedCut.remainder())
                        &&CeramicProcess.packet(cut).plus(CeramicProcess.packet(tail)).elementalComposition().equals(CeramicProcess.packet(feed).elementalComposition()),
                        "Actual dose and surplus retain the precise complementary sampled lots and complete elemental account");
            }
        }h.succeed();
    }
}
