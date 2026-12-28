package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.AstraTech;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;
import org.astratech.registry.ModContent;

/** Real registered fabrication programs, complete ledgers, paid work and saved-body lifecycle. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EngineeringComponentGameTests {
    private static final BlockPos POS = new BlockPos(3, 2, 3);
    private static final String STATE = ComponentWorkstationBlockEntity.STATE_KEY;
    private EngineeringComponentGameTests() { }

    @GameTest(template = "empty")
    public static void carbonBatchReturnsTheWholeUnusedCharcoalLotAndRetainsAllSilicaAsh(GameTestHelper h) {
        ItemStack charcoal = new ItemStack(Items.CHARCOAL);
        ItemStack binder = new ItemStack(EngineeringComponentContent.SUGAR_BINDER.get());
        var press = EngineeringComponentProcess.prepare(Mode.CARBON_PRESS, charcoal, binder, water(1_000_000_000L), h.getLevel().registryAccess());
        MaterialLedger products = sum(press.products());
        MaterialLedger source = EngineeringComponentProcess.read(charcoal).plus(EngineeringComponentProcess.read(binder))
                .plus(EngineeringComponentMaterials.water(1_000_000_000L));
        h.assertTrue(press.products().size() == 3 && products.elementalComposition().equals(source.elementalComposition())
                        && press.products().stream().anyMatch(s -> EngineeringComponentProcess.read(s).equals(EngineeringComponentMaterials.charcoal(405_960_000_000L)))
                        && press.products().stream().anyMatch(s -> EngineeringComponentProcess.read(s).equals(EngineeringComponentMaterials.water(982_000_000L))),
                "Press consumes only 2.040 kg charcoal plus 342 g sugar and 18 g water; both complete exact-lot remainders return");
        var bake = EngineeringComponentProcess.prepare(Mode.CARBON_BAKE, new ItemStack(EngineeringComponentContent.GREEN_CARBON.get()),
                ItemStack.EMPTY, ItemStack.EMPTY, h.getLevel().registryAccess());
        h.assertTrue(sum(bake.products()).elementalComposition().equals(bake.definition().input().elementalComposition())
                        && MaterialProfiles.require(bake.products().get(0)).equals(EngineeringComponentMaterials.ANODE)
                        && EngineeringComponentProcess.read(bake.products().get(1)).equals(EngineeringComponentMaterials.water(216_000_000L))
                        && EngineeringComponentMaterials.ANODE.totalMicrograms() == 2_184_000_000L,
                "Ideal sugar dehydration yields 2.034 kg C plus every 150 g of original SiO2 ash and 216 g water, without graphitization");
        ItemStack renamed = charcoal.copy(); TestStackData.setCustomName(renamed, Component.literal("Carbon"));
        ItemStack wrongBinder = binder.copy(); wrongBinder.getOrCreateTag().putBoolean("astratech:test_max_stack_patch", true);
        h.assertTrue(!EngineeringComponentProcess.accepts(0, renamed) && !EngineeringComponentProcess.accepts(1, wrongBinder)
                        && !EngineeringComponentProcess.accepts(2, ImpurityMaterials.create(EngineeringComponentMaterials.lining(1)))
                        && !EngineeringComponentProcess.accepts(0, new ItemStack(Items.COAL)),
                "Ordinary-item IDs, canonical lots and component patches are checked; coal or unrelated fluid cannot impersonate inputs");
        press.products().get(0).setCount(64); press.snapshot().putString("Mode", "FORGED");
        h.assertTrue(press.products().get(0).getCount() == 1 && press.snapshot().getString("Mode").equals("CARBON_PRESS"),
                "External previews cannot mutate products or pinned input snapshots");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void actualSourceAndWorkstationRecipesPreserveCalibrationsWithoutCraftingAmbiguity(GameTestHelper h) {
        ItemStack p = new ItemStack(EngineeringItems.IRON_PLATE.get());
        ItemStack w = new ItemStack(EngineeringItems.COPPER_WIRE.get());
        ItemStack b = new ItemStack(ModContent.KILN_BRICKS.get());
        List<ItemStack> grid = new ArrayList<>(List.of(p.copy(),p.copy(),p.copy(),w.copy(),b.copy(),w.copy(),p.copy(),b.copy(),b.copy()));
        Recipe<CraftingInput> station = recipe(h, "component_workstation");
        CraftingInput input = CraftingInput.of(3,3,grid);
        MaterialRecipeAudit.auditRecipe(station,h.getLevel().registryAccess());
        h.assertTrue(station.matches(input,h.getLevel()) && station.assemble(input,h.getLevel().registryAccess()).is(EngineeringComponentContent.COMPONENT_WORKSTATION.get().asItem())
                        && MaterialProfiles.require(station.getResultItem(h.getLevel().registryAccess())).equals(EngineeringComponentMaterials.WORKSTATION)
                        && !recipe(h,"steel_forging_furnace").matches(input,h.getLevel()),
                "PPP/WBW/PBB consumes exactly four plates, two wires and three kiln bricks without matching the existing hot forging furnace");
        for (String[] ids : List.of(new String[]{"electrode_sugar_binder","sugar"},new String[]{"silica_glass_blank","glass"})) {
            Recipe<CraftingInput> r = recipe(h,ids[0]); MaterialRecipeAudit.auditRecipe(r,h.getLevel().registryAccess());
            ItemStack source = new ItemStack(ids[1].equals("sugar") ? Items.SUGAR : Items.GLASS);
            CraftingInput one = CraftingInput.of(1,1,List.of(source));
            ItemStack product = r.assemble(one,h.getLevel().registryAccess());
            h.assertTrue(r.matches(one,h.getLevel()) && MaterialProfiles.require(source).equals(MaterialProfiles.require(product))
                            && !MaterialProfiles.isRefiningAllowed(source) && MaterialProfiles.isRefiningAllowed(product),
                    "Source conversion profiles only the new mod item, preserving the existing vanilla structural calibration");
            org.astratech.material.MaterialStackData.set(source, org.astratech.material.MaterialComponents.COMPOSITION,
                    new org.astratech.material.MaterialComposition(java.util.Map.of("carbon",1L)));
            h.assertTrue(!r.matches(CraftingInput.of(1,1,List.of(source)),h.getLevel()),"Source conversion rejects a forged elemental mass despite matching the item ID");
        }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 330)
    public static void realCarbonCompactionAndBakingSpendOnlyTheirPrescribedWork(GameTestHelper h) {
        var e = build(h,POS); start(h,e,Mode.CARBON_PRESS,ImpurityMaterials.create(EngineeringComponentMaterials.charcoal(2_040_000_000L)),
                new ItemStack(EngineeringComponentContent.SUGAR_BINDER.get()),water(18_000_000L));
        h.runAfterDelay(90,()->{
            var green=collect(h,e); h.assertTrue(green.size()==1 && green.get(0).is(EngineeringComponentContent.GREEN_CARBON.get()),"Real press emits only its exact wet compact");
            start(h,e,Mode.CARBON_BAKE,green.get(0),ItemStack.EMPTY,ItemStack.EMPTY);
            h.runAfterDelay(210,()->{
                var products=collect(h,e);
                h.assertTrue(products.size()==2 && products.stream().anyMatch(s->s.is(EngineeringComponentContent.BAKED_CARBON_ANODE.get()))
                                && sum(products).elementalComposition().equals(EngineeringComponentProcess.read(green.get(0)).elementalComposition()),
                        "The actual 900 C ideal program returns the entire carbon, ash and wetting/binder water with no mass loss");
                h.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 560)
    public static void realCeramicBodiesRetainWholeOxidesThroughPressFireAndClosedWaterChecks(GameTestHelper h) {
        List<ComponentWorkstationBlockEntity> machines=new ArrayList<>();
        Mode[] press={Mode.DIAPHRAGM_PRESS,Mode.GAS_PATH_PRESS,Mode.VESSEL_PRESS};
        Mode[] fire={Mode.DIAPHRAGM_FIRE,Mode.GAS_PATH_FIRE,Mode.VESSEL_FIRE};
        Mode[] check={Mode.DIAPHRAGM_FLOW,Mode.GAS_PATH_WATER,Mode.VESSEL_WATER};
        for(int i=0;i<3;i++) { var e=build(h,new BlockPos(1+2*i,2,3)); machines.add(e);
            int units=i==2?4:1; start(h,e,press[i],new ItemStack(ModContent.LINING_MIX.get(),units),ItemStack.EMPTY,water(18_000_000_000L*units)); }
        h.runAfterDelay(130,()->{
            for(int i=0;i<3;i++) { var products=collect(h,machines.get(i)); h.assertTrue(products.size()==1,"Compaction retains all wet constituents"); start(h,machines.get(i),fire[i],products.get(0),ItemStack.EMPTY,ItemStack.EMPTY); }
            h.runAfterDelay(310,()->{
                for(int i=0;i<3;i++) { var products=collect(h,machines.get(i)); long wet=i==2?72_000_000_000L:18_000_000_000L;
                    h.assertTrue(products.size()==2 && products.stream().anyMatch(s->EngineeringComponentProcess.read(s).equals(EngineeringComponentMaterials.water(wet))),"Firing returns every gram of water and no fictitious purification coproduct");
                    ItemStack fired=products.stream().filter(s->ImpurityMaterials.contents(s).isEmpty()).findFirst().orElseThrow();
                    start(h,machines.get(i),check[i],fired,ItemStack.EMPTY,water(1_000_000_000L)); }
                h.runAfterDelay(70,()->{
                    for(int i=0;i<3;i++) { var products=collect(h,machines.get(i)); int units=i==2?4:1;
                        h.assertTrue(products.size()==2 && sum(products).equals(EngineeringComponentMaterials.ledger(org.astratech.material.MaterialCatalog.FIRED_LINING,627_000_000_000L*units).plus(EngineeringComponentMaterials.water(1_000_000_000L))),
                                "Closed water check changes geometry status only and returns the full original water and fired oxide lots"); }
                    h.succeed();
                });
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 310)
    public static void realGlassHotFormingAndIronCathodeFormingPreserveTheirSourceMass(GameTestHelper h) {
        var glass=build(h,new BlockPos(2,2,3));var iron=build(h,new BlockPos(4,2,3));
        ItemStack blank=recipe(h,"silica_glass_blank").assemble(CraftingInput.of(1,1,List.of(new ItemStack(Items.GLASS))),h.getLevel().registryAccess());
        start(h,glass,Mode.COOLER_FORM,blank,ItemStack.EMPTY,ItemStack.EMPTY);
        start(h,iron,Mode.CATHODE_FORM,new ItemStack(EngineeringItems.IRON_PLATE.get()),ItemStack.EMPTY,ItemStack.EMPTY);
        h.runAfterDelay(210,()->{
            var cathode=collect(h,iron);h.assertTrue(cathode.size()==1 && cathode.get(0).is(EngineeringComponentContent.IRON_CATHODE.get())
                    && MaterialProfiles.require(cathode.get(0)).equals(EngineeringComponentMaterials.IRON_CATHODE),"Actual plate forms a mass-preserving cathode without granting a vanilla refining identity");
            var formed=collect(h,glass);h.assertTrue(formed.size()==1 && EngineeringComponentProcess.read(formed.get(0)).equals(EngineeringComponentProcess.read(blank)),"1200 C ideal hot forming retains the entire glass SiO2 lot");
            start(h,glass,Mode.COOLER_WATER,formed.get(0),ItemStack.EMPTY,water(1_000_000_000L));
            h.runAfterDelay(70,()->{var checked=collect(h,glass);h.assertTrue(checked.size()==2 && checked.stream().anyMatch(s->s.is(EngineeringComponentContent.GLASS_COOLER.get()))
                    && sum(checked).equals(EngineeringComponentProcess.read(blank).plus(EngineeringComponentMaterials.water(1_000_000_000L))),"Hot formed cooler returns all inspection water unchanged");h.succeed();});
        });
    }

    @GameTest(template = "empty", timeoutTicks = 90)
    public static void outputBlockageSaveReloadAndStaleLeasesNeverRepeatPaidWork(GameTestHelper h) {
        var e=build(h,POS);start(h,e,Mode.CATHODE_FORM,new ItemStack(EngineeringItems.IRON_PLATE.get()),ItemStack.EMPTY,ItemStack.EMPTY);
        CompoundTag saved=save(h,e);
        for(int slot=3;slot<7;slot++) put(h,saved,slot,new ItemStack(EngineeringComponentContent.BAKED_CARBON_ANODE.get(),64));
        var oldItems=e.items();var oldPower=e.energyStorage();e.loadCustomOnly(saved,h.getLevel().registryAccess());e.processTick();
        h.assertTrue(e.progress()==0 && e.result()==ProcessingBatch.TickResult.OUTPUT_BLOCKED && e.energyStorage().getEnergyStored()==640
                        && e.items().getStackInSlot(0).getCount()==1 && oldItems.getStackInSlot(0).isEmpty() && oldPower.getEnergyStored()==0
                        && oldPower.receiveEnergy(512,false)==0 && !oldItems.insertItem(0,new ItemStack(EngineeringItems.IRON_PLATE.get()),false).isEmpty(),
                "Full coproduct preflight spends no FE or inputs, and same-object load expires every previous capability lease");
        for(int slot=3;slot<7;slot++) e.items().extractItem(slot,64,false);
        h.runAfterDelay(1,()->{
            e.processTick(); int progress=e.progress();int energy=e.energyStorage().getEnergyStored();
            var stale=e.items();var power=e.energyStorage();e.loadCustomOnly(save(h,e),h.getLevel().registryAccess());e.processTick();
            h.assertTrue(e.progress()==progress && e.energyStorage().getEnergyStored()==energy && progress==1 && stale.getStackInSlot(0).isEmpty()
                            && power.getEnergyStored()==0,"Saved tick deduplication survives reload and old leases cannot attach to restored inventory");
            h.runAfterDelay(50,()->{var out=collect(h,e);h.assertTrue(out.size()==1 && out.get(0).is(EngineeringComponentContent.IRON_CATHODE.get()),"Unblocked exact batch commits once using only its original 640 FE");h.succeed();});
        });
    }

    @GameTest(template = "empty")
    public static void unknownAndMalformedStateIsOpaqueAndPreservedInOneBody(GameTestHelper h) {
        var e=build(h,POS);start(h,e,Mode.CATHODE_FORM,new ItemStack(EngineeringItems.IRON_PLATE.get()),ItemStack.EMPTY,ItemStack.EMPTY);e.processTick();
        CompoundTag baseline=save(h,e);Tag last=null;
        for(int variant=0;variant<9;variant++) {
            CompoundTag saved=baseline.copy();CompoundTag state=saved.getCompound(STATE);CompoundTag inv=state.getCompound("Inventory");
            switch(variant) {
                case 0->state.putString("FutureState","retain"); case 1->state.putInt("Version",2);
                case 2->inv.putString("UnknownInventory","retain");
                case 3->inv.getList("Items",Tag.TAG_COMPOUND).getCompound(0).putString("FutureItem","retain");
                case 4->{ListTag list=new ListTag();list.add(StringTag.valueOf("future"));inv.put("Items",list);}
                case 5->inv.getList("Items",Tag.TAG_COMPOUND).add(inv.getList("Items",Tag.TAG_COMPOUND).getCompound(0).copy());
                case 6->state.getCompound("Batch").putInt("Progress",41);
                case 7->state.putLong("LastProcessTick",h.getLevel().getGameTime()+100);
                case 8->state.putString("Mode","FUTURE_PROGRAM");
            }
            last=state.copy();var old=e.items();e.loadCustomOnly(saved,h.getLevel().registryAccess());e.processTick();
            h.assertTrue(e.quarantined() && e.progress()==0 && e.items().getStackInSlot(0).isEmpty() && old.getStackInSlot(0).isEmpty()
                            && e.energyStorage().receiveEnergy(512,false)==0 && save(h,e).get(STATE).equals(last),
                    "Unknown/invalid state remains entirely opaque and powerless: variant "+variant);
        }
        AABB area=new AABB(e.getBlockPos()).inflate(0.9);h.getLevel().destroyBlock(e.getBlockPos(),true);e.recoverOnRemoval();
        var drops=h.getLevel().getEntitiesOfClass(ItemEntity.class,area);
        h.assertTrue(drops.size()==1 && TestStackData.blockEntityData(drops.get(0).getItem()).get(STATE).equals(last),"Only one saved body retains the exact quarantined payload");h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 90)
    public static void survivalDismantleAndPlacementResumeExactlyOnePaidPrototypeBatch(GameTestHelper h) {
        var e=build(h,POS);start(h,e,Mode.CATHODE_FORM,new ItemStack(EngineeringItems.IRON_PLATE.get()),ItemStack.EMPTY,ItemStack.EMPTY);
        h.runAfterDelay(12,()->{
            int progress=e.progress(),energy=e.energyStorage().getEnergyStored();var old=e.items();var power=e.energyStorage();
            AABB area=new AABB(e.getBlockPos()).inflate(0.9);h.getLevel().destroyBlock(e.getBlockPos(),true);e.recoverOnRemoval();
            var drops=h.getLevel().getEntitiesOfClass(ItemEntity.class,area);
            h.assertTrue(drops.size()==1 && old.getStackInSlot(0).isEmpty() && power.receiveEnergy(512,false)==0,"Dismantling drops exactly one body and permanently expires old capabilities");
            ItemStack body=drops.get(0).getItem().copy();drops.get(0).discard();
            try(var players=new GameTestPlayers(h)) {
                var player=players.create();BlockPos support=e.getBlockPos().below();player.setPos(support.getX()+0.5,support.getY()+1,support.getZ()-2.5);
                player.setItemInHand(InteractionHand.MAIN_HAND,body);
                var hit=new BlockHitResult(Vec3.atCenterOf(support).add(0,0.5,0),Direction.UP,support,false);
                h.assertTrue(((BlockItem)body.getItem()).place(new BlockPlaceContext(player,InteractionHand.MAIN_HAND,body,hit)).consumesAction() && body.isEmpty(),"Normal survival block-item placement consumes the sole saved body");
            }
            ComponentWorkstationBlockEntity restored=org.astratech.gametest.TestStackData.getBlockEntity(h, POS);
            h.assertTrue(restored!=e && !restored.quarantined() && restored.mode()==Mode.CATHODE_FORM && restored.progress()==progress
                    && restored.energyStorage().getEnergyStored()==energy && restored.items().getStackInSlot(0).getCount()==1,"Program, feed, FE and exact paid progress survive normal placement");
            h.runAfterDelay(50,()->{var out=collect(h,restored);h.assertTrue(out.size()==1 && out.get(0).is(EngineeringComponentContent.IRON_CATHODE.get()),"Replaced body resumes once and requires no replacement FE");h.succeed();});
        });
    }

    private static ComponentWorkstationBlockEntity build(GameTestHelper h,BlockPos pos) {
        h.setBlock(pos.below(),Blocks.STONE);h.setBlock(pos,EngineeringComponentContent.COMPONENT_WORKSTATION.get());
        ComponentWorkstationBlockEntity e=org.astratech.gametest.TestStackData.getBlockEntity(h, pos);
        h.assertTrue(org.astratech.gametest.TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, h.absolutePos(pos), Direction.UP)==e.items()
                        && org.astratech.gametest.TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, h.absolutePos(pos), Direction.DOWN)==e.energyStorage(),"Registered block exposes its live seven-slot inventory and receive-only FE capability");return e;
    }
    private static void start(GameTestHelper h,ComponentWorkstationBlockEntity e,Mode mode,ItemStack feed,ItemStack binder,ItemStack water) {
        h.assertTrue(e.selectMode(mode),"Empty idle workstation accepts its explicit fabrication program");
        ItemStack[] stacks={feed,binder,water};
        for(int slot=0;slot<3;slot++) if(!stacks[slot].isEmpty()) {
            h.assertTrue(e.items().insertItem(slot,stacks[slot].copy(),true).isEmpty() && e.items().getStackInSlot(slot).isEmpty()
                            && e.items().insertItem(slot,stacks[slot].copy(),false).isEmpty() && e.items().extractItem(slot,64,false).isEmpty(),"Simulated insertion is inert; automation cannot extract reserved inputs");
        }
        int energy=mode.ticks*EngineeringComponentProcess.FE_PER_TICK;
        for(int left=energy;left>0;) {int received=e.energyStorage().receiveEnergy(left,false);h.assertTrue(received>0 && received<=512,"Bounded FE input");left-=received;}
        h.assertTrue(e.energyStorage().extractEnergy(1,false)==0,"Work energy cannot be extracted");
    }
    private static List<ItemStack> collect(GameTestHelper h,ComponentWorkstationBlockEntity e) {
        h.assertTrue(e.progress()==0 && e.energyStorage().getEnergyStored()==0 && e.items().getStackInSlot(0).isEmpty(),"Completed real program consumed exactly its prescribed paid ticks");
        List<ItemStack> result=new ArrayList<>();for(int slot=3;slot<7;slot++){var stack=e.items().extractItem(slot,64,false);if(!stack.isEmpty())result.add(stack);}return result;
    }
    private static ItemStack water(long mass) {return ImpurityMaterials.create(EngineeringComponentMaterials.water(mass));}
    private static MaterialLedger sum(List<ItemStack> stacks) {MaterialLedger result=MaterialLedger.EMPTY;for(var s:stacks)result=result.plus(EngineeringComponentProcess.read(s));return result;}
    private static CompoundTag save(GameTestHelper h,ComponentWorkstationBlockEntity e) {return e.saveWithFullMetadata();}
    private static void put(GameTestHelper h,CompoundTag saved,int slot,ItemStack stack) {CompoundTag entry=TestStackData.save(stack);entry.putInt("Slot",slot);saved.getCompound(STATE).getCompound("Inventory").getList("Items",Tag.TAG_COMPOUND).add(entry);}
    @SuppressWarnings("unchecked") private static Recipe<CraftingInput> recipe(GameTestHelper h,String id) {return (Recipe<CraftingInput>)h.getLevel().getRecipeManager().byKey(EngineeringComponentMaterials.id(id)).orElseThrow();}
}
