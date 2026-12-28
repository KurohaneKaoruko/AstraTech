package org.astratech.content.element;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;

/** Save compatibility for retired item IDs; element facts themselves are catalogue data. */
public final class ElementItems {
    private static final String MOD_ID = "astratech";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final List<DeferredItem<LegacyElementItem>> LEGACY_ITEMS = createLegacyItems();

    private ElementItems() {
    }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
    }

    public static List<DeferredItem<LegacyElementItem>> legacyItems() {
        return LEGACY_ITEMS;
    }

    public static DeferredItem<LegacyElementItem> legacyItem(int atomicNumber) {
        Element element = ElementCatalog.byAtomicNumber(atomicNumber);
        if (element.form() == ElementForm.INGOT_UNIT) {
            throw new IllegalArgumentException("This legacy ID maps directly to a vanilla ingot");
        }
        return LEGACY_ITEMS.get(legacyIndex(atomicNumber));
    }

    private static List<DeferredItem<LegacyElementItem>> createLegacyItems() {
        List<DeferredItem<LegacyElementItem>> items = new ArrayList<>();
        for (Element element : ElementCatalog.all()) {
            if (element.form() != ElementForm.INGOT_UNIT) {
                items.add(ITEMS.register(element.legacyItemId(),
                        () -> new LegacyElementItem(element, new Item.Properties().stacksTo(64))));
            }
        }
        return List.copyOf(items);
    }

    private static int legacyIndex(int atomicNumber) {
        return atomicNumber - 1 - (atomicNumber > 26 ? 1 : 0)
                - (atomicNumber > 29 ? 1 : 0) - (atomicNumber > 79 ? 1 : 0);
    }
}
