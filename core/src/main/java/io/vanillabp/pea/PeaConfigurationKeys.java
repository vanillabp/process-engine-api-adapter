package io.vanillabp.pea;

import io.vanillabp.integration.adapter.spi.AdapterConfigurationKeys;
import io.vanillabp.pea.wiring.PeaFetchVariables;

/**
 * Names the configuration keys this adapter reads below its adapter ids. The platform compares
 * them with the configuration and ends the start for a key of this adapter below the id of an
 * adapter of another type. Both platform modules publish the answer as a bean.
 * <p>
 * The only key is the removed <code>fetch-variables</code>. The adapter still reads it, to refuse
 * it below its own ids. Without this list it would pass below the id of another type, because the
 * overlay of this adapter binds it below every id.
 * <p>
 * A new key in the overlay of the platform modules has to be named here as well. A test in each
 * of the two modules compares both.
 */
public final class PeaConfigurationKeys {

  private PeaConfigurationKeys() {
    // only a static method, no instances
  }

  /**
   * The keys this adapter reads, at every level where it reads them.
   *
   * @return The bean to publish
   */
  public static AdapterConfigurationKeys keysReadBelowAnAdapterId() {

    return AdapterConfigurationKeys.of(
        PeaAdapter.ADAPTER_TYPE,
        AdapterConfigurationKeys.atEveryLevel(PeaFetchVariables.REMOVED_KEY));

  }

}
