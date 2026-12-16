package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.metadatacenter.model.trimmer.JsonLdDocument;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.metadatacenter.model.validation.ValueConstraintBindingValidator.*;
import static org.metadatacenter.model.validation.ValueConstraintValidatorTest.*;

class BooleanValidationTest {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String EXPANDED = "http://www.w3.org/2001/XMLSchema#boolean";
  private static final List<Boolean> FLAGS = List.of(false, true);
  private static final List<String> INVALID = List.of("\"false\"", "\"true\"", "\"0\"", "\"1\"", "0", "1",
      "\"\"", "\"yes\"", "\"no\"", "\"unknown\"", "{}", "[]");
  private final CedarValidator validator = new CedarValidator();

  private static ObjectNode field(boolean bound) {
    ObjectNode field = bound ? boundTextField() : inlineTextField();
    field.putObject("_ui").put("inputType", "boolean");
    field.putObject("_valueConstraints").put("booleanType", "xsd:boolean").put("requiredValue", false);
    ObjectNode props = field.putObject("properties");
    props.putObject("@type").put("type", "string").put("format", "uri");
    props.putObject("@value").putArray("type").add("boolean").add("null");
    field.putArray("required").add("@value").add("@type");
    return field;
  }

  private static ObjectNode template(boolean bound, ObjectNode child) {
    ObjectNode template = templateWithChildren(bound ? "1.7.0" : "1.6.0", "specimenId", child);
    addChildToContainer(template, "viability", inlineNumericField());
    return template;
  }

  private static void verdict(ValidationReport report, boolean valid, boolean save) {
    assertEquals(valid, report.isValid(), () -> report.getFindings().toString());
    assertEquals(save, report.canSave(), () -> report.getFindings().toString());
  }

  @Test void defaultsNeverPopulateClearedAnswers() throws Exception {
    for (boolean bound : FLAGS) for (boolean required : FLAGS) for (String initial : List.of("absent", "true", "false")) {
      ObjectNode field = field(bound);
      ObjectNode rules = (ObjectNode) field.get("_valueConstraints");
      rules.put("requiredValue", required);
      if (!initial.equals("absent")) rules.set("defaultValue", JSON.readTree(initial));
      ObjectNode before = field.deepCopy();
      verdict(validator.validateTemplateField(field), true, true);
      ObjectNode template = template(bound, field);
      verdict(validator.validateTemplate(template), true, true);
      ObjectNode instance = validTemplateInstance("", "99.5");
      ObjectNode answer = instance.putObject("specimenId").put("@type", "xsd:boolean");
      for (String value : List.of("false", "true", "null", "false")) {
        answer.set("@value", JSON.readTree(value));
        boolean incomplete = required && value.equals("null");
        var report = validator.validateTemplateInstance(instance, template);
        verdict(report, !incomplete, true);
        if (incomplete) assertTrue(report.getFindings().stream().anyMatch(f -> f.code().equals("required")
            && f.category() == ValidationFinding.Category.COMPLETENESS && f.path().equals("/specimenId/@value")));
        assertEquals(JSON.readTree(value), answer.get("@value"));
        assertEquals(before, field);
      }
    }
  }

  @Test void malformedWritesAreStructural() throws Exception {
    for (boolean bound : FLAGS) {
      ObjectNode template = template(bound, field(bound));
      ObjectNode instance = validTemplateInstance("", "99.5");
      instance.remove("specimenId");
      verdict(validator.validateTemplateInstance(instance, template), false, false);
      instance.putNull("specimenId");
      verdict(validator.validateTemplateInstance(instance, template), false, false);
      ObjectNode answer = instance.putObject("specimenId");
      verdict(validator.validateTemplateInstance(instance, template), false, false);
      answer.put("@type", EXPANDED);
      verdict(validator.validateTemplateInstance(instance, template), false, false);
      for (String raw : INVALID) {
        answer.set("@value", JSON.readTree(raw));
        var report = validator.validateTemplateInstance(instance, template);
        verdict(report, false, false);
        assertTrue(report.getFindings().stream().anyMatch(f -> f.code().equals("booleanType")), raw);
      }
      answer.put("@value", false);
      verdict(validator.validateTemplateInstance(instance, template), true, true);
      for (String key : List.of("@id", "@language")) {
        answer.put(key, "en");
        verdict(validator.validateTemplateInstance(instance, template), false, false);
        answer.remove(key);
      }
      for (String raw : List.of("false", "null")) {
        answer.set("@value", JSON.readTree(raw));
        answer.remove("@type");
        verdict(validator.validateTemplateInstance(instance, template), false, false);
        for (String type : List.of("\"xsd:string\"", "\"bad\"", "null", "[\"xsd:boolean\",\"xsd:string\"]")) {
          answer.set("@type", JSON.readTree(type));
          verdict(validator.validateTemplateInstance(instance, template), false, false);
        }
      }
    }
  }

  @Test void definitionsAndBindingsKeepLocalDecisions() throws Exception {
    ObjectNode definition = validTextDefinition();
    ObjectNode source = definition.putObject("_valueConstraints").put("datatype", EXPANDED);
    verdict(validator.validateValueConstraint(definition), true, true);
    assertEquals(JSON.readTree("{\"booleanType\":\"xsd:boolean\"}"), projectDefinitionRules(source));
    ObjectNode field = field(true);
    ObjectNode rules = (ObjectNode) field.get("_valueConstraints");
    rules.put("defaultValue", false).put("requiredValue", true);
    assertTrue(verifyBindingAgainstSource(field, definition, "").isEmpty());
    ObjectNode prior = field.deepCopy();
    rules.put("booleanType", EXPANDED).put("defaultValue", true);
    assertTrue(verifyRetainedBindings(prior, field, "").isEmpty());
    assertTrue(verifyBindingAgainstSource(field, definition, "").isEmpty());
    assertFalse(verifyBindingAgainstSource(boundTextField(), definition, "").isEmpty());
    assertFalse(verifyBindingAgainstSource(field, validNumericDefinition(), "").isEmpty());
    rules.put("defaultValue", "false");
    assertFalse(verifyRetainedBindings(prior, field, "").isEmpty());
    rules.put("defaultValue", false);
    rules.put("booleanType", "xsd:string");
    assertFalse(verifyBindingAgainstSource(field, definition, "").isEmpty());
    assertFalse(verifyRetainedBindings(prior, field, "").isEmpty());
    rules.put("booleanType", "xsd:boolean");
    for (String key : List.of("defaultValue", "requiredValue", "booleanType", "minValue", "regex", "minLength",
        "values", "finestGranularity", "granularity", "timezoneEnabled", "unit")) {
      source.put(key, false);
      verdict(validator.validateValueConstraint(definition), false, false);
      assertFalse(verifyBindingAgainstSource(field, definition, "").isEmpty());
      source.remove(key);
    }
    source.put("datatype", "xsd:boolean");
    definition.put("bibo:status", "bibo:draft");
    verdict(validator.validateValueConstraint(definition), true, true);
    assertFalse(verifyBindingAgainstSource(field, definition, "").isEmpty());
    definition.put("bibo:status", "bibo:published");
    ((ObjectNode) field.get("_valueConstraintRef")).put("version", "1.2.3");
    assertFalse(verifyBindingAgainstSource(field, definition, "").isEmpty());
    ((ObjectNode) field.get("_valueConstraintRef")).put("version", "latest");
    verdict(validator.validateTemplateField(field), false, false);
  }

  @Test void defaultsAndSchemaAreCoupledToInputType() throws Exception {
    ObjectNode definition = validTextDefinition();
    definition.putObject("_valueConstraints").put("datatype", "xsd:boolean");
    for (boolean bound : FLAGS) {
      ObjectNode field = field(bound);
      ObjectNode rules = (ObjectNode) field.get("_valueConstraints");
      for (String raw : INVALID) {
        rules.set("defaultValue", JSON.readTree(raw));
        verdict(validator.validateTemplateField(field), false, false);
        if (bound) assertFalse(verifyBindingAgainstSource(field, definition, "").isEmpty());
      }
      rules.putNull("defaultValue");
      verdict(validator.validateTemplateField(field), false, false);
      rules.remove("defaultValue");
      for (String key : List.of("minValue", "regex", "literals", "multipleChoice", "temporalGranularity", "durationType")) {
        rules.put(key, true);
        verdict(validator.validateTemplateField(field), false, false);
        rules.remove(key);
      }
      rules.put("multipleChoice", false);
      verdict(validator.validateTemplateField(field), false, false);
      rules.remove("multipleChoice");
      field.putArray("required").add("@value");
      verdict(validator.validateTemplateField(field), false, false);
      field.putArray("required").add("@type").add("@value");
      verdict(validator.validateTemplateField(field), true, true);
      field.set("properties", inlineTextField().get("properties"));
      verdict(validator.validateTemplateField(field), false, false);
    }
    for (String input : List.of("textfield", "numeric", "temporal", "duration", "checkbox", "radio", "list")) {
      ObjectNode control = inlineTextField();
      control.putObject("_ui").put("inputType", input);
      control.set("properties", field(false).get("properties"));
      verdict(validator.validateTemplateField(control), false, false);
      control.set("_valueConstraints", field(false).get("_valueConstraints"));
      verdict(validator.validateTemplateField(control), false, false);
    }
  }

  @Test void diagnosticsOnlyDescribeTheDeclaredKind() throws Exception {
    ObjectNode field = field(false);
    ((ObjectNode) field.get("_valueConstraints")).put("requiredValue", "false");
    var report = validator.validateTemplate(template(false, field));
    verdict(report, false, false);
    assertEquals(1, report.getErrors().size());
    assertEquals("/properties/specimenId/_valueConstraints/requiredValue", report.getErrors().iterator().next().getLocation());
  }

  @Test void existingLiteralAndCodedFieldsKeepTheirValueSpace() throws Exception {
    for (ObjectNode control : List.of(inlineTextField(), inlineNumericField(), inlineBranchField())) {
      ObjectNode template = template(false, control);
      ObjectNode instance = validTemplateInstance("SP-TEST", "99.5");
      instance.putObject("specimenId").put("@type", "xsd:boolean").put("@value", false);
      verdict(validator.validateTemplateInstance(instance, template), false, false);
      ((ObjectNode) control.get("_valueConstraints")).put("defaultValue", false);
      verdict(validator.validateTemplateField(control), false, false);
    }
    ObjectNode field = field(false);
    assertFalse(FieldValuePolicy.validate("false", field, "", false).isEmpty());
    ((ObjectNode) field.get("_ui")).put("timezoneEnabled", false);
    verdict(validator.validateTemplateField(field), false, false);
    field.putObject("_ui").put("inputType", "boolean");
    field.set("_valueConstraints", inlineTextField().get("_valueConstraints"));
    verdict(validator.validateTemplateField(field), false, false);
  }

  private static ObjectNode repeated(ObjectNode child) {
    return JSON.createObjectNode().put("type", "array").put("minItems", 0).set("items", child);
  }

  @Test void nestedRepeatedFieldsKeepOrderAndPropagateVersions() throws Exception {
    ObjectNode field = field(true);
    ObjectNode element = elementWithChild("1.7.0", "frozen", repeated(field));
    ObjectNode template = template(true, repeated(element));
    verdict(validator.validateTemplateElement(element), true, true);
    verdict(validator.validateTemplate(template), true, true);
    ObjectNode instance = validTemplateInstance("", "99.5");
    ObjectNode occurrence = instance.putArray("specimenId").addObject().put("@id", "https://example.org/sample");
    occurrence.putObject("@context").put("frozen", "https://schema.metadatacenter.org/properties/frozen");
    var values = occurrence.putArray("frozen");
    for (boolean value : List.of(false, true, false))
      values.addObject().put("@type", "xsd:boolean").put("@value", value);
    verdict(validator.validateTemplateInstance(instance, template), true, true);
    ((ObjectNode) values.get(1)).putNull("@value");
    verdict(validator.validateTemplateInstance(instance, template), true, true);
    assertEquals(JSON.readTree("[false,null,false]"), new JsonLdDocument(instance).asJson().at("/specimenId/0/frozen"));
    ((ObjectNode) values.get(1)).put("@type", "xsd:time");
    var report = validator.validateTemplateInstance(instance, template);
    verdict(report, false, false);
    assertTrue(report.getFindings().stream().anyMatch(f -> f.path().equals("/specimenId/0/frozen/1/@type")));
    element.put("schema:schemaVersion", "1.6.0");
    verdict(validator.validateTemplate(template), false, false);
  }

  @Test void rdfDistinguishesNoFromUnanswered() throws Exception {
    ObjectNode instance = JSON.createObjectNode().put("@id", "https://example.org/sample");
    instance.putObject("@context").put("xsd", "http://www.w3.org/2001/XMLSchema#").put("frozen", "https://example.org/frozen");
    ObjectNode answer = instance.putObject("frozen").put("@type", "xsd:boolean");
    for (boolean value : FLAGS) {
      answer.put("@value", value);
      String rdf = new JsonLdDocument(instance).asRdf();
      assertTrue(rdf.contains("\"" + value + "\"^^<" + EXPANDED + ">"), rdf);
    }
    answer.putNull("@value");
    assertTrue(new JsonLdDocument(instance).asRdf().isBlank());
  }
}
