package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metadatacenter.model.validation.report.ValidationReport;

/**
 * Verifies that every ordinary child field and child element in a template or element declares an
 * absolute property IRI in its parent's {@code /properties/@context/properties}, while static
 * fields and attribute-value groups remain exempt from requiring one.
 */
public class ChildPropertyIriValidationTest extends BaseValidationTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private ModelValidator validator;

  @BeforeEach
  void setUp() {
    validator = new CedarValidator();
  }

  private ObjectNode load(String path) throws Exception {
    return (ObjectNode) MAPPER.readTree(TestResourcesUtils.getStringContent(path));
  }

  private static void removeMapping(ObjectNode container, String childKey) {
    ObjectNode ctx = (ObjectNode) container.at("/properties/@context");
    ((ObjectNode) ctx.get("properties")).remove(childKey);
    if (ctx.get("required") instanceof ArrayNode req) {
      for (int i = req.size() - 1; i >= 0; i--) {
        if (childKey.equals(req.get(i).asText())) {
          req.remove(i);
        }
      }
    }
  }

  @Test
  void rejectsTemplateOrdinaryFieldMissingPropertyIri() throws Exception {
    ObjectNode template = load("templates/single-field-template.json");
    assertValidationStatus(validator.validateTemplate(template), "true");

    removeMapping(template, "Study Name");
    ValidationReport report = validator.validateTemplate(template);
    assertValidationStatus(report, "false");
    assertValidationMessage(report, "Child 'Study Name' requires a property IRI",
        "/properties/@context/properties/Study Name");
  }

  @Test
  void rejectsTemplateChildElementAndNestedElementFieldMissingPropertyIri() throws Exception {
    ObjectNode template = load("templates/nested-element-template.json");
    assertValidationStatus(validator.validateTemplate(template), "true");

    ObjectNode missingElementIri = template.deepCopy();
    removeMapping(missingElementIri, "Trade Good");
    ValidationReport elementReport = validator.validateTemplate(missingElementIri);
    assertValidationStatus(elementReport, "false");
    assertValidationMessage(elementReport, "Child 'Trade Good' requires a property IRI",
        "/properties/@context/properties/Trade Good");

    ObjectNode missingNestedFieldIri = template.deepCopy();
    ObjectNode nestedElement = (ObjectNode) missingNestedFieldIri.at("/properties/Trade Good");
    removeMapping(nestedElement, "Product Name");
    ValidationReport nestedReport = validator.validateTemplate(missingNestedFieldIri);
    assertValidationStatus(nestedReport, "false");
    assertValidationMessage(nestedReport, "Child 'Product Name' requires a property IRI",
        "/properties/Trade Good/properties/@context/properties/Product Name");
  }

  @Test
  void rejectsStandaloneElementChildMissingPropertyIri() throws Exception {
    ObjectNode element = load("elements/many-fields-element.json");
    assertValidationStatus(validator.validateTemplateElement(element), "true");

    removeMapping(element, "Title");
    ValidationReport report = validator.validateTemplateElement(element);
    assertValidationStatus(report, "false");
    assertValidationMessage(report, "Child 'Title' requires a property IRI",
        "/properties/@context/properties/Title");
  }

  @Test
  void rejectsRepeatedFieldAndRepeatedElementMissingPropertyIri() throws Exception {
    ObjectNode multiFieldTemplate = load("templates/multiple-field-items-template.json");
    assertValidationStatus(validator.validateTemplate(multiFieldTemplate), "true");
    removeMapping(multiFieldTemplate, "Topic");
    ValidationReport fieldReport = validator.validateTemplate(multiFieldTemplate);
    assertValidationStatus(fieldReport, "false");
    assertValidationMessage(fieldReport, "Child 'Topic' requires a property IRI",
        "/properties/@context/properties/Topic");

    ObjectNode multiElementTemplate = load("templates/multiple-element-items-template.json");
    assertValidationStatus(validator.validateTemplate(multiElementTemplate), "true");
    removeMapping(multiElementTemplate, "Participant");
    ValidationReport elementReport = validator.validateTemplate(multiElementTemplate);
    assertValidationStatus(elementReport, "false");
    assertValidationMessage(elementReport, "Child 'Participant' requires a property IRI",
        "/properties/@context/properties/Participant");
  }

  @Test
  void exemptsStaticFieldsAndAttributeValueGroupsWhileValidatingExplicitGroupIris() throws Exception {
    ObjectNode staticTemplate = load("templates/static-field-template.json");
    assertValidationStatus(validator.validateTemplate(staticTemplate), "true");

    ObjectNode avTemplate = load("templates/attribute-value-template.json");
    removeMapping(avTemplate, "Additional Information");
    assertValidationStatus(validator.validateTemplate(avTemplate), "true");

    // Explicit valid group IRI on attribute-value field is allowed.
    ((ObjectNode) avTemplate.at("/properties/@context/properties"))
        .putObject("Additional Information")
        .putArray("enum")
        .add("https://example.org/attributes");
    assertValidationStatus(validator.validateTemplate(avTemplate), "true");

    // Explicit relative/malformed IRI on attribute-value field is refused.
    ((ObjectNode) avTemplate.at("/properties/@context/properties/Additional Information"))
        .putArray("enum")
        .add("not-an-iri");
    ValidationReport badIri = validator.validateTemplate(avTemplate);
    assertValidationStatus(badIri, "false");
    assertValidationMessage(badIri, "Property IRI for child 'Additional Information' must be an absolute IRI",
        "/properties/@context/properties/Additional Information/enum");
  }
}
