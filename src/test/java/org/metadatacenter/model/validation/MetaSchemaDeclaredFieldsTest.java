package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metadatacenter.model.validation.report.ValidationReport;

public class MetaSchemaDeclaredFieldsTest extends BaseValidationTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private ModelValidator validator;

  @BeforeEach
  void setUp() {
    validator = new CedarValidator();
  }

  private ObjectNode load(String path) throws Exception {
    return (ObjectNode) MAPPER.readTree(TestResourcesUtils.getStringContent(path));
  }

  private static void addAnnotation(ObjectNode artifact) {
    ((ObjectNode) artifact.get("@context")).put("_annotations", "@nest");
    artifact.putObject("_annotations")
        .putObject("https://example.org/note")
        .put("@value", "hello");
  }

  @Test
  void acceptsAndValidatesLanguageInSchemaContext() throws Exception {
    ObjectNode template = load("templates/empty-template.json");
    ((ObjectNode) template.get("@context")).put("@language", "en");
    assertValidationStatus(validator.validateTemplate(template), "true");
    ((ObjectNode) template.get("@context")).put("@language", 42);
    assertValidationStatus(validator.validateTemplate(template), "false");

    ObjectNode element = load("elements/empty-element.json");
    ((ObjectNode) element.get("@context")).put("@language", "fr");
    assertValidationStatus(validator.validateTemplateElement(element), "true");
    ((ObjectNode) element.get("@context")).put("@language", 42);
    assertValidationStatus(validator.validateTemplateElement(element), "false");

    ObjectNode field = load("fields/text-field.json");
    ((ObjectNode) field.get("@context")).put("@language", "de");
    assertValidationStatus(validator.validateTemplateField(field), "true");
    ((ObjectNode) field.get("@context")).put("@language", 42);
    assertValidationStatus(validator.validateTemplateField(field), "false");

    ObjectNode staticField = load("fields/image-field.json");
    ((ObjectNode) staticField.get("@context")).put("@language", "es");
    assertValidationStatus(validator.validateTemplateField(staticField), "true");
    ((ObjectNode) staticField.get("@context")).put("@language", 42);
    assertValidationStatus(validator.validateTemplateField(staticField), "false");
  }

  @Test
  void validatesStaticFieldContextAndProvenanceFields() throws Exception {
    ObjectNode staticField = load("fields/image-field.json");
    staticField.put("pav:version", "1.0.0");
    staticField.put("pav:previousVersion", "https://repo.metadatacenter.org/template-fields/prev-1");
    staticField.put("pav:derivedFrom", "https://repo.metadatacenter.org/template-fields/src-1");
    addAnnotation(staticField);
    assertValidationStatus(validator.validateTemplateField(staticField), "true");

    ObjectNode badBibo = load("fields/image-field.json");
    ((ObjectNode) badBibo.get("@context")).put("bibo", "https://example.org/wrong/");
    assertValidationStatus(validator.validateTemplateField(badBibo), "false");

    ObjectNode badVersion = load("fields/image-field.json");
    badVersion.put("pav:version", "not-a-version");
    assertValidationStatus(validator.validateTemplateField(badVersion), "false");

    ObjectNode nested = load("templates/static-field-template.json");
    ObjectNode child = (ObjectNode) nested.path("properties").path("About Study Form");
    child.put("pav:version", "1.0.0");
    child.put("pav:previousVersion", "https://repo.metadatacenter.org/template-fields/prev-1");
    child.put("pav:derivedFrom", "https://repo.metadatacenter.org/template-fields/src-1");
    addAnnotation(child);
    assertValidationStatus(validator.validateTemplate(nested), "true");
  }

  @Test
  void acceptsOptionalAnnotationsOnNestedElementOccurrences() throws Exception {
    ObjectNode template = load("templates/nested-element-template.json");
    ObjectNode instance = load("instances/nested-element-instance.jsonld");
    ObjectNode occurrence = (ObjectNode) instance.get("Trade Good");
    ObjectNode element = (ObjectNode) template.at("/properties/Trade Good");
    ObjectNode declarations = load("templates/template-allowing-annotations.json").withObject("/properties");

    // Declare annotations on occurrences, leaving the element schema itself unannotated.
    element.withObject("/properties").set("_annotations", declarations.required("_annotations"));
    element.withObject("/properties/@context/properties")
        .set("_annotations", declarations.requiredAt("/@context/properties/_annotations"));
    assertValidationStatus(validator.validateTemplateElement(element), "true");
    assertValidationStatus(validator.validateTemplate(template), "true");
    assertValidationStatus(validator.validateTemplateInstance(instance, template), "true");

    addAnnotation(occurrence);
    assertValidationStatus(validator.validateTemplateInstance(instance, template), "true");
    occurrence.withObject("/@context").put("_annotations", "@set");
    assertValidationStatus(validator.validateTemplateInstance(instance, template), "false");
  }

  @Test
  void acceptsAndValidatesAnnotationsOnElementAndFields() throws Exception {
    ObjectNode element = load("elements/empty-element.json");
    addAnnotation(element);
    assertValidationStatus(validator.validateTemplateElement(element), "true");

    ObjectNode literalField = load("fields/text-field.json");
    addAnnotation(literalField);
    assertValidationStatus(validator.validateTemplateField(literalField), "true");

    ObjectNode iriField = load("fields/link-field.json");
    addAnnotation(iriField);
    assertValidationStatus(validator.validateTemplateField(iriField), "true");
    ((ObjectNode) iriField.get("_annotations")).putObject("https://example.org/bad").put("unexpected", "x");
    assertValidationStatus(validator.validateTemplateField(iriField), "false");

    ObjectNode attrField = load("fields/attribute-value-field.json");
    ObjectNode attrItem = (ObjectNode) attrField.get("items");
    addAnnotation(attrItem);
    attrItem.put("schema:identifier", "attr-id");
    attrItem.put("skos:prefLabel", "Extra attributes");
    attrItem.putArray("skos:altLabel").add("Alt 1").add("Alt 2");
    assertValidationStatus(validator.validateTemplateField(attrField), "true");

    attrItem.put("schema:identifier", "");
    assertValidationStatus(validator.validateTemplateField(attrField), "false");
  }

  @Test
  void acceptsAndValidatesMaxItemsOnMultiInstanceWrappers() throws Exception {
    ObjectNode multiField = load("fields/attribute-value-field.json");
    multiField.put("maxItems", 5);
    assertValidationStatus(validator.validateTemplateField(multiField), "true");
    multiField.put("maxItems", 0);
    assertValidationStatus(validator.validateTemplateField(multiField), "true");
    multiField.put("maxItems", -1);
    ValidationReport negReport = validator.validateTemplateField(multiField);
    assertValidationStatus(negReport, "false");
    multiField.put("maxItems", "5");
    assertValidationStatus(validator.validateTemplateField(multiField), "false");

    ObjectNode multiTemplate = load("templates/multiple-element-items-template.json");
    ObjectNode childWrapper = (ObjectNode) multiTemplate.path("properties").elements().next();
    for (var it = multiTemplate.path("properties").fields(); it.hasNext(); ) {
      var entry = it.next();
      if ("array".equals(entry.getValue().path("type").asText())) {
        childWrapper = (ObjectNode) entry.getValue();
        break;
      }
    }
    childWrapper.put("maxItems", 4);
    assertValidationStatus(validator.validateTemplate(multiTemplate), "true");
    childWrapper.put("maxItems", -1);
    assertValidationStatus(validator.validateTemplate(multiTemplate), "false");
  }

  @Test
  void rejectsUndeclaredTopLevelPropertiesAndCustomContextPrefixes() throws Exception {
    ObjectNode template = load("templates/empty-template.json");
    template.put("unexpectedKey", "x");
    assertValidationStatus(validator.validateTemplate(template), "false");
    template.remove("unexpectedKey");
    ((ObjectNode) template.get("@context")).put("openminds", "https://openminds.om-i.org/vocab/");
    assertValidationStatus(validator.validateTemplate(template), "false");

    ObjectNode element = load("elements/empty-element.json");
    element.put("unexpectedKey", "x");
    assertValidationStatus(validator.validateTemplateElement(element), "false");
    element.remove("unexpectedKey");
    ((ObjectNode) element.get("@context")).put("openminds", "https://openminds.om-i.org/vocab/");
    assertValidationStatus(validator.validateTemplateElement(element), "false");

    ObjectNode literalField = load("fields/text-field.json");
    literalField.put("unexpectedKey", "x");
    assertValidationStatus(validator.validateTemplateField(literalField), "false");
    literalField.remove("unexpectedKey");
    ((ObjectNode) literalField.get("@context")).put("openminds", "https://openminds.om-i.org/vocab/");
    assertValidationStatus(validator.validateTemplateField(literalField), "false");

    ObjectNode iriField = load("fields/link-field.json");
    iriField.put("unexpectedKey", "x");
    assertValidationStatus(validator.validateTemplateField(iriField), "false");
    iriField.remove("unexpectedKey");
    ((ObjectNode) iriField.get("@context")).put("openminds", "https://openminds.om-i.org/vocab/");
    assertValidationStatus(validator.validateTemplateField(iriField), "false");

    ObjectNode staticField = load("fields/image-field.json");
    staticField.put("unexpectedKey", "x");
    assertValidationStatus(validator.validateTemplateField(staticField), "false");
    staticField.remove("unexpectedKey");
    ((ObjectNode) staticField.get("@context")).put("openminds", "https://openminds.om-i.org/vocab/");
    assertValidationStatus(validator.validateTemplateField(staticField), "false");

    ObjectNode attrField = load("fields/attribute-value-field.json");
    attrField.put("unexpectedWrapperKey", "x");
    assertValidationStatus(validator.validateTemplateField(attrField), "false");
    attrField.remove("unexpectedWrapperKey");
    ((ObjectNode) attrField.get("items")).put("unexpectedItemKey", "x");
    assertValidationStatus(validator.validateTemplateField(attrField), "false");
  }
}
