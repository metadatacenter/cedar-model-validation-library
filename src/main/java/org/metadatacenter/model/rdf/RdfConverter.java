package org.metadatacenter.model.rdf;

import com.apicatalog.jsonld.JsonLd;
import com.apicatalog.jsonld.Options;
import com.apicatalog.jsonld.loader.LoaderException;
import com.apicatalog.rdf.nquads.NQuadsWriter;
import com.fasterxml.jackson.core.JsonPointer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import org.metadatacenter.model.validation.AnnotationPolicy;
import org.metadatacenter.model.validation.IdentifierPolicy;
import org.metadatacenter.model.validation.IriReference;
import org.metadatacenter.model.validation.TermProvenancePolicy;

import java.io.StringWriter;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.*;

/**
 * CEDAR instance JSON to RDF. No network access, input mutation, or IRI normalization.
 * Empty fields and attribute-name lists carry no RDF statement, and neither does a term value's
 * vocabulary provenance. Populated information that cannot be represented is rejected. An optional JSON template identifies mapped attribute groups.
 */
public final class RdfConverter {
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String ANNOTATIONS = "_annotations";
  private RdfConverter() {}

  public static String toNQuads(JsonNode instance) { return toNQuads(instance, null); }
  public static String toNQuads(JsonNode instance, JsonNode template) { return render(instance, template, false); }
  public static String toTurtle(JsonNode instance) { return toTurtle(instance, null); }
  /** Default-graph N-Triples is valid Turtle; named graphs require N-Quads. */
  public static String toTurtle(JsonNode instance, JsonNode template) { return render(instance, template, true); }

  public static JsonNode prepare(JsonNode instance, JsonNode template) {
    if (instance == null || !instance.isObject()) throw invalid("An instance must be a JSON object");
    Set<String> names = new HashSet<>();
    collectNames(instance, names);
    return prepare(instance, template, new Scope(new HashSet<>(), new HashMap<>(), new HashMap<>(), names, new int[]{0}), JsonPointer.empty());
  }

  /**
   * The annotations on a CEDAR schema and each embedded definition as a JSON-LD graph.
   * Pass this document to toNQuads or toTurtle. The properties map is a JSON Schema
   * declaration and supplies no RDF edge between the subjects.
   */
  public static JsonNode schemaAnnotationGraph(JsonNode schema) {
    if (schema == null || !schema.isObject()) throw invalid("A schema must be a JSON object");
    ObjectNode result = MAPPER.createObjectNode();
    ArrayNode subjects = MAPPER.createArrayNode();
    collectSchemaAnnotations(schema, subjects);
    if (!subjects.isEmpty()) result.set("@graph", subjects);
    return result;
  }

  private static void collectSchemaAnnotations(JsonNode schema, ArrayNode subjects) {
    JsonNode values = schema.get(ANNOTATIONS);
    if (values != null) {
      annotations(values, schema);
      if (!values.isEmpty()) {
        ObjectNode subject = subjects.addObject();
        if (schema.hasNonNull("@id")) subject.set("@id", schema.get("@id").deepCopy());
        subject.putObject("@context").set(ANNOTATIONS, schema.get("@context").get(ANNOTATIONS).deepCopy());
        subject.set(ANNOTATIONS, values.deepCopy());
      }
    }
    schema.path("properties").fields().forEachRemaining(child -> {
      if (!child.getKey().startsWith("@") && !child.getKey().equals(ANNOTATIONS))
        collectSchemaAnnotations(childSchema(schema, child.getKey()), subjects);
    });
  }

  private record Scope(Set<String> prefixes, Map<String, String> aliases, Map<String, JsonNode> definitions,
                       Set<String> names, int[] next) {}

  private static void collectNames(JsonNode node, Set<String> names) {
    if (node.isObject()) node.fields().forEachRemaining(e -> { names.add(e.getKey()); collectNames(e.getValue(), names); });
    else if (node.isArray()) node.forEach(n -> collectNames(n, names));
  }

  private static boolean empty(JsonNode node) {
    if (!node.isObject()) return false;
    if (node.isEmpty()) return true;
    if (!node.has("@value") || !node.get("@value").isNull()) return false;
    var keys = node.fieldNames();
    while (keys.hasNext()) if (!Set.of("@value", "@type", "@language").contains(keys.next())) return false;
    return true;
  }

  private static JsonNode childSchema(JsonNode schema, String name) {
    if (schema == null) return null;
    JsonNode child = schema.path("properties").path(name);
    return child.path("type").asText().equals("array") ? child.path("items") : child;
  }

  private static boolean nameList(String name, JsonNode value, JsonNode node, Scope scope, JsonNode schema) {
    if (name.startsWith("@") || !value.isArray() || value.isEmpty()) return false;
    boolean declared = schema != null && schema.path("_ui").path("inputType").asText().equals("attribute-value");
    if (!declared && (scope.definitions.containsKey(name) || scope.definitions.containsKey("@vocab"))) return false;
    for (JsonNode item : value) if (!item.isTextual() || item.asText().equals(name) || !node.has(item.asText())) return false;
    return true;
  }

  /**
   * Whether {@code key} is vocabulary provenance on an IRI field value. The keys are JSON-only by design:
   * a sibling field may share their name and supply an inherited mapping. A mapped scalar version
   * remains ordinary RDF data since CEDAR provenance always records a version as an object.
   */
  private static boolean termProvenance(String key, JsonNode node, JsonNode schema, Scope scope) {
    if (!TermProvenancePolicy.KEYS.contains(key)) return false;
    if (scope.definitions.containsKey(key) && (key.equals("version") ? !node.get(key).isObject() : !node.get(key).isTextual())) return false;
    if (node.has("@context") || node.has("@value") || !node.path("@id").isTextual()) return false;
    // A caller can omit the template, pass JSON null, or supply a template without this field.
    // In each case only the value itself can identify term provenance.
    return schema == null || schema.isNull() || schema.isMissingNode() || TermProvenancePolicy.isIriValuedField(schema);
  }

  private static boolean needsAlias(String term, JsonNode definition, Set<String> prefixes) {
    if (term.startsWith("@")) return false;
    if (Set.of("__proto__", "constructor", "prototype").contains(term)) return true;
    int colon = term.indexOf(':');
    if (definition.isObject() && !definition.has("@id") && colon > 0
        && prefixes.contains(term.substring(0, colon)) && !term.substring(colon + 1).startsWith("//")) return false;
    return term.contains("/") || colon >= 0;
  }

  private record Context(JsonNode node, Scope scope) {}
  private static Context context(JsonNode node, Scope outer) {
    if (node.isNull()) return new Context(node, new Scope(new HashSet<>(), new HashMap<>(), new HashMap<>(), outer.names, outer.next));
    if (node.isArray()) {
      ArrayNode entries = MAPPER.createArrayNode();
      Scope scope = outer;
      for (JsonNode entry : node) { Context entered = context(entry, scope); entries.add(entered.node); scope = entered.scope; }
      return new Context(entries, scope);
    }
    if (!node.isObject()) return new Context(node.deepCopy(), outer);
    Scope scope = new Scope(new HashSet<>(outer.prefixes), new HashMap<>(outer.aliases),
        new HashMap<>(outer.definitions), outer.names, outer.next);
    node.fields().forEachRemaining(e -> {
      String value = e.getValue().asText();
      if (e.getValue().isTextual() && (value.endsWith("/") || value.endsWith("#")) && !e.getKey().contains(":"))
        scope.prefixes.add(e.getKey());
      if (e.getValue().path("@prefix").asBoolean(false) && e.getValue().path("@id").isTextual()
          && !e.getKey().contains(":")) scope.prefixes.add(e.getKey());
    });
    ObjectNode result = MAPPER.createObjectNode();
    node.fields().forEachRemaining(e -> {
      String term = e.getKey();
      scope.definitions.put(term, e.getValue());
      if (needsAlias(term, e.getValue(), scope.prefixes)) {
        String alias;
        do { alias = "cee-term-" + scope.next[0]++; } while (scope.names.contains(alias));
        scope.aliases.put(term, alias);
        result.set(alias, e.getValue().deepCopy());
      } else {
        scope.aliases.remove(term);
        result.set(term, e.getValue().deepCopy());
      }
    });
    return new Context(result, scope);
  }

  private static JsonNode prepare(JsonNode node, JsonNode schema, Scope outer, JsonPointer path) {
    if (node.isArray()) {
      ArrayNode result = MAPPER.createArrayNode();
      for (int i = 0; i < node.size(); i++) {
        JsonNode value = prepare(node.get(i), schema, outer, path.appendIndex(i));
        if (!empty(value)) result.add(value);
      }
      return result;
    }
    if (!node.isObject()) return node.deepCopy();
    if (node.has("@value")) {
      if (node.has("@id")) throw invalid("An RDF field cannot contain both @id and @value");
      if (node.path("@type").isArray() && node.get("@type").size() > 1) throw invalid("An RDF literal has at most one datatype");
      if (node.get("@value").isNull() && !empty(node)) throw invalid("A null literal carries metadata RDF would discard at " + path);
    }
    ObjectNode result = MAPPER.createObjectNode();
    Context entered = node.has("@context") ? context(node.get("@context"), outer) : new Context(null, outer);
    if (entered.node != null) result.set("@context", entered.node);
    node.fields().forEachRemaining(e -> {
      String key = e.getKey();
      JsonNode value = e.getValue();
      if (key.equals(ANNOTATIONS)) {
        annotations(value, node);
        // Annotation predicates are absolute IRIs, even when a field has the same name.
        if (!value.isEmpty()) result.set(key, value.deepCopy());
        return;
      }
      JsonNode child = childSchema(schema, key);
      if (key.equals("@context") || key.equals("@id") && value.isNull() || nameList(key, value, node, entered.scope, child)
          || termProvenance(key, node, schema, entered.scope)) return;
      if (key.equals("@type") && node.has("@value") && value.isArray()) {
        if (value.size() == 1) result.set(key, value.get(0).deepCopy());
        return;
      }
      JsonNode converted = prepare(value, child, entered.scope, path.appendProperty(key));
      if (empty(converted) || converted.isArray() && converted.isEmpty()) return;
      result.set(entered.scope.aliases.getOrDefault(key, key), converted);
    });
    return result;
  }

  /**
   * Annotations are statements about the node that carries them, so its own context must nest them
   * into that node, and each key is the predicate's own absolute IRI. A context term standing in for a
   * key, or no nesting, would make the annotations mean something other than what is stored.
   */
  private static void annotations(JsonNode annotations, JsonNode node) {
    if (!annotations.isObject()) throw invalid("_annotations must be an object");
    if (annotations.isEmpty()) return;
    if (!"@nest".equals(node.path("@context").path(ANNOTATIONS).textValue()))
      throw invalid("@context must map _annotations to @nest when _annotations is present");
    annotations.fields().forEachRemaining(entry -> {
      String key = entry.getKey();
      if (!AnnotationPolicy.isValidKey(key)) throw invalid("An annotation key must be an absolute IRI: " + key);
      JsonNode value = entry.getValue();
      if (value.isArray() && !value.isEmpty()) value.forEach(RdfConverter::annotationValue);
      else annotationValue(value);
    });
  }

  // The RDF corpus also includes repeated values and language-tagged literals.
  private static void annotationValue(JsonNode value) {
    if (value.size() == 1 && value.path("@id").isTextual() && IdentifierPolicy.isStandalone(value.get("@id").textValue())) return;
    if (value.path("@value").isTextual() && (value.size() == 1
        || value.size() == 2 && value.path("@language").isTextual())) return;
    throw invalid("An annotation must have an absolute @id or string @value");
  }

  private static void iri(String value) {
    if (value.startsWith("_:")) {
      if (!value.matches("_:[A-Za-z0-9_][A-Za-z0-9._-]*") || value.endsWith(".")) throw invalid("Invalid blank-node identifier");
      return;
    }
    try {
      if (!IriReference.toUri(value).isAbsolute()) throw invalid("RDF requires an absolute IRI: " + value);
    } catch (java.net.URISyntaxException e) { throw invalid("Invalid RDF IRI: " + value); }
  }

  private static final String XSD = "http://www.w3.org/2001/XMLSchema#";
  private static final BigDecimal LEAST_DOUBLE_ONLY = BigDecimal.ONE.movePointRight(21);

  /**
   * The literal and datatype JSON-LD gives a JSON number: xsd:double in scientific notation for a
   * fraction, a magnitude of at least 1e21 or an explicit xsd:double. Keep arbitrary precision
   * integers exact when scientific formatting would round them. The processor is handed the
   * result as text, because Titanium 2.0.1 writes only
   * the integer part of a Java Double and wraps an integer longer than 64 bits.
   */
  private static Map.Entry<String, String> literal(JsonNode value, String datatype) {
    BigDecimal exact = value.decimalValue();
    BigDecimal number = exact.scale() <= 0 ? exact : BigDecimal.valueOf(value.doubleValue());
    boolean large = number.abs().compareTo(LEAST_DOUBLE_ONLY) >= 0;
    boolean keepInteger = value.isIntegralNumber() && number.stripTrailingZeros().precision() > 16;
    boolean scientific = number.doubleValue() % 1 != 0 || (large && !keepInteger) || (XSD + "double").equals(datatype);
    String text = scientific
        ? new DecimalFormat("0.0##############E0", new DecimalFormatSymbols(Locale.ENGLISH)).format(number)
        : number.toBigInteger().toString();
    return Map.entry(text, datatype != null ? datatype : XSD + (scientific ? "double" : "integer"));
  }

  /**
   * Protect validated RDF terms from URI-only processor checks and language tags from its
   * lowercasing; restore their exact spelling.
   */
  private static final class Terms {
    final Map<String, String> forward = new HashMap<>(), reverse = new HashMap<>();
    final List<String> languages = new ArrayList<>();
    final String prefix;
    Terms(JsonNode input) {
      String candidate = "urn:cedar:rdf:";
      while (input.toString().contains(candidate)) candidate += "x:";
      prefix = candidate;
    }
    JsonNode protect(JsonNode node) {
      if (!node.isTextual()) throw invalid("RDF identifiers and datatypes must be strings");
      String original = node.asText();
      iri(original);
      if (original.startsWith("_:")) return node;
      return TextNode.valueOf(forward.computeIfAbsent(original, key -> {
        String token = prefix + forward.size(); reverse.put(token, key); return token;
      }));
    }
    /** A well-formed private-use tag stands in for each tag. */
    String protectLanguage(String original) {
      if (!languages.contains(original)) languages.add(original);
      return "x-" + languages.indexOf(original);
    }
    String restore(String value) { return reverse.getOrDefault(value, value); }
    String restoreLanguage(String value) { return value == null ? null : languages.get(Integer.parseInt(value.substring(2))); }
    JsonNode walk(JsonNode node) {
      if (node.isArray()) { ArrayNode a = MAPPER.createArrayNode(); node.forEach(n -> a.add(walk(n))); return a; }
      if (!node.isObject()) return node.deepCopy();
      ObjectNode result = MAPPER.createObjectNode();
      boolean numeric = node.path("@value").isNumber();
      if (numeric) {
        var literal = literal(node.get("@value"), node.has("@type") ? node.get("@type").asText() : null);
        result.put("@value", literal.getKey());
        result.set("@type", node.has("@type") ? protect(node.get("@type")) : TextNode.valueOf(literal.getValue()));
      }
      node.fields().forEachRemaining(e -> {
        String key = e.getKey(); JsonNode value = e.getValue();
        if (numeric && (key.equals("@value") || key.equals("@type"))) return;
        if (key.equals("@language") && (!value.isTextual() || !value.asText().matches("[a-zA-Z]+(-[a-zA-Z0-9]+)*")))
          throw invalid("Invalid RDF language tag");
        if (key.equals("@value")) { result.set(key, value.deepCopy()); return; }
        if (key.equals("@language")) { result.put(key, protectLanguage(value.asText())); return; }
        if (key.equals("@index") || key.equals("@direction") || key.equals("@json")) throw invalid("RDF export cannot preserve " + key);
        if (key.equals("@id") || key.equals("@type")) {
          if (value.isArray()) {
            ArrayNode a = MAPPER.createArrayNode();
            value.forEach(v -> a.add(protect(v)));
            result.set(key, a);
          } else result.set(key, protect(value));
        } else {
          if (key.startsWith("@") && !Set.of("@graph", "@list", "@reverse", "@included").contains(key))
            throw invalid("Unsupported expanded RDF keyword: " + key);
          if (key.startsWith("_:")) throw invalid("RDF predicates must be IRIs");
          result.set(key.startsWith("@") ? key : protect(TextNode.valueOf(key)).asText(), walk(value));
        }
      });
      return result;
    }
  }

  private static String render(JsonNode instance, JsonNode template, boolean turtle) {
    JsonNode prepared = prepare(instance, template);
    Options options = Options.with((url, loaderOptions) -> {
      throw new LoaderException(LoaderException.ErrorCode.BLOCKED_URI, url, "Remote JSON-LD contexts are disabled");
    }).undefinedTerms(Options.ProcessingPolicy.Fail).droppedNodes(Options.ProcessingPolicy.Ignore);
    try {
      // Even a node making no assertions must have a valid identifier and context.
      if (prepared.has("@id") && prepared.get("@id").isTextual()) iri(prepared.get("@id").asText());
      JsonNode expanded = MAPPER.valueToTree(JsonLd.expand(MAPPER.treeToValue(prepared, Map.class), options));
      Terms terms = new Terms(expanded);
      StringWriter output = new StringWriter();
      NQuadsWriter writer = new NQuadsWriter(output);
      JsonLd.toRdf(MAPPER.treeToValue(terms.walk(expanded), List.class),
          (subject, predicate, object, datatype, language, direction, graph) -> {
            if (turtle && graph != null) throw invalid("Turtle cannot preserve named graphs; use N-Quads");
            // Only resource objects are IRIs; lexical literal contents must never be substituted.
            writer.quad(terms.restore(subject), terms.restore(predicate),
                datatype == null && language == null ? terms.restore(object) : object,
                terms.restore(datatype), terms.restoreLanguage(language), direction, terms.restore(graph));
          }, options);
      return output.toString();
    } catch (IllegalArgumentException e) { throw e; }
    catch (Exception e) { throw new IllegalArgumentException("Cannot export instance as RDF: " + e.getMessage(), e); }
  }

  private static IllegalArgumentException invalid(String message) { return new IllegalArgumentException(message); }
}
