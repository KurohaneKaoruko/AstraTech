package org.astratech.material;

import java.util.List;
import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;

/** Canonical pure-element identities, independently keyed from any item's mass profile. */
public final class KnownPureMaterials {
    private KnownPureMaterials() {
    }

    public static List<MaterialIdentity> all() {
        return ElementCatalog.all().stream().map(element -> id(element.materialId())).toList();
    }

    public static MaterialIdentity id(String elementMaterialId) {
        if (ElementCatalog.all().stream().noneMatch(element -> element.materialId().equals(elementMaterialId))) {
            throw new IllegalArgumentException("Unknown element material ID: " + elementMaterialId);
        }
        return MaterialDefinitions.pureElement(elementMaterialId);
    }

    public static boolean contains(MaterialIdentity identity) {
        return identity != null && identity.kind() == MaterialKind.ELEMENT
                && "pure".equals(identity.grade()) && MaterialDefinitions.contains(identity);
    }

    public static MaterialComposition composition(MaterialIdentity identity, long amountMicrograms) {
        if (!contains(identity)) {
            throw new IllegalArgumentException("Not a known pure element identity: "
                    + (identity == null ? "null" : identity.key()));
        }
        return MaterialDefinitions.composition(identity, amountMicrograms);
    }
}
