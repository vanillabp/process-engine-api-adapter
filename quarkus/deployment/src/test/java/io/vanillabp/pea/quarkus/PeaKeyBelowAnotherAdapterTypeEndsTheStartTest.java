package io.vanillabp.pea.quarkus;

import java.util.List;
import java.util.function.Consumer;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.builder.BuildContext;
import io.quarkus.builder.BuildStep;
import io.quarkus.deployment.builditem.CapabilityBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.test.QuarkusExtensionTest;
import io.vanillabp.integration.adapter.spi.AdapterConfigurationKeys;
import io.vanillabp.integration.deployment.processservice.VanillaBpMigratableProcessServiceBuildItem;
import io.vanillabp.integration.test.utils.SuppressOutputExtension;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/**
 * A key of this adapter below the id of an adapter of another type ends the start. The mapping of
 * this adapter knows the key below every id, so SmallRye accepts it. The platform finds it, because
 * the adapter names its keys.
 */
@ExtendWith(SuppressOutputExtension.class)
public class PeaKeyBelowAnotherAdapterTypeEndsTheStartTest {

  private static final String AT_THE_ADAPTER = "vanillabp.adapters.elsewhere.fetch-variables";

  private static final String AT_A_TASK = "vanillabp.workflow-modules.pea-test-module.workflows.SampleProcess.tasks.sampleTask.adapters.elsewhere.fetch-variables";

  @RegisterExtension
  static final QuarkusExtensionTest extensionTest = new QuarkusExtensionTest()
      .setArchiveProducer(() -> ShrinkWrap
          .create(JavaArchive.class)
          .addPackage("io.vanillabp.pea.quarkus.sample")
          .addClass(KeysOfTheOtherType.class)
          .addAsResource("application.yaml")
          .addAsResource("META-INF/workflow-module", "META-INF/workflow-module"))
      .addBuildChainCustomizer(anotherAdapterType())
      .overrideConfigKey("vanillabp.prioritized-adapters[1]", "elsewhere")
      .overrideConfigKey("vanillabp.adapters.elsewhere.type", "another-type")
      .overrideConfigKey(
          "vanillabp.workflow-modules.pea-test-module.adapters.elsewhere.resources-location",
          "classpath:pea-test-module/processes/none")
      .overrideConfigKey(AT_THE_ADAPTER, "all")
      .overrideConfigKey(AT_A_TASK, "all")
      .assertException(throwable -> {
        final var causes = new StringBuilder();
        for (var cause = throwable; cause != null; cause = cause.getCause()) {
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
            .forEach(expected -> Assertions.assertTrue(
                message.contains(expected),
                () -> "expected\n%s\nin\n%s".formatted(expected, message)));
      });

  /** The other adapter reads one key of its own. */
  @ApplicationScoped
  public static class KeysOfTheOtherType {

    @Produces
    @Singleton
    AdapterConfigurationKeys keysOfTheOtherType() {

      return AdapterConfigurationKeys.of("another-type", AdapterConfigurationKeys.atTheAdapter("connection"));

    }

  }

  /** Announces an adapter of another type, as the extension of that adapter would do. */
  private static Consumer<BuildChainBuilder> anotherAdapterType() {

    return builder -> builder
        .addBuildStep(
            new BuildStep() { // no lambda, because Quarkus wants a class here
              @Override
              public void execute(
                  final BuildContext context) {
                context.produce(new FeatureBuildItem("vanillabp-another-type"));
                context.produce(
                    new CapabilityBuildItem("io.vanillabp.adapter.another-type", "vanillabp-another-type"));
                context.produce(VanillaBpMigratableProcessServiceBuildItem
                    .builder()
                    .adapterType("another-type")
                    .build());
              }
            })
        .produces(VanillaBpMigratableProcessServiceBuildItem.class)
        .produces(CapabilityBuildItem.class)
        .produces(FeatureBuildItem.class)
        .build();

  }

  @Test
  public void aKeyBelowTheIdOfAnotherTypeEndsTheStart() {
    // Never runs, because the start fails as it should.
  }

}
