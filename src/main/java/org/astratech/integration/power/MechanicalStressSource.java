package org.astratech.integration.power;

/**
 * Minimal adapter-side contract for an external mechanical system.
 *
 * <p>An optional integration can implement this interface around its own
 * stress network. The implementation belongs to that integration; the core
 * never imports or names its API.</p>
 */
public interface MechanicalStressSource {
    /** Removes and returns at most the requested stress. */
    long extractStress(long requestedStress);

    /** Returns stress that the target could not accept. */
    void returnStress(long stress);
}
