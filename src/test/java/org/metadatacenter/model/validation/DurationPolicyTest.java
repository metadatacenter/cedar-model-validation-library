package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.metadatacenter.model.validation.DurationPolicy.*;

class DurationPolicyTest {
  @Test void malformedRulesMustNotTurnIntoUnrestrictedAnswers() {
    for (String key : List.of("minValue", "maxValue", "coarsestGranularity", "finestGranularity")) {
      var rules = JsonNodeFactory.instance.objectNode();
      assertTrue(validateRules(rules).isEmpty());
      assertEquals(key + " must be a string.", validateRules(rules.putNull(key)).orElseThrow());
      assertEquals(key + " must be a string.", validateRules(rules.put(key, 0)).orElseThrow());
    }
    var reversed = JsonNodeFactory.instance.objectNode()
        .put("coarsestGranularity", "minute").put("finestGranularity", "hour");
    var findings = validate("PT1H", reversed, "/procedure");
    assertEquals(1, findings.size());
    assertEquals("templateConstraint", findings.get(0).code());
    assertEquals(ValidationFinding.Category.STRUCTURAL, findings.get(0).category());
    assertEquals("/procedure", findings.get(0).path());
  }

  @Test void inclusiveBoundsReportTheCorrectSideOfTheInterval() {
    var rules = JsonNodeFactory.instance.objectNode().put("minValue", "PT1M").put("maxValue", "PT2M");
    assertTrue(validate("PT60S", rules, "/elapsed").isEmpty());
    assertTrue(validate("PT120S", rules, "/elapsed").isEmpty());
    assertEquals("Below the minimum.", validate("PT59S", rules, "/elapsed").get(0).message());
    assertEquals("Above the maximum.", validate("PT121S", rules, "/elapsed").get(0).message());
  }

  @Test void exactGrammar() {
    for (String value : List.of("-P0D", "PT30H", "P1Y2M3DT4H5M6.75S", "PT.25S", "PT1.S", "P42D", "PT0001M"))
      assertTrue(isValidLiteral(value), value);
    for (String value : List.of("", "PT", "P", "P1DT", "P1.5Y", "P1.5M", "P1.5D", "PT1.5H", "PT1.5M",
        "P6W", "P-1D", "PT1H2H", "PT.S", "PT1E2S", "PT1S\n", "+P2D", " P2D", "PT1M1H", "PT1S2S"))
      assertFalse(isValidLiteral(value), value);
    assertFalse(isValidLiteral(null));
  }

  @Test void componentsAreIndependent() {
    for (String value : List.of("PT90M", "PT5400S", "-PT1H30M", "P0YT0S", "P2D", "-PT0.000S"))
      assertTrue(validateDefault(value, null, null, "minute", "minute").isEmpty(), value);
    for (String value : List.of("PT90S", "P1M", "P1Y1D", "PT0.25S"))
      assertTrue(validateDefault(value, null, null, "minute", "minute").isPresent(), value);
    assertTrue(validateDefault("P12M", null, null, null, "year").isEmpty());
    assertTrue(validateDefault("P13M", null, null, null, "year").isPresent());
    assertTrue(validateDefault("P365D", null, null, "year", "month").isPresent());
    assertTrue(validateDefault("P1Y2MT48H", null, null, "month", "day").isEmpty());
    assertTrue(validateDefault("PT61M", null, null, null, "hour").isPresent());
    assertTrue(validateDefault("P1M", null, null, "day", null).isPresent());
    assertTrue(validateDefault("PT0.25S", null, null, null, "decimalSecond").isEmpty());
    assertTrue(validateDefault("PT0.25S", null, null, null, "second").isPresent());
    assertTrue(validateRules(null, null, "minute", "hour").isPresent());
    assertTrue(validateRules(null, null, "week", null).isPresent());
    assertTrue(validateRules(null, null, null, "week").isPresent());
  }

  @Test void partialOrderAndPrecision() {
    assertTrue(validateRules("P1M", "P30D", null, null).isPresent());
    assertTrue(validateRules("P1M", "P27D", null, null).isPresent());
    assertTrue(validateRules("P1Y", "P12M", null, null).isEmpty());
    assertTrue(validateRules("PT", null, null, null).isPresent());
    assertTrue(validateRules(null, "PT", null, null).isPresent());
    assertTrue(validateDefault("P27D", null, "P1M", null, null).isEmpty());
    assertTrue(validateDefault("P30D", null, "P1M", null, null).orElseThrow().contains("incomparable"));
    assertTrue(validateDefault("P32D", null, "P1M", null, null).orElseThrow().contains("Above"));
    assertTrue(validateDefault("-P30D", "-P1M", null, null, null).orElseThrow().contains("incomparable"));
    assertTrue(validateDefault("-P400Y", "-P146097D", "-P146097D", null, null).isEmpty());
    String huge = "1" + "0".repeat(500);
    assertTrue(validateDefault("P" + huge + "Y", null, "P12" + "0".repeat(500) + "M", null, null).isEmpty());
    assertTrue(validateDefault("PT0." + "0".repeat(500) + "1S", null, "PT0S", null, null).isPresent());
    for (int i = -100; i <= 100; i++) {
      String sign = i < 0 ? "-" : "";
      String seconds = sign + "PT" + Math.abs(i) * 60 + "S";
      String minutes = sign + "PT" + Math.abs(i) + "M";
      assertTrue(validateDefault(seconds, minutes, minutes, "minute", "minute").isEmpty());
    }
  }
}
