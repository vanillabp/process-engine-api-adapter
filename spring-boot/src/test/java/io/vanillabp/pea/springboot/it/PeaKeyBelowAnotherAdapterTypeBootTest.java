package io.vanillabp.pea.springboot.it;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.vanillabp.integration.adapter.AdapterConfigurationBase;
import io.vanillabp.integration.adapter.spi.AdapterConfigurationKeys;
import io.vanillabp.integration.deployment.DeploymentAutoConfiguration;
import io.vanillabp.integration.processservice.SpringBootMigrationAdapterAutoConfiguration;
import io.vanillabp.integration.test.utils.SuppressOutputExtension;
import io.vanillabp.integration.workflowmodule.WorkflowModuleAutoConfiguration;
import io.vanillabp.pea.springboot.PeaAdapterConfiguration;
import io.vanillabp.pea.springboot.TestOutboxConfiguration;
import io.vanillabp.pea.springboot.TestPersistenceConfiguration;
import io.vanillabp.pea.springboot.processservice.PeaAdapterProcessServiceConfiguration;

/**
 * A key of this adapter below the id of an adapter of another type ends the start. The overlay of
 * this adapter binds the key below every id, so the check for unknown keys does not find it. The
 * platform finds it, because the adapter names its keys.
 */
@ExtendWith(SuppressOutputExtension.class)
public class PeaKeyBelowAnotherAdapterTypeBootTest {

  private static final Class<?>[] SOURCES = {
      PeaAdapterConfiguration.class, PeaAdapterProcessServiceConfiguration.class, WorkflowModuleAutoConfiguration.class, SpringBootMigrationAdapterAutoConfiguration.class, DeploymentAutoConfiguration.class, TestPersistenceConfiguration.class, TestOutboxConfiguration.class, AnotherAdapterType.class
  };

  private static final String AT_THE_ADAPTER = "vanillabp.adapters.elsewhere.fetch-variables";

  private static final String AT_A_TASK = "vanillabp.workflow-modules.pea-test-module.workflows.SomeProcess.tasks.someTask.adapters.elsewhere.fetch-variables";

  /** An adapter of another type, which reads one key of its own. */
  @Configuration
  static class AnotherAdapterType {

    @Bean
    static AdapterConfigurationBase anotherAdapterType() {

      return new AdapterConfigurationBase() {

        @Override
        public String getAdapterType() {

          return "another-type";

        }

      };

    }

    @Bean
    static AdapterConfigurationKeys keysOfTheOtherType() {

      return AdapterConfigurationKeys.of("another-type", AdapterConfigurationKeys.atTheAdapter("connection"));

    }

  }

  @Test
  @DisplayName("A key of this adapter below the id of another type ends the start, at every level")
  public void aKeyBelowTheIdOfAnotherTypeEndsTheStart() {

    final var failure = assertThrows(
        RuntimeException.class,
        () -> new SpringApplicationBuilder(SOURCES)
            .run(
                "--vanillabp.prioritized-adapters=pea,elsewhere",
                "--vanillabp.adapters.elsewhere.type=another-type",
                "--vanillabp.workflow-modules.pea-test-module.adapters.elsewhere.resources-location=classpath*:pea-test-module/processes/none",
                "--%s=all".formatted(AT_THE_ADAPTER),
                "--%s=all".formatted(AT_A_TASK))
            .close());

    final var causes = new StringBuilder();
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      causes
          .append(cause.getMessage())
          .append('\n');
    }
    final var message = causes.toString();
    List
        .of(
            "These 2 keys stand below an adapter id which does not read them.",
            AT_THE_ADAPTER,
            AT_A_TASK,
            "Adapter 'elsewhere' has the type 'another-type', and that type does not read 'fetch-variables' there.",
            "only an adapter of type 'process-engine-api' reads it.")
        .forEach(expected -> assertTrue(
            message.contains(expected),
            () -> "expected\n%s\nin\n%s".formatted(expected, message)));

  }

}
