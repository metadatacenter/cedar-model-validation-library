package org.metadatacenter.model.rdf;

import com.apicatalog.rdf.nquads.NQuadsReader;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.metadatacenter.model.trimmer.JsonLdDocument;
import java.io.StringReader;
import java.util.*;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import static org.junit.jupiter.api.Assertions.*;

class RdfConverterTest {
  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Test void aLabelOnANullLiteralReportsItsOriginalOccurrence() throws Exception {
    var source = MAPPER.readTree("""
        {"Creator":[{},{"Name/Type~":{"@value":null,"rdfs:label":"Personal"}}]}
        """);
    var error = assertThrows(RdfConversionException.class, () -> new JsonLdDocument(source).asRdf());
    assertTrue(error.getMessage().contains("/Creator/1/Name~1Type~0"));
    assertFalse(error.getMessage().contains("Personal"));
  }

  @TestFactory Stream<DynamicTest> corpus() throws Exception {
    var cases = MAPPER.readTree(getClass().getResourceAsStream("/rdf/corpus.json"));
    return StreamSupport.stream(cases.spliterator(), false).map(c -> DynamicTest.dynamicTest(c.path("id").asText(), () -> {
      var source = c.get("source");
      var before = source.deepCopy();
      var template = c.get("template");
      if (c.path("expect").asText().equals("reject")) {
        assertThrows(IllegalArgumentException.class, () -> RdfConverter.toNQuads(source, template));
        assertThrows(IllegalArgumentException.class, () -> RdfConverter.toTurtle(source, template));
      } else {
        var actual = dataset(RdfConverter.toNQuads(source, template));
        var expected = dataset(c.get("expectedNquads").asText());
        assertTrue(isomorphic(expected, actual), () -> "Expected " + expected + " but received " + actual);
        if (c.path("id").asText().equals("named-graph"))
          assertThrows(IllegalArgumentException.class, () -> RdfConverter.toTurtle(source, template));
        else assertTrue(isomorphic(expected, dataset(RdfConverter.toTurtle(source, template))));
      }
      assertEquals(before, source, "Export must not mutate the stored document");
    }));
  }

  @Test void aJsonNumberKeepsItsValue() throws Exception {
    var expected = Map.of(
        "9223372036854775808", "9223372036854775808 integer",
        "-123456789012345678901234567890", "-123456789012345678901234567890 integer",
        "3.0", "3 integer",
        "0.1", "1.0E-1 double",
        "-1234.5", "-1.2345E3 double",
        "1e20", "100000000000000000000 integer",
        "1e21", "1.0E21 double",
        "-1e21", "-1.0E21 double",
        "123456789012345678901234567890", "123456789012345678901234567890 integer",
        "1e-8", "1.0E-8 double");
    for (var number : expected.entrySet()) {
      var source = MAPPER.readTree("""
          {"@context":{"A":"https://example.org/a"}, "@id":"https://example.org/i", "A":{"@value":%s}}
          """.formatted(number.getKey()));
      var literal = number.getValue().split(" ");
      assertEquals("<https://example.org/i> <https://example.org/a> \"" + literal[0]
          + "\"^^<http://www.w3.org/2001/XMLSchema#" + literal[1] + "> .\n", RdfConverter.toNQuads(source));
    }
  }

  @Test void numericFloatKeepsItsDatatypeAndAnIntegralLexicalForm() throws Exception {
    var source = MAPPER.readTree("""
        {"@context":{"A":"https://example.org/a"}, "@id":"https://example.org/i",
         "A":{"@value":120,"@type":"http://www.w3.org/2001/XMLSchema#float"}}
        """);
    assertEquals("<https://example.org/i> <https://example.org/a> \"120\"^^<http://www.w3.org/2001/XMLSchema#float> .\n",
        RdfConverter.toNQuads(source));
  }

  @Test void legacyBackendEntryPointUsesStrictConverter() throws Exception {
    var invalidSource = MAPPER.readTree("""
        {"@context":{"A":"https://example.org/a"}, "A":{"@id":"relative"}}
        """);
    assertThrows(RdfConversionException.class, () -> new JsonLdDocument(invalidSource).asRdf());
    var source = MAPPER.readTree("""
        {"@context":{"A":"https://example.org/a"}, "A":{"@value":"120","@type":"http://www.w3.org/2001/XMLSchema#double"}}
        """);
    assertTrue(new JsonLdDocument(source).asRdf().contains("\"120\"^^<http://www.w3.org/2001/XMLSchema#double>"));
  }

  private static final String ANNOTATED = """
      {"@context":{"rdfs":"http://www.w3.org/2000/01/rdf-schema#","_annotations":"@nest"},
       "@id":"https://example.org/i",
       "_annotations":{
         "https://datacite.com/doi":{"@id":"https://doi.org/10.82658/8vc1-abcd"},
         "http://www.w3.org/2000/01/rdf-schema#comment":{"@value":"reviewed"}}}
      """;

  @Test void nestedAnnotationsWithIriKeysExpandOnTheNode() throws Exception {
    var expected = dataset("""
        <https://example.org/i> <https://datacite.com/doi> <https://doi.org/10.82658/8vc1-abcd> .
        <https://example.org/i> <http://www.w3.org/2000/01/rdf-schema#comment> "reviewed" .
        """);
    assertEquals(expected, dataset(RdfConverter.toNQuads(MAPPER.readTree(ANNOTATED))));
    assertEquals(expected, dataset(RdfConverter.toTurtle(MAPPER.readTree(ANNOTATED))));
  }

  @Test void optionalTemplateDoesNotChangeTermProvenance() throws Exception {
    var source = MAPPER.readTree("""
        {"@context":{"Disease":"urn:disease"}, "@id":"urn:i",
         "Disease":{"@id":"urn:term","sourceSystem":"bioportal","version":{"id":"v1"}}}
        """);
    var expected = "<urn:i> <urn:disease> <urn:term> .\n";
    assertEquals(expected, RdfConverter.toNQuads(source));
    for (var schema : List.of(MAPPER.nullNode(), MAPPER.readTree("{\"properties\":{}}"))) {
      assertEquals(expected, RdfConverter.toNQuads(source, schema));
      assertEquals(expected, RdfConverter.toTurtle(source, schema));
    }
  }

  @Test void schemaAnnotationsBelongToTheirDefinitions() throws Exception {
    var schema = MAPPER.readTree("""
        {"@id":"urn:template", "@context":{"_annotations":"@nest","@language":"fr"},
         "_annotations":{"urn:note":{"@value":"root"}},
         "properties":{"_annotations":{"type":"object"},
           "properties":{"type":"array","items":{"@id":"urn:element","@context":{"_annotations":"@nest"},
             "_annotations":{"urn:link":{"@id":"urn:target"}},
             "properties":{"Static":{"@id":"urn:field","@context":{"_annotations":"@nest"},
               "_annotations":{"urn:note":{"@value":"field"}}}}}}}}
        """);
    var graph = RdfConverter.schemaAnnotationGraph(schema);
    var expected = dataset("""
        <urn:template> <urn:note> "root" .
        <urn:element> <urn:link> <urn:target> .
        <urn:field> <urn:note> "field" .
        """);
    assertEquals(expected, dataset(RdfConverter.toNQuads(graph)));
    assertEquals(expected, dataset(RdfConverter.toTurtle(graph)));
    ((com.fasterxml.jackson.databind.node.ObjectNode) schema.at("/properties/properties/items")).remove("@context");
    assertThrows(IllegalArgumentException.class, () -> RdfConverter.schemaAnnotationGraph(schema));
  }

  @Test void emptyAnnotationsNeedNoNesting() throws Exception {
    var source = MAPPER.readTree("""
        {"@context":{"A":"https://example.org/a"}, "@id":"https://example.org/i", "_annotations":{}, "A":{"@value":"x"}}
        """);
    assertEquals("<https://example.org/i> <https://example.org/a> \"x\" .\n", RdfConverter.toNQuads(source));
  }

  @Test void annotationsWithoutNestingAreRefused() throws Exception {
    var missing = (com.fasterxml.jackson.databind.node.ObjectNode) MAPPER.readTree(ANNOTATED);
    ((com.fasterxml.jackson.databind.node.ObjectNode) missing.get("@context")).remove("_annotations");
    var refusal = assertThrows(IllegalArgumentException.class, () -> RdfConverter.toNQuads(missing));
    assertEquals("@context must map _annotations to @nest when _annotations is present", refusal.getMessage());
    assertThrows(IllegalArgumentException.class, () -> RdfConverter.toTurtle(missing));

    // A context that gives _annotations a property IRI instead of nesting it is refused as well.
    var renamed = (com.fasterxml.jackson.databind.node.ObjectNode) MAPPER.readTree(ANNOTATED);
    ((com.fasterxml.jackson.databind.node.ObjectNode) renamed.get("@context")).put("_annotations", "https://example.org/ann");
    assertThrows(IllegalArgumentException.class, () -> RdfConverter.toNQuads(renamed));
  }

  @Test void annotationKeysThatAreNotAbsoluteIrisAreRefused() throws Exception {
    for (String key : List.of("foo", "relative/path", "_:b0", "")) {
      var source = (com.fasterxml.jackson.databind.node.ObjectNode) MAPPER.readTree(ANNOTATED);
      // A context term for the key would let JSON-LD expand it; the key itself must still be an IRI.
      if (!key.isEmpty() && !key.startsWith("_:"))
        ((com.fasterxml.jackson.databind.node.ObjectNode) source.get("@context")).put(key, "https://example.org/p/" + key.length());
      ((com.fasterxml.jackson.databind.node.ObjectNode) source.get("_annotations")).putObject(key).put("@value", "v");
      var refusal = assertThrows(IllegalArgumentException.class, () -> RdfConverter.toNQuads(source), key);
      assertEquals("An annotation key must be an absolute IRI: " + key, refusal.getMessage());
      assertThrows(IllegalArgumentException.class, () -> RdfConverter.toTurtle(source), key);
    }
  }

  private static Set<List<String>> dataset(String nquads) throws Exception {
    Set<List<String>> quads = new HashSet<>();
    new NQuadsReader(new StringReader(nquads), iri -> true).read((s, p, o, d, l, dir, g) ->
      quads.add(Arrays.asList(s, p, o, d, l, dir, g)));
    return quads;
  }

  /** Exhaustive bijection for these small fixtures, preserving literal text and graph membership. */
  private static boolean isomorphic(Set<List<String>> a, Set<List<String>> b) {
    if (a.size() != b.size()) return false;
    var left = blanks(a); var right = blanks(b);
    return left.size() == right.size() && match(a, b, new ArrayList<>(left), right, new HashMap<>());
  }
  private static Set<String> blanks(Set<List<String>> dataset) {
    Set<String> result = new HashSet<>();
    for (var q : dataset) for (int i : new int[]{0, 2, 6})
      if (resource(q, i) && q.get(i) != null && q.get(i).startsWith("_:")) result.add(q.get(i));
    return result;
  }
  private static boolean resource(List<String> q, int index) { return index != 2 || q.get(3) == null && q.get(4) == null; }
  private static boolean match(Set<List<String>> a, Set<List<String>> b, List<String> left,
                               Set<String> right, Map<String, String> mapping) {
    if (mapping.size() < left.size()) {
      String key = left.get(mapping.size());
      for (String candidate : right) if (!mapping.containsValue(candidate)) {
        mapping.put(key, candidate);
        if (match(a, b, left, right, mapping)) return true;
        mapping.remove(key);
      }
      return false;
    }
    Set<List<String>> mapped = new HashSet<>();
    for (var q : a) {
      var row = new ArrayList<>(q);
      for (int i : new int[]{0, 2, 6}) if (resource(q, i)) row.set(i, mapping.getOrDefault(q.get(i), q.get(i)));
      mapped.add(row);
    }
    return mapped.equals(b);
  }
}
