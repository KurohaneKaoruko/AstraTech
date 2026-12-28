package org.astratech.material;

import org.astratech.content.stockroom.PacketBundleItem;
import java.util.List;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Port;
import org.astratech.content.electrochemistry.brine.BrineSeparation;
import org.astratech.content.electrochemistry.brine.BrineSeparationMaterials;
import org.astratech.content.electrochemistry.solar.SolarCrystallizationProcess;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;

/** Representative process feeds and their actual products, kept together on the materials tab. */
public final class MaterialDisplay {
    private MaterialDisplay() { }

    public static List<ItemStack> processExamples() {
        var water = ImpurityMaterials.create(ElectrochemistryMaterials.compoundLedger(MaterialCatalog.WATER, BrineSeparation.WATER_MICROGRAMS));
        var salt = ElectrochemistryMaterials.compoundLedger(MaterialCatalog.SODIUM_CHLORIDE, BrineSeparation.SALT_MICROGRAMS);
        var gypsum = ElectrochemistryMaterials.compoundLedger(MaterialCatalog.GYPSUM, BrineSeparation.GYPSUM_MICROGRAMS);
        var crushed = ImpurityMaterials.create(BrineSeparationMaterials.crushedHalite(salt.plus(gypsum)));
        var filtration = BrineSeparation.prepare(crushed, water);
        var brine = filtration.product(Port.PREPARED_BRINE);
        var solar = SolarCrystallizationProcess.plan(brine);
        var cell = ElectrochemistryProcess.electrolyze(brine, ElectrochemistryProcess.MIN_CELL_TEMPERATURE_MILLIKELVIN);
        return List.of(WaterBatchPackets.create(NaturalWaterProfiles.sampleVariant(0, 1000)), water, crushed,
                filtration.product(Port.HALITE_FILTER_CAKE), solar.crystals(), solar.motherLiquor(), brine,
                cell.product(Port.CELL_LIQUOR), cell.product(Port.ANODE_CHLORINE), cell.product(Port.CATHODE_HYDROGEN));
    }

    public static void addBatches(CreativeModeTab.Output output) {
        processExamples().forEach(output::accept);
        output.accept(PacketBundleItem.example());
        for (var id : List.of(MaterialCatalog.SILICON_DIOXIDE, MaterialCatalog.CALCIUM_CARBONATE,
                MaterialCatalog.CALCIUM_OXIDE, MaterialCatalog.CALCIUM_HYDROXIDE, MaterialCatalog.GYPSUM,
                MaterialCatalog.IRON_OXIDE, MaterialCatalog.COPPER_OXIDE, MaterialCatalog.ALUMINIUM_OXIDE,
                MaterialCatalog.MALACHITE, MaterialCatalog.CASSITERITE)) {
            var lot = MaterialDefinitions.defaultLot(id).orElseThrow();
            output.accept(ImpurityMaterials.create(MaterialLedger.of(lot, lot.basisMicrograms())));
        }
        org.astratech.content.geology.ores.MineralDeposits.addConcentrates(output);
    }
}
