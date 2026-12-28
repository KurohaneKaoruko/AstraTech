package org.astratech.gametest;

import static org.astratech.gametest.SteelCampaignGameTests.*;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.steel.*;
import org.astratech.material.MaterialLedger;

/** Two real campaigns, a blocked output, two hot-forge loads and every retained coproduct. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteelCampaignScaleGameTests {
    private static final BlockPos FORGE = new BlockPos(5, 2, 3);
    @GameTest(template="empty", batch="steel_campaign_scale", timeoutTicks=6000)
    public static void calibratedCampaignsReachTwoForgeLoadsWithoutLosingBulkSteel(GameTestHelper h) {
        new Line(h).begin();
    }
    private static final class Line {
        final GameTestHelper h;
        final List<ItemStack> retained = new ArrayList<>();
        final MaterialLedger input = read(ore(14)).plus(read(fuel(14)));
        SteelRetortBlockEntity retort;
        SteelForgingBlockEntity forge;
        IEnergyStorage forgePower;
        IItemHandler forging;
        int supplied, forgeSupplied, paid, forgePaid, campaigns, taken, blocked, sent, forged, collected, loads;
        long previous;
        boolean done;
        Line(GameTestHelper h) { this.h=h; }
        void begin() {
            retort=start(h,14);
            h.setBlock(FORGE.below(),Blocks.STONE);
            h.setBlock(FORGE.north().below(),Blocks.STONE);
            h.setBlock(FORGE,SteelForgingContent.FURNACE.get());
            forge=TestStackData.getBlockEntity(h,FORGE);
            forgePower=forge.getCapability(ForgeCapabilities.ENERGY,Direction.EAST).orElseThrow(IllegalStateException::new);
            forging=forge.getCapability(ForgeCapabilities.ITEM_HANDLER,Direction.UP).orElseThrow(IllegalStateException::new);
            previous=h.getTick()-1;
            tick();
            h.startSequence().thenIdle(1).thenExecuteFor(5998,this::tick);
        }
        void takeCampaign() {
            expectProducts(h,retort,1);
            try(var players=new GameTestPlayers(h)) {
                var p=players.create();faceHood(h,p);load(h,p,ItemStack.EMPTY);
                for(int slot=0;slot<p.getInventory().getContainerSize();slot++) {
                    var s=p.getInventory().removeItemNoUpdate(slot);
                    if(!s.isEmpty())retained.add(s);
                }
            }
            for(int slot=2;slot<SteelRetortBlockEntity.SLOTS;slot++)h.assertTrue(port(retort).getStackInSlot(slot).isEmpty(),"Physical outputs leave only once");
            taken++;
        }
        void loadForge(int count) {
            h.assertTrue(forging.getStackInSlot(0).isEmpty()&&forging.getStackInSlot(1).isEmpty()&&forgePower.getEnergyStored()==0,"Empty forge before each handoff");
            var stack=retained.stream().filter(s->s.is(SteelContent.STEEL_INGOT.get())&&s.getCount()>=count).findFirst().orElseThrow();
            var portion=stack.split(count);
            try(var players=new GameTestPlayers(h)) {
                var p=players.create();var pos=forge.getBlockPos();p.setPos(pos.getX()+.5,pos.getY(),pos.getZ()-.5);
                p.setItemInHand(InteractionHand.MAIN_HAND,portion);forge.interact(p,portion);
                h.assertTrue(portion.isEmpty()&&forging.getStackInSlot(0).getCount()==count,"Actual campaign ingots enter the same hot forge");
            }
            forge.processTick();sent+=count;loads++;
        }
        void collectForge() {
            try(var players=new GameTestPlayers(h)) {
                var p=players.create();var pos=forge.getBlockPos();p.setPos(pos.getX()+.5,pos.getY(),pos.getZ()-.5);
                forge.interact(p,ItemStack.EMPTY);
                int n=0;
                for(int slot=0;slot<p.getInventory().getContainerSize();slot++) {
                    var s=p.getInventory().removeItemNoUpdate(slot);if(s.isEmpty())continue;
                    h.assertTrue(SteelForgingProcess.isProduct(s)&&read(s).equals(metal(INGOT*s.getCount())),"Every frame keeps the steel lot");
                    n+=s.getCount();retained.add(s);
                }
                h.assertTrue(n==forged-collected,"Complete forge output collected once");collected+=n;
            }
        }
        void tick() {
            if(done)return;
            h.assertTrue(h.getTick()==previous+1,"Continuous server ticks");previous=h.getTick();
            retort.processTick();retort.processTick();forge.processTick();forge.processTick();
            int used=14-port(retort).getStackInSlot(0).getCount();
            h.assertTrue(used%7==0&&used==14-port(retort).getStackInSlot(1).getCount(),"Only atomic whole campaigns consume inputs");
            int work=used/7*COST+retort.progress()*64;
            h.assertTrue((work==paid||work-paid==64)&&work+power(retort).getEnergyStored()==supplied,"One paid retort step per tick");paid=work;
            if(used/7>campaigns) { campaigns=used/7;expectProducts(h,retort,1); }
            if(campaigns==1&&taken==0&&retort.result()==MaterialProcessRuntime.Result.OUTPUT_BLOCKED) {
                h.assertTrue(retort.progress()==0&&paid==COST&&port(retort).getStackInSlot(0).getCount()==7,"Full ingot buffers preserve the second unpaid charge");
                if(++blocked==8) { retort=reload(h,retort);takeCampaign();loadForge(2); }
            }
            if(campaigns==2&&taken==1) {retort=reload(h,retort);takeCampaign();}
            int produced=collected+forging.getStackInSlot(1).getCount();
            h.assertTrue(produced>=forged&&produced<=forged+1&&forging.getStackInSlot(0).getCount()+produced==sent,"Physical ingots and frames reconcile");forged=produced;
            work=produced*6400+forge.progress()*16;
            h.assertTrue((work==forgePaid||work-forgePaid==16)&&work+forgePower.getEnergyStored()==forgeSupplied,"One paid forge step per tick");forgePaid=work;
            if(sent>0&&forged==sent&&collected<forged) {collectForge();if(loads==1)loadForge(3);}
            if(campaigns==2&&taken==2&&collected==5) {balance();return;}
            if(supplied<2*COST&&power(retort).getEnergyStored()<512&&!(campaigns==1&&taken==0))supplied+=supply(h,power(retort),Math.min(512,2*COST-supplied));
            if(forgeSupplied<sent*6400&&forgePower.getEnergyStored()<512)forgeSupplied+=supply(h,forgePower,Math.min(512,sent*6400-forgeSupplied));
        }
        void balance() {
            var total=MaterialLedger.EMPTY;int ingots=0,frames=0,packets=0;
            for(var s:retained) {
                if(s.isEmpty())continue;
                total=total.plus(read(s));
                if(s.is(SteelContent.STEEL_INGOT.get()))ingots+=s.getCount();
                else if(SteelForgingProcess.isProduct(s))frames+=s.getCount();else packets++;
            }
            h.assertTrue(ingots==885&&frames==5&&packets==10&&loads==2&&blocked==8&&supplied==230400&&forgeSupplied==32000
                    &&paid==supplied&&forgePaid==forgeSupplied&&retort.progress()==0&&forge.progress()==0
                    &&power(retort).getEnergyStored()==0&&forgePower.getEnergyStored()==0,"All products, payment and progress accounted");
            h.assertTrue(total.totalMicrograms()==58_492_000_000_000L&&input.totalMicrograms()==total.totalMicrograms()
                    &&input.elementalComposition().equals(total.elementalComposition()),"All alloy, frames, carbon monoxide and four solid coproducts conserve the original charge");
            for(int i=0;i<SteelRetortBlockEntity.SLOTS;i++)h.assertTrue(port(retort).getStackInSlot(i).isEmpty(),"Empty retort after handoff");
            h.assertTrue(forging.getStackInSlot(0).isEmpty()&&forging.getStackInSlot(1).isEmpty(),"Empty forge after collection");
            done=true;System.out.println("STEEL_SCALE_PASS ore=14 charcoal=14 campaigns=2 ingots=885 frames=5 forge_loads=2 packets=10 blocked=8 retort_FE="+supplied+" forge_FE="+forgeSupplied+" total_ug="+total.totalMicrograms());h.succeed();
        }
    }
}
