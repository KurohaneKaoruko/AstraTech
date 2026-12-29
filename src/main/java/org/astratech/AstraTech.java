package org.astratech;

import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.MinecraftForge;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.astratech.content.basic.BasicMaterialContent;
import org.astratech.registry.ModContent;
import org.astratech.content.element.ElementItems;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.engineering.FormingTools;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.impurityseparator.ImpuritySeparatorContent;
import org.astratech.content.kiln.KilnMenus;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.waterpower.WaterPowerContent;
import org.astratech.content.windpower.WindPowerContent;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.content.tinbeneficiation.TinBeneficiationModule;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.content.uraniumfuel.UraniumFuelContent;
import org.astratech.content.waterpurification.NaturalWaterFluids;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.content.steel.SteelModule;
import org.astratech.material.MaterialSystem;

@Mod(AstraTech.MOD_ID)
public final class AstraTech {
    public static final String MOD_ID = "astratech";

    public AstraTech() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        MinecraftForge.EVENT_BUS.addGenericListener(BlockEntity.class,
                org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities::attach);
        MinecraftForge.EVENT_BUS.addListener(
                org.astratech.platform.forge.registry.LegacyRegistryAliases::missingMappings);
        MaterialSystem.register(modBus);
        org.astratech.content.electrochemistry.ElectrochemistryMaterials.registerDefinitions();
        org.astratech.content.electrochemistry.brine.BrineSeparationMaterials.registerDefinitions();
        org.astratech.content.electrochemistry.engineering.EngineeringComponentContent.register(modBus);
        org.astratech.content.electrochemistry.ElectrochemistryPrototypeMaterials.registerProfiles();
        org.astratech.content.electrochemistry.ElectrochemistryMachineContent.register(modBus);
        org.astratech.content.electrochemistry.WetElectrolysisContent.register(modBus);
        org.astratech.content.electrochemistry.ControlledAbsorptionContent.register(modBus);
        org.astratech.content.electrochemistry.solar.SolarCrystallizationContent.register(modBus);
        BasicMaterialContent.register(modBus);
        ModContent.register(modBus);
        GeologyContent.register(modBus);
        UraniumFuelContent.register(modBus);
        MineralProcessingContent.register(modBus);
        TinBeneficiationModule.register(modBus);
        ChemistryContent.register(modBus);
        org.astratech.content.silicon.SiliconContent.register(modBus);
        SteelModule.register(modBus);
        org.astratech.content.steel.SteelForgingContent.register(modBus);
        TinBronzeContent.register(modBus);
        StandardizationContent.register(modBus);
        ImpuritySeparatorContent.register(modBus);
        NaturalWaterFluids.registerIfCalibrated(modBus);
        WaterPurificationContent.register(modBus);
        ElementItems.register(modBus);
        EngineeringItems.register(modBus);
        FormingTools.register(modBus);
        KilnMenus.register(modBus);
        FormingContent.register(modBus);
        NativePowerContent.register(modBus);
        org.astratech.content.waterpurification.MechanicalWaterPumpContent.register(modBus);
        org.astratech.content.steampower.LowPressureSteamEngineContent.register(modBus);
        WaterPowerContent.register(modBus);
        WindPowerContent.register(modBus);
        org.astratech.content.ceramics.CeramicProcess.register();
        org.astratech.content.ceramics.PorcelainProcess.register();
        org.astratech.content.aluminium.AluminiumContent.register(modBus);
        org.astratech.content.batteries.LeadAcidMaterials.register();
        org.astratech.content.batteries.BatteryRackContent.register(modBus);
        org.astratech.material.MaterialForms.register(modBus);
        org.astratech.content.stockroom.StockroomContent.register(modBus);
        org.astratech.content.geology.NaturalFeedstockProcessing.register(modBus);
        org.astratech.content.primitive.PrimitiveStartContent.register(modBus);
        org.astratech.content.ceramics.CeramicsContent.register(modBus);
        org.astratech.content.electricgrid.ElectricGridContent.register(modBus);
        org.astratech.content.precision.PrecisionContent.register(modBus);
        org.astratech.content.orbital.OrbitalContent.register(modBus);
        modBus.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST,
                org.astratech.platform.forge.registry.LegacyRegistryAliases::registerAliases);
    }
}
