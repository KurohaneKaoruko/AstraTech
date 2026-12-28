package org.astratech.content.electrochemistry;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** The actual five-part internal assembly of the fixed-model wet diaphragm cell. */
public final class WetElectrolysisContent {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("astratech");
    public static final MaterialComposition CORE_BOM = EngineeringComponentMaterials.ANODE
            .plus(EngineeringComponentMaterials.IRON_CATHODE).plus(EngineeringComponentMaterials.DIAPHRAGM)
            .plus(EngineeringComponentMaterials.GAS_PATH.times(2));
    public static final DeferredItem<Item> CELL_CORE = ITEMS.register("diaphragm_cell_core",
            () -> new Item(new Item.Properties().stacksTo(1)) {
                @Override public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level context,
                                                      List<Component> lines, TooltipFlag flag) {
                    lines.add(Component.translatableWithFallback("tooltip.astratech.wet_electrolysis.core",
                            "Assembled anode, cathode, diaphragm and two separate wet-gas paths for the model electrolyzer."));
                }
            });
    private static boolean registered;

    private WetElectrolysisContent() { }

    public static synchronized void register(IEventBus bus) {
        if (registered) return;
        MaterialProfiles.registerItem("astratech:diaphragm_cell_core", CORE_BOM);
        ITEMS.register(bus);
        registered = true;
    }
}
