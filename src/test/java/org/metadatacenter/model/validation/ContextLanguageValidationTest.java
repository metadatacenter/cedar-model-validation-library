package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that all schema artifact meta-schemas enforce BCP-47-style language tags
 * (`^[a-zA-Z]+(-[a-zA-Z0-9]+)*$`) for `@context/@language`.
 */
class ContextLanguageValidationTest extends BaseValidationTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final List<String> VALID_TAGS = List.of("en", "hu-HU", "zh-Hans-CN", "fr-CA", "es-419");
  private static final List<String> INVALID_TAGS = List.of("a b", "", "123", "en_US", "en-", "-en", "en--US", "http://example.org");

  private final CedarValidator validator = new CedarValidator();

  @Test
  void templateContextLanguageRequiresLanguageTag() throws Exception {
    for (String tag : VALID_TAGS) {
      ObjectNode template = readObject("templates/single-field-template.json");
      ((ObjectNode) template.get("@context")).put("@language", tag);
      ValidationReport report = validator.validateTemplate(template);
      assertEquals("true", report.getValidationStatus(), () -> tag + ": " + report.getErrors());
    }
    for (String tag : INVALID_TAGS) {
      ObjectNode template = readObject("templates/single-field-template.json");
      ((ObjectNode) template.get("@context")).put("@language", tag);
      ValidationReport report = validator.validateTemplate(template);
      assertEquals("false", report.getValidationStatus(), "Expected rejection for " + tag);
      assertErrorAt(report, "/@context/@language");
    }
  }

  @Test
  void elementContextLanguageRequiresLanguageTag() throws Exception {
    for (String tag : VALID_TAGS) {
      ObjectNode element = readObject("elements/empty-element.json");
      ((ObjectNode) element.get("@context")).put("@language", tag);
      ValidationReport report = validator.validateTemplateElement(element);
      assertEquals("true", report.getValidationStatus(), () -> tag + ": " + report.getErrors());
    }
    for (String tag : INVALID_TAGS) {
      ObjectNode element = readObject("elements/empty-element.json");
      ((ObjectNode) element.get("@context")).put("@language", tag);
      ValidationReport report = validator.validateTemplateElement(element);
      assertEquals("false", report.getValidationStatus(), "Expected rejection for " + tag);
      assertErrorAt(report, "/@context/@language");
    }
  }

  @Test
  void literalIriAndStaticFieldsRequireLanguageTag() throws Exception {
    for (String fixture : List.of("fields/text-field.json", "fields/link-field.json", "fields/section-break.json")) {
      for (String tag : VALID_TAGS) {
        ObjectNode field = readObject(fixture);
        ((ObjectNode) field.get("@context")).put("@language", tag);
        ValidationReport report = validator.validateTemplateField(field);
        assertEquals("true", report.getValidationStatus(), () -> fixture + " " + tag + ": " + report.getErrors());
      }
      for (String tag : INVALID_TAGS) {
        ObjectNode field = readObject(fixture);
        ((ObjectNode) field.get("@context")).put("@language", tag);
        ValidationReport report = validator.validateTemplateField(field);
        assertEquals("false", report.getValidationStatus(), () -> fixture + " should reject " + tag);
        assertErrorAt(report, "/@context/@language");
      }
    }
  }

  @Test
  void valueConstraintContextLanguageRequiresLanguageTag() throws Exception {
    for (String tag : VALID_TAGS) {
      ObjectNode definition = ValueConstraintValidatorTest.validTextDefinition();
      ((ObjectNode) definition.get("@context")).put("@language", tag);
      ValidationReport report = validator.validateValueConstraint(definition);
      assertTrue(report.canSave(), () -> tag + ": " + report.getErrors());
    }
    for (String tag : INVALID_TAGS) {
      ObjectNode definition = ValueConstraintValidatorTest.validTextDefinition();
      ((ObjectNode) definition.get("@context")).put("@language", tag);
      ValidationReport report = validator.validateValueConstraint(definition);
      assertEquals("false", report.getValidationStatus(), "Expected rejection for " + tag);
      assertErrorAt(report, "/@context/@language");
    }
  }

  private static void assertErrorAt(ValidationReport report, String location) {
    assertTrue(
        report.getErrors().stream().anyMatch(error -> location.equals(error.getLocation())),
        () -> "Expected error at " + location + " in " + report.getErrors());
  }

  private ObjectNode readObject(String resourcePath) throws Exception {
    return (ObjectNode) MAPPER.readTree(TestResourcesUtils.getStringContent(resourcePath));
  }
}
