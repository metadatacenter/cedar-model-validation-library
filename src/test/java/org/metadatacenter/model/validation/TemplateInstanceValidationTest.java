package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class TemplateInstanceValidationTest extends BaseValidationTest {
  private static ObjectMapper jsonObjectMapper = new ObjectMapper();
  private static String singleFieldTemplate;
  private static String manyFieldsTemplate;
  private static String multipleFieldItemsTemplate;
  private static String multipleElementItemsTemplate;
  private static String allowingAnnotationsTemplate;
  private static String nestedElementTemplate;
  private static String attributeValueTemplate;
  private ModelValidator modelValidator;

  @BeforeAll
  public static void loadTemplateExamples() {
    singleFieldTemplate = TestResourcesUtils.getStringContent("templates/single-field-template.json");
    manyFieldsTemplate = TestResourcesUtils.getStringContent("templates/many-fields-template.json");
    multipleFieldItemsTemplate = TestResourcesUtils.getStringContent("templates/multiple-field-items-template.json");
    multipleElementItemsTemplate = TestResourcesUtils.getStringContent("templates/multiple-element-items-template.json");
    allowingAnnotationsTemplate = TestResourcesUtils.getStringContent("templates/template-allowing-annotations.json");
    nestedElementTemplate = TestResourcesUtils.getStringContent("templates/nested-element-template.json");
    attributeValueTemplate = TestResourcesUtils.getStringContent("templates/attribute-value-template.json");
  }

  @BeforeEach
  public void createNewValidator() {
    modelValidator = new CedarValidator();
  }

  private ValidationReport runValidation(String templateDocument, String schemaDocument) {
    try {
      JsonNode instanceNode = jsonObjectMapper.readTree(templateDocument);
      JsonNode schemaNode = jsonObjectMapper.readTree(schemaDocument);
      return modelValidator.validateTemplateInstance(instanceNode, schemaNode);
    } catch (Exception e) {
      throw new RuntimeException("Programming error", e);
    }
  }

  @Test
  public void shouldPassSingleFieldInstance() {
    String instanceString = TestResourcesUtils.getStringContent("instances/single-field-instance.jsonld");
    ValidationReport validationReport = runValidation(instanceString, singleFieldTemplate);
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassInstanceWithAnnotations() throws Exception {
    JsonNode instance = jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("instances/instance-with-annotations.jsonld"));
    com.fasterxml.jackson.databind.node.ObjectNode annotations =
        (com.fasterxml.jackson.databind.node.ObjectNode) instance.path("_annotations");
    annotations.putObject("https://example.org/aaa").put("@value", "23");
    annotations.putObject("https://example.org/bbb").put("@value", "false");

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance,
        jsonObjectMapper.readTree(allowingAnnotationsTemplate));

    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldFailAnnotationLiteralThatIsNoString() {
    String instanceString = TestResourcesUtils.getStringContent("instances/instance-with-annotations.jsonld");
    ValidationReport validationReport = runValidation(instanceString, allowingAnnotationsTemplate);
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "An annotation's @value must be a string",
        "/_annotations/https:~1~1example.org~1aaa/@value");
    assertValidationMessage(validationReport, "An annotation's @value must be a string",
        "/_annotations/https:~1~1example.org~1bbb/@value");
  }

  @ParameterizedTest
  @CsvSource({"aaa", "relative/path", "_:b0", "'urn x'"})
  public void shouldFailAnnotationKeyThatIsNoAbsoluteIri(String key) throws Exception {
    JsonNode instance = validAnnotatedInstance();
    ((ObjectNode) instance.path("_annotations")).putObject(key).put("@value", "v");

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance,
        jsonObjectMapper.readTree(allowingAnnotationsTemplate));

    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "An annotation key must be an absolute IRI",
        "/_annotations/" + key.replace("~", "~0").replace("/", "~1"));
  }

  @Test
  public void shouldFailAnnotationsThatTheContextDoesNotNest() throws Exception {
    JsonNode instance = validAnnotatedInstance();
    ((ObjectNode) instance.path("@context")).remove("_annotations");

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance,
        jsonObjectMapper.readTree(allowingAnnotationsTemplate));

    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "@context must map _annotations to @nest when _annotations is present",
        "/@context/_annotations");
  }

  @Test
  public void shouldPassEmptyAnnotationsWithoutNesting() throws Exception {
    JsonNode instance = validAnnotatedInstance();
    ((ObjectNode) instance.path("@context")).remove("_annotations");
    ((ObjectNode) instance.path("_annotations")).removeAll();

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance,
        jsonObjectMapper.readTree(allowingAnnotationsTemplate));

    assertValidationStatus(validationReport, "true");
  }

  /** The annotated instance with every annotation in the shape the model reads. */
  private static JsonNode validAnnotatedInstance() throws Exception {
    JsonNode instance = jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("instances/instance-with-annotations.jsonld"));
    ObjectNode annotations = (ObjectNode) instance.path("_annotations");
    annotations.putObject("https://example.org/aaa").put("@value", "23");
    annotations.putObject("https://example.org/bbb").put("@value", "false");
    return instance;
  }

  @Test
  public void shouldFailRelativeAnnotationIdentifier() throws Exception {
    JsonNode instance = jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("instances/instance-with-annotations.jsonld"));
    com.fasterxml.jackson.databind.node.ObjectNode annotations =
        (com.fasterxml.jackson.databind.node.ObjectNode) instance.path("_annotations");
    annotations.remove("https://example.org/aaa");
    annotations.remove("https://example.org/bbb");
    annotations.putObject("https://example.org/ddd").put("@id", "B1");

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance,
        jsonObjectMapper.readTree(allowingAnnotationsTemplate));

    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "An annotation's @id must be an absolute IRI",
        "/_annotations/https:~1~1example.org~1ddd/@id");
  }

  @Test
  public void shouldFailRelativeInstanceType() throws Exception {
    JsonNode instance = jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("instances/multiple-element-items-instance.jsonld"));
    ((com.fasterxml.jackson.databind.node.ObjectNode) instance.path("Participant").get(0)).put("@type", "Person");

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance,
        jsonObjectMapper.readTree(multipleElementItemsTemplate));

    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "@type must be an absolute IRI", "/Participant/0/@type");
  }

  @Test
  public void shouldPassManyFieldsInstance() {
    String instanceString = TestResourcesUtils.getStringContent("instances/many-fields-instance.jsonld");
    ValidationReport validationReport = runValidation(instanceString, manyFieldsTemplate);
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassMultipleFieldItemsInstance() {
    String instanceString = TestResourcesUtils.getStringContent("instances/multiple-field-items-instance.jsonld");
    ValidationReport validationReport = runValidation(instanceString, multipleFieldItemsTemplate);
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassMultipleElementItemsInstance() {
    String instanceString = TestResourcesUtils.getStringContent("instances/multiple-element-items-instance.jsonld");
    ValidationReport validationReport = runValidation(instanceString, multipleElementItemsTemplate);
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldFailEmptyElementOccurrenceId() throws Exception {
    JsonNode instance = jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("instances/multiple-element-items-instance.jsonld"));
    ((com.fasterxml.jackson.databind.node.ObjectNode) instance.path("Participant").get(0)).put("@id", "");

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance,
        jsonObjectMapper.readTree(multipleElementItemsTemplate));

    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "Element occurrence @id must be an absolute IRI or null",
        "/Participant/0/@id");
  }

  @Test
  public void shouldFailProvenanceTimestampThatIsNoRealDate() throws Exception {
    JsonNode instance = jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("instances/multiple-element-items-instance.jsonld"));
    ((com.fasterxml.jackson.databind.node.ObjectNode) instance).put("pav:createdOn", "2026-02-30T00:00:00-08:00");

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance,
        jsonObjectMapper.readTree(multipleElementItemsTemplate));

    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "Not a real calendar date and time", "/pav:createdOn");
  }

  @Test
  public void shouldFailProvenanceTimestampAtTheEndOfTheDay() throws Exception {
    JsonNode instance = jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("instances/multiple-element-items-instance.jsonld"));
    ((com.fasterxml.jackson.databind.node.ObjectNode) instance).put("pav:lastUpdatedOn", "2026-01-15T24:00:00-0800");

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance,
        jsonObjectMapper.readTree(multipleElementItemsTemplate));

    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "Not a real calendar date and time", "/pav:lastUpdatedOn");
  }

  @Test
  public void shouldPassProvenanceTimestampOnTheLastDayOfAMonth() throws Exception {
    JsonNode instance = jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("instances/multiple-element-items-instance.jsonld"));
    ((com.fasterxml.jackson.databind.node.ObjectNode) instance).put("pav:createdOn", "2024-02-29T23:59:59.5Z");

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance,
        jsonObjectMapper.readTree(multipleElementItemsTemplate));

    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassNestedElementInstance() {
    String instanceString = TestResourcesUtils.getStringContent("instances/nested-element-instance.jsonld");
    ValidationReport validationReport = runValidation(instanceString, nestedElementTemplate);
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassAttributeValueInstance() {
    String instanceString = TestResourcesUtils.getStringContent("instances/attribute-value-instance.jsonld");
    ValidationReport validationReport = runValidation(instanceString, attributeValueTemplate);
    assertValidationStatus(validationReport, "true");
  }

  @ParameterizedTest
  @ValueSource(strings = {"@context", "value", "id", "label", "notation", "prefLabel", "language", "datatype",
      "instanceType", "sourceSystem", "sourceIri", "sourceVersion", "type", "children", "annotations"})
  public void shouldFailReservedAttributeValueName(String name) throws Exception {
    JsonNode instance = jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("instances/attribute-value-instance.jsonld"));
    ((ArrayNode) instance.get("Additional Information")).removeAll().add(name);

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance,
        jsonObjectMapper.readTree(attributeValueTemplate));

    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport,
        "Attribute-value name '" + name + "' is reserved for instance metadata", "/Additional Information/" + name);
  }

  @Test
  public void shouldFailAttributeValueNameCollidingWithTemplateChild() throws Exception {
    JsonNode instance = jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("instances/attribute-value-instance.jsonld"));
    ((ArrayNode) instance.get("Additional Information")).removeAll().add("Name");

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance,
        jsonObjectMapper.readTree(attributeValueTemplate));

    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport,
        "Attribute-value name 'Name' collides with a template child in the same object",
        "/Additional Information/Name");
  }

  @Test
  public void shouldFailDuplicateAttributeValueName() throws Exception {
    JsonNode instance = jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("instances/attribute-value-instance.jsonld"));
    ((ArrayNode) instance.get("Additional Information")).removeAll().add("Key1").add("Key1");

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance,
        jsonObjectMapper.readTree(attributeValueTemplate));

    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport,
        "Attribute-value name 'Key1' occurs more than once in field 'Additional Information'",
        "/Additional Information/Key1");
  }

  @Test
  public void shouldFailAttributeValueNameUsedByTwoFields() throws Exception {
    // Attribute-value names share the object's namespace, so a name may belong to one attribute-value
    // field only: two fields claiming Key1 would both own the instance's Key1 value.
    ObjectNode template = (ObjectNode) jsonObjectMapper.readTree(attributeValueTemplate);
    ObjectNode properties = (ObjectNode) template.get("properties");
    properties.set("More Information", properties.get("Additional Information").deepCopy());
    ((ObjectNode) template.at("/properties/@context/properties")).putObject("More Information")
        .putArray("enum").add("https://example.org/properties/more-information");
    ((ArrayNode) template.at("/_ui/order")).add("More Information");
    ((ObjectNode) template.at("/_ui/propertyLabels")).put("More Information", "More Information");
    assertValidationStatus(modelValidator.validateTemplate(template), "true");
    ObjectNode instance = (ObjectNode) jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("instances/attribute-value-instance.jsonld"));
    instance.putArray("More Information").add("Key1");

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance, template);

    assertValidationStatus(validationReport, "false");
    assertEquals(1, validationReport.getErrors().size(), printReason(validationReport));
    assertValidationMessage(validationReport,
        "Attribute-value name 'Key1' is also used by field 'Additional Information'", "/More Information/Key1");
  }

  @Test
  public void shouldFailBlankAttributeValueName() throws Exception {
    JsonNode instance = jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("instances/attribute-value-instance.jsonld"));
    ((ArrayNode) instance.get("Additional Information")).removeAll().add("   ");

    ValidationReport validationReport = modelValidator.validateTemplateInstance(instance,
        jsonObjectMapper.readTree(attributeValueTemplate));

    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "Attribute-value names must not be blank", "/Additional Information/   ");
  }

  @Test
  public void shouldFailMissingContext() {
    String instanceString = TestResourcesUtils.getStringContent("instances/many-fields-instance.jsonld");
    instanceString = JsonUtils.removeFieldFromDocument(instanceString, "/@context");
    ValidationReport validationReport = runValidation(instanceString, manyFieldsTemplate);
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['@context'])", "/");
  }

  @Test
  public void shouldFailMissingId() {
    String instanceString = TestResourcesUtils.getStringContent("instances/many-fields-instance.jsonld");
    instanceString = JsonUtils.removeFieldFromDocument(instanceString, "/@id");
    ValidationReport validationReport = runValidation(instanceString, manyFieldsTemplate);
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['@id'])", "/");
  }

  @Test
  public void shouldFailMissingName() {
    String instanceString = TestResourcesUtils.getStringContent("instances/many-fields-instance.jsonld");
    instanceString = JsonUtils.removeFieldFromDocument(instanceString, "/schema:name");
    ValidationReport validationReport = runValidation(instanceString, manyFieldsTemplate);
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['schema:name'])", "/");
  }

  @Test
  public void shouldFailMissingDescription() {
    String instanceString = TestResourcesUtils.getStringContent("instances/many-fields-instance.jsonld");
    instanceString = JsonUtils.removeFieldFromDocument(instanceString, "/schema:description");
    ValidationReport validationReport = runValidation(instanceString, manyFieldsTemplate);
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['schema:description'])", "/");
  }

  @Test
  public void shouldFailMissingCreatedOn() {
    String instanceString = TestResourcesUtils.getStringContent("instances/many-fields-instance.jsonld");
    instanceString = JsonUtils.removeFieldFromDocument(instanceString, "/pav:createdOn");
    ValidationReport validationReport = runValidation(instanceString, manyFieldsTemplate);
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['pav:createdOn'])", "/");
  }

  @Test
  public void shouldFailMissingCreatedBy() {
    String instanceString = TestResourcesUtils.getStringContent("instances/many-fields-instance.jsonld");
    instanceString = JsonUtils.removeFieldFromDocument(instanceString, "/pav:createdBy");
    ValidationReport validationReport = runValidation(instanceString, manyFieldsTemplate);
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['pav:createdBy'])", "/");
  }

  @Test
  public void shouldFailMissingLastUpdatedOn() {
    String instanceString = TestResourcesUtils.getStringContent("instances/many-fields-instance.jsonld");
    instanceString = JsonUtils.removeFieldFromDocument(instanceString, "/pav:lastUpdatedOn");
    ValidationReport validationReport = runValidation(instanceString, manyFieldsTemplate);
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['pav:lastUpdatedOn'])", "/");
  }

  @Test
  public void shouldFailMissingModifiedBy() {
    String instanceString = TestResourcesUtils.getStringContent("instances/many-fields-instance.jsonld");
    instanceString = JsonUtils.removeFieldFromDocument(instanceString, "/oslc:modifiedBy");
    ValidationReport validationReport = runValidation(instanceString, manyFieldsTemplate);
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['oslc:modifiedBy'])", "/");
  }

  @Test
  public void shouldFailMissingFields() {
    String instanceString = TestResourcesUtils.getStringContent("instances/many-fields-instance.jsonld");
    instanceString = JsonUtils.removeFieldFromDocument(instanceString, "/Study Name");
    ValidationReport validationReport = runValidation(instanceString, manyFieldsTemplate);
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['Study Name'])", "/");
  }

  /**
   * Draft-04 requires each `required` entry to be a string, and the meta-schemas refuse a stored
   * template that holds another value. A template given to the instance validator directly can still
   * hold one. The schema validator then requires the property its entry spells as text: a number as
   * its digits, a boolean or null as its literal, and an object or a list as the empty name. The
   * browser's validator requires the same name, so both refuse the same instances.
   */
  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {"5|5", "5.5|5.5", "true|true", "false|false", "null|null", "{}|''", "[]|''"})
  public void shouldRequireTheTextOfANonStringRequiredEntry(String entry, String name) throws Exception {
    ObjectNode template = (ObjectNode) jsonObjectMapper.readTree(singleFieldTemplate);
    ObjectNode context = template.withObject("/properties/@context");
    context.remove("additionalProperties");
    ((ArrayNode) context.get("required")).add(jsonObjectMapper.readTree(entry));
    ObjectNode instance = (ObjectNode) jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("instances/single-field-instance.jsonld"));

    ValidationReport missing = modelValidator.validateTemplateInstance(instance, template);
    assertValidationStatus(missing, "false");
    assertEquals(List.of("missingProperty"), missing.getFindings().stream().map(ValidationFinding::code).toList(),
        missing.toString());

    instance.withObject("/@context").put(name, "https://example.org/probe");
    assertValidationStatus(modelValidator.validateTemplateInstance(instance, template), "false");
    template.withObject("/properties/@context/properties").putObject(name).put("type", "string");
    assertValidationStatus(modelValidator.validateTemplateInstance(instance, template), "true");
  }
}
