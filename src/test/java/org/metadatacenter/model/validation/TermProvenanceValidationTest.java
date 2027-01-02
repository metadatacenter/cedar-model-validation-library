package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Vocabulary provenance on IRI-valued field values, against templates published before provenance
 * existed and against templates that declare it.
 */
class TermProvenanceValidationTest {
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String FIELD = "Study Name";

  /** A template whose one field is the stored field fixture {@code fieldResource}, which declares no provenance. */
  private static ObjectNode template(String fieldResource, boolean multiple) throws Exception {
    ObjectNode template = resource("templates/single-field-template.json");
    ObjectNode field = resource(fieldResource);
    JsonNode child = field;
    if (multiple) {
      ObjectNode array = MAPPER.createObjectNode();
      array.put("type", "array").put("minItems", 0).set("items", field);
      child = array;
    }
    template.withObject("/properties").set(FIELD, child);
    return template;
  }

  private static ObjectNode instance(JsonNode value) throws Exception {
    ObjectNode instance = resource("instances/single-field-instance.jsonld");
    instance.set(FIELD, value);
    return instance;
  }

  private static ObjectNode term() {
    ObjectNode value = MAPPER.createObjectNode();
    value.put("@id", "http://purl.obolibrary.org/obo/DOID_9351");
    value.put("rdfs:label", "diabetes mellitus");
    value.put("sourceSystem", "bioportal");
    value.put("sourceIri", "http://purl.obolibrary.org/obo/doid");
    value.withObject("/version").put("id", "63ef56df1a").put("effectiveDate", "2026-07-01")
        .put("declaredVersion", "2026-06-30");
    return value;
  }

  /** Stored as it stands: no error. A term's membership is a verification the validator never makes. */
  private static boolean accepted(ValidationReport report) {
    return report.canSave() && report.getErrors().isEmpty();
  }

  private static ValidationReport validate(JsonNode instance, JsonNode template) throws Exception {
    return new CedarValidator().validateTemplateInstance(instance, template);
  }

  @ParameterizedTest
  @ValueSource(strings = {"fields/controlled-text-field.json", "fields/link-field.json", "fields/orcid-field.json"})
  void anIriFieldOfAPublishedTemplateAdmitsProvenance(String fieldResource) throws Exception {
    ObjectNode template = template(fieldResource, false);
    String before = template.toString();
    ValidationReport report = validate(instance(term()), template);
    assertTrue(accepted(report), report.toString());
    assertEquals(before, template.toString(), "The stored template is judged, never changed");
  }

  @Test void anUnversionedAuthorityValueOmitsTheVersion() throws Exception {
    ObjectNode value = term();
    value.remove("version");
    value.put("@id", "https://orcid.org/0000-0002-1825-0097");
    value.put("sourceSystem", "orcid").put("sourceIri", "https://orcid.org/");
    assertTrue(accepted(validate(instance(value), template("fields/orcid-field.json", false))));
  }

  @Test void eachValueOfAMultipleFieldCarriesItsOwnProvenance() throws Exception {
    ArrayNode values = MAPPER.createArrayNode();
    values.add(term());
    ObjectNode other = term();
    other.put("@id", "http://purl.obolibrary.org/obo/DOID_4").put("rdfs:label", "disease");
    other.remove("version");
    values.add(other);
    ObjectNode plain = MAPPER.createObjectNode();
    plain.put("@id", "http://purl.obolibrary.org/obo/DOID_162").put("rdfs:label", "cancer");
    values.add(plain);
    ValidationReport report = validate(instance(values), template("fields/controlled-text-field.json", true));
    assertTrue(accepted(report), report.toString());

    ((ObjectNode) values.get(1)).put("sourceSystem", "");
    report = validate(instance(values), template("fields/controlled-text-field.json", true));
    assertFalse(report.canSave());
    assertTrue(report.getFindings().stream().anyMatch(f -> f.path().equals("/" + FIELD + "/1/sourceSystem")),
        report.toString());
  }

  @Test void aValueWithoutProvenanceStaysValid() throws Exception {
    ObjectNode value = MAPPER.createObjectNode();
    value.put("@id", "http://purl.obolibrary.org/obo/DOID_9351").put("rdfs:label", "diabetes mellitus");
    assertTrue(accepted(validate(instance(value), template("fields/controlled-text-field.json", false))));
  }

  @Test void otherUndeclaredKeysAreStillRefused() throws Exception {
    ObjectNode value = term();
    value.put("source", "Human Disease Ontology (DOID)");
    assertFalse(validate(instance(value), template("fields/controlled-text-field.json", false)).canSave());
  }

  @Test void aLiteralFieldRefusesProvenance() throws Exception {
    ObjectNode value = MAPPER.createObjectNode();
    value.put("@value", "diabetes").put("sourceSystem", "bioportal");
    ValidationReport report = validate(instance(value), template("fields/text-field.json", false));
    assertFalse(report.canSave());
    ObjectNode versioned = MAPPER.createObjectNode();
    versioned.put("@value", "diabetes").withObject("/version").put("id", "63ef56df1a");
    assertFalse(validate(instance(versioned), template("fields/text-field.json", false)).canSave());
  }

  @Test void aLiteralFieldThatDeclaresTheKeysStillRefusesThem() throws Exception {
    ObjectNode template = template("fields/text-field.json", false);
    ObjectNode properties = template.withObject("/properties").withObject("/" + FIELD).withObject("/properties");
    for (String key : TermProvenancePolicy.KEYS) properties.set(key, TermProvenancePolicy.declaration(key));
    ObjectNode value = MAPPER.createObjectNode();
    value.put("@value", "diabetes").put("sourceSystem", "bioportal");
    ValidationReport report = validate(instance(value), template);
    assertFalse(report.canSave(), report.toString());
    assertTrue(report.getFindings().stream().anyMatch(f -> f.path().equals("/" + FIELD + "/sourceSystem")),
        report.toString());
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "{\"sourceSystem\": null}",
      "{\"sourceSystem\": 7}",
      "{\"sourceIri\": \"\"}",
      "{\"sourceIri\": \"not an iri\"}",
      "{\"version\": \"latest\"}",
      "{\"version\": {}}",
      "{\"version\": {\"id\": \"\"}}",
      "{\"version\": {\"id\": \"   \"}}",
      "{\"version\": {\"id\": \"a\", \"effectiveDate\": 20260701}}",
      "{\"version\": {\"id\": \"a\", \"declaredVersion\": null}}",
      "{\"version\": {\"id\": \"a\", \"released\": \"2026-07-01\"}}"
  })
  void malformedProvenanceIsRefused(String change) throws Exception {
    ObjectNode value = term();
    ((ObjectNode) MAPPER.readTree(change)).fields().forEachRemaining(e -> value.set(e.getKey(), e.getValue()));
    ValidationReport published = validate(instance(value), template("fields/controlled-text-field.json", false));
    assertFalse(published.canSave(), change + " " + published);
    ValidationReport declaring = validate(instance(value), declaringTemplate());
    assertFalse(declaring.canSave(), change + " " + declaring);
  }

  @ParameterizedTest
  @ValueSource(strings = {"BioPortal", " ", "bio portal", "1portal", "-bioportal", "bioportal "})
  void aSystemIsTheTokenADefinitionUses(String system) throws Exception {
    ObjectNode value = term();
    value.put("sourceSystem", system);
    for (ObjectNode template : List.of(template("fields/controlled-text-field.json", false), declaringTemplate())) {
      ValidationReport report = validate(instance(value), template);
      assertFalse(report.canSave(), report.toString());
      assertTrue(report.getErrors().stream().anyMatch(error -> error.getMessage().equals(VocabularySystem.MESSAGE)
          && ("/" + FIELD + "/sourceSystem").equals(error.getLocation())), report.toString());
    }
  }

  @Test void provenanceNeedsATerm() throws Exception {
    ObjectNode value = MAPPER.createObjectNode();
    value.put("sourceSystem", "bioportal");
    ValidationReport report = validate(instance(value), template("fields/controlled-text-field.json", false));
    assertFalse(report.canSave());
    assertTrue(report.getFindings().stream().anyMatch(f -> f.path().equals("/" + FIELD + "/sourceSystem")),
        report.toString());
    assertFalse(validate(instance(value), declaringTemplate()).canSave());
  }

  @Test void aTemplateDeclaringProvenanceJudgesTheSame() throws Exception {
    ObjectNode template = declaringTemplate();
    assertTrue(accepted(validate(instance(term()), template)));
    ObjectNode value = term();
    value.put("source", "x");
    assertFalse(validate(instance(value), template).canSave());
  }

  /** The compatibility covers the three provenance keys only; a notation stays the template's to admit. */
  @Test void aNotationIsAdmittedOnlyWhereTheTemplateDeclaresIt() throws Exception {
    ObjectNode value = term();
    value.put("skos:notation", "DOID:9351");
    assertFalse(validate(instance(value), template("fields/controlled-text-field.json", false)).canSave());
    ObjectNode template = declaringTemplate();
    template.withObject("/properties").withObject("/" + FIELD).withObject("/properties").withObject("/skos:notation")
        .putArray("type").add("string").add("null");
    assertTrue(accepted(validate(instance(value), template)));
  }

  @Test void aFieldMayDeclareProvenanceOnlyInTheRenderedShape() throws Exception {
    CedarValidator validator = new CedarValidator();
    ObjectNode controlled = declare(resource("fields/controlled-text-field.json"));
    assertTrue(validator.validateTemplateField(controlled).isValid(), validator.validateTemplateField(controlled).toString());
    ObjectNode link = declare(resource("fields/link-field.json"));
    assertTrue(validator.validateTemplateField(link).isValid(), validator.validateTemplateField(link).toString());

    ObjectNode loose = declare(resource("fields/controlled-text-field.json"));
    loose.withObject("/properties").withObject("/sourceSystem").remove("minLength");
    assertFalse(validator.validateTemplateField(loose).isValid());
    ObjectNode latest = declare(resource("fields/link-field.json"));
    latest.withObject("/properties").withObject("/version").put("type", "string");
    assertFalse(validator.validateTemplateField(latest).isValid());
    ObjectNode extra = declare(resource("fields/link-field.json"));
    extra.withObject("/properties").withObject("/version").withObject("/properties").withObject("/released")
        .put("type", "string");
    assertFalse(validator.validateTemplateField(extra).isValid());
  }

  @Test void declaredLeavesACompleteTemplateAlone() throws Exception {
    ObjectNode template = declaringTemplate();
    assertSame(template, TermProvenancePolicy.declared(template));
    ObjectNode legacy = template("fields/controlled-text-field.json", true);
    JsonNode judged = TermProvenancePolicy.declared(legacy);
    assertNotSame(legacy, judged);
    assertEquals(TermProvenancePolicy.KEYS.size() + 3,
        judged.path("properties").path(FIELD).path("items").path("properties").size());
    JsonNode literal = template("fields/text-field.json", false);
    assertSame(literal, TermProvenancePolicy.declared(literal));
  }

  private static ObjectNode declaringTemplate() throws Exception {
    ObjectNode template = template("fields/controlled-text-field.json", false);
    declare((ObjectNode) template.path("properties").path(FIELD));
    return template;
  }

  private static ObjectNode declare(ObjectNode field) {
    for (String key : TermProvenancePolicy.KEYS)
      field.withObject("/properties").set(key, TermProvenancePolicy.declaration(key));
    return field;
  }

  private static ObjectNode resource(String name) throws Exception {
    return (ObjectNode) MAPPER.readTree(TestResourcesUtils.getStringContent(name));
  }
}
