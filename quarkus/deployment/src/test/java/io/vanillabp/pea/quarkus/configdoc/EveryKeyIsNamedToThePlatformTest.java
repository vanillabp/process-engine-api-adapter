package io.vanillabp.pea.quarkus.configdoc;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import io.vanillabp.integration.test.utils.SuppressOutputExtension;
import io.vanillabp.pea.PeaConfigurationKeys;

/**
 * Compares the keys this adapter names to the platform with the keys its Quarkus overlay binds, at
 * all four levels. The bound keys are read from the file in which the Quarkus build documents them.
 * The test of the same name in the Spring Boot module says what a forgotten key costs.
 */
@ExtendWith(SuppressOutputExtension.class)
public class EveryKeyIsNamedToThePlatformTest {

  @Test
  @DisplayName("The keys named to the platform are the keys the overlay binds below an adapter id")
  public void theNamedKeysAreTheBoundOnes() throws IOException {

    final var bound = EveryMapKeyHasANameTest
        .documentedKeys()
        .stream()
        .map(key -> key.replaceAll("\"[^\"]*\"", "*"))
        .filter(key -> key.contains(".adapters.*."))
        .collect(Collectors.toCollection(TreeSet::new));

    // the adapter, the workflow module, the workflow and the task. A documentation which misses
    // a level would compare too little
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
