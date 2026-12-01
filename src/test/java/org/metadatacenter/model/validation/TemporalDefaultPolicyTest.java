package org.metadatacenter.model.validation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Direct calls of {@link TemporalDefaultPolicy}, which artifact builders make. The shared cases in
 * {@code concordance/instance-validation.json} reach it only through a stated default.
 */
class TemporalDefaultPolicyTest {

  @Test
  void shouldAcceptNoDefaultForEveryTemporalType() {
    for (String type : new String[] {"xsd:date", "xsd:time", "xsd:dateTime", "xsd:gYear"}) {
      assertTrue(TemporalDefaultPolicy.isValid(null, type, "day"), type);
      assertTrue(TemporalDefaultPolicy.isValid("", type, null), type);
    }
  }

  @Test
  void shouldTreatAMissingGranularityAsNone() {
    assertTrue(TemporalDefaultPolicy.isValid("2024-02", "xsd:date", null));
    assertFalse(TemporalDefaultPolicy.isValid("2024-02-30", "xsd:date", null));
  }
}
