package org.astratech.content.ceramics;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.chemistry.LimeVesselProcess;
import org.astratech.content.geology.NaturalFeedstockProcessing;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.kiln.KilnStructure;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.nativepower.*;
import org.astratech.content.processing.*;
import org.astratech.content.standardization.*;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.*;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;
import static org.astratech.content.geology.ores.MineralDeposits.amount;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class CeramicWorkshopGameTests {
    private static final long KG = CeramicProcess.KG;
    private static final BlockPos SITE = new BlockPos(4, 2, 4);
    private static ItemStack packet(MaterialLedger contents) { return ImpurityMaterials.create(contents); }
    private static MaterialComposition sum(List<ItemStack> stacks) {
        var result = MaterialComposition.ZERO;
        for (var stack : stacks) if (!stack.isEmpty()) result = result.plus(MaterialProfiles.require(stack).times(stack.getCount()));
        return result;
    }
    private static CeramicWorkshopEntity place(GameTestHelper h, BlockPos p, boolean kiln) {
        if (kiln) {
            for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) for (int z = 0; z <= 2; z++)
                h.setBlock(p.offset(x,y,z), ModContent.KILN_BRICKS.get());
            h.setBlock(p.south(), Blocks.AIR); h.setBlock(p.south().above(), ChemistryContent.LIME_KILN_GAS_HOOD.get());
        } else {
            for (int x=-1;x<=1;x++) for(int z=0;z<=1;z++) h.setBlock(p.offset(x,-1,z), Blocks.COBBLESTONE);
            for(int x=-1;x<=1;x++) h.setBlock(p.offset(x,0,1),Blocks.BARREL);
            h.setBlock(p.west(),MineralProcessingContent.FINE_CHUTE.get());
            h.setBlock(p.east(),MineralProcessingContent.COARSE_CHUTE.get());
            h.setBlock(p.above(),MineralProcessingContent.SIZING_SCREEN.get());
        }
        h.setBlock(p,(kiln?CeramicsContent.KILN.get():CeramicsContent.WASHER.get()).defaultBlockState().setValue(CeramicWorkshopBlock.FACING,Direction.NORTH));
        var entity=(CeramicWorkshopEntity)h.getLevel().getBlockEntity(h.absolutePos(p));
        h.assertTrue(entity.inspect().formed(),"The documented multiblock must form");return entity;
    }
    private static void nextTick(GameTestHelper h) { ((net.minecraft.world.level.storage.ServerLevelData)h.getLevel().getLevelData()).setGameTime(h.getLevel().getGameTime()+1); }
    private static void load(GameTestHelper h,CeramicWorkshopEntity machine,int slot,ItemStack stack) {
        h.assertTrue(machine.items().insertItem(slot,stack,false).isEmpty(),"Load actual ceramic input "+slot+" "+stack);
    }
    private static List<ItemStack> collect(CeramicWorkshopEntity machine) {
        var result=new ArrayList<ItemStack>();
        for(int slot=CeramicWorkshopEntity.OUTPUT;slot<CeramicWorkshopEntity.SLOTS;slot++){
            var item=machine.items().extractItem(slot,64,false);if(!item.isEmpty())result.add(item);
        }return result;
    }
    private static List<ItemStack> run(GameTestHelper h,CeramicWorkshopEntity machine,CeramicProcess.Mode mode,ItemStack... inputs) {
        h.assertTrue(machine.selectMode(mode),"Select empty ceramic station mode "+mode);
        var all=new ArrayList<ItemStack>();for(int i=0;i<3;i++)all.add(i<inputs.length?inputs[i]:ItemStack.EMPTY);
        var plan=CeramicProcess.prepare(mode,all);h.assertTrue(plan!=null,"Actual sources supply "+mode);
        for(int i=0;i<inputs.length;i++)if(!inputs[i].isEmpty())load(h,machine,i,inputs[i]);
        for(int i=0;i<plan.ticks();i++){nextTick(h);if(mode.heated)machine.fireTick();else
            h.assertTrue(machine.receiveWork(4,Direction.NORTH,false)==1,"Every accepted mechanical step is charged");}
        h.assertTrue(machine.result()==ProcessingBatch.TickResult.COMPLETED,"Complete actual ceramic station "+mode);
        return collect(machine);
    }
    private static ItemStack take(List<ItemStack> bank, Predicate<ItemStack> predicate) {
        for(int i=0;i<bank.size();i++)if(predicate.test(bank.get(i)))return bank.remove(i);
        throw new IllegalStateException("Missing actual route output");
    }
    private static boolean phase(ItemStack stack,String id) {
        var ledger=CeramicProcess.packet(stack);return !ledger.equals(MaterialLedger.EMPTY)
                && ledger.amountsMicrograms().keySet().stream().allMatch(lot->lot.identity().equals(MineralDeposits.phase(id)));
    }
    private static <T extends Comparable<T>> net.minecraft.world.level.block.state.BlockState property(
            net.minecraft.world.level.block.state.BlockState state,
            net.minecraft.world.level.block.state.properties.Property<T> property, String value) {
        return state.setValue(property, property.getValue(value).orElseThrow());
    }

    @GameTest(template="empty",batch="ceramic_plans")
    public static void realMachineAndBrickRecipesHaveCompleteBillsWithEitherOpeningSetting(GameTestHelper h) {
        try(var players=new GameTestPlayers(h)){var p=players.create();h.setBlock(SITE,Blocks.CRAFTING_TABLE);
            for(String key:List.of("mineral_washing_trough","ceramic_kiln","mullite_bricks")){
                var recipe=h.getLevel().getRecipeManager().byKey(net.minecraft.resources.ResourceLocation.parse("astratech:"+key)).orElseThrow();
                ((MassAuditableRecipe)recipe).audit(h.getLevel().registryAccess());
                var menu=new net.minecraft.world.inventory.CraftingMenu(62,p.getInventory(),net.minecraft.world.inventory.ContainerLevelAccess.create(h.getLevel(),h.absolutePos(SITE)));
                p.containerMenu=menu;var bill=new ArrayList<ItemStack>();
                for(int i=0;i<9;i++){
                    String id=switch(key){
                        case "mineral_washing_trough" -> switch(i){case 0,2,3,5->"minecraft:oak_planks";case 1->"astratech:iron_plate";case 4->"astratech:bronze_rod";case 7->"minecraft:gravel";default->"minecraft:air";};
                        case "ceramic_kiln" -> i<3?"astratech:fired_lining":i==4?"minecraft:gravel":"minecraft:air";
                        default -> i==0||i==1||i==3||i==4?"astratech:mullite_firebrick":"minecraft:air";};
                    var item=new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(id)));
                    menu.getSlot(i+1).set(item);if(!item.isEmpty())bill.add(item.copy());
                }
                menu.clicked(0,0,net.minecraft.world.inventory.ClickType.PICKUP,p);var product=menu.getCarried();
                h.assertTrue(!product.isEmpty()&&net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(product.getItem()).getPath().equals(key)
                        &&product.getCount()==1&&MaterialProfiles.require(product).equals(sum(bill)),"Actual crafted ceramic equipment and four-brick block close their complete BOM");
                for(int i=1;i<=9;i++)h.assertTrue(!menu.getSlot(i).hasItem(),"Consume all actual recipe parts once");
                menu.setCarried(ItemStack.EMPTY);p.closeContainer();
            }
        }h.succeed();
    }
    @GameTest(template="empty",batch="ceramic_plans")
    public static void displayedWorkshopBlueprintsBuildTheActualRequiredStructures(GameTestHelper h) throws java.io.IOException {
        try (var stream = CeramicWorkshopGameTests.class.getResourceAsStream("/assets/astratech/technology/nodes.json")) {
            h.assertTrue(stream != null, "Read the actual player-facing structure resource");
            var tree = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            int checked = 0;
            for (var entry : tree.getAsJsonArray("structures")) {
                var structure = entry.getAsJsonObject();
                String id = structure.get("id").getAsString();
                if (!id.equals("mineral_washing_trough") && !id.equals("ceramic_kiln")) continue;
                var layers = structure.getAsJsonArray("layers");
                var mapping = structure.getAsJsonObject("mapping");
                BlockPos controller = null;
                for (int y = 0; y < layers.size(); y++) {
                    var rows = layers.get(y).getAsJsonArray();
                    for (int z = 0; z < rows.size(); z++) {
                        String row = rows.get(z).getAsString();
                        for (int x = 0; x < row.length(); x++) {
                            String symbol = row.substring(x, x + 1);
                            if (!mapping.has(symbol)) continue;
                            String value = mapping.get(symbol).getAsString();
                            String blockId = value.contains("[") ? value.substring(0, value.indexOf('[')) : value;
                            var block = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse(blockId));
                            var state = block.defaultBlockState();
                            if (value.contains("facing=")) {
                                String direction = value.substring(value.indexOf("facing=") + 7, value.indexOf(']'));
                                state = property(state, block.getStateDefinition().getProperty("facing"), direction);
                            }
                            var position = SITE.offset(x, y, -z);
                            h.setBlock(position, state);
                            if (symbol.equals("0")) controller = position;
                        }
                    }
                }
                h.assertTrue(controller != null && ((CeramicWorkshopEntity) h.getLevel().getBlockEntity(h.absolutePos(controller))).inspect().formed(),
                        "The displayed blueprint forms the actual " + id + " without reversing the chutes");
                checked++;
            }
            h.assertTrue(checked == 2, "Validate both new player-facing blueprints");
        }
        h.succeed();
    }
    @GameTest(template="empty",batch="ceramic_plans")
    public static void allFourNaturalCrusherFeedsWashWithExactLotsAndScavenging(GameTestHelper h) {
        for(var source:NaturalFeedstockProcessing.feedstocks()){
            var raw=new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(source.item()));
            var crushed=MineralProcessingContent.findRecipe(raw).orElseThrow().products().get(0);
            var water=packet(CeramicProcess.water(CeramicProcess.WASH_WATER+7));var before=crushed.copy();
            var plan=CeramicProcess.prepare(CeramicProcess.Mode.WASH,List.of(crushed,water,ItemStack.EMPTY));
            h.assertTrue(plan!=null&&plan.ticks()==320&&ItemStack.matches(before,crushed),"Use each real non-mutating crusher output");
            h.assertTrue(sum(plan.products()).equals(sum(List.of(crushed,water))),"Keep every solid and water microgram");
            h.assertTrue(plan.products().stream().anyMatch(s->ItemStack.matches(s,water)),"Return the actual water lot and carrier");
            var rejects=plan.products().stream().filter(s->MaterialProfiles.identity(s).orElse(null)==CeramicProcess.TAILINGS
                    || CeramicProcess.packet(s).amountsMicrograms().keySet().stream().anyMatch(l->l.identity().equals(CeramicProcess.TAILINGS))).findFirst().orElseThrow();
            var again=CeramicProcess.prepare(CeramicProcess.Mode.WASH,List.of(rejects,water,ItemStack.EMPTY));
            h.assertTrue(again!=null&&sum(again.products()).equals(sum(List.of(rejects,water))),"Actual rejects remain a useful, closed scavenging feed");
        }h.succeed();
    }
    @GameTest(template="empty",batch="ceramic_plans")
    public static void unrelatedMetadataRawBlocksAndUnassayedMixturesRemainUntouched(GameTestHelper h) {
        var source=NaturalFeedstockProcessing.feedstocks().get(0);var valid=packet(source.contents());
        var modified=valid.copy();modified.getOrCreateTag().putBoolean("fixture",true);
        for(var bad:List.of(modified,valid.copyWithCount(2),new ItemStack(Items.DIRT),packet(amount("kaolinite",516*KG)),
                packet(amount("kaolinite",516*KG).plus(amount("copper",1))))){
            var before=bad.copy();h.assertTrue(CeramicProcess.prepare(CeramicProcess.Mode.WASH,
                    List.of(bad,packet(CeramicProcess.water(CeramicProcess.WASH_WATER)),ItemStack.EMPTY))==null&&ItemStack.matches(bad,before),
                    "Do not infer an assay or erase unsupported data");
        }h.succeed();
    }
    @GameTest(template="empty",batch="ceramic_plans")
    public static void thermalCatalogueAndOversizeColdStockKeepAllProducts(GameTestHelper h) {
        int count=0;
        for(var route:MineralProcesses.reactions()){
            if (!route.reagent().isEmpty() || !java.util.Set.of("calcine", "dehydrate", "sinter").contains(route.method())) continue;
            var feed=packet(amount(route.feed(),route.inputs().get(route.feed())*1000));
            if(!CeramicProcess.accepts(CeramicProcess.Mode.CALCINE,0,feed))continue;
            var plan=CeramicProcess.prepare(CeramicProcess.Mode.CALCINE,List.of(feed,ItemStack.EMPTY,ItemStack.EMPTY));
            h.assertTrue(plan!=null&&sum(plan.products()).equals(sum(List.of(feed))),"Every supported mineral transformation closes "+route.feed());
            count++;
        }
        h.assertTrue(count==26,"Cover all 26 supported carbonate, hydrate and aluminosilicate routes, with calcite tested separately");
        var big=packet(amount("kaolinite",2_580*KG));
        var plan=CeramicProcess.prepare(CeramicProcess.Mode.CALCINE,List.of(big,ItemStack.EMPTY,ItemStack.EMPTY));
        var original=CeramicProcess.packet(big);var cold=original.partition(CeramicProcess.MAX_CHARGE).remainder();
        h.assertTrue(plan!=null&&plan.products().stream().anyMatch(s->CeramicProcess.packet(s).equals(cold)),"Retain the actual original cold lot beyond the 1200 kg chamber capacity");
        h.succeed();
    }
    @GameTest(template="empty",batch="ceramic_plans")
    public static void recoveredCalciteSuppliesExistingSlakingAndSilicaSuppliesBodyForming(GameTestHelper h) {
        var gravel=NaturalFeedstockProcessing.feedstocks().stream().filter(s->s.item().getPath().equals("gravel")).findFirst().orElseThrow();
        var washed=CeramicProcess.prepare(CeramicProcess.Mode.WASH,List.of(packet(gravel.contents()),
                packet(CeramicProcess.water(CeramicProcess.WASH_WATER)),ItemStack.EMPTY));
        var calcite=washed.products().stream().filter(s->phase(s,"calcium_carbonate")).findFirst().orElseThrow();
        var lime=CeramicProcess.prepare(CeramicProcess.Mode.CALCINE,List.of(calcite,ItemStack.EMPTY,ItemStack.EMPTY));
        var quicklime=lime.products().stream().filter(s->phase(s,"calcium_oxide")).findFirst().orElseThrow();
        var slake=LimeVesselProcess.prepare(List.of(quicklime,packet(CeramicProcess.water(1_000*KG)),ItemStack.EMPTY));
        h.assertTrue(slake!=null,"New recovered carbonate supplies the existing actual slaking consumer");h.succeed();
    }
    @GameTest(template="empty",batch="ceramic_machine")
    public static void shaftSimulationSourceDebitOutputCopiesAndSameTickReload(GameTestHelper h) {
        var machine=place(h,SITE,false);var feed=packet(NaturalFeedstockProcessing.feedstocks().get(0).contents());
        load(h,machine,0,feed);load(h,machine,1,packet(CeramicProcess.water(CeramicProcess.WASH_WATER)));
        var before=machine.saveWithoutMetadata();var old=machine.items();
        h.assertTrue(machine.receiveWork(4,Direction.NORTH,true)==1&&before.equals(machine.saveWithoutMetadata()),"Simulation has no inventory, work or clock writes");
        for(var wrong:List.of(Direction.SOUTH,Direction.UP,Direction.EAST))h.assertTrue(machine.receiveWork(4,wrong,false)==0,"Only the front accepts work");
        var leaked=old.getStackInSlot(0);leaked.shrink(1);h.assertTrue(!old.getStackInSlot(0).isEmpty(),"Item access is a copy");
        h.setBlock(SITE.north(2),NativePowerContent.HAND_DRIVE.get().defaultBlockState().setValue(NativePowerBlock.FACING,Direction.SOUTH));
        h.setBlock(SITE.north(),NativePowerContent.NATIVE_SHAFT.get().defaultBlockState().setValue(NativePowerBlock.FACING,Direction.SOUTH));
        var source=(NativePowerBlockEntity)h.getLevel().getBlockEntity(h.absolutePos(SITE.north(2)));
        var p=h.makeMockPlayer();p.setPos(source.getBlockPos().getCenter());h.assertTrue(source.crank(p),"Fund a real native source");
        int credit=source.storedWork();h.assertTrue(NativePowerNetwork.offer(source,4,false).accepted()==1&&source.storedWork()==credit-1&&machine.progress()==1,"Only one accepted step debits the actual source");
        var saved=machine.saveWithoutMetadata();machine.load(saved);
        h.assertTrue(!machine.quarantined()&&saved.equals(machine.saveWithoutMetadata())
                &&old.insertItem(0,feed,false).equals(feed)&&old.getStackInSlot(0).isEmpty()
                &&NativePowerNetwork.offer(source,4,false).accepted()==0,"Reload retains paid work, revokes old handles and denies duplicate same-tick work");
        h.succeed();
    }
    @GameTest(template="empty",batch="ceramic_machine")
    public static void blockedOutputsAndMissingStructureDoNotBurnOrChargeWork(GameTestHelper h) {
        var machine=place(h,SITE,true);load(h,machine,0,packet(amount("kaolinite",774*KG)));load(h,machine,2,new ItemStack(Items.CHARCOAL));
        h.setBlock(SITE.south().above(),Blocks.AIR);var before=machine.saveWithoutMetadata();machine.fireTick();
        h.assertTrue(before.equals(machine.saveWithoutMetadata()),"A missing hood consumes no fuel or work");
        h.setBlock(SITE.south().above(),ChemistryContent.LIME_KILN_GAS_HOOD.get());
        var saved=machine.saveWithoutMetadata();var inventory=new ItemStackHandler(CeramicWorkshopEntity.SLOTS);
        inventory.deserializeNBT(saved.getCompound(CeramicWorkshopEntity.STATE_KEY).getCompound("Inventory"));
        for(int i=3;i<11;i++)inventory.setStackInSlot(i,packet(amount("copper",i)));
        saved.getCompound(CeramicWorkshopEntity.STATE_KEY).put("Inventory",inventory.serializeNBT());machine.load(saved);
        h.assertTrue(!machine.quarantined(),"A full valid saved output inventory remains recoverable");
        before=machine.saveWithoutMetadata();machine.fireTick();h.assertTrue(before.equals(machine.saveWithoutMetadata()),"A full output reservation consumes no fuel or work");h.succeed();
    }
    @GameTest(template="empty",batch="ceramic_machine")
    public static void ignitionBurnsOnceReloadKeepsHeatAndRemovalSavesTheWholeCharge(GameTestHelper h) {
        long originalTime = h.getLevel().getGameTime();
        try {
            var machine=place(h,SITE,true);load(h,machine,0,packet(amount("kaolinite",774*KG)));load(h,machine,2,new ItemStack(Items.CHARCOAL,2));
            machine.fireTick();h.assertTrue(machine.progress()==1&&machine.items().getStackInSlot(2).getCount()==1
                    &&CeramicProcess.packet(machine.items().getStackInSlot(11)).equals(CeramicProcess.flue()),"Ignition creates exact flue and ash and burns just one real charcoal");
            var saved=machine.saveWithoutMetadata();var old=machine.items();machine.load(saved);machine.fireTick();
            h.assertTrue(!machine.quarantined()&&saved.equals(machine.saveWithoutMetadata())&&old.getStackInSlot(2).isEmpty(),"Same-tick reload cannot burn again or leave an old capability live");
            nextTick(h);machine.fireTick();h.assertTrue(machine.progress()==2&&machine.items().getStackInSlot(2).getCount()==1,"The saved paid heat serves only its original charge");
            saved=machine.saveWithoutMetadata();h.setBlock(SITE,Blocks.AIR);machine.recoverOnRemoval();
            var drops=h.getLevel().getEntitiesOfClass(ItemEntity.class,new AABB(h.absolutePos(SITE)).inflate(.5));
            h.assertTrue(drops.size()==1&&BlockItem.getBlockEntityData(drops.get(0).getItem()).getCompound(CeramicWorkshopEntity.STATE_KEY)
                    .equals(saved.getCompound(CeramicWorkshopEntity.STATE_KEY))&&machine.items().getStackInSlot(0).isEmpty(),"Dismantle once with complete original batch, emissions, fuel and paid work");h.succeed();
        } finally {
            ((net.minecraft.world.level.storage.ServerLevelData) h.getLevel().getLevelData()).setGameTime(originalTime);
        }
    }
    @GameTest(template="empty",batch="ceramic_machine")
    public static void malformedPaidStateAndForeignLotsAreQuarantinedLosslessly(GameTestHelper h) {
        var machine=place(h,SITE,true);var saved=machine.saveWithoutMetadata();
        var clean = saved.copy();
        saved.getCompound(CeramicWorkshopEntity.STATE_KEY).putString("unrecognized","retain");
        machine.load(saved);h.assertTrue(machine.quarantined()&&saved.getCompound(CeramicWorkshopEntity.STATE_KEY)
                .equals(machine.saveWithoutMetadata().getCompound(CeramicWorkshopEntity.STATE_KEY)),"Retain unrecognized source data exactly");
        h.assertTrue(machine.items().insertItem(2,new ItemStack(Items.CHARCOAL),false).getCount()==1,"Quarantine is closed to automation");
        machine.load(clean);
        var emptyWork = clean.getCompound(CeramicWorkshopEntity.STATE_KEY).getCompound("Batch").copy();
        load(h,machine,0,packet(amount("kaolinite",774*KG)));load(h,machine,2,new ItemStack(Items.CHARCOAL));
        machine.fireTick();h.assertTrue(machine.progress()==1,"Start a real paid charge before checking malformed work");
        saved = machine.saveWithoutMetadata();
        saved.getCompound(CeramicWorkshopEntity.STATE_KEY).put("Batch",emptyWork);
        machine.load(saved);
        h.assertTrue(machine.quarantined() && saved.getCompound(CeramicWorkshopEntity.STATE_KEY)
                .equals(machine.saveWithoutMetadata().getCompound(CeramicWorkshopEntity.STATE_KEY)),
                "An orphaned heat record cannot grant free firing and preserves every source field");
        h.succeed();
    }
    @GameTest(template="empty",batch="ceramic_machine")
    public static void newRefractoryIsAnActualLiningSubstitute(GameTestHelper h) {
        var machine=place(h,SITE,true);
        for(int y=-1;y<=1;y++)for(int x=-1;x<=1;x++)for(int z=0;z<=2;z++){
            var p=SITE.offset(x,y,z);if(h.getLevel().getBlockState(h.absolutePos(p)).is(ModContent.KILN_BRICKS.get()))h.setBlock(p,CeramicsContent.MULLITE_BRICKS.get());
        }
        h.assertTrue(machine.inspect().formed(),"Mullite forms the ceramic kiln shell");
        h.setBlock(SITE,org.astratech.content.tinbronze.TinBronzeContent.METALLURGICAL_RETORT.get().defaultBlockState());
        h.assertTrue(org.astratech.content.tinbronze.MetallurgicalRetortStructure.inspect(h.getLevel(),h.absolutePos(SITE),Direction.NORTH).formed(),"Mullite forms the actual bronze retort shell");
        h.setBlock(SITE,org.astratech.content.steel.SteelContent.STEEL_RETORT.get().defaultBlockState());
        h.assertTrue(org.astratech.content.steel.SteelRetortStructure.inspect(h.getLevel(),h.absolutePos(SITE),Direction.NORTH).formed(),"Mullite forms the actual steel retort shell");
        h.setBlock(SITE,ModContent.REDUCTION_KILN.get().defaultBlockState());h.setBlock(SITE.south().above(),Blocks.AIR);
        h.assertTrue(KilnStructure.isFormed(h.getLevel(),h.absolutePos(SITE),Direction.NORTH),"Mullite forms the actual reduction kiln shell");h.succeed();
    }
    @GameTest(template="empty",batch="ceramic_route",timeoutTicks=400)
    public static void twoCrushedSoilsProduceTheFirstRealFirebrickAndCloseAllFourHeats(GameTestHelper h) {
        long originalTime = h.getLevel().getGameTime();
        try {
            var washer=place(h,SITE,false);var kiln=place(h,SITE.east(6),true);
            var dirt=NaturalFeedstockProcessing.feedstocks().stream().filter(s->s.item().getPath().equals("dirt")).findFirst().orElseThrow();
            var crushed=MineralProcessingContent.findRecipe(new ItemStack(Items.DIRT)).orElseThrow().products().get(0);
            var initial=CeramicProcess.water(CeramicProcess.WASH_WATER).elementalComposition().plus(dirt.contents().elementalComposition().times(2));
            var bank=new ArrayList<ItemStack>();var rinse=packet(CeramicProcess.water(CeramicProcess.WASH_WATER));
            for(int i=0;i<2;i++){bank.addAll(run(h,washer,CeramicProcess.Mode.WASH,crushed.copy(),rinse));if(i==0)rinse=take(bank,s->ItemStack.matches(s,packet(CeramicProcess.water(CeramicProcess.WASH_WATER))));}
            var clay1=take(bank,s->phase(s,"kaolinite"));var clay2=take(bank,s->phase(s,"kaolinite"));
            BlockPos sp=SITE.north(4);h.setBlock(sp.below(),Blocks.STONE);h.setBlock(sp,MaterialBlocks.PROCESS_SCALE.get().defaultBlockState().setValue(ProcessScaleBlock.FACING,Direction.NORTH));
            h.setBlock(sp.above(),MaterialBlocks.PORTIONING_UNIT.get());var scale=(ProcessScaleEntity)h.getLevel().getBlockEntity(h.absolutePos(sp));
            try(var players=new GameTestPlayers(h)){var p=players.create();p.setPos(scale.getBlockPos().getCenter());
                for(int i=0;i<25&&!scale.saveWithoutMetadata().getCompound("ProcessScale").getString("Program").equals("CERAMIC_KAOLINITE");i++)scale.select(p);
                h.assertTrue(scale.items(Direction.NORTH).insertItem(0,clay1,false).isEmpty()&&scale.items(Direction.NORTH).insertItem(3,clay2,false).isEmpty(),"Pool two real recovered clay lots through the actual secondary inlet");
                h.assertTrue(scale.receiveWork(1,Direction.SOUTH,false)==1,"Pay the actual metering stroke");
                var dose=scale.items(Direction.DOWN).extractItem(1,1,false);h.assertTrue(CeramicProcess.packet(dose).totalMicrograms()==774*KG,"Obtain the complete 774 kg kaolinite charge");
                p.setShiftKeyDown(true);scale.interact(p,ItemStack.EMPTY);p.setShiftKeyDown(false);
                for(int i=0;i<p.getInventory().items.size();i++){var item=p.getInventory().removeItemNoUpdate(i);if(!item.isEmpty())bank.add(item);}
                bank.addAll(run(h,kiln,CeramicProcess.Mode.CALCINE,dose,ItemStack.EMPTY,new ItemStack(Items.CHARCOAL)));
            }
            bank.addAll(run(h,kiln,CeramicProcess.Mode.CALCINE,take(bank,s->phase(s,"metakaolin")),ItemStack.EMPTY,new ItemStack(Items.CHARCOAL)));
            bank.addAll(run(h,washer,CeramicProcess.Mode.MIX,take(bank,s->phase(s,"mullite")),take(bank,s->phase(s,"silicon_dioxide")),take(bank,s->phase(s,"water"))));
            var wet=take(bank,s->CeramicProcess.accepts(CeramicProcess.Mode.DRY_BODY,0,s));
            bank.addAll(run(h,kiln,CeramicProcess.Mode.DRY_BODY,wet,ItemStack.EMPTY,new ItemStack(Items.CHARCOAL)));
            var dry=take(bank,s->CeramicProcess.accepts(CeramicProcess.Mode.FIRE_BRICKS,0,s));
            bank.addAll(run(h,kiln,CeramicProcess.Mode.FIRE_BRICKS,dry,ItemStack.EMPTY,new ItemStack(Items.CHARCOAL)));
            h.assertTrue(bank.stream().filter(s->s.is(CeramicsContent.FIREBRICK.get())).count()==1,"The actual two-soil workshop route yields one usable firebrick");
            h.assertTrue(sum(bank).equals(initial.plus(MaterialProfiles.require(new ItemStack(Items.CHARCOAL)).times(4))
                    .plus(CeramicProcess.air().elementalComposition().times(4))),"Close both soils, reusable rinse, metering tail, all intermediates and four complete fuel/air charges");
            h.succeed();
        } finally {
            ((net.minecraft.world.level.storage.ServerLevelData) h.getLevel().getLevelData()).setGameTime(originalTime);
        }
    }
    @GameTest(template="empty",batch="ceramic_natural",timeoutTicks=600)
    public static void naturalTicksCalcineWithoutAnElectricSupplyAndKeepTheActualWater(GameTestHelper h) {
        var kiln=place(h,SITE,true);var feed=packet(amount("kaolinite",774*KG));
        load(h,kiln,0,feed);load(h,kiln,2,new ItemStack(Items.CHARCOAL));
        h.onEachTick(()->{if(kiln.result()!=ProcessingBatch.TickResult.COMPLETED)return;
            var products=collect(kiln);
            h.assertTrue(products.stream().anyMatch(s->phase(s,"metakaolin")&&CeramicProcess.packet(s).totalMicrograms()==666*KG)
                    &&products.stream().anyMatch(s->phase(s,"water")&&CeramicProcess.packet(s).totalMicrograms()==108*KG),
                    "Natural server ticks yield actual metakaolin and reaction water without FE");
            h.assertTrue(sum(products).equals(sum(List.of(feed,new ItemStack(Items.CHARCOAL))).plus(CeramicProcess.air().elementalComposition())),
                    "Natural-tick outputs close fuel, air and the original mineral");h.succeed();});
    }
}
