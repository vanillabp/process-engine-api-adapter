package io.vanillabp.pea.springboot.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.TreeSet;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import io.vanillabp.integration.test.utils.SuppressOutputExtension;
import io.vanillabp.pea.PeaConfigurationKeys;

/**
 * Compares the keys this adapter names to the platform with the keys its Spring Boot overlay
 * binds, at all four levels. A key which is bound but not named passes below the id of an adapter
 * of another type, where nobody reads it. If another adapter names a key of the same name, the
 * start even ends on a key which is right.
 */
@ExtendWith(SuppressOutputExtension.class)
public class EveryKeyIsNamedToThePlatformTest {

  @Test
  @DisplayName("The keys named to the platform are the keys the overlay binds below an adapter id")
  public void theNamedKeysAreTheBoundOnes() {

    final var bound = EveryKeyIsKnownToTheIdeTest
        .keysOfTheOverlay()
        .keySet()
        .stream()
        .filter(key -> key.contains(".adapters.*."))
        .collect(Collectors.toCollection(TreeSet::new));

    // the adapter, the workflow module, the workflow and the task. A walk which stops early
    // would compare too little
    assertEquals(
        4,
        bound
            .stream()
            .map(key -> key.substring(0, key.lastIndexOf(".adapters.*.")))
            .distinct()
            .count(),
        bound.toString());
    assertEquals(bound, new TreeSet<>(PeaConfigurationKeys.keysReadBelowAnAdapterId().getKeyPatterns()));

  }

}
