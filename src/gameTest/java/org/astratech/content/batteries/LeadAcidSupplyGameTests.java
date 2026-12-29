package org.astratech.content.batteries;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

import static org.astratech.content.batteries.LeadAcidMaterials.G;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class LeadAcidSupplyGameTests {
    private static final BlockPos POS = new BlockPos(3, 2, 3);
    private LeadAcidSupplyGameTests() { }

    @GameTest(template="empty", batch="lead_acid_supply")
    public static void actualOreAndRetainedRoasterGasManufactureAnInstallableCell(GameTestHelper h) {
        var galena = MineralDeposits.deposits().stream().filter(d -> d.key().equals("galena")).findFirst().orElseThrow().stack();
        var quartz = new ItemStack(GeologyContent.QUARTZ_ORE_ITEM.get());
        var stock = new ArrayList<ItemStack>(List.of(galena, quartz,
                batch("carbon", 12 * G), batch("water", 1806 * G)));
        var original = sum(stock);
        crush(stock, galena);
        crush(stock, quartz);
        var broken = stock.stream().filter(s -> MineralProcesses.sort(s) != null).findFirst().orElseThrow();
        var sorting = MineralProcesses.sort(broken);
        stock.remove(broken);
        stock.addAll(sorting.products());
        react(h, stock, cut(stock, "water", 432 * G), ItemStack.EMPTY);
        react(h, stock, take(stock, MineralDeposits.phase("galena"), 478_080_000L),
                cut(stock, "oxygen", 288 * G));
        react(h, stock, take(stock, MineralDeposits.phase("lead_oxide"), 223_040_000L),
                take(stock, MineralDeposits.phase("carbon"), 12 * G));
        react(h, stock, take(stock, MineralDeposits.phase("sulfur_dioxide"), 128 * G),
                take(stock, MineralDeposits.phase("oxygen"), 96 * G));
        react(h, stock, take(stock, MineralDeposits.phase("sulfur_trioxide"), 80 * G),
                cut(stock, "water", 108 * G));
        h.assertTrue(mass(stock, "sulfuric_acid") == 588 * G && mass(stock, "lead") == 207_040_000L
                && mass(stock, "lead_oxide") == 1_115_200_000L,
                "Actual roasting, limited carbon reduction and captured gas yield the battery feeds");
        var cell = LeadAcidManufacturingGameTests.manufacturedCell(h, stock);
        h.assertTrue(LeadAcidManufacturing.install(cell) != null,
                "The unchanged natural-ore process products can enter every real battery manufacturing program");
        h.assertTrue(stock.stream().anyMatch(s -> rooted(s, MineralDeposits.TAILINGS))
                && mass(stock, "carbon_monoxide") == 28 * G,
                "The ore tailings and reducing gas remain present beside the completed cell");
        MaterialProcessAudit.requireConserved(original, List.of(sum(stock), read(cell)),
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        h.succeed();
    }

    @GameTest(template="empty", batch="lead_acid_supply_natural", timeoutTicks=1800)
    public static void naturalClosedFurnacePaysForLeadAndBothAcidGasPrograms(GameTestHelper h) {
        for (int x=-1; x<=1; x++) for (int y=0; y<=2; y++) for (int z=-2; z<=0; z++)
            h.setBlock(POS.offset(x,y,z), ModContent.KILN_BRICKS.get());
        h.setBlock(POS.north().above(), Blocks.AIR);
        h.setBlock(POS.north().above(2), ChemistryContent.LIME_KILN_GAS_HOOD.get());
        h.setBlock(POS, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState()
                .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
        var furnace = (MineralPlantEntity) h.getLevel().getBlockEntity(h.absolutePos(POS));
        h.assertTrue(furnace != null && furnace.inspect().formed(), "The closed furnace has an actual hood and lining");
        var stock = new ArrayList<ItemStack>(List.of(batch("galena", 1_434_240_000L),
                batch("carbon",12*G), batch("water",540*G)));
        var original = sum(stock);
        int[] stage = {0};
        int[] pending = {0};
        long[] paid = {0};
        start(h, furnace, stock, 0, pending);
        h.onEachTick(() -> {
            if (pending[0]>0) {
                int received=furnace.power().receiveEnergy(pending[0],false);
                h.assertTrue(received>=0 && received<=2000,"The normal inlet retains its per-tick transfer limit");
                pending[0]-=received;
                paid[0]+=received;
            }
            var items = furnace.items();
            if (!items.getStackInSlot(0).isEmpty() || !items.getStackInSlot(1).isEmpty()) return;
            h.assertTrue(furnace.power().getEnergyStored()==0, "The commit takes exactly the final paid work step");
            for (int slot=2; slot<items.getSlots(); slot++) {
                var output=items.extractItem(slot,64,false);
                if(!output.isEmpty()) stock.add(output);
            }
            if (++stage[0] == 5) {
                h.assertTrue(paid[0] == (320+260+220+260+160)*32L && mass(stock,"sulfuric_acid")==588*G
                        && mass(stock,"lead")==207_040_000L && mass(stock,"lead_oxide")==1_115_200_000L,
                        "All five real ticker programs pay their exact work and preserve the expected useful feeds");
                MaterialProcessAudit.requireConserved(original,List.of(sum(stock)),MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
                h.succeed();
            } else start(h,furnace,stock,stage[0],pending);
        });
    }

    private static void start(GameTestHelper h, MineralPlantEntity furnace, List<ItemStack> stock, int stage, int[] pending) {
        ItemStack a, b;
        switch(stage) {
            case 0 -> { a=cut(stock,"water",432*G); b=ItemStack.EMPTY; }
            case 1 -> { a=take(stock,MineralDeposits.phase("galena"),1_434_240_000L); b=cut(stock,"oxygen",288*G); }
            case 2 -> { a=take(stock,MineralDeposits.phase("lead_oxide"),223_040_000L); b=take(stock,MineralDeposits.phase("carbon"),12*G); }
            case 3 -> { a=take(stock,MineralDeposits.phase("sulfur_dioxide"),128*G); b=take(stock,MineralDeposits.phase("oxygen"),96*G); }
            case 4 -> { a=take(stock,MineralDeposits.phase("sulfur_trioxide"),80*G); b=take(stock,MineralDeposits.phase("water"),108*G); }
            default -> throw new IllegalArgumentException("Unexpected supply stage");
        }
        var plan=MineralProcesses.react(a,b);
        h.assertTrue(plan!=null && furnace.items().insertItem(0,a,false).isEmpty()
                && furnace.items().insertItem(1,b,false).isEmpty(), "Actual furnace accepts supply stage "+stage);
        pending[0]=plan.ticks()*32;
    }

    private static void crush(List<ItemStack> stock, ItemStack ore) {
        stock.remove(ore);
        stock.addAll(MineralProcessingContent.findRecipe(ore).orElseThrow().products());
    }
    private static void react(GameTestHelper h,List<ItemStack> stock,ItemStack a,ItemStack b) {
        var plan=MineralProcesses.react(a,b);
        h.assertTrue(plan!=null,"The actual upstream reaction accepts its own production lots");
        stock.addAll(plan.products());
    }
    private static ItemStack cut(List<ItemStack> stock,String phase,long mass) {
        var split=read(take(stock,MineralDeposits.phase(phase),mass)).partition(mass);
        if(!split.remainder().amountsMicrograms().isEmpty()) stock.add(ImpurityMaterials.create(split.remainder()));
        return ImpurityMaterials.create(split.portion());
    }
    private static ItemStack take(List<ItemStack> stock,MaterialIdentity phase,long minimum) {
        var value=stock.stream().filter(s->rooted(s,phase)&&read(s).totalMicrograms()>=minimum).findFirst().orElseThrow();
        stock.remove(value);
        return value;
    }
    private static boolean rooted(ItemStack stack,MaterialIdentity phase) {
        var value=read(stack);
        return !value.amountsMicrograms().isEmpty()&&value.amountsMicrograms().keySet().stream().allMatch(l->l.identity().equals(phase));
    }
    private static long mass(List<ItemStack> stock,String phase) {
        return stock.stream().filter(s->rooted(s,MineralDeposits.phase(phase))).map(LeadAcidSupplyGameTests::read)
                .mapToLong(MaterialLedger::totalMicrograms).sum();
    }
    private static ItemStack batch(String phase,long mass) { return ImpurityMaterials.create(MineralDeposits.amount(phase,mass)); }
    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static MaterialLedger sum(List<ItemStack> stock) {
        var value=MaterialLedger.EMPTY;
        for(var stack:stock) value=value.plus(read(stack));
        return value;
    }
}
