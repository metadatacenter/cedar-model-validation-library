package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.io.IOException;
import java.io.InputStream;

public class AttributeValuePropertyIriValidationTest extends BaseValidationTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final ModelValidator VALIDATOR = new CedarValidator();
  private static JsonNode rootTemplate;
  private static JsonNode rootInstance;

  @BeforeAll
  static void loadFixtures() throws IOException {
    rootTemplate = readResource("templates/attribute-value-template.json");
    rootInstance = readResource("instances/attribute-value-instance.jsonld");
  }

  private static JsonNode readResource(String path) throws IOException {
    try (InputStream stream = AttributeValuePropertyIriValidationTest.class.getClassLoader().getResourceAsStream(path)) {
      if (stream == null) {
        throw new IllegalStateException("Missing test resource: " + path);
      }
      return MAPPER.readTree(stream);
    }
  }

  private static ObjectNode elementSchemaWithAttributeValue(JsonNode avFieldArraySchema) {
    ObjectNode element = MAPPER.createObjectNode();
    element.put("$schema", "http://json-schema.org/draft-04/schema#");
    element.put("@id", "https://repo.staging.metadatacenter.org/template-elements/00000000-0000-4000-8000-000000000001");
    element.put("@type", "https://schema.metadatacenter.org/core/TemplateElement");
    element.put("type", "object");
    element.put("title", "Nested Section element schema");
    element.put("description", "Nested Section element schema");
    element.set("@context", rootTemplate.get("@context").deepCopy());
    ObjectNode ui = element.putObject("_ui");
    ui.putArray("order").add("Nested Attributes");
    ui.putObject("propertyLabels").put("Nested Attributes", "Nested Attributes");
    ui.putObject("propertyDescriptions").put("Nested Attributes", "");

    ObjectNode props = element.putObject("properties");
    ObjectNode ctx = props.putObject("@context");
    ctx.put("type", "object");
    ObjectNode ctxProps = ctx.putObject("properties");
    ctxProps.putObject("Nested Attributes")
        .putArray("enum").add("https://schema.staging.metadatacenter.org/properties/00000000-0000-4000-8000-000000000011");
    ctx.putArray("required");
    ObjectNode ctxAp = ctx.putObject("additionalProperties");
    ctxAp.put("type", "string");
    ctxAp.put("format", "uri");

    ObjectNode idProp = props.putObject("@id");
    idProp.putArray("type").add("string").add("null");
    idProp.put("format", "uri");
    props.set("Nested Attributes", avFieldArraySchema.deepCopy());

    element.putArray("required").add("@context").add("@id");
    element.set("additionalProperties", rootTemplate.get("additionalProperties").deepCopy());
    element.put("schema:name", "Nested Section");
    element.put("schema:description", "");
    element.put("pav:createdOn", "2018-11-12T10:55:10-0800");
    element.put("pav:createdBy", "https://metadatacenter.org/users/018bbf94-f8e4-4e0e-946d-341698f70245");
    element.put("pav:lastUpdatedOn", "2018-11-12T10:55:10-0800");
    element.put("oslc:modifiedBy", "https://metadatacenter.org/users/018bbf94-f8e4-4e0e-946d-341698f70245");
    element.put("pav:version", "0.0.1");
    element.put("bibo:status", "bibo:draft");
    element.put("schema:schemaVersion", "1.6.0");
    return element;
  }

  private static ObjectNode templateWithNestedElements() {
    ObjectNode template = (ObjectNode) rootTemplate.deepCopy();
    JsonNode avArraySchema = template.path("properties").path("Additional Information");
    ObjectNode singleEl = elementSchemaWithAttributeValue(avArraySchema);
    ObjectNode multiElItem = elementSchemaWithAttributeValue(avArraySchema);
    multiElItem.put("@id", "https://repo.staging.metadatacenter.org/template-elements/00000000-0000-4000-8000-000000000002");

    ObjectNode multiEl = MAPPER.createObjectNode();
    multiEl.put("type", "array");
    multiEl.put("minItems", 0);
    multiEl.set("items", multiElItem);

    ObjectNode props = (ObjectNode) template.get("properties");
    props.set("Section", singleEl);
    props.set("Items", multiEl);

    ObjectNode ctxProps = (ObjectNode) props.get("@context").get("properties");
    ctxProps.putObject("Section").putArray("enum").add("https://schema.staging.metadatacenter.org/properties/section");
    ctxProps.putObject("Items").putArray("enum").add("https://schema.staging.metadatacenter.org/properties/items");

    ((ArrayNode) template.get("required")).add("Section").add("Items");
    ObjectNode ui = (ObjectNode) template.get("_ui");
    ((ArrayNode) ui.get("order")).add("Section").add("Items");
    ((ObjectNode) ui.get("propertyLabels")).put("Section", "Section").put("Items", "Items");
    ((ObjectNode) ui.get("propertyDescriptions")).put("Section", "").put("Items", "");
    return template;
  }

  private static ObjectNode nestedOccurrence(String idSuffix, String attrName, String value, String localIri) {
    ObjectNode el = MAPPER.createObjectNode();
    ObjectNode ctx = el.putObject("@context");
    if (localIri != null) {
      ctx.put(attrName, localIri);
    }
    el.put("@id", "https://repo.staging.metadatacenter.org/template-element-instances/00000000-0000-4000-8000-0000000000" + idSuffix);
    el.putArray("Nested Attributes").add(attrName);
    ObjectNode val = el.putObject(attrName);
    if (value == null) {
      val.putNull("@value");
    } else {
      val.put("@value", value);
    }
    return el;
  }

  private static ObjectNode instanceWithNestedElements(ObjectNode section, ObjectNode item0, ObjectNode item1) {
    ObjectNode instance = (ObjectNode) rootInstance.deepCopy();
    ObjectNode ctx = (ObjectNode) instance.get("@context");
    ctx.put("Section", "https://schema.staging.metadatacenter.org/properties/section");
    ctx.put("Items", "https://schema.staging.metadatacenter.org/properties/items");
    instance.set("Section", section);
    ArrayNode items = instance.putArray("Items");
    items.add(item0);
    items.add(item1);
    return instance;
  }

  @Test
  public void shouldPassNullAndPopulatedNamedAttributesWhenLocalPropertyIriPresent() throws Exception {
    ObjectNode template = templateWithNestedElements();
    ObjectNode instance = instanceWithNestedElements(
        nestedOccurrence("10", "SecAttr", null, "https://example.org/properties/sec-attr"),
        nestedOccurrence("11", "ItemAttr", "populated", "https://example.org/properties/item-attr-0"),
        nestedOccurrence("12", "ItemAttrNull", null, "https://example.org/properties/item-attr-1"));
    ((ObjectNode) instance.get("Key1")).putNull("@value");

    assertValidationStatus(VALIDATOR.validateTemplateInstance(instance, template), "true");
  }

  @Test
  public void shouldFailRootNullNamedAttributeWithoutLocalPropertyIri() throws Exception {
    ObjectNode instance = (ObjectNode) rootInstance.deepCopy();
    ((ObjectNode) instance.get("Key1")).putNull("@value");
    ((ObjectNode) instance.get("@context")).remove("Key1");

    ValidationReport report = VALIDATOR.validateTemplateInstance(instance, rootTemplate);
    assertValidationStatus(report, "false");
    assertValidationMessage(report, "A named attribute requires a property IRI", "/@context/Key1");
  }

  @Test
  public void shouldFailRootPopulatedNamedAttributeWithoutLocalPropertyIri() throws Exception {
    ObjectNode instance = (ObjectNode) rootInstance.deepCopy();
    ((ObjectNode) instance.get("@context")).remove("Key1");

    ValidationReport report = VALIDATOR.validateTemplateInstance(instance, rootTemplate);
    assertValidationStatus(report, "false");
    assertValidationMessage(report, "A named attribute requires a property IRI", "/@context/Key1");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "relative/path", "https://example.org/a b"})
  public void shouldFailNullAndPopulatedNamedAttributeWithMalformedLocalPropertyIri(String badIri) throws Exception {
    for (boolean isNull : new boolean[]{true, false}) {
      ObjectNode instance = (ObjectNode) rootInstance.deepCopy();
      if (isNull) {
        ((ObjectNode) instance.get("Key1")).putNull("@value");
      }
      ((ObjectNode) instance.get("@context")).put("Key1", badIri);

      ValidationReport report = VALIDATOR.validateTemplateInstance(instance, rootTemplate);
      assertValidationStatus(report, "false");
      assertValidationMessage(report, "A named attribute requires a property IRI", "/@context/Key1");
    }
  }

  @Test
  public void shouldFailNestedSingleAndRepeatedNullAndPopulatedAttributesWithoutLocalPropertyIri() throws Exception {
    ObjectNode template = templateWithNestedElements();
    ObjectNode instance = instanceWithNestedElements(
        nestedOccurrence("20", "SecNull", null, null),
        nestedOccurrence("21", "ItemPop", "value", null),
        nestedOccurrence("22", "ItemNull", null, null));

    ValidationReport report = VALIDATOR.validateTemplateInstance(instance, template);
    assertValidationStatus(report, "false");
    assertValidationMessage(report, "A named attribute requires a property IRI", "/Section/@context/SecNull");
    assertValidationMessage(report, "A named attribute requires a property IRI", "/Items/0/@context/ItemPop");
    assertValidationMessage(report, "A named attribute requires a property IRI", "/Items/1/@context/ItemNull");
  }

  @Test
  public void shouldRejectWrongScopeAncestorMappingForNestedNullAndPopulatedAttributes() throws Exception {
    ObjectNode template = templateWithNestedElements();
    // Root declares Key1 in its own @context (valid at root), while nested single and repeated
    // occurrences also name Key1 without defining Key1 in their immediate local @context.
    ObjectNode instance = instanceWithNestedElements(
        nestedOccurrence("30", "Key1", null, null),
        nestedOccurrence("31", "Key1", "populated", "https://example.org/properties/local-ok"),
        nestedOccurrence("32", "Key1", "populated", null));

    ValidationReport report = VALIDATOR.validateTemplateInstance(instance, template);
    assertValidationStatus(report, "false");
    assertValidationMessage(report, "A named attribute requires a property IRI", "/Section/@context/Key1");
    assertValidationMessage(report, "A named attribute requires a property IRI", "/Items/1/@context/Key1");
  }

  @Test
  public void shouldRequireLocalPropertyIriInElementInstanceValidation() throws Exception {
    ObjectNode elementSchema = elementSchemaWithAttributeValue(rootTemplate.path("properties").path("Additional Information"));
    ObjectNode valid = nestedOccurrence("40", "ElAttr", null, "https://example.org/properties/el-attr");
    assertValidationStatus(VALIDATOR.validateElementInstance(valid, elementSchema), "true");

    ObjectNode missing = nestedOccurrence("41", "ElAttr", null, null);
    ValidationReport report = VALIDATOR.validateElementInstance(missing, elementSchema);
    assertValidationStatus(report, "false");
    assertValidationMessage(report, "A named attribute requires a property IRI", "/@context/ElAttr");
  }
}
