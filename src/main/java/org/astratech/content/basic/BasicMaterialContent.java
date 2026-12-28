package org.astratech.content.basic;

import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.MaterialItems;

/**
 * Parent integration manifest for the first-round basic content registry.
 *
 * <p>Call {@code BasicMaterialContent.register(modBus)} once from the mod constructor, after
 * {@code MaterialSystem.register(modBus)}. The existing
 * {@code material_gram}, {@code material_kilogram} and {@code impurity} registrations remain in
 * {@code ModContent}; this manifest intentionally does not duplicate them.</p>
 */
public final class BasicMaterialContent {
    private BasicMaterialContent() {
    }

    public static void register(IEventBus bus) {
        MaterialBlocks.register(bus);
        MaterialItems.register(bus);
    }
}
