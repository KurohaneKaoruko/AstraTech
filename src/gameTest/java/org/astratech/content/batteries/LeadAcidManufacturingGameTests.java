package org.astratech.content.batteries;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.content.primitive.PrimitiveStartConfig;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.StandardMaterials;

import static org.astratech.content.batteries.LeadAcidMaterials.*;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class LeadAcidManufacturingGameTests {
    private static final Mode[] ROUTE = { Mode.LEAD_GRID_CAST, Mode.LEAD_GRID_CAST, Mode.BATTERY_GLASS_FUSE,
            Mode.SILICA_FIBER_DRAW, Mode.SILICA_SEPARATOR_FORM, Mode.BATTERY_VESSEL_FORM, Mode.LEAD_PASTE_MIX,
            Mode.LEAD_PLATE_PASTE, Mode.LEAD_PLATE_CURE, Mode.LEAD_PLATE_DRY, Mode.LEAD_CELL_FILL, Mode.LEAD_CELL_ASSEMBLE };
    private static final BlockPos POS = new BlockPos(3, 2, 3);
    private LeadAcidManufacturingGameTests() { }

    @GameTest(template="empty", batch="lead_acid_manufacturing")
    public static void actualServerOpeningRuleMatchesTheRequestedSetting(GameTestHelper h) {
        var expected = System.getProperty("astratech.test.primitiveExpected",
                System.getProperty("astratech.primitiveExpected", "true"));
        h.assertTrue(expected.equals("true") || expected.equals("false"), "The requested server rule is an explicit boolean");
        h.assertTrue(PrimitiveStartConfig.serverActive() && PrimitiveStartConfig.enabled() == Boolean.parseBoolean(expected),
                "The active server has latched the requested primitive opening rule");
        h.succeed();
    }

    @GameTest(template="empty", batch="lead_acid_manufacturing")
    public static void everyManufacturingProgramClosesWithAllSurplusAndDryingWater(GameTestHelper h) {
        var stock = stock();
        var original = sum(stock);
        for (Mode mode : ROUTE) {
            var inputs = inputs(stock, mode);
            var plan = EngineeringComponentProcess.prepare(mode, inputs.get(0), inputs.get(1), inputs.get(2), h.getLevel().registryAccess());
            h.assertTrue(plan != null && plan.definition().durationTicks() == mode.ticks, "A paid program exists for "+mode);
            for (var product : plan.products()) {
                h.assertTrue(EngineeringComponentProcess.isProduct(product), "Saved workstation accepts actual product of "+mode);
                stock.add(product);
            }
        }
        MaterialProcessAudit.requireConserved(original, List.of(sum(stock)), MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        var cell = take(stock, CELL, CELL_MASS);
        var installed = LeadAcidManufacturing.install(cell);
        h.assertTrue(installed != null && installed.charge().chemicalFe()==0 && !installed.charge().formed(), "Assembly installs its actual unformed chemistry");
        h.assertTrue(installed.fixed().totalMicrograms()==FIXED_MASS && LeadAcidManufacturing.validFixed(installed.fixed()), "Both grids, mat and ribbed vessel remain fixed matter");
        h.assertTrue(sum(stock).totalMicrograms()==original.totalMicrograms()-CELL_MASS, "Every excess and all drying water remain in stock");
        h.succeed();
    }

    @GameTest(template="empty", batch="lead_acid_manufacturing")
    public static void leadGramStacksAreCastByProcessAndForeignTagsKeepTheirInput(GameTestHelper h) {
        ItemStack grams=StandardMaterials.gram(LEAD).copyWithCount(52);
        var before=grams.copy();
        var plan=EngineeringComponentProcess.prepare(Mode.LEAD_GRID_CAST, grams, ItemStack.EMPTY, ItemStack.EMPTY, h.getLevel().registryAccess());
        h.assertTrue(plan!=null && plan.uses().get(0).count()==52 && ItemStack.matches(grams,before), "Casting quotes exact standard grams without consuming the live input");
        h.assertTrue(plan.products().stream().map(MaterialStackPacking::readCanonicalStack).mapToLong(MaterialLedger::totalMicrograms).sum()==52*G, "The 240 mg casting remainder remains present");
        grams.getOrCreateTag().putString("ForeignPayload","keep");
        var tagged=grams.copy();
        h.assertTrue(EngineeringComponentProcess.prepare(Mode.LEAD_GRID_CAST,grams,ItemStack.EMPTY,ItemStack.EMPTY,h.getLevel().registryAccess())==null
                && ItemStack.matches(grams,tagged), "Foreign tagged material is retained without processing");
        h.succeed();
    }

    @GameTest(template="empty", batch="lead_acid_manufacturing_natural", timeoutTicks=260)
    public static void naturalWorkstationAccumulatesFiftyTwoSingleLeadGramsBeforePaidGridCasting(GameTestHelper h) {
        h.setBlock(POS,EngineeringComponentContent.COMPONENT_WORKSTATION.get());
        var machine=(ComponentWorkstationBlockEntity)h.getBlockEntity(POS);
        var inlet=TestStackData.capability(h.getLevel(),ForgeCapabilities.ITEM_HANDLER,machine.getBlockPos(),Direction.UP);
        var power=TestStackData.capability(h.getLevel(),ForgeCapabilities.ENERGY,machine.getBlockPos(),Direction.NORTH);
        h.assertTrue(inlet!=null && inlet==machine.items() && power!=null && power==machine.energyStorage()
                && machine.selectMode(Mode.LEAD_GRID_CAST),
                "The actual placed workstation exposes its live standard item and energy capabilities");
        var gram=StandardMaterials.gram(LEAD);
        var originalGram=gram.copy();
        var source=MaterialStackPacking.readCanonicalStack(gram).times(52);
        var expected=source.partition(GRID_MASS);
        int required=Mode.LEAD_GRID_CAST.ticks*EngineeringComponentProcess.FE_PER_TICK;
        for(int supplied=0;supplied<required;) {
            int accepted=power.receiveEnergy(required-supplied,false);
            h.assertTrue(accepted>0,"Fund exactly one real grid casting through the standard energy capability");
            supplied+=accepted;
        }
        int[] inserted={0};
        boolean[] collected={false};
        h.onEachTick(()->{
            if(collected[0]) return;
            if(inserted[0]<52) {
                h.assertTrue(machine.progress()==0 && power.getEnergyStored()==required,
                        "Natural ticks cannot start or charge a casting while at most fifty-one grams are present");
                for(int slot=ComponentWorkstationBlockEntity.OUTPUT;slot<ComponentWorkstationBlockEntity.SLOTS;slot++)
                    h.assertTrue(inlet.getStackInSlot(slot).isEmpty(),"An incomplete casting charge creates no product");
                var before=machine.saveWithFullMetadata();
                h.assertTrue(inlet.isItemValid(0,gram) && inlet.insertItem(0,gram,true).isEmpty()
                        && before.equals(machine.saveWithFullMetadata()) && ItemStack.matches(gram,originalGram),
                        "A single standard lead gram is accepted by simulation without changing any machine or input state");
                var actualGram=gram.copy();
                var actualBefore=actualGram.copy();
                h.assertTrue(inlet.insertItem(0,actualGram,false).isEmpty()
                        && ItemStack.matches(actualGram,actualBefore) && ItemStack.matches(gram,originalGram),
                        "The standard item capability accepts a fresh actual lead gram while the current offer and original template stay unchanged");
                inserted[0]++;
                var held=inlet.getStackInSlot(0);
                h.assertTrue(ItemStack.matches(held,gram.copyWithCount(inserted[0])),
                        "Every individually inserted gram remains in the actual input stack");
                var loaded=machine.saveWithFullMetadata();
                var plan=EngineeringComponentProcess.prepare(Mode.LEAD_GRID_CAST,held,ItemStack.EMPTY,ItemStack.EMPTY,h.getLevel().registryAccess());
                h.assertTrue(loaded.equals(machine.saveWithFullMetadata()) && power.getEnergyStored()==required,
                        "Quoting the accumulated charge consumes no input or energy");
                if(inserted[0]<52) {
                    h.assertTrue(plan==null && machine.progress()==0,
                            "The first fifty-one individual grams provide no complete casting recipe");
                } else {
                    h.assertTrue(plan!=null && plan.uses().size()==1 && plan.uses().get(0).count()==52
                            && plan.uses().get(0).ledger().equals(source),
                            "Only the fifty-second gram enables the casting and reserves all actual source material");
                }
                return;
            }
            if(machine.result()!=ProcessingBatch.TickResult.COMPLETED) return;
            h.assertTrue(power.getEnergyStored()==0 && machine.progress()==0,
                    "Natural work ticks spend the exact casting budget and charge no extra commit fee");
            for(int slot=0;slot<ComponentWorkstationBlockEntity.OUTPUT;slot++)
                h.assertTrue(inlet.getStackInSlot(slot).isEmpty(),"The completed casting consumes its fifty-two reserved grams once");
            var products=new ArrayList<ItemStack>();
            for(int slot=ComponentWorkstationBlockEntity.OUTPUT;slot<ComponentWorkstationBlockEntity.SLOTS;slot++) {
                var before=machine.saveWithFullMetadata();
                var quote=inlet.extractItem(slot,64,true);
                h.assertTrue(before.equals(machine.saveWithFullMetadata()),"Simulated product extraction preserves the completed casting");
                var actual=inlet.extractItem(slot,64,false);
                h.assertTrue(ItemStack.matches(quote,actual) && inlet.extractItem(slot,64,false).isEmpty(),
                        "Each quoted casting product is extracted exactly once");
                if(!actual.isEmpty()) products.add(actual);
            }
            h.assertTrue(products.size()==2,"Casting returns exactly one lead grid and its original lead remainder");
            MaterialProcessAudit.requireConserved(source,List.of(sum(products)),MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
            var grid=take(products,GRID,GRID_MASS);
            var tail=take(products,LEAD,240_000L);
            h.assertTrue(LeadAcidManufacturing.unwrap(MaterialStackPacking.readCanonicalStack(grid),GRID).equals(expected.portion())
                    && MaterialStackPacking.readCanonicalStack(tail).equals(expected.remainder())
                    && expected.portion().totalMicrograms()==51_760_000L && expected.remainder().totalMicrograms()==240_000L
                    && products.isEmpty(),
                    "The 51.76 g grid and 240 mg tail retain the exact original lead lot with no mass gain");
            collected[0]=true;
            h.runAfterDelay(3,()->{
                h.assertTrue(power.getEnergyStored()==0 && machine.progress()==0,"An exhausted casting cannot pay or manufacture again");
                for(int slot=0;slot<ComponentWorkstationBlockEntity.SLOTS;slot++)
                    h.assertTrue(inlet.getStackInSlot(slot).isEmpty(),"No duplicated feed or product appears after collection");
                h.succeed();
            });
        });
    }

    @GameTest(template="empty", batch="lead_acid_manufacturing")
    public static void wetMixKeepsActualOxideAcidAndWaterUntilSeparateCuringAndDrying(GameTestHelper h) {
        var stock=stock();
        var pasteInputs=inputs(stock,Mode.LEAD_PASTE_MIX);
        var pastePlan=EngineeringComponentProcess.prepare(Mode.LEAD_PASTE_MIX,pasteInputs.get(0),pasteInputs.get(1),pasteInputs.get(2),h.getLevel().registryAccess());
        h.assertTrue(pastePlan!=null, "Actual raw paste inputs are valid");
        var paste=pastePlan.products().stream().filter(s->root(s,WET_PASTE)).findFirst().orElseThrow();
        var actual=LeadAcidManufacturing.unwrap(LeadAcidManufacturing.readUnit(paste),WET_PASTE);
        h.assertTrue(LeadAcidManufacturing.select(actual,LEAD_OXIDE).totalMicrograms()==OXIDE_MASS
                && LeadAcidManufacturing.select(actual,SULFURIC_ACID).totalMicrograms()==PASTE_ACID_MASS
                && LeadAcidManufacturing.select(actual,TRIBASIC_LEAD_SULFATE).totalMicrograms()==0, "Mixing does not pretend to create a pure crystalline phase");
        h.assertTrue(Mode.LEAD_PLATE_CURE.programCelsius==40 && Mode.LEAD_PLATE_DRY.programCelsius==60
                && Mode.SILICA_FIBER_DRAW!=Mode.SILICA_SEPARATOR_FORM, "Moist curing, drying, drawing and mat laying remain distinct programs");
        h.succeed();
    }

    @GameTest(template="empty", batch="lead_acid_manufacturing_natural", timeoutTicks=4000)
    public static void naturalWorkstationManufacturesCellThroughAllTwelvePaidRuns(GameTestHelper h) {
        h.setBlock(POS,EngineeringComponentContent.COMPONENT_WORKSTATION.get());
        var machine=(ComponentWorkstationBlockEntity)h.getBlockEntity(POS);
        var stock=stock();
        var original=sum(stock);
        int[] stage={0};
        long[] paid={0};
        start(h,machine,stock,stage[0],paid);
        h.onEachTick(()->{
            if(machine.result()!=ProcessingBatch.TickResult.COMPLETED) return;
            for(int slot=0;slot<ComponentWorkstationBlockEntity.OUTPUT;slot++)
                if(!machine.items().getStackInSlot(slot).isEmpty()) return;
            h.assertTrue(machine.energyStorage().getEnergyStored()==0,"Every actual work step is paid and the commit takes no second fee");
            for(int slot=ComponentWorkstationBlockEntity.OUTPUT;slot<ComponentWorkstationBlockEntity.SLOTS;slot++) {
                var product=machine.items().extractItem(slot,64,false);
                if(!product.isEmpty()) stock.add(product);
            }
            stage[0]++;
            if(stage[0]==ROUTE.length) {
                var assembly=stock.stream().filter(s->root(s,CELL)).findFirst().orElseThrow();
                h.assertTrue(LeadAcidManufacturing.install(assembly)!=null,"Natural block ticker completes an installable actual cell");
                MaterialProcessAudit.requireConserved(original,List.of(sum(stock)),MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
                h.assertTrue(paid[0]==java.util.Arrays.stream(ROUTE).mapToLong(m->m.ticks*16L).sum(),"All twelve paid programs counted exactly once");
                h.succeed();
            } else start(h,machine,stock,stage[0],paid);
        });
    }

    private static void start(GameTestHelper h, ComponentWorkstationBlockEntity machine, List<ItemStack> stock, int stage, long[] paid) {
        var mode=ROUTE[stage];
        h.assertTrue(machine.selectMode(mode),"Select the next actual program with empty inputs");
        var values=inputs(stock,mode);
        for(int slot=0;slot<3;slot++) if(!values.get(slot).isEmpty())
            h.assertTrue(machine.items().insertItem(slot,values.get(slot),false).isEmpty(),"Insert real manufacturing input "+slot+" for "+mode);
        int required=mode.ticks*16;
        int supplied=0;
        while(supplied<required) {
            int accepted=machine.energyStorage().receiveEnergy(required-supplied,false);
            h.assertTrue(accepted>0,"Actual workstation accepts the finite paid work budget");
            supplied+=accepted;
        }
        paid[0]+=supplied;
    }

    private static List<ItemStack> inputs(List<ItemStack> stock,Mode mode) {
        ItemStack a=ItemStack.EMPTY,b=ItemStack.EMPTY,c=ItemStack.EMPTY;
        switch(mode) {
            case LEAD_GRID_CAST -> a=take(stock,LEAD,GRID_MASS);
            case BATTERY_GLASS_FUSE -> a=take(stock,MaterialCatalog.QUARTZ,VESSEL_MASS+SEPARATOR_MASS);
            case SILICA_FIBER_DRAW -> a=take(stock,GLASS_PREFORM,SEPARATOR_MASS);
            case SILICA_SEPARATOR_FORM -> a=take(stock,SILICA_FIBER,SEPARATOR_MASS);
            case BATTERY_VESSEL_FORM -> a=take(stock,GLASS_PREFORM,VESSEL_MASS);
            case LEAD_PASTE_MIX -> { a=take(stock,LEAD_OXIDE,OXIDE_MASS); b=take(stock,SULFURIC_ACID,PASTE_ACID_MASS); c=take(stock,WATER,PASTE_WATER_MASS); }
            case LEAD_PLATE_PASTE -> { a=take(stock,WET_PASTE,PASTE_SOLID_MASS+PASTE_WATER_MASS); b=take(stock,GRID,GRID_MASS); c=take(stock,GRID,GRID_MASS); }
            case LEAD_PLATE_CURE -> a=take(stock,WET_PLATES,PASTE_SOLID_MASS+PASTE_WATER_MASS+2*GRID_MASS);
            case LEAD_PLATE_DRY -> a=take(stock,CURED_WET_PLATES,PASTE_SOLID_MASS+PASTE_WATER_MASS+2*GRID_MASS);
            case LEAD_CELL_FILL -> { a=take(stock,CURED_PLATES,PASTE_SOLID_MASS+2*GRID_MASS); b=take(stock,SULFURIC_ACID,FILL_ACID_MASS); c=take(stock,WATER,FILL_WATER_MASS); }
            case LEAD_CELL_ASSEMBLE -> { a=take(stock,FILLED_PLATES,ACTIVE_MASS+2*GRID_MASS); b=take(stock,SEPARATOR,SEPARATOR_MASS); c=take(stock,VESSEL,VESSEL_MASS); }
            default -> throw new IllegalArgumentException("Unexpected route step");
        }
        return List.of(a,b,c);
    }

    public static ItemStack manufacturedCell(GameTestHelper h) {
        return manufacturedCell(h, stock());
    }

    /** Uses and returns actual upstream stock, retaining every excess in the caller's inventory. */
    public static ItemStack manufacturedCell(GameTestHelper h, List<ItemStack> stock) {
        for(var mode:ROUTE) {
            var in=inputs(stock,mode);
            var plan=EngineeringComponentProcess.prepare(mode,in.get(0),in.get(1),in.get(2),h.getLevel().registryAccess());
            if(plan==null) throw new IllegalArgumentException("Invalid actual manufacturing stage "+mode);
            stock.addAll(plan.products());
        }
        return take(stock,CELL,CELL_MASS);
    }
    private static ArrayList<ItemStack> stock() {
        var stock=new ArrayList<ItemStack>();
        for(var value:List.of(amount(LEAD,207_040_000L),amount(MaterialCatalog.QUARTZ,561*G),
                amount(LEAD_OXIDE,OXIDE_MASS+G),amount(SULFURIC_ACID,PASTE_ACID_MASS+G),
                amount(WATER,PASTE_WATER_MASS+G),amount(SULFURIC_ACID,FILL_ACID_MASS+G),amount(WATER,FILL_WATER_MASS+G)))
            stock.add(ImpurityMaterials.create(value));
        return stock;
    }
    private static ItemStack take(List<ItemStack> stock,MaterialIdentity identity,long minimum) {
        for(int i=0;i<stock.size();i++) if(root(stock.get(i),identity)
                && MaterialStackPacking.readCanonicalStack(stock.get(i)).totalMicrograms()>=minimum) return stock.remove(i);
        throw new IllegalArgumentException("Missing actual stock "+identity+" at "+minimum);
    }
    private static boolean root(ItemStack stack,MaterialIdentity identity) {
        var value=MaterialStackPacking.readCanonicalStack(stack);
        return !value.amountsMicrograms().isEmpty() && value.amountsMicrograms().keySet().stream().allMatch(l->l.identity().equals(identity));
    }
    private static MaterialLedger sum(List<ItemStack> stock) {
        var all=MaterialLedger.EMPTY;
        for(var stack:stock) all=all.plus(MaterialStackPacking.readCanonicalStack(stack));
        return all;
    }
}
