package io.vanillabp.coverage;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import io.vanillabp.integration.test.utils.CoverageGate;
import io.vanillabp.integration.test.utils.SuppressOutputExtension;

/**
 * The versions which the shared modules pin, against the BOMs of both platforms.
 * <p>
 * The core and the mock run on Spring Boot and on Quarkus, and the coverage gate belongs to
 * neither. So they take the older of the two versions which the two BOMs manage, and use
 * only API which both versions have. Renovate leaves their POMs alone, because it would
 * raise a version past the older BOM. So nothing else notices when a framework update moves
 * the version of a BOM and ours no longer fits. This test does.
 * <p>
 * A version of ours may not be newer than the version of any BOM which manages the library.
 * Where both BOMs manage it, it is exactly the older of the two. A library which one BOM
 * does not manage may be older than the version of the other one, because the platform
 * which does not manage it may bring an older one itself.
 * <p>
 * The BOMs are read from the local Maven repository. The Spring Boot and the Quarkus modules
 * of this build have resolved them there before this module runs.
 */
@ExtendWith(SuppressOutputExtension.class)
public class SharedVersionsTest {

  private static final Path ROOT = CoverageGate.repositoryRoot("coverage.repository.root");

  /**
   * The POMs which pin such a version. The same files are named in {@code renovate.json}, in
   * the rule which keeps Renovate away from them.
   */
  private static final List<String> SHARED_POMS = List
      .of(
          "core/pom.xml",
          "mock/pom.xml",
          "test-coverage-report/coverage-gate/pom.xml");

  private static final Pattern PROPERTY = Pattern.compile("\\$\\{([^}]+)}");

  @Test
  @DisplayName("no shared version is newer than a platform BOM, and none is older than both")
  public void sharedVersionsAreTheOlderOfTheTwoBoms() throws Exception {

    final var springBoot = bom(
        "org.springframework.boot",
        "spring-boot-dependencies",
        property(ROOT.resolve("spring-boot/pom.xml"), "spring-boot.version"));
    final var quarkus = bom(
        "io.quarkus",
        "quarkus-bom",
        property(ROOT.resolve("quarkus/pom.xml"), "quarkus.version"));

    final var wrong = new ArrayList<String>();
    for (final var pom : SHARED_POMS) {
      final var shared = managedVersions(read(ROOT.resolve(pom)));
      assertFalse(
          shared.isEmpty(),
          () -> pom
              + " pins no version any more, so this test no longer has to read it");
      shared.forEach((
          library,
          ours) -> {
        final var ofSpringBoot = springBoot.get(library);
        final var ofQuarkus = quarkus.get(library);
        final var managed = Stream
            .of(ofSpringBoot, ofQuarkus)
            .filter(version -> version != null)
            .toList();
        final var tooNew = managed.stream().anyMatch(version -> compare(ours, version) > 0);
        final var notTheOlder = managed.size() == 2 && compare(ours,
            compare(ofSpringBoot, ofQuarkus) < 0 ? ofSpringBoot : ofQuarkus) != 0;
        if (managed.isEmpty() || tooNew || notTheOlder) {
          wrong
              .add(
                  pom
                      + ", "
                      + library
                      + ": ours "
                      + ours
                      + ", Spring Boot "
                      + Optional.ofNullable(ofSpringBoot).orElse("-")
                      + ", Quarkus "
                      + Optional.ofNullable(ofQuarkus).orElse("-"));
        }
      });
    }

    assertTrue(
        wrong.isEmpty(),
        () -> "A version in the POM of a shared module does not fit the BOMs of the platforms. Take "
            + "the older of the two versions where both BOMs manage the library. Never take a "
            + "version newer than a BOM which manages it. A library which neither BOM manages "
            + "belongs in the root POM:\n  "
            + String.join("\n  ", wrong));

  }

  /**
   * What a BOM manages, imports included. Maven takes an entry of the BOM itself before an
   * imported one, and the first import before a later one. This follows the same order.
   */
  private static Map<String, String> bom(
      final String groupId,
      final String artifactId,
      final String version) throws Exception {

    final var pom = read(inTheLocalRepository(groupId, artifactId, version));
    final var properties = properties(pom, version);
    final var managed = new LinkedHashMap<String, String>();
    final var imports = new ArrayList<String[]>();
    for (final var dependency : managedDependencies(pom)) {
      final var coordinates = new String[]{
          text(dependency, "groupId"), text(dependency, "artifactId"), resolve(text(dependency, "version"), properties)
      };
      if ("import".equals(text(dependency, "scope"))) {
        imports.add(coordinates);
      } else {
        managed.putIfAbsent(coordinates[0]
            + ":"
            + coordinates[1], coordinates[2]);
      }
    }
    for (final var imported : imports) {
      bom(imported[0], imported[1], imported[2]).forEach(managed::putIfAbsent);
    }
    return managed;

  }

  private static Map<String, String> managedVersions(
      final Element pom) {

    final var properties = properties(pom, null);
    final var managed = new LinkedHashMap<String, String>();
    for (final var dependency : managedDependencies(pom)) {
      managed
          .put(
              text(dependency, "groupId")
                  + ":"
                  + text(dependency, "artifactId"),
              resolve(text(dependency, "version"), properties));
    }
    return managed;

  }

  /**
   * The local repository of this build, and the one behind it if the build names one.
   * Maven reads an artifact from the second one without copying it into the first.
   */
  private static Path inTheLocalRepository(
      final String groupId,
      final String artifactId,
      final String version) {

    final var file = Path
        .of(groupId.replace('.', '/'), artifactId, version, artifactId
            + "-"
            + version
            + ".pom");
    final var repositories = new ArrayList<String>();
    for (final var property : List.of("shared.versions.repository", "shared.versions.repository.tail")) {
      final var value = System.getProperty(property, "");
      if (!value.isBlank() && !value.contains("${")) {
        repositories.addAll(List.of(value.split(",")));
      }
    }
    return repositories
        .stream()
        .map(repository -> Path.of(repository.trim()).resolve(file))
        .filter(Files::isRegularFile)
        .findFirst()
        .orElseThrow(() -> new IllegalStateException(
            "The BOM "
                + groupId
                + ":"
                + artifactId
                + ":"
                + version
                + " is not in the local "
                + "repositories "
                + repositories
                + ". Build the Spring Boot and the Quarkus "
                + "modules first, they resolve it."));

  }

  private static String property(
      final Path pom,
      final String name) throws Exception {

    return Optional
        .ofNullable(properties(read(pom), null).get(name))
        .orElseThrow(() -> new IllegalStateException(pom
            + " defines no property '"
            + name
            + "'"));

  }

  private static Map<String, String> properties(
      final Element pom,
      final String version) {

    final var properties = new HashMap<String, String>();
    if (version != null) {
      properties.put("project.version", version);
    }
    final var section = child(pom, "properties");
    if (section != null) {
      for (var node = section.getFirstChild(); node != null; node = node.getNextSibling()) {
        if (node instanceof Element property) {
          properties.put(property.getTagName(), property.getTextContent().trim());
        }
      }
    }
    return properties;

  }

  private static List<Element> managedDependencies(
      final Element pom) {

    final var dependencies = new ArrayList<Element>();
    final var management = child(pom, "dependencyManagement");
    final var list = management == null ? null : child(management, "dependencies");
    if (list != null) {
      for (var node = list.getFirstChild(); node != null; node = node.getNextSibling()) {
        if (node instanceof Element dependency && "dependency".equals(dependency.getTagName())) {
          dependencies.add(dependency);
        }
      }
    }
    return dependencies;

  }

  private static String resolve(
      final String value,
      final Map<String, String> properties) {

    if (value == null) {
      return null;
    }
    var resolved = value;
    for (var round = 0; round < 10; ++round) {
      final Matcher matcher = PROPERTY.matcher(resolved);
      if (!matcher.find()) {
        return resolved;
      }
      final var replacement = properties.get(matcher.group(1));
      if (replacement == null) {
        throw new IllegalStateException("No value for '"
            + matcher.group()
            + "' in "
            + value);
      }
      resolved = matcher.replaceFirst(Matcher.quoteReplacement(replacement));
    }
    throw new IllegalStateException("Properties nest too deep in "
        + value);

  }

  /** Compares the numbers of two versions one by one, so 2.0.18 is older than 2.0.20. */
  private static int compare(
      final String left,
      final String right) {

    final var leftParts = left.split("[^0-9]+");
    final var rightParts = right.split("[^0-9]+");
    for (var index = 0; index < Math.max(leftParts.length, rightParts.length); ++index) {
      final var leftNumber = number(leftParts, index);
      final var rightNumber = number(rightParts, index);
      if (leftNumber != rightNumber) {
        return Long.compare(leftNumber, rightNumber);
      }
    }
    return 0;

  }

  private static long number(
      final String[] parts,
      final int index) {

    return index < parts.length && !parts[index].isEmpty() ? Long.parseLong(parts[index]) : 0;

  }

  private static Element read(
      final Path pom) throws Exception {

    return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom.toFile()).getDocumentElement();

  }

  private static Element child(
      final Element parent,
      final String name) {

    for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
      if (node instanceof Element element && name.equals(element.getTagName())) {
        return element;
      }
    }
    return null;

  }

  private static String text(
      final Element parent,
      final String name) {

    final var element = child(parent, name);
    return element == null ? null : element.getTextContent().trim();

  }

}
