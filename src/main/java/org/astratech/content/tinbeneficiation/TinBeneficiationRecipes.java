package org.astratech.content.tinbeneficiation;

import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.astratech.AstraTech;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.mineralprocessing.MineralProcessingRecipe;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;

/** Registers the identity-changing, but mass-preserving, cassiterite crushing hand-off. */
@EventBusSubscriber(modid = AstraTech.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class TinBeneficiationRecipes {
    private static final ResourceLocation CASSITERITE_CRUSHING =
            TinBeneficiationMaterials.id("cassiterite_ore_jaw_crushing");
    private static final int JAW_CRUSHER_BATCH_STROKES = JawCrusherBlockEntity.STROKES_PER_BATCH;
    private static boolean registered;

    private TinBeneficiationRecipes() {
    }

    /** The crusher only changes the physical size/lot label; no mineral is discarded at this stage. */
    @SubscribeEvent
    public static synchronized void registerRecipes(FMLCommonSetupEvent event) {
        if (registered) {
            return;
        }
        TinBeneficiationMaterials.registerProfiles();
        MaterialProcessDefinition definition = new MaterialProcessDefinition(
                CASSITERITE_CRUSHING,
                TinBeneficiationMaterials.source().materialLedger(1),
                List.of(TinBeneficiationMaterials.crushedLedger()),
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION,
                JAW_CRUSHER_BATCH_STROKES);
        MineralProcessingContent.registerRecipe(new MineralProcessingRecipe(
                CASSITERITE_CRUSHING,
                definition,
                new ItemStack(TinBeneficiationContent.CASSITERITE_ORE_ITEM.get()),
                List.of(TinBeneficiationMaterials.crushedPacket())));
        registered = true;
    }
}
