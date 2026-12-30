package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metadatacenter.model.validation.report.ValidationReport;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

/**
 * Verifies the tightened boundary between {@code literal-field-meta-schema.json} and
 * {@code iri-field-meta-schema.json} across standalone fields, element children, and template
 * children.
 */
public class LiteralAndIriFieldMetaSchemaTest extends BaseValidationTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private ModelValidator validator;

  @BeforeEach
  void setUp() {
    validator = new CedarValidator();
  }

  private ObjectNode load(String path) throws Exception {
    return (ObjectNode) MAPPER.readTree(TestResourcesUtils.getStringContent(path));
  }

  private ObjectNode elementHoldingField(String childKey, ObjectNode field) throws Exception {
    ObjectNode element = load("elements/empty-element.json");
    ((ObjectNode) element.get("properties")).set(childKey, field);
    ((ObjectNode) element.at("/properties/@context/properties"))
        .putObject(childKey)
        .putArray("enum")
        .add("https://schema.metadatacenter.org/properties/" + childKey);
    element.withArray("required").add(childKey);
    element.withObject("/_ui").withArray("order").add(childKey);
    element.withObject("/_ui/propertyLabels").put(childKey, childKey);
    element.withObject("/_ui/propertyDescriptions").put(childKey, "Help text");
    return element;
  }

  private ObjectNode templateHoldingField(String childKey, ObjectNode field) throws Exception {
    ObjectNode template = load("templates/empty-template.json");
    ((ObjectNode) template.get("properties")).set(childKey, field);
    ((ObjectNode) template.at("/properties/@context/properties"))
        .putObject(childKey)
        .putArray("enum")
        .add("https://schema.metadatacenter.org/properties/" + childKey);
    template.withArray("required").add(childKey);
    template.withObject("/_ui").withArray("order").add(childKey);
    template.withObject("/_ui/propertyLabels").put(childKey, childKey);
    template.withObject("/_ui/propertyDescriptions").put(childKey, "Help text");
    return template;
  }

  private static ObjectNode toIdWithoutValue(ObjectNode field) {
    ObjectNode copy = field.deepCopy();
    ObjectNode props = (ObjectNode) copy.get("properties");
    props.remove("@value");
    props.putObject("@id").put("type", "string").put("format", "uri");
    return copy;
  }

  // --- 6 negative tests: missing required and @id-without-@value in standalone / element / template ---

  @Test
  void rejectsStandaloneLiteralFieldMissingRequired() throws Exception {
    ObjectNode field = load("fields/text-field.json");
    field.remove("required");
    ValidationReport report = validator.validateTemplateField(field);
    assertValidationStatus(report, "false");
    assertThat(printReason(report), report.getErrors().iterator().next().getAdditionalInfo().get("schemaFile"),
        is("literal-field-meta-schema.json"));
  }

  @Test
  void rejectsElementLiteralFieldMissingRequired() throws Exception {
    ObjectNode field = load("fields/text-field.json");
    field.remove("required");
    ObjectNode element = elementHoldingField("Text", field);
    assertValidationStatus(validator.validateTemplateElement(element), "false");
  }

  @Test
  void rejectsTemplateLiteralFieldMissingRequired() throws Exception {
    ObjectNode field = load("fields/text-field.json");
    field.remove("required");
    ObjectNode template = templateHoldingField("Text", field);
    assertValidationStatus(validator.validateTemplate(template), "false");
  }

  @Test
  void rejectsStandaloneUnconstrainedLiteralFieldDeclaringIdWithoutValue() throws Exception {
    ObjectNode field = toIdWithoutValue(load("fields/text-field.json"));
    ValidationReport report = validator.validateTemplateField(field);
    assertValidationStatus(report, "false");
    assertThat(printReason(report), report.getErrors().iterator().next().getAdditionalInfo().get("schemaFile"),
        is("literal-field-meta-schema.json"));
  }

  @Test
  void rejectsElementUnconstrainedLiteralFieldDeclaringIdWithoutValue() throws Exception {
    ObjectNode field = toIdWithoutValue(load("fields/text-field.json"));
    ObjectNode element = elementHoldingField("Text", field);
    assertValidationStatus(validator.validateTemplateElement(element), "false");
  }

  @Test
  void rejectsTemplateUnconstrainedLiteralFieldDeclaringIdWithoutValue() throws Exception {
    ObjectNode field = toIdWithoutValue(load("fields/text-field.json"));
    ObjectNode template = templateHoldingField("Text", field);
    assertValidationStatus(validator.validateTemplate(template), "false");
  }

  @Test
  void rejectsControlledTermFieldDeclaringBothIdAndValue() throws Exception {
    ObjectNode field = load("fields/controlled-text-field.json");
    ((ObjectNode) field.get("properties")).putObject("@value")
        .putArray("type").add("string").add("null");

    ValidationReport standalone = validator.validateTemplateField(field);
    assertValidationStatus(standalone, "false");
    assertThat(printReason(standalone), standalone.getErrors().iterator().next().getAdditionalInfo().get("schemaFile"),
        is("iri-field-meta-schema.json"));
    assertValidationStatus(validator.validateTemplateElement(elementHoldingField("Disease", field.deepCopy())), "false");
    assertValidationStatus(validator.validateTemplate(templateHoldingField("Disease", field.deepCopy())), "false");
  }

  // --- 3 positive controlled-term tests (routed under iri-field-meta-schema.json) ---

  @Test
  void validatesStandaloneControlledTermFieldAgainstIriFieldMetaSchema() throws Exception {
    ObjectNode field = load("fields/controlled-text-field.json");
    assertValidationStatus(validator.validateTemplateField(field), "true");

    // Removing _valueConstraints proves CedarValidator routes controlled-term textfields to iri-field-meta-schema.json
    // when they have constraints; with constraints intact, adding an unexpected key reports iri-field-meta-schema.json.
    ObjectNode bad = field.deepCopy();
    bad.put("unexpectedKey", "x");
    ValidationReport report = validator.validateTemplateField(bad);
    assertValidationStatus(report, "false");
    assertThat(printReason(report), report.getErrors().iterator().next().getAdditionalInfo().get("schemaFile"),
        is("iri-field-meta-schema.json"));
  }

  @Test
  void acceptsControlledTermFieldInElement() throws Exception {
    ObjectNode field = load("fields/controlled-text-field.json");
    ((ObjectNode) field.get("_valueConstraints")).put("minLength", 1).put("maxLength", 100);
    ObjectNode element = elementHoldingField("Disease", field);
    assertValidationStatus(validator.validateTemplateElement(element), "true");
  }

  @Test
  void acceptsControlledTermFieldInTemplateIncludingVersion170Binding() throws Exception {
    ObjectNode field = load("fields/controlled-text-field.json");
    field.put("schema:schemaVersion", "1.7.0");
    field.putObject("_valueConstraintRef")
        .put("id", "https://repo.metadatacenter.org/value-constraints/11111111-1111-1111-1111-111111111111")
        .put("version", "1.0.0");
    ObjectNode template = templateHoldingField("Disease", field);
    template.put("schema:schemaVersion", "1.7.0");
    assertValidationStatus(validator.validateTemplate(template), "true");
  }
}
