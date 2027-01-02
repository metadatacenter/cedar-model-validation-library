package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;
import org.metadatacenter.model.validation.report.CedarValidationReport;
import org.metadatacenter.model.validation.report.ErrorItem;

import java.util.List;
import java.util.Map;

/**
 * Where a filled term came from: the {@code sourceSystem}, {@code sourceIri} and {@code version} keys an
 * IRI-valued field value may carry beside its {@code @id}, {@code rdfs:label} and {@code skos:notation}.
 *
 * <p>An IRI-valued field is one whose {@code properties} declares {@code @id} and not {@code @value}: a
 * controlled-term text field, a link field or an external authority field. A template rendered since
 * provenance was introduced declares the three keys in that block. A template published before then does
 * not, and its {@code additionalProperties: false} would refuse them, although a published template can
 * never be changed. {@link #declared} therefore judges an instance against such a template as if each
 * IRI-valued field declared the keys it lacks, with exactly the shapes a newly rendered field declares.
 * Every other key a template does not declare is still refused, and a literal field still refuses all
 * three.
 *
 * <p>{@link #collectErrors} adds what a field's schema cannot say: the keys describe a term, so they
 * belong only on a value that holds one, a system is the token {@link VocabularySystem} describes, and a
 * version is identified by an id that is not blank, as every reader of a version triple requires.
 */
public final class TermProvenancePolicy {
  private TermProvenancePolicy() {}

  public static final String SOURCE_SYSTEM = "sourceSystem";
  public static final String SOURCE_IRI = "sourceIri";
  public static final String VERSION = "version";
  public static final String VERSION_ID = "id";
  public static final String VERSION_EFFECTIVE_DATE = "effectiveDate";
  public static final String VERSION_DECLARED_VERSION = "declaredVersion";

  /** The three keys, in the order a writer writes them. */
  public static final List<String> KEYS = List.of(SOURCE_SYSTEM, SOURCE_IRI, VERSION);

  private static final String TEMPLATE_FIELD = "https://schema.metadatacenter.org/core/TemplateField";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  /** The declaration of each key in a newly rendered IRI-valued field. {@link #KEYS} gives the writing order. */
  private static final Map<String, JsonNode> DECLARATIONS = Map.of(
      SOURCE_SYSTEM, parse("{\"type\":\"string\",\"minLength\":1}"),
      SOURCE_IRI, parse("{\"type\":\"string\",\"format\":\"uri\",\"minLength\":1}"),
      VERSION, parse("{\"type\":\"object\",\"properties\":{\"id\":{\"type\":\"string\",\"minLength\":1},"
          + "\"effectiveDate\":{\"type\":\"string\"},\"declaredVersion\":{\"type\":\"string\"}},"
          + "\"required\":[\"id\"],\"additionalProperties\":false}"));

  private static JsonNode parse(String json) {
    try {
      return MAPPER.readTree(json);
    } catch (java.io.IOException e) {
      throw new IllegalStateException(e);
    }
  }

  /** A copy of the declaration a newly rendered IRI-valued field gives {@code key}. */
  public static JsonNode declaration(String key) {
    JsonNode declaration = DECLARATIONS.get(key);
    if (declaration == null) throw new IllegalArgumentException("Not a provenance key: " + key);
    return declaration.deepCopy();
  }

  /** Whether {@code fieldSchema} is a field whose values are IRIs, and so may carry provenance. */
  public static boolean isIriValuedField(@Nullable JsonNode fieldSchema) {
    if (fieldSchema == null || !fieldSchema.isObject()) return false;
    if (!TEMPLATE_FIELD.equals(fieldSchema.path("@type").asText())) return false;
    JsonNode properties = fieldSchema.path("properties");
    return properties.isObject() && properties.has("@id") && !properties.has("@value");
  }

  /**
   * The schema an instance is judged against: {@code schema} itself when every IRI-valued field in it
   * declares all three keys, and otherwise a copy in which each declares those it lacked.
   */
  public static JsonNode declared(JsonNode schema) {
    if (!needsDeclarations(schema)) return schema;
    JsonNode copy = schema.deepCopy();
    addDeclarations(copy);
    return copy;
  }

  private static boolean needsDeclarations(@Nullable JsonNode node) {
    if (node == null || !node.isObject()) return false;
    if (isIriValuedField(node)) {
      JsonNode properties = node.get("properties");
      for (String key : KEYS) if (!properties.has(key)) return true;
      return false;
    }
    if (TEMPLATE_FIELD.equals(node.path("@type").asText())) return false;
    if (needsDeclarations(node.get("items"))) return true;
    JsonNode properties = node.get("properties");
    if (properties == null || !properties.isObject()) return false;
    for (var children = properties.elements(); children.hasNext(); )
      if (needsDeclarations(children.next())) return true;
    return false;
  }

  private static void addDeclarations(@Nullable JsonNode node) {
    if (node == null || !node.isObject()) return;
    if (isIriValuedField(node)) {
      ObjectNode properties = (ObjectNode) node.get("properties");
      for (String key : KEYS) if (!properties.has(key)) properties.set(key, declaration(key));
      return;
    }
    if (TEMPLATE_FIELD.equals(node.path("@type").asText())) return;
    addDeclarations(node.get("items"));
    JsonNode properties = node.get("properties");
    if (properties != null && properties.isObject()) properties.elements().forEachRemaining(TermProvenancePolicy::addDeclarations);
  }

  /**
   * The provenance rules a field schema cannot state, at every IRI-valued field value of {@code instance}:
   * provenance only beside an {@code @id}, a system that is a token, and a version id that is not blank.
   * Shapes are the schema's.
   */
  public static void collectErrors(@Nullable JsonNode instance, @Nullable JsonNode schema, String path,
                                   CedarValidationReport report) {
    if (instance == null || schema == null || !schema.isObject()) return;
    if (schema.path("items").isObject()) {
      if (instance.isArray())
        for (int i = 0; i < instance.size(); i++)
          collectErrors(instance.get(i), schema.get("items"), path + "/" + i, report);
      return;
    }
    if (!instance.isObject()) return;
    // Every field's value is checked, not only an IRI-valued one's: a literal field that declares the
    // keys must still refuse them, since they describe a term.
    if (TEMPLATE_FIELD.equals(schema.path("@type").asText())) {
      collectValueErrors(instance, path, report);
      return;
    }
    JsonNode properties = schema.path("properties");
    instance.fields().forEachRemaining(entry -> {
      if (entry.getKey().startsWith("@")) return;
      JsonNode child = properties.get(entry.getKey());
      if (child != null) collectErrors(entry.getValue(), child, path + "/" + escape(entry.getKey()), report);
    });
  }

  private static void collectValueErrors(JsonNode value, String path, CedarValidationReport report) {
    JsonNode id = value.get("@id");
    boolean holdsTerm = id != null && id.isTextual();
    for (String key : KEYS) {
      if (value.has(key) && !holdsTerm) {
        report.addError(new ErrorItem("Vocabulary provenance is allowed only on a value that holds an @id",
            path + "/" + key));
      }
    }
    JsonNode system = value.path(SOURCE_SYSTEM);
    if (system.isTextual() && !system.textValue().isEmpty() && !VocabularySystem.isValid(system.textValue())) {
      report.addError(new ErrorItem(VocabularySystem.MESSAGE, path + "/" + SOURCE_SYSTEM));
    }
    JsonNode sourceIri = value.get(SOURCE_IRI);
    if (sourceIri != null && sourceIri.isTextual() && !sourceIri.textValue().isEmpty()
        && !IdentifierPolicy.isStandalone(sourceIri.textValue())) {
      report.addError(new ErrorItem("sourceIri " + IdentifierPolicy.standaloneRequirement(sourceIri.textValue()),
          path + "/" + SOURCE_IRI));
    }
    JsonNode versionId = value.path(VERSION).path(VERSION_ID);
    if (versionId.isTextual() && !versionId.asText().isEmpty() && TextPolicy.isBlank(versionId.asText())) {
      report.addError(new ErrorItem("A version id must not be blank", path + "/" + VERSION + "/" + VERSION_ID));
    }
  }

  private static String escape(String key) {
    return key.replace("~", "~0").replace("/", "~1");
  }
}
