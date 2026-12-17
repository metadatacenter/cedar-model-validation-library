package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.metadatacenter.model.validation.report.CedarValidationReport;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.metadatacenter.model.validation.ValueConstraintValidatorTest.*;
import static org.metadatacenter.model.validation.ValueConstraintBindingValidator.verifyBindingAgainstSource;

class DurationValidationTest {
  private final CedarValidator validator = new CedarValidator();
  private static final String EXPANDED = "http://www.w3.org/2001/XMLSchema#duration";

  private static ObjectNode field(boolean bound) {
    ObjectNode field = bound ? boundTextField() : inlineTextField();
    field.putObject("_ui").put("inputType", "duration");
    field.putObject("_valueConstraints").put("durationType", "xsd:duration").put("requiredValue", false);
    return field;
  }

  private static void verdict(ValidationReport report, boolean valid, boolean savable, String code) {
    assertEquals(valid, report.isValid(), () -> report.getFindings().toString());
    assertEquals(savable, report.canSave(), () -> report.getFindings().toString());
    if (!valid) assertTrue(report.getFindings().stream().anyMatch(f -> f.code().equals(code)
        && f.category() == ValidationPolicy.category(code)), () -> report.getFindings().toString());
  }

  @Test void answersAndClearingUseTheInstancePolicy() throws Exception {
    for (boolean bound : List.of(false, true)) {
      ObjectNode field = field(bound);
      ObjectNode rules = (ObjectNode) field.get("_valueConstraints");
      ObjectNode template = templateWithChildren(bound ? "1.7.0" : "1.6.0", "specimenId", field);
      addChildToContainer(template, "viability", inlineNumericField());
      ObjectNode instance = validTemplateInstance("-P2D", "99.5");
      ObjectNode answer = (ObjectNode) instance.get("specimenId");
      answer.put("@type", EXPANDED);
      verdict(validator.validateTemplateInstance(instance, template), true, true, "");
      rules.put("minValue", "PT0S").put("finestGranularity", "minute");
      verdict(validator.validateTemplateInstance(instance, template), false, true, "minValue");
      answer.put("@type", "xsd:duration");
      for (String amount : List.of("PT90M", "PT1H30M", "PT5400S", "P2D", "PT0S")) {
        answer.put("@value", amount);
        verdict(validator.validateTemplateInstance(instance, template), true, true, "");
        assertEquals(amount, answer.path("@value").asText());
      }
      answer.put("@value", "PT30S");
      verdict(validator.validateTemplateInstance(instance, template), false, true, "durationGranularity");
      rules.put("maxValue", "P1M");
      answer.put("@value", "P30D");
      verdict(validator.validateTemplateInstance(instance, template), false, true, "maxValue");
      for (String invalid : List.of("", "PT1.5H", "P6W", "90", "12:30:00")) {
        answer.put("@value", invalid);
        verdict(validator.validateTemplateInstance(instance, template), false, false, "durationType");
      }
      answer.put("@value", "PT0S").put("@type", "xsd:time");
      verdict(validator.validateTemplateInstance(instance, template), false, false, "valueType");
      answer.putNull("@value").remove("@type");
      verdict(validator.validateTemplateInstance(instance, template), true, true, "");
      rules.put("requiredValue", true);
      verdict(validator.validateTemplateInstance(instance, template), false, true, "required");
      answer.put("@type", "xsd:duration").put("@value", "-PT0S");
      verdict(validator.validateTemplateInstance(instance, template), true, true, "");
    }
  }

  @Test void definitionsAndSnapshotsEnforceEveryOptionalRule() throws Exception {
    ObjectNode definition = validTextDefinition();
    ObjectNode source = definition.putObject("_valueConstraints").put("datatype", EXPANDED);
    for (int mask = 0; mask < 16; mask++) {
      ObjectNode field = field(true);
      ObjectNode rules = (ObjectNode) field.get("_valueConstraints");
      for (ObjectNode target : List.of(source, rules)) {
        for (String name : DurationPolicy.RULES) target.remove(name);
        if ((mask & 1) != 0) target.put("minValue", "PT1H");
        if ((mask & 2) != 0) target.put("maxValue", "PT2H");
        if ((mask & 4) != 0) target.put("coarsestGranularity", "hour");
        if ((mask & 8) != 0) target.put("finestGranularity", "minute");
      }
      assertTrue(validator.validateValueConstraint(definition).canSave());
      for (String value : List.of("PT60M", "PT120M", "PT90M")) {
        rules.put("defaultValue", value);
        assertTrue(verifyBindingAgainstSource(field, definition, "").isEmpty());
        assertTrue(validator.validateTemplateField(field).canSave());
      }
      rules.put("minValue", "PT0S");
      assertFalse(verifyBindingAgainstSource(field, definition, "").isEmpty());
    }
    source.put("minValue", "P1M").put("maxValue", "P30D");
    assertFalse(validator.validateValueConstraint(definition).canSave());
    source.remove("maxValue");
    source.put("coarsestGranularity", "second");
    assertFalse(validator.validateValueConstraint(definition).canSave());
    source.put("coarsestGranularity", "day").put("timezoneEnabled", false);
    assertFalse(validator.validateValueConstraint(definition).canSave());
  }

  @Test void expandedAndCompactDurationNamesAreInterchangeableWithoutRewritingTheSnapshot() {
    ObjectNode definition = validTextDefinition();
    definition.putObject("_valueConstraints").put("datatype", "xsd:duration");
    ObjectNode original = field(true);
    ObjectNode expanded = original.deepCopy();
    ((ObjectNode) expanded.get("_valueConstraints")).put("durationType", EXPANDED);
    assertTrue(verifyBindingAgainstSource(expanded, definition, "").isEmpty());
    assertTrue(ValueConstraintBindingValidator.verifyRetainedBindings(original, expanded, "").isEmpty());
    assertEquals(EXPANDED, expanded.at("/_valueConstraints/durationType").asText());

    ((ObjectNode) expanded.get("_ui")).put("timezoneEnabled", false);
    assertTrue(verifyBindingAgainstSource(expanded, definition, "").stream()
        .anyMatch(f -> f.code().equals("templateConstraint")));
  }

  @Test void aDurationAndAClockCannotUseEachOthersDefinitionsOrCodedAnswers() {
    ObjectNode definition = validTextDefinition();
    String path = "/properties/Interval";
    for (String type : List.of("xsd:duration", "xsd:time")) {
      boolean duration = type.equals("xsd:duration");
      definition.putObject("_valueConstraints").put("datatype", type);
      ObjectNode wrongKind = field(true);
      if (duration) wrongKind.putObject("_ui").put("inputType", "temporal");
      ObjectNode coded = field(true);
      if (!duration) coded.putObject("_ui").put("inputType", "temporal");
      coded.putObject("properties").putObject("@id");
      for (ObjectNode incompatible : List.of(wrongKind, coded)) {
        var findings = verifyBindingAgainstSource(incompatible, definition, path);
        assertEquals(1, findings.size());
        assertEquals("bindingDatatypeMismatch", findings.get(0).code());
        assertEquals(path + "/_valueConstraintRef", findings.get(0).path());
      }
    }
  }

  @Test void durationDoesNotTakeAChoiceFlag() throws Exception {
    for (boolean bound : List.of(false, true)) {
      ObjectNode f = field(bound);
      ObjectNode rules = (ObjectNode) f.get("_valueConstraints");
      assertTrue(validator.validateTemplateField(f).canSave());
      for (boolean flag : List.of(false, true)) {
        rules.put("multipleChoice", flag);
        assertFalse(validator.validateTemplateField(f).canSave());
        assertFalse(FieldValuePolicy.validateConfiguration(f, "").isEmpty());
      }
    }
  }

  @Test void invalidDefaultsBlockBothProfilesAndRebinding() throws Exception {
    for (boolean bound : List.of(false, true)) {
      ObjectNode field = field(bound);
      ObjectNode rules = (ObjectNode) field.get("_valueConstraints");
      ObjectNode definition = validTextDefinition();
      ObjectNode source = definition.putObject("_valueConstraints").put("datatype", "xsd:duration");
      rules.put("defaultValue", "-P2D");
      assertTrue(validator.validateTemplateField(field).canSave());
      for (ObjectNode target : List.of(rules, source))
        target.put("minValue", "PT0S").put("maxValue", "P1M").put("finestGranularity", "minute");
      for (String value : List.of("-P2D", "P30D", "P32D", "PT1S", "PT", "")) {
        rules.put("defaultValue", value);
        assertFalse(validator.validateTemplateField(field).canSave(), value);
        if (bound) assertFalse(verifyBindingAgainstSource(field, definition, "").isEmpty());
      }
      rules.put("defaultValue", "PT0S");
      assertTrue(validator.validateTemplateField(field).canSave());
      ((ObjectNode) field.get("_ui")).put("inputTimeFormat", "24h");
      assertFalse(validator.validateTemplateField(field).canSave());
    }
  }

  @Test void repeatedNestedFieldsKeepVersionAndFindingPath() throws Exception {
    for (boolean bound : List.of(false, true)) {
      String version = bound ? "1.7.0" : "1.6.0";
      ObjectNode field = field(bound);
      ((ObjectNode) field.get("_valueConstraints")).put("coarsestGranularity", "day");
      ObjectNode repeated = field.objectNode().put("type", "array").put("minItems", 0);
      repeated.set("items", field);
      ObjectNode element = elementWithChild(version, "intervals", repeated);
      ObjectNode template = templateWithChildren(version, "assay", element);
      assertTrue(validator.validateTemplate(template).canSave());
      ObjectNode instance = field.objectNode();
      var values = instance.putObject("assay").putArray("intervals");
      for (String amount : List.of("P42D", "P1M"))
        values.addObject().put("@type", "xsd:duration").put("@value", amount);
      var report = CedarValidationReport.newInstanceReport();
      FieldValueValidation.validateInstance(instance, template, "", report);
      verdict(report, false, true, "durationGranularity");
      assertEquals("/assay/intervals/1/@value", report.getFindings().iterator().next().path());
    }
  }

  @Test void rejectsNullDefaultAndStrayRuleKeyOnBoundDuration() throws Exception {
    ObjectNode nullDefault = field(true);
    ObjectNode source = nullDefault.objectNode();
    source.put("@id", "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000001");
    source.put("@type", "https://schema.metadatacenter.org/core/ValueConstraint");
    source.put("pav:version", "1.0.0");
    source.put("bibo:status", "bibo:published");
    source.putObject("_valueConstraints").put("datatype", "xsd:duration");

    ((ObjectNode) nullDefault.get("_valueConstraints")).putNull("defaultValue");
    var nullFindings = ValueConstraintBindingValidator.verifyBindingAgainstSource(nullDefault, source, "");
    assertTrue(nullFindings.stream().anyMatch(f -> "templateConstraint".equals(f.code())
        && "/_valueConstraints/defaultValue".equals(f.path())));
    assertTrue(nullFindings.stream().noneMatch(f -> "durationType".equals(f.code())));

    ObjectNode strayKey = field(true);
    ((ObjectNode) strayKey.get("_valueConstraints")).put("regex", ".*");
    var strayFindings = FieldValuePolicy.validateConfiguration(strayKey, "");
    assertTrue(strayFindings.stream().anyMatch(f -> "templateConstraint".equals(f.code())
        && "/_valueConstraints/regex".equals(f.path())));
  }
}
