package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.metadatacenter.model.validation.report.CedarValidationReport;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class InstanceValidationContractTest {
  private static final ObjectMapper MAPPER = new ObjectMapper();
  @Test void normativeConfigurationCorpus() throws Exception {
    try (var input = getClass().getResourceAsStream("/concordance/configuration-validation.json")) {
      for (var row : MAPPER.readTree(input).get("cases")) {
        var findings = FieldValuePolicy.validateConfiguration(row.get("field"), "");
        List<String> codes = new ArrayList<>(), categories = new ArrayList<>(), paths = new ArrayList<>();
        row.get("codes").forEach(code -> codes.add(code.asText()));
        row.get("categories").forEach(category -> categories.add(category.asText()));
        row.get("paths").forEach(path -> paths.add(path.asText()));
        assertEquals(codes, findings.stream().map(ValidationFinding::code).toList(), row.path("id").asText());
        assertEquals(categories, findings.stream().map(f -> f.category().value()).toList(), row.path("id").asText());
        assertEquals(paths, findings.stream().map(ValidationFinding::path).toList(), row.path("id").asText());
      }
    }
  }
  @Test void normativeLocalValueCorpus() throws Exception {
    try (var input = getClass().getResourceAsStream("/concordance/instance-validation.json")) {
      for (var row : MAPPER.readTree(input).get("cases")) {
        var findings = FieldValuePolicy.validate(row.path("value").asText(), row.get("field"), "/answer/@value",
            row.path("defaultValue").asBoolean());
        List<String> codes = new ArrayList<>(), categories = new ArrayList<>();
        row.get("codes").forEach(code -> codes.add(code.asText()));
        row.get("categories").forEach(category -> categories.add(category.asText()));
        assertEquals(codes, findings.stream().map(ValidationFinding::code).toList(), row.path("id").asText());
        assertEquals(categories, findings.stream().map(f -> f.category().value()).toList(), row.path("id").asText());
        var report = row.path("defaultValue").asBoolean() ? CedarValidationReport.newEmptyReport()
            : CedarValidationReport.newInstanceReport();
        findings.forEach(report::addFinding);
        assertEquals(row.path("defaultValue").asBoolean() ? findings.isEmpty()
            : findings.stream().noneMatch(f -> f.category() == ValidationFinding.Category.STRUCTURAL), report.canSave());
        assertEquals(findings.isEmpty(), report.isValid());
      }
    }
  }

  @Test void schemaDefaultsAndInstanceConstraintsUseDifferentSavePolicies() throws Exception {
    var field = resource("fields/numeric-field.json");
    field.withObject("/_valueConstraints").put("minValue", 0).put("maxValue", 10).put("defaultValue", "11");
    var validator = new CedarValidator();
    var invalidDefault = validator.validateTemplateField(field);
    assertFalse(invalidDefault.canSave(), invalidDefault.toString());
    assertTrue(invalidDefault.getFindings().stream().anyMatch(f -> f.code().equals("maxValue")
        && f.path().equals("/_valueConstraints/defaultValue")));
    field.withObject("/_valueConstraints").remove("defaultValue");
    var template = resource("templates/single-field-template.json");
    template.withObject("/properties").set("Study Name", field);
    var instance = resource("instances/single-field-instance.jsonld");
    var value = instance.withObject("/Study Name"); value.remove("@language");
    value.put("@type", "xsd:decimal").put("@value", "11");
    var report = validator.validateTemplateInstance(instance, template);
    assertTrue(report.canSave(), report.toString());
    assertFalse(report.isValid());
    assertTrue(report.getErrors().isEmpty());
    assertTrue(report.getFindings().stream().anyMatch(f -> f.code().equals("maxValue")));
    value.put("@value", "bad");
    assertFalse(validator.validateTemplateInstance(instance, template).canSave());
    value.remove("@value");
    report = validator.validateTemplateInstance(instance, template);
    assertFalse(report.canSave());
    assertTrue(report.getFindings().stream().anyMatch(f -> f.code().equals("missingProperty")));
    value.putNull("@value");
    field.withObject("/_valueConstraints").put("requiredValue", true);
    report = validator.validateTemplateInstance(instance, template);
    assertTrue(report.canSave(), report.toString());
    assertTrue(report.getFindings().stream().anyMatch(f -> f.code().equals("required")));
  }

  @Test void cardinalityQualityNeverDowngradesTypeOrMissingPropertyFailures() throws Exception {
    var template = resource("templates/multiple-field-items-template.json");
    var instance = resource("instances/multiple-field-items-instance.jsonld");
    template.withObject("/properties/Topic").put("maxItems", 1);
    var validator = new CedarValidator();
    var report = validator.validateTemplateInstance(instance, template);
    assertTrue(report.canSave(), report.toString());
    assertTrue(report.getFindings().stream().anyMatch(f -> f.code().equals("maxItems")));
    instance.put("Topic", "wrong container");
    assertFalse(validator.validateTemplateInstance(instance, template).canSave());
    instance.remove("Topic");
    assertFalse(validator.validateTemplateInstance(instance, template).canSave());
  }
  @Test void anOccurrenceShortfallIsACompletenessFindingAndSaveable() throws Exception {
    // An instance holding fewer occurrences than minItems is incomplete, not malformed: the runbook's save
    // policy lets it be stored, and the TypeScript library is held to the same verdict.
    var template = resource("templates/multiple-field-items-template.json");
    var instance = resource("instances/multiple-field-items-instance.jsonld");
    int held = instance.withArray("/Topic").size();
    template.withObject("/properties/Topic").put("minItems", held + 1);
    var report = new CedarValidator().validateTemplateInstance(instance, template);
    assertTrue(report.canSave(), report.toString());
    assertFalse(report.isValid(), report.toString());
    assertTrue(report.getErrors().isEmpty(), report.toString());
    assertEquals(1, report.getFindings().size(), report.toString());
    var finding = report.getFindings().iterator().next();
    assertEquals("minItems", finding.code());
    assertEquals(ValidationFinding.Category.COMPLETENESS, finding.category());
    assertEquals("/Topic", finding.path());
  }
  @Test void semanticSuccessDoesNotEraseAnUnavailableIndependentCheck() {
    var report = CedarValidationReport.newInstanceReport();
    report.addFinding(new ValidationFinding("regexEvaluation", ValidationFinding.Category.VERIFICATION,
        "/answer/@id", "Regex unavailable", ValidationFinding.VerificationStatus.UNAVAILABLE));
    report.addFinding(new ValidationFinding("semanticNotChecked", ValidationFinding.Category.VERIFICATION,
        "/answer/@id", "Membership not checked", ValidationFinding.VerificationStatus.NOT_CHECKED));
    report.resolveVerification(new ValidationFinding("controlledTermVerified", ValidationFinding.Category.VERIFICATION,
        "/answer/@id", "Term verified", ValidationFinding.VerificationStatus.PASSED));
    assertTrue(report.canSave());
    assertFalse(report.isValid());
    assertEquals(2, report.getFindings().size());
    assertEquals(1, report.getWarnings().size());
  }

  /**
   * No input type names a controlled-term field. Its value constraints restrict an IRI field to terms,
   * and the meta-schemas admit neither "controlled-term" nor "controlled" as an input type, so a field
   * stating one is refused rather than read as a controlled term.
   */
  @Test void noInputTypeNamesAControlledTermField() throws Exception {
    for (String input : List.of("controlled-term", "controlled")) {
      var field = MAPPER.createObjectNode();
      field.putObject("_ui").put("inputType", input);
      field.putObject("_valueConstraints").putArray("ontologies").addObject().put("acronym", "X");
      assertFalse(FieldValuePolicy.isIriField(field), input);
      assertFalse(FieldValuePolicy.isControlled(field), input);
      field.putObject("properties").putObject("@id").put("type", "string");
      assertTrue(FieldValuePolicy.isControlled(field), input);

      var template = resource("templates/single-field-template.json");
      template.withObject("/properties/Study Name/_ui").put("inputType", input);
      assertFalse(new CedarValidator().validateTemplate(template).canSave(), input);
    }
  }

  /**
   * The link input type and every input type starting "ext-" make an IRI field, whether or not the field
   * declares @id, and term constraints then make it a controlled term. The meta-schemas refuse each such
   * field that declares no @id, and every "ext-" type they do not list, so no stored field the validator
   * accepts depends on this answer. The TypeScript library gives the same answer for every shape.
   */
  @Test void linkAndExtInputTypesMakeAnIriFieldWithoutDeclaringId() throws Exception {
    for (String input : List.of("link", "ext-orcid", "ext-unlisted")) {
      var field = MAPPER.createObjectNode();
      field.putObject("_ui").put("inputType", input);
      field.putObject("properties").putObject("rdfs:label").put("type", "string");
      var constraints = field.putObject("_valueConstraints");
      assertTrue(FieldValuePolicy.isIriField(field), input);
      assertFalse(FieldValuePolicy.isControlled(field), input);
      constraints.putArray("ontologies").addObject().put("acronym", "X");
      assertTrue(FieldValuePolicy.isControlled(field), input);

      var report = CedarValidationReport.newInstanceReport();
      FieldValueValidation.validateInstance(MAPPER.createObjectNode().put("rdfs:label", "Term"), field, "", report);
      assertEquals(List.of("controlledStructure"), report.getFindings().stream().map(ValidationFinding::code).toList(), input);

      var template = resource("templates/single-field-template.json");
      var stored = template.withObject("/properties/Study Name");
      stored.withObject("/_ui").put("inputType", input);
      stored.withObject("/_valueConstraints").putArray("ontologies").addObject().put("acronym", "X");
      stored.withObject("/properties").remove("@value");
      assertFalse(new CedarValidator().validateTemplate(template).canSave(), input);
    }
  }

  private static ObjectNode resource(String name) throws Exception {
    return (ObjectNode) MAPPER.readTree(TestResourcesUtils.getStringContent(name));
  }
}
