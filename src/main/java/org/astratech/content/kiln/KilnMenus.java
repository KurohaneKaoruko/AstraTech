package org.astratech.content.kiln;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.extensions.IForgeMenuType;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;

public final class KilnMenus {
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, AstraTech.MOD_ID);

    public static final DeferredHolder<MenuType<?>, MenuType<KilnMenu>> REDUCTION_KILN = MENUS.register(
            "reduction_kiln", () -> IForgeMenuType.create(KilnMenu::new));

    private KilnMenus() {
    }

    public static void register(IEventBus modBus) {
        MENUS.register(modBus);
    }
}
