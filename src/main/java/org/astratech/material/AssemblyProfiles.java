package org.astratech.material;

import net.minecraft.resources.ResourceLocation;

/** Build the structural account directly from already calibrated parts, before registry lookup is safe. */
public final class AssemblyProfiles {
    private AssemblyProfiles() { }

    public static MaterialComposition parts(String... items) {
        MaterialComposition out = MaterialComposition.ZERO;
        for (String part : items) {
            ResourceLocation id = ResourceLocation.parse(part.indexOf(':') < 0 ? "astratech:" + part : part);
            out = out.plus(MaterialProfiles.findKnownItem(id).orElseThrow(
                    () -> new IllegalStateException("Missing assembly part " + id)));
        }
        if (out.elements().isEmpty()) throw new IllegalArgumentException("Missing assembly parts");
        return out;
    }

    public static void register(String id, String... parts) {
        MaterialProfiles.registerItem("astratech:" + id, parts(parts));
    }
}
