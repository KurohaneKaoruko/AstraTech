package org.astratech.content.uraniumfuel;

import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import org.astratech.AstraTech;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.mineralprocessing.MineralProcessingRecipe;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;

/** The jaw crusher changes only the run-of-mine label to a crushed batch; every mineral and gangue lot is retained. */
@EventBusSubscriber(modid = AstraTech.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class UraniumFuelRecipes {
    private static final ResourceLocation CRUSHING = UraniumFuelMaterials.id("uraninite_ore_jaw_crushing");
    private static boolean registered;

    private UraniumFuelRecipes() { }

    @SubscribeEvent
    public static synchronized void registerRecipes(FMLCommonSetupEvent event) {
        if (registered) return;
        UraniumFuelMaterials.registerProfiles();
        MaterialProcessDefinition definition = new MaterialProcessDefinition(CRUSHING,
                UraniumFuelMaterials.sourceLedger(), List.of(UraniumFuelMaterials.crushedLedger()),
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, JawCrusherBlockEntity.STROKES_PER_BATCH);
        MineralProcessingContent.registerRecipe(new MineralProcessingRecipe(CRUSHING, definition,
                new ItemStack(UraniumFuelContent.URANINITE_ORE_ITEM.get()),
                List.of(UraniumFuelMaterials.crushedPacket())));
        registered = true;
    }
}
