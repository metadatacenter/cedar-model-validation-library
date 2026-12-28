package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.Map;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

class DeclaredChildNamesTest extends BaseValidationTest {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Map<String,String> PREFIXES = Map.of(
      "schema", "http://schema.org/", "xsd", "http://www.w3.org/2001/XMLSchema#",
      "pav", "http://purl.org/pav/", "oslc", "http://open-services.net/ns/core#",
      "rdfs", "http://www.w3.org/2000/01/rdf-schema#", "skos", "http://www.w3.org/2004/02/skos/core#");
  record Case(boolean element, String name) {}
  static Stream<Case> ordinaryNames() {
    return Stream.of(false, true).flatMap(element -> Stream.of("instance", "schema", "schemaValue", "schema:custom",
        "xsd", "xsdValue", "pav", "pavilion", "oslc", "oslcValue", "rdfs", "rdfsValue", "skos", "skosValue", "bibo", "biboValue",
        "_annotationsValue").map(name -> new Case(element, name)));
  }
  @ParameterizedTest @MethodSource("ordinaryNames")
  void namespacePrefixesDoNotReserveOrdinaryChildNames(Case c) throws Exception {
    assertFalse(ReservedNames.isReservedName(c.name()));
    ObjectNode source = source(c.element(), c.name());
    var validator = new CedarValidator();
    assertValidationStatus(c.element() ? validator.validateTemplateElement(source) : validator.validateTemplate(source), "true");
  }
  @ParameterizedTest @ValueSource(strings={"schema:name", "schema:isBasedOn", "pav:createdOn", "@id", "constructor", "__proto__"})
  void actualReservedPropertiesCannotBecomeChildren(String name) throws Exception {
    assertTrue(ReservedNames.isReservedName(name));
    var validator = new CedarValidator();
    assertValidationStatus(validator.validateTemplate(source(false, name)), "false");
    assertValidationStatus(validator.validateTemplateElement(source(true, name)), "false");
  }
  @ParameterizedTest @ValueSource(strings={"schema", "xsd", "pav", "oslc", "rdfs", "skos"})
  void namespaceBindingsCannotBeReassignedByAChild(String name) throws Exception {
    var source = source(false, name);
    ((ObjectNode) source.at("/properties/@context/properties/" + name)).putArray("enum").add("https://example.org/rebound");
    assertValidationStatus(new CedarValidator().validateTemplate(source), "false");
    var element = source(true, name);
    ((ObjectNode) element.at("/properties/@context/properties/" + name)).putArray("enum").add("https://example.org/rebound");
    assertValidationStatus(new CedarValidator().validateTemplateElement(element), "false");
  }
  private static ObjectNode source(boolean element, String name) throws Exception {
    ObjectNode source = (ObjectNode) JSON.readTree(TestResourcesUtils.getStringContent(
        element ? "elements/empty-element.json" : "templates/empty-template.json"));
    ObjectNode field = (ObjectNode) JSON.readTree(TestResourcesUtils.getStringContent("templates/single-field-template.json"))
        .path("properties").path("Study Name").deepCopy();
    ((ObjectNode)source.path("properties")).set(name, field);
    ((ArrayNode)source.path("_ui").path("order")).add(name);
    ((ObjectNode)source.path("_ui")).withObject("/propertyLabels").put(name,name);
    ((ObjectNode)source.path("_ui")).withObject("/propertyDescriptions").put(name, "ordinary child");
    appendUnique(source.withArray("/required"), name);
    ObjectNode context = (ObjectNode)source.at("/properties/@context");
    ObjectNode mapping = JSON.createObjectNode();
    if (!element && PREFIXES.containsKey(name)) mapping.put("type","string").put("format","uri");
    mapping.putArray("enum").add(PREFIXES.getOrDefault(name,"https://example.org/property/ordinary"));
    ((ObjectNode)context.path("properties")).set(name,mapping);
    appendUnique(context.withArray("/required"),name);
    return source;
  }
  private static void appendUnique(ArrayNode list, String name) {
    for (var value : list) if (value.asText().equals(name)) return;
    list.add(name);
  }
}
