package org.astratech.client;

import java.util.Map;
import java.util.stream.Collectors;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import org.astratech.AstraTech;
import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;
import org.astratech.material.MaterialCanisterItem;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialItems;
import org.astratech.registry.ModContent;

/** Only exposed material is tinted. Glass, graduations, labels and hardware retain their own palettes. */
@EventBusSubscriber(modid = AstraTech.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class WorkshopItemAppearance {
    private static final Map<MaterialIdentity, Integer> COLORS = ElementCatalog.all().stream()
            .collect(Collectors.toUnmodifiableMap(e -> MaterialDefinitions.pureElement(e.materialId()),
                    WorkshopItemAppearance::sampleColor));

    private WorkshopItemAppearance() { }

    private static int sampleColor(Element element) {
        return 0xFF000000 | switch (element.symbol()) {
            case "Au" -> 0xFFCE43;
            case "Cu" -> 0xFF9053;
            case "Si" -> 0x9095DE;
            case "Fe" -> 0xD6EAF2;
            default -> element.displayColor();
        };
    }

    @SubscribeEvent
    public static void colors(RegisterColorHandlersEvent.Item event) {
        event.register((stack, layer) -> layer == 1 ? StandardMaterials.identity(stack).map(COLORS::get).orElse(-1) : -1,
                ModContent.MATERIAL_GRAM.get(), ModContent.MATERIAL_KILOGRAM.get());
        event.register((stack, layer) -> layer == 1 ? MaterialCanisterItem.contents(stack)
                .flatMap(load -> load.amountsMicrograms().keySet().stream().findFirst())
                .map(lot -> COLORS.get(lot.identity())).orElse(-1) : -1, MaterialItems.MATERIAL_CANISTER.get());
    }

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> ItemProperties.register(ModContent.FIRED_LINING.get(),
                ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "emblem"),
                (stack, level, entity, seed) -> stack.hasTag() && stack.getTag().getBoolean("AstraTechTab") ? 1F : 0F));
        event.enqueueWork(() -> ItemProperties.register(MaterialItems.MATERIAL_CANISTER.get(),
                ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "canister_fill"),
                (stack, level, entity, seed) -> MaterialCanisterItem.contents(stack)
                        .map(load -> (float) load.totalMicrograms() / MaterialCanisterItem.CAPACITY).orElse(0F)));
    }
}
