package org.astratech.content.standardization;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.astratech.material.MaterialLedger;

/** A saved head setting. Only the original twenty mechanical stops turn with an empty hand. */
sealed interface ScaleSetting permits MeteringProgram, MineralDose {
    String name();
    Component label();
    MeteringProgram step(boolean reverse);
    MaterialLedger source(ItemStack unit);
    ItemStack accumulate(ItemStack feed, ItemStack offered);
    MeteringProgram.Cut prepare(ItemStack feed);
    boolean validOutput(ItemStack stack, int slot);
    List<ItemStack> returnFeed(ItemStack feed);

    static ScaleSetting restore(String key) {
        for (var stop : MeteringProgram.values()) if (stop.name().equals(key)) return stop;
        return MineralDose.valueOf(key);
    }
}
