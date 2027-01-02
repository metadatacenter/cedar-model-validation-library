package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.metadatacenter.model.validation.report.ErrorItem;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The IRI of a property, a term or a class is written in full, in a definition and in an instance. A
 * prefixed name such as {@code schema:name} is refused there, and the IRI an answer gives is free.
 */
class StandaloneIriValidationTest {
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String PREFIXED = "must be an IRI written in full, not a prefixed name such as schema:name";
  private final ModelValidator validator = new CedarValidator();

  private static ObjectNode resource(String path) throws Exception {
    return (ObjectNode) MAPPER.readTree(TestResourcesUtils.getStringContent(path));
  }

  /** Where a report says a prefixed name stands. */
  private static Set<String> prefixed(ValidationReport report) {
    return report.getErrors().stream().filter(error -> error.getMessage().contains(PREFIXED))
        .map(ErrorItem::getLocation).collect(Collectors.toSet());
  }

  @ParameterizedTest
  @ValueSource(strings = {"http://example.org/a", "https://example.org/a", "HTTPS://example.org/a", "urn:example",
      "urn:uuid:5f9c1a5e-8d0c-4f0e-9a6e-3f2f1c1f2a10", "mailto:someone@example.org", "did:example:123",
      "doi:10.1000/182", "tag:example.org,2026:term", "tel:+16505550100", "data:,term", "info:/term"})
  void anIriWrittenInFullIsStandalone(String iri) throws Exception {
    assertTrue(IdentifierPolicy.isStandalone(iri));
    assertTrue(AnnotationPolicy.isValidKey(iri));
    assertEquals(iri, IdentifierPolicy.standalone(iri).toString());
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"schema:name", "rdfs:label", "bhadz:link", "xsd:string", "http:name", "doi:name", "did:name",
      "@nest", "name", "", "https://example.org/a b"})
  void aPrefixedNameOrARelativeReferenceIsNotStandalone(String iri) {
    assertFalse(IdentifierPolicy.isStandalone(iri));
    assertFalse(AnnotationPolicy.isValidKey(iri));
  }

  @Test
  void aChildsPropertyIriIsWrittenInFull() throws Exception {
    for (boolean element : new boolean[] {false, true}) {
      ObjectNode artifact = resource(element ? "elements/attribute-value-element.json"
          : "templates/attribute-value-template.json");
      ObjectNode terms = (ObjectNode) artifact.at("/properties/@context/properties");
      terms.putObject("Name").putArray("enum").add("rdfs:label");
      ValidationReport report = element ? validator.validateTemplateElement(artifact) : validator.validateTemplate(artifact);
      assertEquals(Set.of("/properties/@context/properties/Name/enum"), prefixed(report));
      terms.putObject("Name").putArray("enum").add("http://www.w3.org/2000/01/rdf-schema#label");
      report = element ? validator.validateTemplateElement(artifact) : validator.validateTemplate(artifact);
      assertEquals("true", report.getValidationStatus(), report.getErrors().toString());
    }
  }

  @Test
  void theKeywordThatNestsAnnotationsIsNoPropertyIri() throws Exception {
    ObjectNode template = resource("templates/attribute-value-template.json");
    ((ObjectNode) template.at("/properties/@context/properties")).putObject("_annotations").put("type", "string")
        .putArray("enum").add("@nest");
    assertEquals(Set.of(), prefixed(validator.validateTemplate(template)));
    ObjectNode instance = resource("instances/attribute-value-instance.jsonld");
    ((ObjectNode) instance.get("@context")).put("_annotations", "@nest");
    ValidationReport report = validator.validateTemplateInstance(instance, template);
    assertFalse(report.getErrors().stream().anyMatch(error -> error.getLocation().contains("@context")),
        report.getErrors().toString());
  }

  @Test
  void eachClassAContainerPermitsIsWrittenInFull() throws Exception {
    ObjectNode template = resource("templates/attribute-value-template.json");
    ObjectNode type = ((ObjectNode) template.get("properties")).putObject("@type");
    var arms = type.putArray("oneOf");
    arms.addObject().put("type", "string").put("format", "uri").putArray("enum")
        .add("https://example.org/Study").add("schema:Study");
    ObjectNode list = arms.addObject().put("type", "array").put("minItems", 1).put("uniqueItems", true);
    list.putObject("items").put("type", "string").put("format", "uri").putArray("enum")
        .add("https://example.org/Study").add("schema:Study");
    assertEquals(Set.of("/properties/@type/oneOf/0/enum"), prefixed(validator.validateTemplate(template)));
  }

  @Test
  void theTermsOfAConstraintAreWrittenInFullAndAServiceAddressIsFree() throws Exception {
    ObjectNode field = resource("fields/constrained-text-field.json");
    ObjectNode constraints = (ObjectNode) field.get("_valueConstraints");
    constraints.putArray("classes").addObject().put("uri", "schema:name").put("prefLabel", "Name").put("type", "OntologyClass")
        .put("label", "Name").put("source", "SCHEMA");
    constraints.putArray("branches").addObject().put("uri", "schema:Thing").put("source", "SCHEMA").put("acronym", "SCHEMA")
        .put("name", "Thing").put("maxDepth", 0);
    constraints.putArray("ontologies").addObject().put("uri", "schema:service").put("acronym", "SCHEMA").put("name", "Schema")
        .putArray("exclusions").add("https://schema.org/name").add("schema:excluded");
    constraints.putArray("actions").addObject().put("termUri", "schema:term").put("source", "SCHEMA").put("type", "OntologyClass")
        .put("action", "delete").put("sourceUri", "schema:service");
    constraints.putObject("defaultValue").put("termUri", "schema:default").put("rdfs:label", "Default");
    assertEquals(Set.of("/_valueConstraints/classes/0/uri", "/_valueConstraints/branches/0/uri",
        "/_valueConstraints/ontologies/0/exclusions/1",
        "/_valueConstraints/actions/0/termUri", "/_valueConstraints/defaultValue/termUri"),
        prefixed(validator.validateTemplateField(field)));
  }

  @Test
  void anInstancesPropertyIrisAreWrittenInFullWhetherOrNotTheyAreAnswered() throws Exception {
    JsonNode template = resource("templates/attribute-value-template.json");
    ((ObjectNode) template.at("/properties/@context/properties")).putObject("Name").putArray("enum").add("rdfs:label");
    ObjectNode instance = resource("instances/attribute-value-instance.jsonld");
    ObjectNode context = (ObjectNode) instance.get("@context");
    context.put("Name", "rdfs:label");
    assertEquals(Set.of("/@context/Name"), prefixed(validator.validateTemplateInstance(instance, template)));
    ((ObjectNode) instance.get("Name")).putNull("@value");
    assertEquals(Set.of("/@context/Name"), prefixed(validator.validateTemplateInstance(instance, template)));
    String attribute = instance.get("Additional Information").get(0).asText();
    context.put(attribute, "schema:attribute");
    assertEquals(Set.of("/@context/Name", "/@context/" + attribute),
        prefixed(validator.validateTemplateInstance(instance, template)));
  }

  @Test
  void aClassIsWrittenInFullAndALiteralsDatatypeIsNot() throws Exception {
    ObjectNode template = resource("templates/nested-element-template.json");
    ObjectNode instance = resource("instances/nested-element-instance.jsonld");
    instance.put("@type", "schema:Study");
    ((ObjectNode) instance.get("Trade Good")).putArray("@type").add("https://example.org/Good").add("schema:Good");
    ((ObjectNode) instance.get("Company Name")).put("@type", "xsd:string");
    assertEquals(Set.of("/@type", "/Trade Good/@type/1"), prefixed(validator.validateTemplateInstance(instance, template)));
  }

  @Test
  void theIriAnAnswerGivesIsFreeAndItsClassIsNot() throws Exception {
    ObjectNode template = resource("templates/nested-element-template.json");
    ObjectNode instance = resource("instances/nested-element-instance.jsonld");
    instance.putObject("Company Name").put("@id", "schema:name").set("@type", TextNode.valueOf("schema:Thing"));
    assertEquals(Set.of("/Company Name/@type"), prefixed(validator.validateTemplateInstance(instance, template)));
  }
}
