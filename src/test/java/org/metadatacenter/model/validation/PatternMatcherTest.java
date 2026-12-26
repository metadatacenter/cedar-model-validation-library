package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.metadatacenter.model.validation.PatternMatcher.Verdict;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class PatternMatcherTest {

  /**
   * The shared cases, with the steps each one takes. The TypeScript library holds its own matcher to the same
   * numbers, so a change to either that moves a verdict or the point where the work runs out fails here or there.
   */
  @Test void answersTheSharedCasesInTheRecordedSteps() throws Exception {
    var checks = new ArrayList<Executable>();
    try (var input = getClass().getResourceAsStream("/concordance/regex-policy.json")) {
      for (JsonNode row : new ObjectMapper().readTree(input).get("cases")) {
        String value = row.get("value").isNull() ? null : row.get("value").textValue();
        var expected = new PatternMatcher.Result(
            Verdict.valueOf(row.get("expected").textValue().toUpperCase(Locale.ROOT)), row.get("steps").intValue());
        checks.add(() -> assertEquals(expected, PatternMatcher.run(row.get("pattern").textValue(), value),
            row.get("id").textValue()));
      }
    }
    assertTrue(checks.size() > 300);
    assertAll(checks);
  }

  @ParameterizedTest
  @CsvSource({".*, 1000000, MATCH", "[a-z ]*, 1000000, MATCH", "(?:[a-z]+ ?)*, 200000, MATCH", ".*x, 1000000, LIMIT"})
  void allowsLongTextByItsWork(String pattern, int length, Verdict expected) {
    assertEquals(expected, PatternMatcher.run(pattern, "a".repeat(length)).verdict());
  }

  /** The shapes that could make one step cost far more than another. */
  @Test void boundsTheTimeOfTheCostliestShapes() {
    var wide = new StringBuilder();
    for (int i = 0; i < 4_900; i++) wide.append((char) (0x3000 + 2 * i));
    String text = "a".repeat(1_000_000);
    String[][] shapes = {
        {"(?:[" + wide + "]*)*x", wide.toString().repeat(200) + "!"},
        {"a)|(?:" + "()".repeat(4_900) + "b", "c".repeat(1_000_000)},
        {"(?:" + "()".repeat(4_900) + "a)*b", text},
        {"(.*)\\1*!", "a".repeat(20_000)},
        {"(".repeat(248) + "a" + ")*".repeat(248), "a".repeat(50) + "!"}};
    assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
      for (String[] shape : shapes)
        assertEquals(Verdict.LIMIT, PatternMatcher.run(shape[0], shape[1]).verdict(), shape[0].substring(0, 8));
    });
  }
}
