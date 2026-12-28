package org.astratech.material;

import net.minecraft.network.chat.Component;
import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;

/** Localized display names for canonical material identities and their standard mass units. */
public final class MaterialNames {
    private MaterialNames() {
    }

    public static Component material(MaterialIdentity identity) {
        Element element = element(identity);
        if (element != null) {
            return Component.translatable("element.astratech." + element.materialId());
        }
        return Component.translatable("material.astratech." + identity.materialId().getPath());
    }

    public static Component kind(MaterialIdentity identity) {
        return Component.translatable("material_kind.astratech." + identity.kind().name().toLowerCase(java.util.Locale.ROOT));
    }

    public static Component grade(MaterialIdentity identity) {
        return Component.translatable("material_grade.astratech." + identity.grade());
    }

    public static Component standardUnit(MaterialLot lot, boolean kilogram) {
        MaterialIdentity identity = lot.identity();
        Component unit = Component.translatable(kilogram
                ? "item.astratech.material_unit.kilogram" : "item.astratech.material_unit.gram");
        Element element = element(identity);
        if (element != null) {
            String form = switch (element.phase()) {
                case GAS -> "cylinder";
                case LIQUID -> "flask";
                case UNKNOWN, PREDICTED_SOLID -> "capsule";
                case SOLID -> "element";
            };
            return Component.translatable("item.astratech.standard_material." + form,
                    material(identity), element.symbol(), unit);
        }
        String key = identity.kind() == MaterialKind.MIXTURE
                ? "item.astratech.standard_material.mixture"
                : "item.astratech.standard_material.compound";
        return Component.translatable(key, material(identity), unit);
    }

    private static Element element(MaterialIdentity identity) {
        if (identity.kind() != MaterialKind.ELEMENT) {
            return null;
        }
        return ElementCatalog.all().stream()
                .filter(candidate -> candidate.materialId().equals(identity.materialId().getPath()))
                .findFirst().orElse(null);
    }
}
