package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.metadatacenter.model.validation.ValueConstraintBindingValidator.verifyBindingAgainstSource;
import static org.metadatacenter.model.validation.ValueConstraintBindingValidator.verifyRetainedBindings;
import static org.metadatacenter.model.validation.ValueConstraintValidatorTest.*;

class TemporalRulesTest {
  private final CedarValidator validator = new CedarValidator();

  @Test void malformedMigratedFieldsIdentifyTheOffendingProperty() {
    var field = inlineTextField();
    var ui = field.putObject("_ui").put("inputType", "textfield");
    var rules = field.putObject("_valueConstraints").put("temporalType", "xsd:time")
        .put("temporalGranularity", "minute").put("timezoneEnabled", false);
    var findings = new ArrayList<ValidationFinding>();
    TemporalRules.validate(field, "/collection", findings);
    assertEquals(1, findings.size());
    assertEquals("/collection/_valueConstraints", findings.get(0).path());
    assertTrue(findings.get(0).message().contains("temporal field"));

    ui.put("inputType", "temporal");
    rules.put("defaultValue", 12);
    findings.clear();
    TemporalRules.validate(field, "/collection", findings);
    assertEquals(1, findings.size());
    assertEquals("/collection/_valueConstraints/defaultValue", findings.get(0).path());
    assertEquals(ValidationFinding.Category.STRUCTURAL, findings.get(0).category());

    rules.put("defaultValue", "14:35:00").remove("timezoneEnabled");
    findings.clear();
    TemporalRules.validate(field, "/collection", findings);
    assertEquals(1, findings.size());
    assertTrue(findings.get(0).message().contains("timezoneEnabled"));
    ui.put("timezoneEnabled", false);
    findings.clear();
    TemporalRules.validate(field, "/collection", findings);
    assertTrue(findings.isEmpty());
  }

  @Test void sharedRulesAreCheckedIndependentlyOfClockDisplay() throws Exception {
    for (String datatype : List.of("xsd:date", "xsd:dateTime", "xsd:time")) {
      boolean clock = !datatype.equals("xsd:date");
      String precision = clock ? "minute" : "month";
      ObjectNode definition = validTextDefinition();
      ObjectNode source = definition.putObject("_valueConstraints").put("datatype", datatype)
          .put("granularity", precision);
      ObjectNode field = boundTextField();
      ObjectNode ui = field.putObject("_ui").put("inputType", "temporal");
      ObjectNode rules = field.putObject("_valueConstraints").put("requiredValue", false)
          .put("temporalType", datatype).put("temporalGranularity", precision);
      if (clock) {
        assertFalse(validator.validateValueConstraint(definition).canSave());
        source.put("timezoneEnabled", false);
        rules.put("timezoneEnabled", false);
        ui.put("inputTimeFormat", "12h");
      }
      assertTrue(validator.validateValueConstraint(definition).canSave());
      assertTrue(validator.validateTemplateField(field).canSave());
      assertTrue(verifyBindingAgainstSource(field, definition, "").isEmpty());
      ui.put("temporalGranularity", precision);
      assertTrue(validator.validateTemplateField(field).canSave());
      ui.put("temporalGranularity", "hour");
      assertFalse(validator.validateTemplateField(field).canSave());
      assertFalse(verifyBindingAgainstSource(field, definition, "").isEmpty());
      ui.remove("temporalGranularity");
      rules.put("temporalGranularity", clock ? "second" : "year");
      assertFalse(verifyBindingAgainstSource(field, definition, "").isEmpty());
      source.put("granularity", "day").put("timezoneEnabled", false);
      assertFalse(validator.validateValueConstraint(definition).canSave());
    }
  }

  @Test void mixedCopiesResolvePerKeyAndFalseIsExplicit() throws Exception {
    ObjectNode field = inlineTextField();
    ObjectNode ui = field.putObject("_ui").put("inputType", "temporal").put("temporalGranularity", "minute");
    ObjectNode rules = field.putObject("_valueConstraints").put("requiredValue", false)
        .put("temporalType", "xsd:time").put("timezoneEnabled", true);
    for (String format : List.of("12h", "24h")) {
      ui.put("inputTimeFormat", format);
      assertTrue(validator.validateTemplateField(field).canSave());
      for (String value : List.of("14:35:00", "14:35:00Z"))
        assertTrue(FieldValuePolicy.validate(value, field, "", false).isEmpty());
      assertEquals("temporalGranularity", FieldValuePolicy.validate("14:35:12", field, "", false).get(0).code());
    }
    rules.put("timezoneEnabled", false);
    ui.put("timezoneEnabled", true);
    var conflict = FieldValuePolicy.validateConfiguration(field, "/field").get(0);
    assertTrue(conflict.message().contains("/field/_ui/timezoneEnabled"));
    assertTrue(conflict.message().contains("/field/_valueConstraints/timezoneEnabled"));
    assertEquals("timezone", FieldValuePolicy.validate("14:35:00Z", field, "", false).get(0).code());
    ui.put("timezoneEnabled", false);
    rules.put("defaultValue", "14:35Z");
    assertFalse(validator.validateTemplateField(field).canSave());
    rules.put("defaultValue", "14:35").put("temporalGranularity", "minute").remove("timezoneEnabled");
    assertTrue(validator.validateTemplateField(field).canSave());
  }

  @Test void splitSnapshotPreservesBothSharedRulesOnFirstAndRetainedWrites() throws Exception {
    var definition = validTextDefinition();
    definition.putObject("_valueConstraints").put("datatype", "xsd:time")
        .put("granularity", "minute").put("timezoneEnabled", false);
    var field = boundTextField();
    var ui = field.putObject("_ui").put("inputType", "temporal");
    var rules = field.putObject("_valueConstraints").put("temporalType", "xsd:time")
        .put("temporalGranularity", "minute").put("timezoneEnabled", false);
    var canonical = field.deepCopy();
    for (String key : List.of("temporalGranularity", "timezoneEnabled")) {
      ui.set(key, rules.remove(key));
      var split = field.deepCopy();
      assertTrue(verifyBindingAgainstSource(field, definition, "").isEmpty());
      assertTrue(verifyRetainedBindings(canonical, field, "").isEmpty());
      assertTrue(verifyRetainedBindings(field, canonical, "").isEmpty());
      assertEquals(split, field);
      if (key.equals("timezoneEnabled")) ui.put(key, true);
      else ui.put(key, "second");
      assertFalse(verifyBindingAgainstSource(field, definition, "").isEmpty());
      assertFalse(verifyRetainedBindings(split, field, "").isEmpty());
      rules.set(key, canonical.at("/_valueConstraints/" + key));
      assertFalse(verifyRetainedBindings(split, field, "").isEmpty());
      ui.remove(key);
    }
    ui.set("temporalGranularity", rules.remove("temporalGranularity"));
    ui.set("timezoneEnabled", rules.remove("timezoneEnabled"));
    assertFalse(verifyRetainedBindings(canonical, field, "").isEmpty());
    var legacy = field.deepCopy();
    ui.put("timezoneEnabled", true);
    assertTrue(verifyRetainedBindings(legacy, field, "").isEmpty());
  }

  @Test void rebindChecksDefaultAndLeavesOtherLegacyFieldAlone() throws Exception {
    ObjectNode definition = validTextDefinition();
    ObjectNode source = definition.putObject("_valueConstraints").put("datatype", "xsd:time");
    ObjectNode field = boundTextField();
    field.putObject("_ui").put("inputType", "temporal").put("temporalGranularity", "minute");
    field.putObject("_valueConstraints").put("temporalType", "xsd:time").put("requiredValue", true);
    ObjectNode second = field.deepCopy();
    ((ObjectNode) second.get("_ui")).put("temporalGranularity", "second").put("timezoneEnabled", true);
    assertTrue(verifyBindingAgainstSource(field, definition, "").isEmpty());
    assertTrue(verifyBindingAgainstSource(second, definition, "").isEmpty());
    ObjectNode newer = definition.deepCopy().put("pav:version", "2.0.0");
    ((ObjectNode) newer.get("_valueConstraints")).put("granularity", "minute").put("timezoneEnabled", false);
    field.putObject("_ui").put("inputType", "temporal");
    ((ObjectNode) field.get("_valueConstraintRef")).put("version", "2.0.0");
    ObjectNode rules = (ObjectNode) field.get("_valueConstraints");
    rules.put("temporalGranularity", "minute").put("timezoneEnabled", false).put("defaultValue", "14:35Z");
    assertFalse(verifyBindingAgainstSource(field, newer, "").isEmpty());
    rules.put("defaultValue", "14:35");
    assertTrue(verifyBindingAgainstSource(field, newer, "").isEmpty());
    rules.put("defaultValue", "14:35:00");
    assertTrue(verifyBindingAgainstSource(field, newer, "").isEmpty());
    assertTrue(validator.validateTemplateField(field).canSave());
    rules.put("defaultValue", "14:35:12+01:00");
    assertFalse(verifyBindingAgainstSource(field, newer, "").isEmpty());
    assertFalse(validator.validateTemplateField(field).canSave());
    assertTrue(verifyBindingAgainstSource(second, definition, "").isEmpty());
    assertFalse(source.has("granularity"));
  }
}
