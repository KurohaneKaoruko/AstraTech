package org.astratech.content.waterpurification;


import org.astratech.material.MaterialStackData;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.item.ItemStack;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialForms.Seal;

/** Existing accounting packets with a checked provenance sidecar. Products use ordinary ImpurityMaterials packets. */
public final class WaterBatchPackets {
    private WaterBatchPackets() {
    }

    public static ItemStack create(NaturalWaterBatch batch) {
        NaturalWaterProfiles.requireSupported(batch);
        ItemStack packet = ImpurityMaterials.create(batch.inputLedger(), Seal.SPRING_WATER);
        CompoundTag data = new CompoundTag();
        data.putInt("WaterPacketVersion", 1);
        data.put("NaturalWaterBatch", NaturalWaterBatch.CODEC.encodeStart(NbtOps.INSTANCE, batch).result().orElseThrow());
        MaterialStackData.setCustomData(packet, data);
        return packet;
    }

    public static NaturalWaterBatch require(ItemStack packet) {
        if (packet.isEmpty() || packet.getCount() != 1 || !MaterialStackData.hasCustomData(packet)) {
            throw new IllegalArgumentException("Expected one water batch packet with explicit provenance");
        }
        CompoundTag data = MaterialStackData.customData(packet);
        if (!data.getAllKeys().equals(Set.of("WaterPacketVersion", "NaturalWaterBatch"))
                || data.getInt("WaterPacketVersion") != 1) {
            throw new IllegalArgumentException("Unknown water packet version/data");
        }
        NaturalWaterBatch batch = NaturalWaterBatch.CODEC.parse(NbtOps.INSTANCE,
                data.get("NaturalWaterBatch")).result().orElseThrow();
        NaturalWaterProfiles.requireSupported(batch);
        if (!ImpurityMaterials.sealedContents(packet, Seal.SPRING_WATER).equals(batch.inputLedger())) {
            throw new IllegalArgumentException("Water packet ledger and provenance disagree");
        }
        return batch;
    }

    public static boolean valid(ItemStack packet) {
        try {
            require(packet.copyWithCount(1));
            return true;
        } catch (RuntimeException invalid) {
            return false;
        }
    }
}
