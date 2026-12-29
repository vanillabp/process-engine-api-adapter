package io.vanillabp.pea.quarkus;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.vanillabp.integration.test.utils.SuppressOutputExtension;

/**
 * A typo in the section of a Process-Engine-API adapter ends the start. No configuration mapping
 * knows the key. The adapter has no build-time mapping of the prefix <code>vanillabp</code>, which
 * would make Quarkus ignore such a key.
 */
@ExtendWith(SuppressOutputExtension.class)
public class PeaTypoInTheAdapterSectionEndsTheStartTest {

  private static final String TYPO = "vanillabp.adapters.pea.name-clash-avoidence";

  @RegisterExtension
  static final QuarkusExtensionTest extensionTest = new QuarkusExtensionTest()
      .setArchiveProducer(() -> ShrinkWrap
          .create(JavaArchive.class)
          .addPackage("io.vanillabp.pea.quarkus.sample")
          .addAsResource("application.yaml")
          .addAsResource("META-INF/workflow-module", "META-INF/workflow-module"))
      .overrideConfigKey(TYPO, "none")
      .assertException(throwable -> {
        final var causes = new StringBuilder();
        for (var cause = throwable; cause != null; cause = cause.getCause()) {
          causes
              .append(cause.getMessage())
              .append('\n');
        }
        final var message = causes.toString();
        Assertions.assertTrue(message.contains(TYPO), () -> "expected the typo to end the start but got:\n"
            + message);
        Assertions.assertTrue(message.contains("does not map to any root"), message);
      });

  @Test
  public void aTypoInTheAdapterSectionEndsTheStart() {
    // Never runs, because the start fails as it should.
  }

}
