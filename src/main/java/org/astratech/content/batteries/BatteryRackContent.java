package org.astratech.content.batteries;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.material.AssemblyProfiles;
import org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;

public final class BatteryRackContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("astratech");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("astratech");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "astratech");
    public static final DeferredBlock<BatteryRackBlock> RACK = BLOCKS.register("lead_acid_battery_rack", BatteryRackBlock::new);
    public static final DeferredItem<Item> RACK_ITEM = ITEMS.register("lead_acid_battery_rack",
            () -> new BlockItem(RACK.get(), new Item.Properties().stacksTo(1)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BatteryRackEntity>> RACK_ENTITY = ENTITIES.register(
            "lead_acid_battery_rack", () -> BlockEntityType.Builder.of(BatteryRackEntity::new, RACK.get()).build(null));

    private BatteryRackContent() { }

    public static void register(IEventBus bus) {
        AssemblyProfiles.register("lead_acid_battery_rack", "iron_plate", "iron_plate",
                "copper_wire", "copper_wire", "copper_wire", "copper_wire",
                "porcelain_insulator", "porcelain_insulator");
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(BatteryRackContent::capabilities);
        bus.addListener(BatteryRackContent::creative);
    }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, RACK_ENTITY, (entity, side) -> entity.items());
        ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, RACK_ENTITY, BatteryRackEntity::power);
    }

    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().toString().equals("astratech:main")) event.accept(RACK.get());
    }
}
