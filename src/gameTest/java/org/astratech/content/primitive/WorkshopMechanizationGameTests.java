package org.astratech.content.primitive;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class WorkshopMechanizationGameTests {
    private static final BlockPos SITE = new BlockPos(4, 3, 4);
    private static ItemStack packet(MaterialLedger ledger) { return ImpurityMaterials.create(ledger); }
    private static NonNullList<ItemStack> slots(CompoundTag saved, int count) {
        var result = NonNullList.withSize(count, ItemStack.EMPTY); ContainerHelper.loadAllItems(saved, result); return result;
    }
    private static MaterialComposition sum(List<ItemStack> items) {
        var sum = MaterialComposition.ZERO;
        for (var item : items) if (!item.isEmpty()) sum = sum.plus(MaterialProfiles.require(item).times(item.getCount()));
        return sum;
    }
    private static BloomeryEntity bloomery(GameTestHelper h, BlockPos pos) {
        h.setBlock(pos.below(2), Blocks.STONE); h.setBlock(pos.below(), Blocks.CAMPFIRE);
        h.setBlock(pos, PrimitiveStartContent.BLOOMERY.get());
        return (BloomeryEntity) h.getLevel().getBlockEntity(h.absolutePos(pos));
    }
    private static PotteryHearthEntity hearth(GameTestHelper h) {
        h.setBlock(SITE.below(2), Blocks.STONE); h.setBlock(SITE.below(), Blocks.CAMPFIRE);
        h.setBlock(SITE, PrimitiveStartContent.HEARTH.get());
        return (PotteryHearthEntity) h.getLevel().getBlockEntity(h.absolutePos(SITE));
    }
    private static WorkshopActuatorEntity actuator(GameTestHelper h, BlockPos target, Direction axis, boolean hammer) {
        var pos = target.relative(axis.getOpposite());
        h.setBlock(pos, Blocks.AIR); h.setBlock(pos.below(), Blocks.STONE); h.setBlock(pos.above(), Blocks.AIR);
        h.setBlock(pos, (hammer ? PrimitiveStartContent.HELVE_HAMMER.get() : PrimitiveStartContent.SHAFT_BELLOWS.get())
                .defaultBlockState().setValue(WorkshopActuatorBlock.FACING, axis));
        return (WorkshopActuatorEntity) h.getLevel().getBlockEntity(h.absolutePos(pos));
    }
    private static NativePowerBlockEntity drive(GameTestHelper h, BlockPos target, Direction axis) {
        var pos = target.relative(axis.getOpposite(), 3);
        h.setBlock(pos, NativePowerContent.HAND_DRIVE.get().defaultBlockState().setValue(NativePowerBlock.FACING, axis));
        h.setBlock(target.relative(axis.getOpposite(), 2), NativePowerContent.NATIVE_SHAFT.get().defaultBlockState().setValue(NativePowerBlock.FACING, axis));
        return (NativePowerBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(pos));
    }
    private static void install(GameTestHelper h, WorkshopActuatorEntity actuator, ServerPlayer player, ItemStack tool) {
        player.setPos(actuator.getBlockPos().getCenter()); player.setItemInHand(InteractionHand.MAIN_HAND, tool); actuator.interact(player);
        h.assertTrue(tool.isEmpty() && !actuator.installedTool().isEmpty(), "Install the actual tool");
    }
    private static CompoundTag hotBloom(String stage, ItemStack stock, long now) {
        var tag = new CompoundTag(); tag.putString("Stage", stage); tag.putLong("HotUntil", now + 400);
        var slots = NonNullList.withSize(8, ItemStack.EMPTY); slots.set(0, stock);
        slots.set(2, packet(HearthCopper.REDUCTANT)); slots.set(3, packet(HearthCopper.FLUE)); slots.set(4, packet(HearthCopper.ASH));
        ContainerHelper.saveAllItems(tag, slots); return tag;
    }

    @GameTest(template = "empty", batch = "workshop_mechanization")
    public static void realRecipesUseExactAssemblyBillsAndOpeningRule(GameTestHelper h) {
        h.assertTrue(System.getProperty("astratech.test.primitiveExpected") == null
                || PrimitiveStartConfig.enabled() == Boolean.parseBoolean(System.getProperty("astratech.test.primitiveExpected")), "Server opening setting");
        try (var players = new GameTestPlayers(h)) {
            var p = players.create();
            for (boolean hammer : new boolean[]{false,true}) {
                var recipe = h.getLevel().getRecipeManager().byKey(net.minecraft.resources.ResourceLocation.parse(
                        "astratech:primitive_start/" + (hammer ? "helve_hammer" : "shaft_bellows")));
                h.assertTrue(recipe.isPresent() == PrimitiveStartConfig.enabled(), "Opening recipes follow the chosen world setting");
                if (!PrimitiveStartConfig.enabled()) continue;
                var position = h.absolutePos(SITE); h.setBlock(SITE, Blocks.CRAFTING_TABLE);
                var menu = new CraftingMenu(86, p.getInventory(), ContainerLevelAccess.create(h.getLevel(), position)); p.containerMenu = menu;
                var bill = new ArrayList<ItemStack>();
                for (int i = 0; i < 9; i++) {
                    ItemStack item = hammer ? switch(i) {
                        case 0,2,6,8 -> new ItemStack(Items.OAK_LOG);
                        case 1,7 -> new ItemStack(Items.IRON_INGOT);
                        case 3,5 -> new ItemStack(TinBronzeContent.BRONZE_ROD.get());
                        default -> new ItemStack(PrimitiveStartContent.PLANT_CORD.get());
                    } : switch(i) {
                        case 0,2,6,8 -> new ItemStack(Items.OAK_PLANKS);
                        case 1,7 -> new ItemStack(PrimitiveStartContent.PLANT_CORD.get());
                        case 4 -> new ItemStack(TinBronzeContent.BRONZE_ROD.get());
                        case 5 -> new ItemStack(Items.IRON_INGOT);
                        default -> ItemStack.EMPTY;
                    };
                    menu.getSlot(i+1).set(item); if (!item.isEmpty()) bill.add(item.copy());
                }
                menu.clicked(0,0,ClickType.PICKUP,p); var result=menu.getCarried();
                h.assertTrue(result.is((hammer ? PrimitiveStartContent.HELVE_HAMMER.get() : PrimitiveStartContent.SHAFT_BELLOWS.get()).asItem())
                        && result.getCount()==1 && MaterialProfiles.require(result).equals(sum(bill)), "Actual crafted machine preserves its complete BOM");
                for(int i=1;i<=9;i++)h.assertTrue(!menu.getSlot(i).hasItem(), "Consume every part once");
                menu.setCarried(ItemStack.EMPTY); p.closeContainer();
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "workshop_mechanization")
    public static void actualGravityAndScavengingConcentratesEnterBoundedCopperHeats(GameTestHelper h) {
        var rock=MineralDeposits.deposits().stream().filter(d->d.key().equals("cuprite")).findFirst().orElseThrow();
        var broken=MineralProcessingContent.findRecipe(rock.stack()).orElseThrow().products().get(0);
        var sorted=MineralProcesses.sort(broken);
        var six=HearthCopper.sort(packet(HearthCopper.load(rock.stack().copyWithCount(6)).broken()));
        var scavenged=MineralProcesses.sort(packet(six.rejects()));
        h.assertTrue(sorted!=null && scavenged!=null,"Actual existing separation routes");
        for(var feed:List.of(sorted.products().get(0),scavenged.products().get(0))) {
            var before=feed.copy();var charge=HearthReduction.prepare(feed);
            h.assertTrue(charge!=null && ItemStack.matches(feed,before),"Accept actual primary and scavenged concentrates without mutation");
            h.assertTrue(HearthCopper.read(charge.hot()).plus(HearthCopper.read(charge.cold())).equals(HearthCopper.read(feed)),"Both portions retain the original lot");
            var heat=HearthReduction.heat(charge.hot());
            var all=heat.copper().plus(heat.carbon()).plus(heat.gas()).plus(HearthCopper.ASH).plus(HearthCopper.read(charge.cold()));
            h.assertTrue(all.elementalComposition().equals(HearthCopper.read(feed).plus(HearthCopper.AIR).elementalComposition()
                    .plus(MaterialProfiles.require(new ItemStack(Items.CHARCOAL)))),"Charcoal, oxygen, copper and all residues close element by element");
        }
        var good=sorted.products().get(0);var modified=good.copy();modified.getOrCreateTag().putBoolean("extra",true);
        for(var bad:List.of(modified,good.copyWithCount(2),packet(HearthCopper.ASH),packet(MineralDeposits.amount("cuprite",1))))
            h.assertTrue(HearthReduction.prepare(bad)==null,"Reject unrelated data, multiple packets, gangue and short feed");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "workshop_mechanization")
    public static void shaftStrikeSimulationDirectionsCooldownReloadAndSupport(GameTestHelper h) {
        var f=bloomery(h,SITE);f.load(hotBloom("HOT_SMALL_IRON",packet(MaterialLedger.of(
                org.astratech.material.MaterialLot.fixed(org.astratech.material.MaterialDefinitions.pureElement("iron")),
                MaterialProfiles.IRON_NUGGET_MICROGRAMS*64)),h.getLevel().getGameTime()));
        try(var players=new GameTestPlayers(h)) {
            var p=players.create();var a=actuator(h,SITE,Direction.NORTH,true);
            if(!PrimitiveStartConfig.enabled()) {
                h.assertTrue(a.receiveWork(4,Direction.SOUTH,false)==0 && !f.mechanicalStrike(new ItemStack(PrimitiveStartContent.FORGE_HAMMER.get()),false),"Disabled route performs no work");
                h.succeed();return;
            }
            install(h,a,p,new ItemStack(PrimitiveStartContent.FORGE_HAMMER.get()));
            var source=drive(h,SITE,Direction.NORTH);p.setPos(source.getBlockPos().getCenter());h.assertTrue(source.crank(p),"Real crank funds the source");
            var targetBefore=f.saveWithoutMetadata();var before=a.saveWithoutMetadata();var credit=source.storedWork();
            h.assertTrue(NativePowerNetwork.offer(source,4,true).accepted()==1 && before.equals(a.saveWithoutMetadata())
                    && targetBefore.equals(f.saveWithoutMetadata()) && source.storedWork()==credit,"Simulation changes no tool, charge, clocks, work or visible state");
            h.assertTrue(a.receiveWork(4,Direction.NORTH,false)==0,"Only the rear receives shaft work");
            h.setBlock(SITE.south().below(),Blocks.AIR);h.assertTrue(NativePowerNetwork.offer(source,4,false).accepted()==0,"No unsupported hammer stroke");
            h.setBlock(SITE.south().below(),Blocks.STONE);h.setBlock(SITE.south().above(),Blocks.STONE);
            h.assertTrue(NativePowerNetwork.offer(source,4,false).accepted()==0,"Clear the moving arm");h.setBlock(SITE.south().above(),Blocks.AIR);
            h.assertTrue(NativePowerNetwork.offer(source,4,false).accepted()==1 && source.storedWork()==credit-1
                    && a.installedTool().getDamageValue()==1 && f.saveWithoutMetadata().getInt("Blows")==1,"One paid shaft stroke wears the real tool");
            a.load(a.saveWithoutMetadata());f.load(f.saveWithoutMetadata());
            h.assertTrue(NativePowerNetwork.offer(source,4,false).accepted()==0 && a.installedTool().getDamageValue()==1,"No duplicate stroke across same-tick reload");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "workshop_mechanization")
    public static void bellowsRequirePaidHeatVentAndFireAndNeverActAsFuel(GameTestHelper h) {
        var f=bloomery(h,SITE);var tag=hotBloom("HEAT_STEEL",new ItemStack(SteelContent.STEEL_INGOT.get()),h.getLevel().getGameTime());tag.remove("HotUntil");f.load(tag);
        var a=actuator(h,SITE,Direction.NORTH,false);var original=f.saveWithoutMetadata();
        for(Direction wrong:List.of(Direction.NORTH,Direction.UP,Direction.WEST))h.assertTrue(a.receiveWork(4,wrong,false)==0,"No work on another side");
        h.setBlock(SITE.above(),Blocks.STONE);h.assertTrue(a.receiveWork(4,Direction.SOUTH,false)==0,"Closed vent holds work");h.setBlock(SITE.above(),Blocks.AIR);
        h.setBlock(SITE.below(),Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT,false));
        h.assertTrue(a.receiveWork(4,Direction.SOUTH,false)==0 && original.equals(f.saveWithoutMetadata()),"No fire, no draft or charge mutation");h.setBlock(SITE.below(),Blocks.CAMPFIRE);
        var saved=a.saveWithoutMetadata();h.assertTrue(a.receiveWork(4,Direction.SOUTH,true)==(PrimitiveStartConfig.enabled()?1:0)
                && saved.equals(a.saveWithoutMetadata()) && original.equals(f.saveWithoutMetadata()),"Pure blast preview");
        h.assertTrue(a.receiveWork(4,Direction.SOUTH,false)==(PrimitiveStartConfig.enabled()?1:0),"Prime the existing finite blast");
        if(PrimitiveStartConfig.enabled()) h.assertTrue(f.saveWithoutMetadata().getInt("Draft")==60 && f.saveWithoutMetadata().getInt("Progress")==0
                && a.receiveWork(4,Direction.SOUTH,false)==0,"A pulse supplies air only, never heat or duplicate work");
        var unpaid=slots(tag,8);unpaid.set(2,ItemStack.EMPTY);ContainerHelper.saveAllItems(tag,unpaid);f.load(tag);
        h.assertTrue(!f.mechanicalDraft(false),"A running campfire cannot replace the paid charcoal charge");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "workshop_mechanization")
    public static void removalKeepsToolAndMalformedStateWithoutStaleWork(GameTestHelper h) {
        bloomery(h,SITE);var a=actuator(h,SITE,Direction.NORTH,true);
        var tool=new ItemStack(PrimitiveStartContent.FORGE_HAMMER.get());tool.setDamageValue(81);
        var state=a.saveWithoutMetadata();var nested=state.getCompound("Actuator");nested.put("Tool",tool.save(new CompoundTag()));a.load(state);
        h.assertTrue(a.installedTool().getDamageValue()==81,"Retain actual installed durability");
        h.setBlock(SITE.south(),Blocks.AIR);
        var dropped=h.getLevel().getEntitiesOfClass(ItemEntity.class,new AABB(h.absolutePos(SITE.south())).inflate(.5));
        h.assertTrue(dropped.size()==1 && a.receiveWork(4,Direction.SOUTH,false)==0,"Exactly one saved machine, no live removed receiver");
        var payload=BlockItem.getBlockEntityData(dropped.get(0).getItem());h.assertTrue(payload!=null && payload.getCompound("Actuator").getCompound("Tool").equals(tool.save(new CompoundTag())),"The removed machine retains the entire tool");
        var b=actuator(h,SITE,Direction.NORTH,true);var malformed=b.saveWithoutMetadata();malformed.getCompound("Actuator").putString("unexpected","retain");b.load(malformed);
        h.assertTrue(b.quarantined() && !b.operational() && b.saveWithoutMetadata().getCompound("Actuator").getString("unexpected").equals("retain"),"Invalid saved data remains recoverable");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "workshop_natural", timeoutTicks = 800)
    public static void naturalShaftCarburizingThenHotForgingUsesTwoRealFuelCharges(GameTestHelper h) {
        var f=bloomery(h,SITE);var bellows=actuator(h,SITE,Direction.NORTH,false);var hammer=actuator(h,SITE,Direction.WEST,true);
        var air=drive(h,SITE,Direction.NORTH);var hits=drive(h,SITE,Direction.WEST);
        var players=new GameTestPlayers(h);var p=players.create();p.setPos(h.absolutePos(SITE).getCenter());
        if(!PrimitiveStartConfig.enabled()) {h.assertTrue(!bellows.operational()&&!hammer.operational(),"Disabled opening keeps industrial sources intact");players.close();h.succeed();return;}
        install(h,hammer,p,new ItemStack(PrimitiveStartContent.FORGE_HAMMER.get()));
        var crank=h.makeMockPlayer();crank.setPos(h.absolutePos(SITE).getCenter());
        class Route {
            int phase; MaterialComposition first; final List<ItemStack> collected=new ArrayList<>();
            void use(ItemStack stack){p.setItemInHand(InteractionHand.MAIN_HAND,stack);f.interact(p);}
            void tick(){try{
                air.crank(crank);hits.crank(crank);
                String stage=f.saveWithoutMetadata().getString("Stage");
                if(phase==0){use(new ItemStack(Items.IRON_INGOT));phase++;}
                else if(phase==1 && stage.equals("IRON")){use(new ItemStack(PrimitiveStartContent.CLAY_RETORT.get()));phase++;}
                else if(phase==2 && stage.equals("PACKED")){use(new ItemStack(Items.CHARCOAL));phase++;}
                else if(phase==3 && stage.equals("DONE")){
                    var out=slots(f.saveWithoutMetadata(),8);first=sum(out);
                    h.assertTrue(out.get(6).is(SteelContent.STEEL_INGOT.get()),"Natural shaft blasts carburize actual iron");
                    use(ItemStack.EMPTY);phase++;
                }else if(phase==4 && stage.equals("EMPTY")){
                    int i=p.getInventory().findSlotMatchingItem(new ItemStack(SteelContent.STEEL_INGOT.get()));h.assertTrue(i>=0,"Collect actual steel ingot");
                    var steel=p.getInventory().removeItemNoUpdate(i);use(steel);phase++;
                }else if(phase==5 && stage.equals("STEEL")){use(new ItemStack(Items.CHARCOAL));phase++;}
                else if(phase==6 && stage.equals("DONE")){
                    var out=slots(f.saveWithoutMetadata(),8);
                    h.assertTrue(out.get(6).is(SteelForgingContent.FORGED_STEEL_FRAME.get()) && hammer.installedTool().getDamageValue()==6,"Six shaft strikes make a usable forged component");
                    h.assertTrue(sum(out).plus(first).equals(MaterialProfiles.require(new ItemStack(Items.IRON_INGOT))
                            .plus(MaterialProfiles.require(new ItemStack(Items.CHARCOAL)).times(2)).plus(HearthCopper.AIR.elementalComposition().times(2))
                            .plus(MaterialProfiles.require(new ItemStack(PrimitiveStartContent.CLAY_RETORT.get())))
                            .plus(MaterialProfiles.require(new ItemStack(SteelContent.STEEL_INGOT.get())))),"Both real fuel charges, air, retained pot and all residues close across the reused steel intermediate");
                    use(ItemStack.EMPTY);players.close();h.succeed();phase++;
                }
            }catch(Error|RuntimeException failure){players.close();throw failure;}}
        }
        var route=new Route();h.onEachTick(route::tick);
    }

    @GameTest(template = "empty", batch = "workshop_copper_natural", timeoutTicks = 450)
    public static void naturalBellowsReduceAnActualMachineConcentrateAndRetainEveryOutput(GameTestHelper h) {
        var f=hearth(h);var a=actuator(h,SITE,Direction.NORTH,false);var source=drive(h,SITE,Direction.NORTH);
        var players=new GameTestPlayers(h);var p=players.create();p.setPos(h.absolutePos(SITE).getCenter());
        var rock=MineralDeposits.deposits().stream().filter(d->d.key().equals("cuprite")).findFirst().orElseThrow();
        var feed=MineralProcesses.sort(MineralProcessingContent.findRecipe(rock.stack()).orElseThrow().products().get(0)).products().get(0);
        if(!PrimitiveStartConfig.enabled()){p.setItemInHand(InteractionHand.MAIN_HAND,feed);h.assertTrue(!f.interact(p)&&!feed.isEmpty(),"Disabled opening retains feed");players.close();h.succeed();return;}
        var original=HearthCopper.read(feed);var grit=packet(HearthMaterials.dry(new ItemStack(Items.MUD)).orElseThrow().sand());
        var crank=h.makeMockPlayer();crank.setPos(source.getBlockPos().getCenter());
        class Route {
            int phase;
            void use(ItemStack stack){p.setItemInHand(InteractionHand.MAIN_HAND,stack);f.interact(p);}
            void tick(){try{
                source.crank(crank);String stage=f.saveWithoutMetadata().getString("Hearth");
                if(phase==0){use(feed);phase++;}
                else if(phase==1){use(new ItemStack(PrimitiveStartContent.CLAY_RETORT.get()));phase++;}
                else if(phase==2){use(grit);phase++;}
                else if(phase==3){use(new ItemStack(Items.CHARCOAL));phase++;}
                else if(phase==4 && stage.equals("LIQUID")){
                    var before=f.saveWithoutMetadata();f.load(before.copy());h.assertTrue(before.equals(f.saveWithoutMetadata()),"Retain complete reacted charge on reload");use(new ItemStack(Items.STICK));phase++;
                }else if(phase==5 && stage.equals("CAST")){
                    var out=slots(f.saveWithoutMetadata(),9);
                    h.assertTrue(out.get(7).is(Items.COPPER_INGOT)&&!out.get(8).isEmpty()&&!out.get(2).isEmpty(),"Copper ingot, copper heel and cold oxide all retained");
                    h.assertTrue(sum(out).equals(original.plus(HearthCopper.AIR).elementalComposition()
                            .plus(MaterialProfiles.require(new ItemStack(Items.CHARCOAL)))
                            .plus(MaterialProfiles.require(new ItemStack(PrimitiveStartContent.CLAY_RETORT.get())))
                            .plus(HearthMaterials.dry(new ItemStack(Items.MUD)).orElseThrow().sand().elementalComposition())),"Actual natural-tick furnace outputs close all elements");
                    use(ItemStack.EMPTY);h.assertTrue(p.getInventory().countItem(Items.COPPER_INGOT)==1 && f.drain().isEmpty(),"Collect once through the normal player operation");
                    var menu=p.inventoryMenu;
                    int found=p.getInventory().findSlotMatchingItem(new ItemStack(Items.COPPER_INGOT));
                    menu.getSlot(1).set(p.getInventory().removeItemNoUpdate(found));
                    menu.getSlot(2).set(new ItemStack(PrimitiveStartContent.PLANT_CORD.get()));
                    menu.getSlot(4).set(new ItemStack(Items.STICK));
                    menu.clicked(0,0,ClickType.PICKUP,p);
                    h.assertTrue(menu.getCarried().is(PrimitiveStartContent.COPPER_HAMMER.get()),"Actually cast copper becomes a usable mining hammer");
                    menu.setCarried(ItemStack.EMPTY);players.close();h.succeed();phase++;
                }
            }catch(Error|RuntimeException failure){players.close();throw failure;}}
        }
        var route=new Route();h.onEachTick(route::tick);
    }
}
