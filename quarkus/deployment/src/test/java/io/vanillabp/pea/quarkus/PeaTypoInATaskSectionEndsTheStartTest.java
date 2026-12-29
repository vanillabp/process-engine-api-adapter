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
 * A typo in the section of a task ends the start, as it does in the adapter section. The key is
 * close to the removed <code>fetch-variables</code>, but only that exact name gets the message of
 * this adapter.
 */
@ExtendWith(SuppressOutputExtension.class)
public class PeaTypoInATaskSectionEndsTheStartTest {

  private static final String TYPO = "vanillabp.workflow-modules.pea-test-module.workflows.SampleProcess.tasks.sampleTask.adapters.pea.fetch-variable";

  @RegisterExtension
  static final QuarkusExtensionTest extensionTest = new QuarkusExtensionTest()
      .setArchiveProducer(() -> ShrinkWrap
          .create(JavaArchive.class)
          .addPackage("io.vanillabp.pea.quarkus.sample")
          .addAsResource("application.yaml")
          .addAsResource("META-INF/workflow-module", "META-INF/workflow-module"))
      .overrideConfigKey(TYPO, "all")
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
  public void aTypoInATaskSectionEndsTheStart() {
    // Never runs, because the start fails as it should.
  }

}
