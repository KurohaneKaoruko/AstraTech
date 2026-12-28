package org.astratech.content.kiln;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.astratech.material.MaterialComposition;

/** Material vented into this dimension, retained even when the source machine is dismantled. */
public final class AtmosphereLedger extends SavedData {
    private MaterialComposition emitted = new MaterialComposition(java.util.Map.of());

    public static AtmosphereLedger get(ServerLevel level) {
        return org.astratech.platform.forge.registry.LegacyPayloads.ledger(level, AtmosphereLedger::load, AtmosphereLedger::new,
                "astratech_atmosphere");
    }

    public MaterialComposition emitted() {
        return emitted;
    }

    public boolean canRecord(MaterialComposition addition) {
        try {
            emitted.plus(addition);
            return true;
        } catch (ArithmeticException overflow) {
            return false;
        }
    }

    public void record(MaterialComposition addition) {
        emitted = emitted.plus(addition);
        setDirty();
    }

    public static AtmosphereLedger load(CompoundTag tag) {
        AtmosphereLedger ledger = new AtmosphereLedger();
        if (tag.contains("Emitted")) {
            ledger.emitted = MaterialComposition.CODEC.parse(NbtOps.INSTANCE, tag.get("Emitted")).result().orElseThrow();
        }
        return ledger;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.put("Emitted", MaterialComposition.CODEC.encodeStart(NbtOps.INSTANCE, emitted).result().orElseThrow());
        return tag;
    }
}
