package org.astratech.content.mineralprocessing.recipes;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import org.astratech.AstraTech;
import org.astratech.content.electrochemistry.brine.BrineSeparationMaterials;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.GeologyMaterials;
import org.astratech.content.geology.GeologyOreSourceBatch;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.mineralprocessing.MineralProcessingRecipe;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** Explicit round-two ore routes for the hand jaw crusher. */
@EventBusSubscriber(modid = AstraTech.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class MineralProcessingRecipes {
    private static final ResourceLocation QUARTZ_ORE_CRUSHING =
            ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "quartz_ore_jaw_crushing");
    private static final ResourceLocation HALITE_ORE_CRUSHING =
            ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "halite_ore_jaw_crushing");

    private static final int JAW_CRUSHER_BATCH_STROKES = JawCrusherBlockEntity.STROKES_PER_BATCH;

    private static boolean registered;

    private MineralProcessingRecipes() {
    }

    /** Items and their material components are registered by common setup; no machine registry is changed here. */
    @SubscribeEvent
    public static synchronized void registerRecipes(FMLCommonSetupEvent event) {
        if (registered) {
            return;
        }
        GeologyMaterials.registerProfiles();

        registerOreCrushingRecipe(QUARTZ_ORE_CRUSHING, GeologyMaterials.quartzOreSourceBatch(),
                GeologyContent.QUARTZ_ORE_ITEM.get());
        registerHaliteCrushingRecipe();
        registered = true;
    }

    /** Crushing changes particle size; the salt and gypsum remain together until dissolution/filtering. */
    private static void registerHaliteCrushingRecipe() {
        GeologyOreSourceBatch source = GeologyMaterials.haliteOreSourceBatch();
        MaterialLedger crushed = BrineSeparationMaterials.crushedHalite(source.childLedger(1));
        MaterialProcessDefinition definition = new MaterialProcessDefinition(HALITE_ORE_CRUSHING,
                source.materialLedger(1), List.of(crushed), MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION,
                JAW_CRUSHER_BATCH_STROKES);
        MineralProcessingContent.registerRecipe(new MineralProcessingRecipe(HALITE_ORE_CRUSHING, definition,
                GeologyContent.HALITE_ORE_ITEM.toStack(), List.of(ImpurityMaterials.create(crushed))));
    }

    private static void registerOreCrushingRecipe(ResourceLocation id,
                                                 GeologyOreSourceBatch source,
                                                 Item feedItem) {
        MaterialLedger mineral = MaterialLedger.of(
                MaterialLot.fixed(source.targetMineral()), source.targetMineralMicrograms());
        MaterialLedger gangue = MaterialLedger.of(
                MaterialLot.fixed(source.gangue()), source.gangueMicrograms());
        List<MaterialLedger> outputs = List.of(mineral, gangue);
        MaterialProcessDefinition definition = new MaterialProcessDefinition(
                id, source.materialLedger(1), outputs,
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, JAW_CRUSHER_BATCH_STROKES);
        List<ItemStack> products = packProducts(outputs);

        MineralProcessingContent.registerRecipe(
                new MineralProcessingRecipe(id, definition, new ItemStack(feedItem), products));
    }

    private static List<ItemStack> packProducts(List<MaterialLedger> outputs) {
        List<ItemStack> products = new ArrayList<>();
        for (MaterialLedger output : outputs) {
            MaterialStackPacking.PackingPlan plan = MaterialStackPacking.prepareWholeGrams(output);
            if (!plan.ready()) {
                throw new IllegalStateException("Cannot pack mineral-processing output: " + plan.detail());
            }
            products.addAll(plan.outputsIncludingRemainderPacket());
        }
        return List.copyOf(products);
    }
}
