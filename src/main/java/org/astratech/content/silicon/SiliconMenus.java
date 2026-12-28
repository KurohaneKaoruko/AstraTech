package org.astratech.content.silicon;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.extensions.IForgeMenuType;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;

public final class SiliconMenus {
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, AstraTech.MOD_ID);
    public static final DeferredHolder<MenuType<?>, MenuType<SiliconFurnaceMenu>> SILICON_FURNACE = MENUS.register(
            "silicon_reduction_furnace", () -> IForgeMenuType.create(SiliconFurnaceMenu::new));

    private SiliconMenus() { }

    public static void register(IEventBus modBus) {
        MENUS.register(modBus);
    }
}
