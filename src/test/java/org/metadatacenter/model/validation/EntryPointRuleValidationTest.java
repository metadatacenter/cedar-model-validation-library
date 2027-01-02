package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * The rules a meta-schema cannot state, held at every entry point whose artifact can carry the
 * property they constrain.
 *
 * <p>Each entry point calls the rules for its own kind of artifact. A rule called by only one of them
 * lets the others accept what the readers refuse. Each case breaks one rule in an artifact that is
 * otherwise valid and expects that rule's own error at the place it occurs.
 */
public class EntryPointRuleValidationTest extends BaseValidationTest {
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final ModelValidator VALIDATOR = new CedarValidator();

  private static final String ABSOLUTE_IRI_ID = "@id must be an absolute IRI";
  private static final String DERIVED_FROM = "pav:derivedFrom must be an absolute IRI when present";
  private static final String PREVIOUS_VERSION = "pav:previousVersion must be an absolute IRI";
  private static final String VERSION_ZERO = "pav:version must not be 0.0.0";
  private static final String NOT_A_REAL_TIME = "Not a real calendar date and time";
  private static final String ANNOTATION_ID = "An annotation's @id must be an absolute IRI";
  private static final String ANNOTATION_VALUE = "An annotation's @value must be a string";
  private static final String LINK_DEFAULT = "A link field's default value must be an IRI";
  private static final String ANNOTATION_KEY = "https:~1~1example.org~1annotation";
  private static final String ANNOTATION_KEY_IRI = "An annotation key must be an absolute IRI";
  private static final String ANNOTATION_NEST = "@context must map _annotations to @nest when _annotations is present";

  /** The entry points, each with the valid artifact its cases start from. */
  enum Entry {
    TEMPLATE("templates/single-field-template.json"),
    ELEMENT("elements/nested-element.json"),
    FIELD("fields/text-field.json"),
    TEMPLATE_INSTANCE("instances/multiple-element-items-instance.jsonld"),
    ELEMENT_INSTANCE("instances/nested-element-instance.jsonld");

    private final String resource;

    Entry(String resource) {
      this.resource = resource;
    }

    ObjectNode artifact() throws Exception {
      ObjectNode artifact = resource(resource);
      // An element instance is the nested element object of a template instance.
      return this == ELEMENT_INSTANCE ? (ObjectNode) artifact.get("Trade Good") : artifact;
    }

    ValidationReport validate(ObjectNode artifact) throws Exception {
      return switch (this) {
        case TEMPLATE -> VALIDATOR.validateTemplate(artifact);
        case ELEMENT -> VALIDATOR.validateTemplateElement(artifact);
        case FIELD -> VALIDATOR.validateTemplateField(artifact);
        case TEMPLATE_INSTANCE -> VALIDATOR.validateTemplateInstance(artifact,
            resource("templates/multiple-element-items-template.json"));
        case ELEMENT_INSTANCE -> VALIDATOR.validateElementInstance(artifact,
            resource("templates/nested-element-template.json").at("/properties/Trade Good"));
      };
    }
  }

  /** One broken rule: where it is checked, how the artifact breaks it, and the error that must follow. */
  record Case(String name, Entry entry, Consumer<ObjectNode> change, String message, String location) {
    @Override
    public String toString() {
      return name;
    }
  }

  private static ObjectNode resource(String path) throws Exception {
    return (ObjectNode) MAPPER.readTree(TestResourcesUtils.getStringContent(path));
  }

  private static ObjectNode uncheckedResource(String path) {
    try {
      return resource(path);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /** A link field whose default is a relative reference, which the meta-schema cannot tell from text. */
  private static ObjectNode linkFieldWithRelativeDefault() {
    ObjectNode field = uncheckedResource("fields/link-field.json");
    field.withObject("/_valueConstraints").put("defaultValue", "relative/path");
    return field;
  }

  /** The object at {@code pointer}, where the empty pointer identifies the artifact itself. */
  private static ObjectNode at(ObjectNode artifact, String pointer) {
    return pointer.isEmpty() ? artifact : artifact.withObject(pointer);
  }

  /** An annotation on the object at {@code pointer}, nested by that object's own context. */
  private static Consumer<ObjectNode> annotate(String pointer, String keyword, JsonNode value) {
    return annotate(pointer, "https://example.org/annotation", keyword, value, true);
  }

  private static Consumer<ObjectNode> annotate(String pointer, String key, String keyword, JsonNode value,
      boolean nest) {
    return artifact -> {
      ObjectNode target = at(artifact, pointer);
      target.putObject("_annotations").putObject(key).set(keyword, value);
      if (nest) {
        target.withObject("/@context").put("_annotations", "@nest");
      }
    };
  }

  private static Consumer<ObjectNode> annotateWithKey(String pointer, String key) {
    return annotate(pointer, key, "@value", text("reviewed"), true);
  }

  private static Consumer<ObjectNode> annotateWithoutNest(String pointer) {
    return annotate(pointer, "https://example.org/annotation", "@value", text("reviewed"), false);
  }

  private static Consumer<ObjectNode> put(String pointer, String key, String value) {
    return artifact -> at(artifact, pointer).put(key, value);
  }

  private static Consumer<ObjectNode> rename(String pointer, String from, String to) {
    return artifact -> {
      ObjectNode properties = artifact.withObject(pointer);
      properties.set(to, properties.remove(from));
    };
  }

  private static Consumer<ObjectNode> emptyPropertyIri(String pointer) {
    return artifact -> artifact.withArray(pointer).removeAll().add("");
  }

  private static JsonNode text(String value) {
    return MAPPER.getNodeFactory().textNode(value);
  }

  private static JsonNode number(int value) {
    return MAPPER.getNodeFactory().numberNode(value);
  }

  static Stream<Case> cases() {
    String studyName = "/properties/Study Name";
    String quantity = "/properties/Quantity";
    return Stream.of(
        // A template, its children included.
        new Case("template child link default", Entry.TEMPLATE,
            artifact -> artifact.withObject("/properties").set("Homepage", linkFieldWithRelativeDefault()),
            LINK_DEFAULT, "/properties/Homepage/_valueConstraints/defaultValue"),
        new Case("template timestamp", Entry.TEMPLATE, put("", "pav:createdOn", "2026-02-30T00:00:00-08:00"),
            NOT_A_REAL_TIME, "/pav:createdOn"),
        new Case("template child timestamp", Entry.TEMPLATE, put(studyName, "pav:lastUpdatedOn", "2026-01-15T24:00:00Z"),
            NOT_A_REAL_TIME, studyName + "/pav:lastUpdatedOn"),
        new Case("template annotation", Entry.TEMPLATE, annotate("", "@id", text("B1")),
            ANNOTATION_ID, "/_annotations/" + ANNOTATION_KEY + "/@id"),
        new Case("template child annotation", Entry.TEMPLATE, annotate(studyName, "@value", number(5)),
            ANNOTATION_VALUE, studyName + "/_annotations/" + ANNOTATION_KEY + "/@value"),
        new Case("template previous version", Entry.TEMPLATE, put("", "pav:previousVersion", "relative/path"),
            PREVIOUS_VERSION, "/pav:previousVersion"),
        new Case("template child previous version", Entry.TEMPLATE, put(studyName, "pav:previousVersion", "relative/path"),
            PREVIOUS_VERSION, studyName + "/pav:previousVersion"),
        new Case("template child version", Entry.TEMPLATE, put(studyName, "pav:version", "0.0.0"),
            VERSION_ZERO, studyName + "/pav:version"),
        new Case("template child default term", Entry.TEMPLATE, artifact -> {
          ObjectNode field = uncheckedResource("fields/controlled-text-field-default-value.json");
          field.withObject("/_valueConstraints/defaultValue").put("termUri", "relative/path");
          artifact.withObject("/properties").set("Study Name", field);
        }, "A default value's termUri must be an absolute IRI", studyName + "/_valueConstraints/defaultValue/termUri"),
        new Case("template child constraint term", Entry.TEMPLATE, artifact -> {
          ObjectNode field = uncheckedResource("fields/controlled-text-field-actions.json");
          ((ObjectNode) field.get("_valueConstraints")).remove("actions");
          ((ObjectNode) field.withArray("/_valueConstraints/branches").get(0)).put("uri", "relative/path");
          artifact.withObject("/properties").set("Study Name", field);
        }, "A branches constraint's uri must be an absolute IRI", studyName + "/_valueConstraints/branches/0/uri"),

        // An element, its nested element included.
        new Case("element child property IRI", Entry.ELEMENT,
            emptyPropertyIri("/properties/@context/properties/Product Name/enum"),
            "Property IRI for child 'Product Name' must be an absolute IRI",
            "/properties/@context/properties/Product Name/enum"),
        new Case("nested element child property IRI", Entry.ELEMENT,
            emptyPropertyIri(quantity + "/properties/@context/properties/Value/enum"),
            "Property IRI for child 'Value' must be an absolute IRI",
            quantity + "/properties/@context/properties/Value/enum"),
        new Case("element derived from", Entry.ELEMENT, put("", "pav:derivedFrom", "relative/path"),
            DERIVED_FROM, "/pav:derivedFrom"),
        new Case("element child key", Entry.ELEMENT, rename("/properties", "Product Name", "constructor"),
            "Child key 'constructor' is reserved for instance metadata", "/properties/constructor"),
        new Case("nested element child key", Entry.ELEMENT, rename(quantity + "/properties", "Value", "constructor"),
            "Child key 'constructor' is reserved for instance metadata", quantity + "/properties/constructor"),
        new Case("nested element link default", Entry.ELEMENT,
            artifact -> artifact.withObject(quantity + "/properties").set("Homepage", linkFieldWithRelativeDefault()),
            LINK_DEFAULT, quantity + "/properties/Homepage/_valueConstraints/defaultValue"),
        new Case("element identifier", Entry.ELEMENT, put("", "@id", "relative/path"), ABSOLUTE_IRI_ID, "/@id"),
        new Case("element previous version", Entry.ELEMENT, put("", "pav:previousVersion", "relative/path"),
            PREVIOUS_VERSION, "/pav:previousVersion"),
        new Case("element version", Entry.ELEMENT, put("", "pav:version", "0.0.0"), VERSION_ZERO, "/pav:version"),
        new Case("element child regex", Entry.ELEMENT,
            artifact -> artifact.withObject("/properties/Product Name/_valueConstraints").put("regex", "["),
            "The template contains an invalid regular expression.", "/properties/Product Name/_valueConstraints/regex"),
        new Case("element timestamp", Entry.ELEMENT, put("", "pav:createdOn", "2026-02-30T00:00:00-08:00"),
            NOT_A_REAL_TIME, "/pav:createdOn"),
        new Case("element annotation", Entry.ELEMENT, annotate("", "@id", text("B1")),
            ANNOTATION_ID, "/_annotations/" + ANNOTATION_KEY + "/@id"),

        // A standalone field.
        new Case("field derived from", Entry.FIELD, put("", "pav:derivedFrom", "relative/path"),
            DERIVED_FROM, "/pav:derivedFrom"),
        new Case("field version", Entry.FIELD, put("", "pav:version", "0.0.0"), VERSION_ZERO, "/pav:version"),
        new Case("field timestamp", Entry.FIELD, put("", "pav:createdOn", "2026-02-30T00:00:00-08:00"),
            NOT_A_REAL_TIME, "/pav:createdOn"),
        new Case("field annotation", Entry.FIELD, annotate("", "@id", text("B1")),
            ANNOTATION_ID, "/_annotations/" + ANNOTATION_KEY + "/@id"),

        // A template instance.
        new Case("template instance derived from", Entry.TEMPLATE_INSTANCE, put("", "pav:derivedFrom", "relative/path"),
            DERIVED_FROM, "/pav:derivedFrom"),
        new Case("template instance identifier", Entry.TEMPLATE_INSTANCE, put("", "@id", "relative/path"),
            ABSOLUTE_IRI_ID, "/@id"),

        // An element instance.
        new Case("element instance identifier", Entry.ELEMENT_INSTANCE, put("", "@id", "relative/path"),
            "Element occurrence @id must be an absolute IRI or null", "/@id"),
        new Case("element instance derived from", Entry.ELEMENT_INSTANCE, put("", "pav:derivedFrom", "relative/path"),
            DERIVED_FROM, "/pav:derivedFrom"),
        new Case("element instance timestamp", Entry.ELEMENT_INSTANCE,
            put("", "pav:createdOn", "2026-02-30T00:00:00-08:00"), NOT_A_REAL_TIME, "/pav:createdOn"),
        new Case("element instance annotation", Entry.ELEMENT_INSTANCE, annotate("", "@id", text("B1")),
            ANNOTATION_ID, "/_annotations/" + ANNOTATION_KEY + "/@id"),
        new Case("element instance type", Entry.ELEMENT_INSTANCE, put("", "@type", "Person"),
            "@type must be an absolute IRI", "/@type"),

        // Annotation keys and the nesting term, at every entry point.
        new Case("template annotation key", Entry.TEMPLATE, annotateWithKey("", "doi"), ANNOTATION_KEY_IRI,
            "/_annotations/doi"),
        new Case("template child annotation key", Entry.TEMPLATE, annotateWithKey(studyName, "relative/path"),
            ANNOTATION_KEY_IRI, studyName + "/_annotations/relative~1path"),
        new Case("template annotation nest", Entry.TEMPLATE, annotateWithoutNest(""), ANNOTATION_NEST,
            "/@context/_annotations"),
        new Case("template child annotation nest", Entry.TEMPLATE, annotateWithoutNest(studyName), ANNOTATION_NEST,
            studyName + "/@context/_annotations"),
        new Case("element annotation key", Entry.ELEMENT, annotateWithKey("", "doi"), ANNOTATION_KEY_IRI,
            "/_annotations/doi"),
        new Case("nested element annotation nest", Entry.ELEMENT, annotateWithoutNest(quantity), ANNOTATION_NEST,
            quantity + "/@context/_annotations"),
        new Case("field annotation key", Entry.FIELD, annotateWithKey("", "doi"), ANNOTATION_KEY_IRI,
            "/_annotations/doi"),
        new Case("field annotation nest", Entry.FIELD, annotateWithoutNest(""), ANNOTATION_NEST,
            "/@context/_annotations"),
        new Case("template instance annotation key", Entry.TEMPLATE_INSTANCE, annotateWithKey("", "doi"),
            ANNOTATION_KEY_IRI, "/_annotations/doi"),
        new Case("template instance annotation nest", Entry.TEMPLATE_INSTANCE, annotateWithoutNest(""),
            ANNOTATION_NEST, "/@context/_annotations"),
        new Case("element instance annotation key", Entry.ELEMENT_INSTANCE, annotateWithKey("", "doi"),
            ANNOTATION_KEY_IRI, "/_annotations/doi"),
        new Case("element instance annotation nest", Entry.ELEMENT_INSTANCE, annotateWithoutNest(""),
            ANNOTATION_NEST, "/@context/_annotations"));
  }

  /** A field nested in a template, annotated as the rules require, is accepted. */
  @Test
  public void validatesChildrenNamedPropertiesEvenInsideRepeatedElements() throws Exception {
    for (String field : new String[]{"text-field", "section-break"}) {
      for (String parent : new String[]{"", "/properties/Group/items"}) {
        for (String wrapper : new String[]{"", "/items"}) {
          ObjectNode template = Entry.TEMPLATE.artifact();
          String path = parent + "/properties/properties" + wrapper;
          ObjectNode child = resource("fields/" + field + ".json");
          if (!parent.isEmpty()) {
            template.withObject("/properties/Group").put("type", "array").set("items", Entry.ELEMENT.artifact());
          }
          ObjectNode properties = template.withObject(parent + "/properties");
          if (wrapper.isEmpty()) properties.set("properties", child);
          else properties.putObject("properties").put("type", "array").set("items", child);
          annotate("", "ex:note", "@value", text("reviewed"), false).accept(child);
          ValidationReport report = Entry.TEMPLATE.validate(template);
          assertValidationMessage(report, ANNOTATION_KEY_IRI, path + "/_annotations/ex:note");
          assertValidationMessage(report, ANNOTATION_NEST, path + "/@context/_annotations");
        }
      }
    }
  }

  @ParameterizedTest
  @EnumSource(Entry.class)
  public void rejectsAmbiguousAndMalformedAnnotationBodies(Entry entry) throws Exception {
    ObjectNode artifact = entry.artifact();
    ObjectNode annotations = artifact.putObject("_annotations");
    artifact.withObject("/@context").put("_annotations", "@nest");
    annotations.putObject("urn:both").put("@id", "urn:id").put("@value", "text");
    annotations.putObject("urn:extra").put("@value", "v").put("extra", true);
    annotations.putObject("urn:empty");
    annotations.put("urn:scalar", 2);
    annotations.putObject("urn:id").put("@id", 3);
    ValidationReport report = entry.validate(artifact);
    for (String key : new String[]{"both", "extra", "empty", "scalar"})
      assertValidationMessage(report, "An annotation must contain exactly one of @id or @value", "/_annotations/urn:" + key);
    assertValidationMessage(report, ANNOTATION_ID, "/_annotations/urn:id/@id");
  }

  @Test
  public void shouldPassNestedAnnotationsWithAbsoluteKeys() throws Exception {
    ObjectNode template = Entry.TEMPLATE.artifact();
    annotate("", "@id", text("https://doi.org/10.82658/8vc1-abcd")).accept(template);
    annotate("/properties/Study Name", "@value", text("reviewed")).accept(template);
    assertValidationStatus(Entry.TEMPLATE.validate(template), "true");

    ObjectNode field = Entry.FIELD.artifact();
    annotate("", "@value", text("reviewed")).accept(field);
    assertValidationStatus(Entry.FIELD.validate(field), "true");
  }

  @ParameterizedTest
  @EnumSource(Entry.class)
  public void shouldPassEachUnchangedArtifact(Entry entry) throws Exception {
    assertValidationStatus(entry.validate(entry.artifact()), "true");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  public void shouldReportTheBrokenRuleAtItsLocation(Case broken) throws Exception {
    ObjectNode artifact = broken.entry().artifact();
    broken.change().accept(artifact);
    ValidationReport report = broken.entry().validate(artifact);
    assertValidationStatus(report, "false");
    assertValidationMessage(report, broken.message(), broken.location());
  }

  @Test
  public void shouldPassAbsoluteIdentifiersWhereTheCasesStateRelativeOnes() throws Exception {
    ObjectNode template = Entry.TEMPLATE.artifact();
    template.put("pav:previousVersion", "https://repo.metadatacenter.org/templates/previous");
    template.withObject("/properties/Study Name")
        .put("pav:previousVersion", "https://repo.metadatacenter.org/template-fields/previous")
        .put("pav:version", "0.0.1");
    assertValidationStatus(Entry.TEMPLATE.validate(template), "true");
  }
}
