package io.vanillabp.pea;

import java.util.Arrays;
import java.util.List;

import io.vanillabp.integration.test.utils.CapturedOutput;

/**
 * Reads what the running test logged, one log line at a time.
 * <p>
 * The adapter says each thing it found at startup in one log line: what it is about, and a
 * sentence which says what to do. A test which reads the whole output as one string and
 * checks the parts on their own can be fooled. The parts may come from two different lines.
 * Several lines name the same workflow module or the same BPMN process, for example. So a
 * test asks for ONE line which holds all the parts.
 * <p>
 * Only the output of the running test counts. The output of the whole class also holds what
 * the tests before it logged, and a line from another test proves nothing about this one.
 */
final class LoggedLines {

  private LoggedLines() {
  }

  /**
   * @param output What the test captured
   * @param parts The texts which have to stand in the same line
   * @return Whether one line logged by the running test holds every part
   */
  static boolean oneLineHoldsAll(
      final CapturedOutput output,
      final String... parts) {

    final var wanted = List.of(parts);
    return output
        .getAllOfThisTest()
        .lines()
        .anyMatch(line -> wanted
            .stream()
            .allMatch(line::contains));

  }

  /**
   * @param output What the test captured
   * @param parts The texts the line was expected to hold
   * @return A message for a failed assertion, with everything the running test logged
   */
  static String noLineHoldsAll(
      final CapturedOutput output,
      final String... parts) {

    return "expected one log line which holds all of "
        + Arrays.toString(parts)
        + ", but the test logged:\n"
        + output.getAllOfThisTest();

  }

}
