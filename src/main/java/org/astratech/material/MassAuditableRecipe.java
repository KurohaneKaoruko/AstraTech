package org.astratech.material;

import net.minecraft.core.RegistryAccess;

/** Opt-in for machines that account for every consumed input, product, remainder and stored emission. */
public interface MassAuditableRecipe {
    /** Throw if any permitted ingredient alternative is unknown or any elemental ledger is unequal. */
    void audit(RegistryAccess registries);
}
