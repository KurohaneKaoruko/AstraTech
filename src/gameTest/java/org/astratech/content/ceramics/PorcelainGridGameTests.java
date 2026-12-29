package org.astratech.content.ceramics;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.*;
import org.astratech.content.electricgrid.*;
import org.astratech.content.geology.NaturalFeedstockProcessing;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.nativepower.*;
import org.astratech.gametest.TestStackData;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.content.electrochemistry.engineering.*;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.material.*;
import static org.astratech.content.geology.ores.MineralDeposits.amount;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class PorcelainGridGameTests {
    private static final BlockPos POS = new BlockPos(3, 2, 3);
    private static ItemStack packet(MaterialLedger value) { return ImpurityMaterials.create(value); }
    private static MaterialComposition sum(List<ItemStack> stacks) {
        var total = MaterialComposition.ZERO;
        for (var stack : stacks) if (!stack.isEmpty()) total = total.plus(MaterialProfiles.require(stack).times(stack.getCount()));
        return total;
    }
    private static ItemStack batch(List<ItemStack> stacks, MaterialIdentity id) {
        return stacks.stream().filter(s -> CeramicProcess.packet(s).amountsMicrograms().keySet().stream().anyMatch(l -> l.identity().equals(id))).findFirst().orElseThrow();
    }
    private static List<ItemStack> powderInputs() {
        return List.of(packet(amount("kaolinite",PorcelainProcess.KAOLIN+17)), packet(amount("silicon_dioxide",PorcelainProcess.QUARTZ+31)),
                packet(amount("orthoclase",PorcelainProcess.FELDSPAR+47)));
    }
    @GameTest(template="empty",batch="porcelain_plans")
    public static void graniteReallyCrushesAndWashesIntoPorcelainFeldspar(GameTestHelper h) {
        var source=NaturalFeedstockProcessing.feedstocks().stream().filter(s->s.item().getPath().equals("granite")).findFirst().orElseThrow();
        var raw=new ItemStack(Items.GRANITE);var crushed=MineralProcessingContent.findRecipe(raw).orElseThrow().products().get(0);
        var water=packet(CeramicProcess.water(CeramicProcess.WASH_WATER+7));
        var plan=CeramicProcess.prepare(CeramicProcess.Mode.WASH,List.of(crushed,water,ItemStack.EMPTY));
        h.assertTrue(plan!=null&&sum(plan.products()).equals(sum(List.of(raw,water))),"Crush and wash actual vanilla granite without changing its full elemental account");
        var feldspar=batch(plan.products(),MineralDeposits.phase("orthoclase"));
        h.assertTrue(CeramicProcess.packet(feldspar).totalMicrograms()==source.contents().amountsMicrograms().entrySet().stream()
                .filter(e->e.getKey().identity().equals(MineralDeposits.phase("orthoclase"))).findFirst().orElseThrow().getValue()/100*90,
                "Recover precisely 90 percent of the actual granite feldspar");
        var tail=batch(plan.products(),CeramicProcess.TAILINGS);
        var again=CeramicProcess.prepare(CeramicProcess.Mode.WASH,List.of(tail,water,ItemStack.EMPTY));
        h.assertTrue(again!=null&&sum(again.products()).equals(sum(List.of(tail,water)))
                &&again.products().stream().anyMatch(s->ItemStack.matches(s,water)),"Scavenging retains the original water and every grain including feldspar");
        h.succeed();
    }
    @GameTest(template="empty",batch="porcelain_plans")
    public static void fourStagesKeepActualExcessAndBothKindsOfWater(GameTestHelper h) {
        var inputs=powderInputs();var saved=inputs.stream().map(ItemStack::copy).toList();
        var blend=CeramicProcess.prepare(CeramicProcess.Mode.PORCELAIN_BLEND,inputs);
        h.assertTrue(blend!=null&&sum(blend.products()).equals(sum(inputs)),"Closed blending with real surplus packets");
        for(int i=0;i<3;i++) h.assertTrue(ItemStack.matches(inputs.get(i),saved.get(i)),"Preview does not mutate powder source");
        var powder=batch(blend.products(),PorcelainProcess.POWDER);
        var wetInputs=List.of(powder,packet(amount("water",PorcelainProcess.WATER+23)),ItemStack.EMPTY);
        var form=CeramicProcess.prepare(CeramicProcess.Mode.PORCELAIN_FORM,wetInputs);
        h.assertTrue(form!=null&&sum(form.products()).equals(sum(wetInputs)),"Retain forming-water surplus");
        var wet=batch(form.products(),PorcelainProcess.GREEN);
        var dry=CeramicProcess.prepare(CeramicProcess.Mode.PORCELAIN_DRY,List.of(wet,ItemStack.EMPTY,ItemStack.EMPTY));
        h.assertTrue(dry!=null&&sum(dry.products()).equals(sum(List.of(wet)))&&CeramicProcess.packet(dry.products().get(1)).totalMicrograms()==90_000_000L,
                "Drying returns the actual 90 g of added forming water");
        var dryBody=batch(dry.products(),PorcelainProcess.DRY);
        var fired=CeramicProcess.prepare(CeramicProcess.Mode.PORCELAIN_FIRE,List.of(dryBody,ItemStack.EMPTY,ItemStack.EMPTY));
        h.assertTrue(fired!=null&&sum(fired.products()).equals(sum(List.of(dryBody)))&&fired.products().get(0).getCount()==4
                &&MaterialProfiles.require(fired.products().get(0)).totalMicrograms()==326_000_000L
                &&CeramicProcess.packet(fired.products().get(1)).totalMicrograms()==108_000_000L,"Four 326 g insulators plus the full structural water close the fired body");
        var bad=powder.copy();bad.getOrCreateTag().putBoolean("foreign",true);
        h.assertTrue(CeramicProcess.prepare(CeramicProcess.Mode.PORCELAIN_FORM,List.of(bad,wetInputs.get(1),ItemStack.EMPTY))==null
                &&CeramicProcess.prepare(CeramicProcess.Mode.PORCELAIN_FIRE,List.of(wet,ItemStack.EMPTY,ItemStack.EMPTY))==null,
                "Foreign data and unfired/wet stage bypasses remain untouched");
        h.succeed();
    }
    @GameTest(template="empty",batch="porcelain_machine")
    public static void actualShaftAndFuelStationsProduceTheUsableInsulators(GameTestHelper h) {
        long time=h.getLevel().getGameTime();
        try {
            var trough=CeramicWorkshopGameTests.place(h,POS,false);
            var kiln=CeramicWorkshopGameTests.place(h,POS.east(6),true);
            var input=powderInputs();var all=new ArrayList<ItemStack>();
            var powderOut=CeramicWorkshopGameTests.run(h,trough,CeramicProcess.Mode.PORCELAIN_BLEND,input.toArray(ItemStack[]::new));
            var powder=batch(powderOut,PorcelainProcess.POWDER);powderOut.remove(powder);all.addAll(powderOut);
            var water=packet(amount("water",PorcelainProcess.WATER+53));
            var formed=CeramicWorkshopGameTests.run(h,trough,CeramicProcess.Mode.PORCELAIN_FORM,powder,water);
            var wet=batch(formed,PorcelainProcess.GREEN);formed.remove(wet);all.addAll(formed);
            var dried=CeramicWorkshopGameTests.run(h,kiln,CeramicProcess.Mode.PORCELAIN_DRY,wet,ItemStack.EMPTY,new ItemStack(Items.CHARCOAL));
            var dry=batch(dried,PorcelainProcess.DRY);dried.remove(dry);all.addAll(dried);
            var fired=CeramicWorkshopGameTests.run(h,kiln,CeramicProcess.Mode.PORCELAIN_FIRE,dry,ItemStack.EMPTY,new ItemStack(Items.CHARCOAL));all.addAll(fired);
            var expected=new ArrayList<>(input);expected.add(water);expected.add(new ItemStack(Items.CHARCOAL,2));expected.add(packet(CeramicProcess.air().times(2)));
            h.assertTrue(sum(all).equals(sum(expected))&&fired.stream().anyMatch(s->s.is(CeramicsContent.PORCELAIN_INSULATOR.get())&&s.getCount()==4),
                    "Real paid trough and kiln work retains source excess, both water outputs, imported air, exhaust and ash");
            var old=kiln.items();var state=kiln.saveWithoutMetadata();kiln.load(state);
            h.assertTrue(!kiln.quarantined()&&state.equals(kiln.saveWithoutMetadata())&&old.getStackInSlot(0).isEmpty(),"Completed porcelain state reloads and retires old inventory");
            h.succeed();
        } finally {((net.minecraft.world.level.storage.ServerLevelData)h.getLevel().getLevelData()).setGameTime(time);}
    }
    private static EnergyLinkEntity link(GameTestHelper h,BlockPos pos,boolean junction,Direction direction) {
        h.setBlock(pos,(junction?ElectricGridContent.JUNCTION.get():ElectricGridContent.CONDUIT.get()).defaultBlockState().setValue(EnergyLinkBlock.FACING,direction));
        return (EnergyLinkEntity)h.getLevel().getBlockEntity(h.absolutePos(pos));
    }
    private static void next(GameTestHelper h) {((net.minecraft.world.level.storage.ServerLevelData)h.getLevel().getLevelData()).setGameTime(h.getLevel().getGameTime()+1);}
    private static void fuel(GameTestHelper h,EnergyLinkEntity body,int amount) {h.assertTrue(body.port(null).receiveEnergy(amount,false)==amount,"Fund conductor through its real FE inlet");}
    @GameTest(template="empty",batch="porcelain_plans")
    public static void actualCraftingConsumesCompleteConductorBills(GameTestHelper h) {
        try(var players=new GameTestPlayers(h)) {
            var player=players.create();h.setBlock(POS,Blocks.CRAFTING_TABLE);
            for(String name:List.of("porcelain_copper_conduit","porcelain_junction")) {
                var recipe=h.getLevel().getRecipeManager().byKey(net.minecraft.resources.ResourceLocation.parse("astratech:"+name)).orElseThrow();
                ((MassAuditableRecipe)recipe).audit(h.getLevel().registryAccess());
                var menu=new net.minecraft.world.inventory.CraftingMenu(44,player.getInventory(),net.minecraft.world.inventory.ContainerLevelAccess.create(h.getLevel(),h.absolutePos(POS)));
                player.containerMenu=menu;var bill=new ArrayList<ItemStack>();
                int count=name.equals("porcelain_junction")?6:2;
                for(int i=0;i<count;i++) {
                    var item=new ItemStack(i%2==0?CeramicsContent.PORCELAIN_INSULATOR.get():EngineeringItems.COPPER_WIRE.get());
                    menu.getSlot(i+1).set(item);bill.add(item.copy());
                }
                menu.clicked(0,0,net.minecraft.world.inventory.ClickType.PICKUP,player);var output=menu.getCarried();
                h.assertTrue(!output.isEmpty()&&output.getCount()==1&&MaterialProfiles.require(output).equals(sum(bill)),"Actual crafting closes every porcelain and copper part for "+name);
                for(int i=1;i<=9;i++)h.assertTrue(!menu.getSlot(i).hasItem(),"Every part is removed once");
                menu.setCarried(ItemStack.EMPTY);player.closeContainer();
            }
        }h.succeed();
    }
    @GameTest(template="empty",batch="porcelain_grid")
    public static void realHandGeneratorPowersRemoteWorkstationThroughTheNewConductors(GameTestHelper h) {
        var handPos=POS;var generatorPos=POS.east(2);
        h.setBlock(handPos,NativePowerContent.HAND_DRIVE.get().defaultBlockState().setValue(NativePowerBlock.FACING,Direction.EAST));
        h.setBlock(POS.east(),NativePowerContent.NATIVE_SHAFT.get().defaultBlockState().setValue(NativePowerBlock.FACING,Direction.EAST));
        h.setBlock(generatorPos,NativePowerContent.MECHANICAL_GENERATOR.get().defaultBlockState().setValue(NativePowerBlock.FACING,Direction.EAST));
        var hand=(NativePowerBlockEntity)h.getLevel().getBlockEntity(h.absolutePos(handPos));
        var generator=(NativePowerBlockEntity)h.getLevel().getBlockEntity(h.absolutePos(generatorPos));
        var first=link(h,POS.east(3),false,Direction.EAST);var second=link(h,POS.east(4),false,Direction.SOUTH);
        h.setBlock(POS.east(4).south(),EngineeringComponentContent.COMPONENT_WORKSTATION.get());
        var station=(ComponentWorkstationBlockEntity)h.getLevel().getBlockEntity(h.absolutePos(POS.east(4).south()));
        h.assertTrue(station.selectMode(EngineeringComponentProcess.Mode.CATHODE_FORM)
                &&station.items().insertItem(0,new ItemStack(EngineeringItems.IRON_PLATE.get()),false).isEmpty(),"Select a real existing 640 FE cathode consumer");
        var player=h.makeMockPlayer();player.setPos(hand.getBlockPos().getCenter());long time=h.getLevel().getGameTime();
        int supplied=0,heat=0;
        try {
            for(int i=0;i<240;i++) {
                next(h);if(hand.crank(player))supplied+=NativePowerBlockEntity.HAND_WORK*NativePowerBlockEntity.GENERATOR_FE_PER_WORK;
                NativePowerBlockEntity.serverTick(h.getLevel(),hand.getBlockPos(),hand.getBlockState(),hand);
                NativePowerBlockEntity.serverTick(h.getLevel(),generator.getBlockPos(),generator.getBlockState(),generator);
                first.tick();second.tick();heat+=first.dissipatedThisTick()+second.dissipatedThisTick();station.processTick();
            }
            h.assertTrue(station.items().getStackInSlot(3).is(EngineeringComponentContent.IRON_CATHODE.get())
                    &&station.items().getStackInSlot(0).isEmpty(),"The remote machine completes its actual recipe using source-paid FE across a bent line");
            int reserves=(hand.storedWork()+generator.storedWork())*NativePowerBlockEntity.GENERATOR_FE_PER_WORK
                    +generator.storedEnergy()+first.stored()+second.stored()+station.energyStorage().getEnergyStored();
            h.assertTrue(reserves+heat+640==supplied,"Every real crank settles into reserves, cathode work and conductor heating exactly once");
            h.succeed();
        } finally {((net.minecraft.world.level.storage.ServerLevelData)h.getLevel().getLevelData()).setGameTime(time);}
    }
    @GameTest(template="empty",batch="porcelain_grid")
    public static void allSidesShareBudgetsAndTinyWithdrawalsCannotAvoidHeating(GameTestHelper h) {
        var body=link(h,POS,false,Direction.EAST);var before=body.saveWithoutMetadata();
        h.assertTrue(body.port(Direction.EAST).receiveEnergy(100,false)==0&&body.port(Direction.WEST).extractEnergy(100,false)==0,
                "Directional ports reject reverse traffic");
        h.assertTrue(body.port(Direction.WEST).receiveEnergy(999,true)==128&&before.equals(body.saveWithoutMetadata()),"Receive simulation writes no budget or energy");
        fuel(h,body,128);h.assertTrue(body.port(Direction.UP).receiveEnergy(1,false)==0,"All receive faces share one tick allowance");
        int delivered=0;for(int i=0;i<32;i++)delivered+=body.port(Direction.EAST).extractEnergy(1,false);
        h.assertTrue(delivered==32&&body.stored()==95&&body.lossRemainder()==0&&body.dissipatedThisTick()==1,"Thirty-two one-FE pulses pay exactly the same heating as one pulse");
        var old=body.port(null);var saved=body.saveWithoutMetadata();body.load(saved);
        h.assertTrue(!body.quarantined()&&saved.equals(body.saveWithoutMetadata())&&old.receiveEnergy(1,false)==0&&old.extractEnergy(1,false)==0,
                "Same-tick reload retains the shared budget and revokes held capabilities");
        h.succeed();
    }
    @GameTest(template="empty",batch="porcelain_grid")
    public static void bentChainAndJunctionDeliverOnlyPaidEnergy(GameTestHelper h) {
        var first=link(h,POS,false,Direction.EAST);var junction=link(h,POS.east(),true,Direction.WEST);
        var north=link(h,POS.east().north(),false,Direction.NORTH);var east=link(h,POS.east(2),false,Direction.EAST);
        var a=new Sink(null,null);var b=new Sink(null,null);
        TestStackData.setEnergyCapability(h.getLevel(),north.getBlockPos().north(),a);
        TestStackData.setEnergyCapability(h.getLevel(),east.getBlockPos().east(),b);
        long time=h.getLevel().getGameTime();int totalHeat=0;
        try {
            fuel(h,first,128);
            for(int i=0;i<12;i++) {next(h);for(var body:List.of(first,junction,north,east)){body.tick();totalHeat+=body.dissipatedThisTick();}}
            int sum=first.stored()+junction.stored()+north.stored()+east.stored()+a.stored+b.stored+totalHeat;
            h.assertTrue(sum==128&&a.stored+b.stored>0&&junction.port(Direction.WEST).canReceive()&&!junction.port(Direction.WEST).canExtract(),
                    "A bend and five-way junction settle original FE into consumers, reserves and explicit conductor heat");
            // A second fresh pulse with a different round-robin start must reach the other real branch as well.
            next(h);fuel(h,first,128);
            for(int i=0;i<12;i++){next(h);for(var body:List.of(first,junction,north,east))body.tick();}
            h.assertTrue(a.stored>0&&b.stored>0,"Junction rotation prevents the first branch from permanently starving another");h.succeed();
        } finally {((net.minecraft.world.level.storage.ServerLevelData)h.getLevel().getLevelData()).setGameTime(time);}
    }
    @GameTest(template="empty",batch="porcelain_grid")
    public static void previewReloadAbortsAndCommitReloadSettlesOnlyActualAcceptance(GameTestHelper h) {
        var body=link(h,POS,false,Direction.EAST);fuel(h,body,128);var old=body.port(null);
        var preview=new Sink(()->body.load(body.saveWithoutMetadata()),null);
        TestStackData.setEnergyCapability(h.getLevel(),body.getBlockPos().east(),preview);body.tick();
        h.assertTrue(preview.stored==0&&body.stored()==128&&old.extractEnergy(1,false)==0,"Reload during a capability preview revokes the quote without payment");
        long time=h.getLevel().getGameTime();
        try {
            next(h);var during=new CompoundTag[1];
            var commit=new Sink(null,()->{during[0]=body.saveWithoutMetadata();body.load(during[0]);});commit.limit=17;
            TestStackData.setEnergyCapability(h.getLevel(),body.getBlockPos().east(),commit);body.tick();
            h.assertTrue(commit.stored==17&&body.stored()==111&&body.lossRemainder()==17&&!body.quarantined(),"Synchronous debit reload returns only the unused funded reserve and exact fractional heat");
            var stale=body.port(null);body.load(during[0]);
            h.assertTrue(body.stored()<=111&&stale.extractEnergy(1,false)==0,"An expired in-flight debit cannot redeem its refund a second time");h.succeed();
        } finally {((net.minecraft.world.level.storage.ServerLevelData)h.getLevel().getLevelData()).setGameTime(time);}
    }
    @GameTest(template="empty",batch="porcelain_grid")
    public static void removalPreservesOneBodyAndMalformedStateStaysOpaque(GameTestHelper h) {
        var body=link(h,POS,false,Direction.EAST);fuel(h,body,100);body.port(Direction.EAST).extractEnergy(7,false);
        var saved=body.saveWithoutMetadata();var old=body.port(null);h.setBlock(POS,Blocks.AIR);body.recover();
        var drops=h.getLevel().getEntitiesOfClass(ItemEntity.class,new AABB(h.absolutePos(POS)).inflate(.6));
        h.assertTrue(drops.size()==1&&old.getEnergyStored()==0&&BlockItem.getBlockEntityData(drops.get(0).getItem()).get(EnergyLinkEntity.STATE)
                .equals(saved.get(EnergyLinkEntity.STATE)),"Dismantling emits one recoverable body carrying energy and fractional loss, with no usable detached lease");
        var replacement=link(h,POS,false,Direction.EAST);replacement.load(BlockItem.getBlockEntityData(drops.get(0).getItem()));
        h.assertTrue(replacement.stored()==93&&replacement.lossRemainder()==7,"A replacement body restores the exact actual charge");
        var corrupt=replacement.saveWithoutMetadata();corrupt.getCompound(EnergyLinkEntity.STATE).putString("Unknown","keep");replacement.load(corrupt);
        h.assertTrue(replacement.quarantined()&&replacement.port(null).receiveEnergy(1,false)==0
                &&corrupt.get(EnergyLinkEntity.STATE).equals(replacement.saveWithoutMetadata().get(EnergyLinkEntity.STATE)),"Unknown fields remain losslessly quarantined and inert");h.succeed();
    }
    @GameTest(template="empty",batch="porcelain_grid")
    public static void fullAndRefusingSinksKeepTheirUnspentCharge(GameTestHelper h) {
        var body=link(h,POS,false,Direction.EAST);fuel(h,body,128);
        var sink=new Sink(null,null);sink.limit=0;
        TestStackData.setEnergyCapability(h.getLevel(),body.getBlockPos().east(),sink);body.tick();
        h.assertTrue(body.stored()==128&&body.lossRemainder()==0&&body.deliveredThisTick()==0&&body.dissipatedThisTick()==0,
                "A receiver accepting less than its preview returns every unused FE and heating charge");
        var state=body.saveWithoutMetadata();body.tick();
        h.assertTrue(state.equals(body.saveWithoutMetadata()),"Repeated same-tick callbacks cannot deliver twice or advance the saved cursor");
        long time=h.getLevel().getGameTime();
        try {
            next(h);sink.stored=1024;sink.limit=1024;body.tick();
            h.assertTrue(body.stored()==128&&body.lossRemainder()==0&&body.deliveredThisTick()==0&&body.dissipatedThisTick()==0,
                    "A full actual destination leaves the entire source account available");h.succeed();
        } finally {((net.minecraft.world.level.storage.ServerLevelData)h.getLevel().getLevelData()).setGameTime(time);}
    }
    @GameTest(template="empty",batch="porcelain_grid")
    public static void aClosedLoopOnlyMovesItsOriginalFundedEnergy(GameTestHelper h) {
        var a=link(h,POS,false,Direction.EAST);var b=link(h,POS.east(),false,Direction.SOUTH);
        var c=link(h,POS.east().south(),false,Direction.WEST);var d=link(h,POS.south(),false,Direction.NORTH);
        fuel(h,a,128);long time=h.getLevel().getGameTime();int heat=0;
        try {
            for(int tick=0;tick<24;tick++){next(h);for(var body:List.of(a,b,c,d)){body.tick();heat+=body.dissipatedThisTick();}}
            h.assertTrue(a.stored()+b.stored()+c.stored()+d.stored()+heat==128&&heat>0,
                    "Every closed-loop hop is paid from the original reserve with explicit heating");h.succeed();
        } finally {((net.minecraft.world.level.storage.ServerLevelData)h.getLevel().getLevelData()).setGameTime(time);}
    }
    @GameTest(template="empty",batch="porcelain_grid")
    public static void rotationAndChunkLifecycleRevokeOldPortsWithoutResettingBudgets(GameTestHelper h) {
        var body=link(h,POS,false,Direction.EAST);var original=body.port(Direction.WEST);fuel(h,body,128);
        h.assertTrue(body.turn(Direction.UP)&&original.getEnergyStored()==0&&original.receiveEnergy(1,false)==0,
                "Turning retires every held direction lease");
        h.assertTrue(body.port(Direction.UP).canExtract()&&!body.port(Direction.UP).canReceive()
                &&body.port(Direction.WEST).receiveEnergy(1,false)==0,
                "The new output faces upward and rotation keeps the already-spent receive budget");
        var held=body.port(null);var state=body.saveWithoutMetadata();body.onChunkUnloaded();
        h.assertTrue(held.getEnergyStored()==0&&held.extractEnergy(1,false)==0&&body.port(null).receiveEnergy(1,false)==0,
                "Unloaded conductors expose no live energy route");
        body.onLoad();
        h.assertTrue(state.equals(body.saveWithoutMetadata())&&body.stored()==128&&body.port(Direction.WEST).receiveEnergy(1,false)==0,
                "Loading restores availability without erasing storage, direction, fractional loss or tick limits");h.succeed();
    }
    private static final class Sink implements IEnergyStorage {
        private Runnable preview,commit;private int stored,limit=1024;
        Sink(Runnable preview,Runnable commit){this.preview=preview;this.commit=commit;}
        @Override public int receiveEnergy(int max,boolean simulate){
            if(simulate&&preview!=null){var r=preview;preview=null;r.run();}
            if(!simulate&&commit!=null){var r=commit;commit=null;r.run();}
            int amount=Math.min(Math.max(0,max),simulate?1024:Math.min(limit,1024-stored));if(!simulate)stored+=amount;return amount;
        }
        @Override public int extractEnergy(int max,boolean simulate){return 0;}
        @Override public int getEnergyStored(){return stored;}
        @Override public int getMaxEnergyStored(){return 1024;}
        @Override public boolean canReceive(){return true;}
        @Override public boolean canExtract(){return false;}
    }
}
