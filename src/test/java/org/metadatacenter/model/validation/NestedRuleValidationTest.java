package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.metadatacenter.model.validation.report.ErrorItem;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Rules applied to what a template, element or instance holds: children, nested elements, lists of
 * elements and the occurrences of a list in an instance.
 */
public class NestedRuleValidationTest extends BaseValidationTest {
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private final ModelValidator validator = new CedarValidator();

  private static ObjectNode resource(String path) throws Exception {
    return (ObjectNode) MAPPER.readTree(TestResourcesUtils.getStringContent(path));
  }

  private static ObjectNode staticField(String version) throws Exception {
    ObjectNode field = (ObjectNode) resource("templates/static-field-template.json")
        .at("/properties/About Study Form").deepCopy();
    return field.put("pav:version", version);
  }

  private static List<ErrorItem> errorsAt(ValidationReport report, String location) {
    return report.getErrors().stream().filter(error -> location.equals(error.getLocation())).toList();
  }

  /**
   * Where a static field can sit, and where its version is then reported. Both the template and
   * element meta-schemas embed {@code staticTemplateField}, which validates {@code pav:version}
   * directly on any child static field.
   */
  static Stream<Arguments> staticFieldPlacements() {
    return Stream.of(
        Arguments.of("in a template", "templates/single-field-template.json", "/properties", true),
        Arguments.of("in an element", "elements/nested-element.json", "/properties", false),
        Arguments.of("in a nested element", "elements/nested-element.json", "/properties/Quantity/properties", false),
        Arguments.of("in an element of a template", "templates/nested-element-template.json",
            "/properties/Trade Good/properties", true),
        Arguments.of("in a list of elements", "templates/multiple-element-items-template.json",
            "/properties/Participant/items/properties", true));
  }

  private ValidationReport validate(ObjectNode artifact, boolean template) throws Exception {
    return template ? validator.validateTemplate(artifact) : validator.validateTemplateElement(artifact);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("staticFieldPlacements")
  public void shouldFailAChildStaticFieldWhoseVersionIsNotAVersion(String placement, String resource,
      String properties, boolean template) throws Exception {
    ObjectNode artifact = resource(resource);
    artifact.withArray(properties.substring(0, properties.lastIndexOf('/')) + "/_ui/order").add("Note");
    artifact.withObject(properties).set("Note", staticField("banana"));

    ValidationReport report = validate(artifact, template);

    assertValidationStatus(report, "false");
    List<ErrorItem> errors = errorsAt(report, properties + "/Note/pav:version");
    assertEquals(1, errors.size(), printReason(report));
    assertEquals(template ? "template-meta-schema.json" : "element-meta-schema.json",
        errors.get(0).getAdditionalInfo().get("schemaFile"));
    assertEquals("#/definitions/staticTemplateField/properties/pav:version/pattern",
        errors.get(0).getAdditionalInfo().get("schemaPointer"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("staticFieldPlacements")
  public void shouldPassAChildStaticFieldWithAVersion(String placement, String resource, String properties,
      boolean template) throws Exception {
    ObjectNode artifact = resource(resource);
    artifact.withArray(properties.substring(0, properties.lastIndexOf('/')) + "/_ui/order").add("Note");
    artifact.withObject(properties).set("Note", staticField("1.0.0"));
    assertValidationStatus(validate(artifact, template), "true");
  }

  /** A field whose answers are always a list, from a template that declares it correctly. */
  static Stream<Arguments> inherentlyMultipleFields() {
    return Stream.of(
        Arguments.of("templates/checkbox-template.json", "Select multiple"),
        Arguments.of("templates/attribute-value-template.json", "Additional Information"));
  }

  @ParameterizedTest(name = "{1}")
  @MethodSource("inherentlyMultipleFields")
  public void shouldFailAnInherentlyMultipleFieldDeclaredAsAnObject(String resource, String key) throws Exception {
    ObjectNode template = resource(resource);
    ObjectNode properties = template.withObject("/properties");
    properties.set(key, properties.get(key).get("items"));

    ValidationReport report = validator.validateTemplate(template);

    assertValidationStatus(report, "false");
    assertValidationMessage(report,
        "Checkbox, attribute-value, and multiple-choice list fields must be declared as arrays",
        "/properties/" + key + "/type");
  }

  /**
   * A container whose one child, {@code Group}, has the attribute-value template as its schema. Its
   * attribute-value field therefore sits one level down, alone or in each occurrence of a list.
   */
  private static ObjectNode attributeValueContainer(boolean list) throws Exception {
    JsonNode inner = resource("templates/attribute-value-template.json");
    ObjectNode container = MAPPER.createObjectNode().put("type", "object");
    ObjectNode group = container.putObject("properties").putObject("Group");
    if (list) {
      group.put("type", "array").put("minItems", 1).set("items", inner);
    } else {
      group.setAll((ObjectNode) inner);
    }
    return container;
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  public void shouldCheckAttributeNamesOfANestedAttributeValueField(boolean list) throws Exception {
    ObjectNode schema = attributeValueContainer(list);
    ObjectNode occurrence = resource("instances/attribute-value-instance.jsonld");
    ObjectNode instance = MAPPER.createObjectNode();
    if (list) {
      instance.putArray("Group").add(occurrence);
    } else {
      instance.set("Group", occurrence);
    }
    assertValidationStatus(validator.validateElementInstance(instance, schema), "true");

    ((ArrayNode) occurrence.get("Additional Information")).add("constructor");
    ValidationReport report = validator.validateElementInstance(instance, schema);

    assertValidationStatus(report, "false");
    assertValidationMessage(report, "Attribute-value name 'constructor' is reserved for instance metadata",
        (list ? "/Group/0" : "/Group") + "/Additional Information/constructor");
  }

  /**
   * A property no occurrence of an element may hold, set on the first occurrence of a list. The
   * element's schema refuses the property; the rule that the readers hold reports it as well.
   */
  static Stream<Arguments> occurrenceProperties() {
    return Stream.of(
        Arguments.of("pav:createdOn", (Function<ObjectNode, ObjectNode>) occurrence ->
            occurrence.put("pav:createdOn", "2026-02-30T00:00:00-08:00"),
            "Not a real calendar date and time", "/Participant/0/pav:createdOn"),
        Arguments.of("pav:derivedFrom", (Function<ObjectNode, ObjectNode>) occurrence ->
            occurrence.put("pav:derivedFrom", "relative/path"),
            "pav:derivedFrom must be an absolute IRI when present", "/Participant/0/pav:derivedFrom"),
        Arguments.of("_annotations", (Function<ObjectNode, ObjectNode>) occurrence ->
            occurrence.putObject("_annotations").putObject("https://example.org/annotation").put("@id", "B1"),
            "An annotation's @id must be an absolute IRI",
            "/Participant/0/_annotations/https:~1~1example.org~1annotation/@id"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("occurrenceProperties")
  public void shouldCheckAPropertyOfAnOccurrenceInAList(String property, Function<ObjectNode, ObjectNode> change,
      String message, String location) throws Exception {
    ObjectNode instance = resource("instances/multiple-element-items-instance.jsonld");
    change.apply((ObjectNode) instance.withArray("/Participant").get(0));

    ValidationReport report = validator.validateTemplateInstance(instance,
        resource("templates/multiple-element-items-template.json"));

    assertValidationStatus(report, "false");
    assertValidationMessage(report, message, location);
  }

  /**
   * A JSON Schema keyword that a template places on a child's {@code @value} states a value constraint,
   * so its violation is reported as that constraint rather than as a malformed value.
   */
  static Stream<Arguments> valueKeywords() {
    return Stream.of(
        Arguments.of("minLength", "{\"minLength\": 50}", "minLength"),
        Arguments.of("maxLength", "{\"maxLength\": 3}", "maxLength"),
        Arguments.of("pattern", "{\"pattern\": \"^[0-9]+$\"}", "regex"),
        Arguments.of("enum", "{\"enum\": [\"Other\", null]}", "choiceMembership"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("valueKeywords")
  public void shouldReportAValueKeywordOnAChildAsItsConstraint(String keyword, String constraint, String code)
      throws Exception {
    ObjectNode template = resource("templates/single-field-template.json");
    template.withObject("/properties/Study Name/properties/@value").setAll((ObjectNode) MAPPER.readTree(constraint));

    ValidationReport report = validator.validateTemplateInstance(resource("instances/single-field-instance.jsonld"),
        template);

    assertTrue(report.getFindings().stream().anyMatch(f -> f.code().equals(code)
        && f.category() == ValidationFinding.Category.CONSTRAINT && f.path().equals("/Study Name/@value")),
        printReason(report));
    assertTrue(report.canSave(), printReason(report));
  }

  @Test
  public void shouldReportAValueKeywordOnAListItemAsItsConstraint() throws Exception {
    ObjectNode template = resource("templates/multiple-field-items-template.json");
    template.withObject("/properties/Topic/items/properties/@value").putArray("enum").add("Topic A").add("Topic C");

    ValidationReport report = validator.validateTemplateInstance(
        resource("instances/multiple-field-items-instance.jsonld"), template);

    assertEquals(List.of("/Topic/1/@value"), report.getFindings().stream()
        .filter(f -> f.code().equals("choiceMembership")).map(ValidationFinding::path).toList(), printReason(report));
    assertTrue(report.canSave(), printReason(report));
  }

  @Test
  public void shouldReportAValueOfTheWrongTypeAsMalformed() throws Exception {
    ObjectNode instance = resource("instances/single-field-instance.jsonld");
    instance.withObject("/Study Name").put("@value", 5);

    ValidationReport report = validator.validateTemplateInstance(instance,
        resource("templates/single-field-template.json"));

    assertTrue(report.getFindings().stream().anyMatch(f -> f.code().equals("valueShape")
        && f.category() == ValidationFinding.Category.STRUCTURAL && f.path().equals("/Study Name/@value")),
        printReason(report));
    assertFalse(report.canSave(), printReason(report));
  }

  @Test
  public void shouldIdentifyTheMetaSchemaRuleBehindEachStructuralError() throws Exception {
    ObjectNode missing = resource("templates/single-field-template.json");
    missing.remove("schema:name");
    ValidationReport report = validator.validateTemplate(missing);
    assertTrue(report.getFindings().contains(new ValidationFinding("missingProperty",
        ValidationFinding.Category.STRUCTURAL, "/", "object has missing required properties (['schema:name'])")),
        printReason(report));
    assertEquals(Map.of("schemaFile", "template-meta-schema.json", "schemaPointer", "#/required"),
        errorsAt(report, "/").get(0).getAdditionalInfo());

    ObjectNode wrongType = resource("templates/single-field-template.json");
    wrongType.put("schema:name", 5);
    report = validator.validateTemplate(wrongType);
    assertEquals(List.of("valueShape"), report.getFindings().stream().map(ValidationFinding::code).toList(),
        printReason(report));
    assertEquals(Map.of("schemaFile", "template-meta-schema.json", "schemaPointer",
        "#/properties/schema:name/type"), errorsAt(report, "/schema:name").get(0).getAdditionalInfo());
  }

  @Test
  public void shouldLeaveATimestampTheFormatRefusesToTheFormatsError() throws Exception {
    // The date-time format refuses a value without a time; it is not also reported as an impossible date.
    ObjectNode instance = resource("instances/multiple-element-items-instance.jsonld");
    instance.put("pav:createdOn", "2026-01-15");

    ValidationReport report = validator.validateTemplateInstance(instance,
        resource("templates/multiple-element-items-template.json"));

    assertValidationStatus(report, "false");
    List<ErrorItem> errors = errorsAt(report, "/pav:createdOn");
    assertEquals(1, errors.size(), printReason(report));
    assertTrue(errors.get(0).getMessage().contains("date-time"), printReason(report));
  }
}
