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

/** Two separate gas paths and the checked glass heat exchanger form one structural assembly. */
public final class ControlledAbsorptionContent {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("astratech");
    public static final MaterialComposition CORE_BOM = EngineeringComponentMaterials.COOLER
            .plus(EngineeringComponentMaterials.GAS_PATH.times(2));
    public static final DeferredItem<Item> ABSORBER_CORE = ITEMS.register("controlled_absorber_core",
            () -> new Item(new Item.Properties().stacksTo(1)) {
                @Override public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level context,
                        List<Component> lines, TooltipFlag flag) {
                    lines.add(Component.translatableWithFallback("tooltip.astratech.controlled_absorption.core",
                            "Two separate gas paths around a checked glass cooler; coolant and acid remain separate."));
                }
            });
    private static boolean registered;
    private ControlledAbsorptionContent() { }
    public static synchronized void register(IEventBus bus) {
        if (registered) return;
        MaterialProfiles.registerItem("astratech:controlled_absorber_core", CORE_BOM);
        ITEMS.register(bus);
        registered = true;
    }
}
