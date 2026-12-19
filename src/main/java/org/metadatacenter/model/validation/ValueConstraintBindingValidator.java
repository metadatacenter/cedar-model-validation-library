package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;
import org.metadatacenter.model.core.CedarModelVocabulary;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.metadatacenter.model.validation.ValidationFinding.Category.STRUCTURAL;

/**
 * Pure, offline verification helpers for value-constraint bindings.
 *
 * <p>This class deliberately separates structural validation (performed by {@link CedarValidator})
 * from:
 * <ul>
 *   <li><b>Source verification</b> ({@link #verifyBindingAgainstSource}): comparing a bound field's
 *       {@code _valueConstraintRef} and {@code _valueConstraints} snapshot against an already-supplied
 *       published standalone definition, with zero network I/O. A composed snapshot also carries the
 *       rules of every revision its source references, and each of those is compared with the
 *       revision a supplied {@link DefinitionSource} returns.</li>
 *   <li><b>History / update retention</b> ({@link #verifyRetainedBindings}): detecting silent
 *       detachment of a binding relative to a prior persisted schema.</li>
 *   <li><b>Service permissions and terminology membership</b>: owned by the resource and terminology
 *       services, never performed here.</li>
 * </ul>
 */
public final class ValueConstraintBindingValidator {
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final Set<String> FIELD_LOCAL_KEYS = Set.of(
      "requiredValue", "recommendedValue", "multipleChoice", "defaultValue");
  /** The most distinct referenced revisions one verification looks up. */
  static final int MAX_DEPENDENCIES = 256;

  private ValueConstraintBindingValidator() {}

  /**
   * Supplies the published value-constraint revisions a composed snapshot references, by exact IRI
   * and version, from definitions the caller already holds. A {@code null} result means the
   * revision is unavailable; a missing revision and one hidden from the caller look the same.
   */
  @FunctionalInterface
  public interface DefinitionSource {
    @Nullable JsonNode find(String id, String version);

    /** A source that holds nothing, under which every referenced revision is unavailable. */
    static DefinitionSource none() {
      return (id, version) -> null;
    }
  }

  /**
   * Verifies that {@code boundField}'s {@code _valueConstraintRef} and effective rule snapshot in
   * {@code _valueConstraints} agree with an already-resolved {@code sourceDefinition}.
   *
   * <p>No referenced revision is supplied, so a composed snapshot holding a reference is refused with
   * {@code bindingSourceMissing}. Performs no network fetch, permission check, or terminology
   * membership check.
   */
  public static List<ValidationFinding> verifyBindingAgainstSource(@Nullable JsonNode boundField,
                                                                   @Nullable JsonNode sourceDefinition,
                                                                   String path) {
    return verifyBindingAgainstSource(boundField, sourceDefinition, DefinitionSource.none(), path);
  }

  /**
   * Verifies that {@code boundField}'s {@code _valueConstraintRef} and effective rule snapshot in
   * {@code _valueConstraints} agree with an already-resolved {@code sourceDefinition}, and that the
   * resolved rules of every reference in a composed snapshot agree with the revision
   * {@code dependencies} supplies, at any depth.
   *
   * <p>Each referenced revision must be published, of datatype {@code iri}, and the exact revision
   * the reference identifies. A chain of references that returns to a revision already being
   * verified is refused with {@code bindingDependencyCycle}. A chain deeper than
   * {@value ValueConstraintValidation#MAX_REFERENCE_DEPTH} or more than {@value #MAX_DEPENDENCIES}
   * distinct revisions is refused with {@code bindingDependencyLimit}. Performs no network fetch,
   * permission check, or terminology membership check.
   */
  public static List<ValidationFinding> verifyBindingAgainstSource(@Nullable JsonNode boundField,
                                                                   @Nullable JsonNode sourceDefinition,
                                                                   DefinitionSource dependencies,
                                                                   String path) {
    java.util.Objects.requireNonNull(dependencies, "dependencies");
    List<ValidationFinding> out = new ArrayList<>();
    String basePath = path == null ? "" : path;
    if (boundField == null || !boundField.isObject()) {
      out.add(new ValidationFinding("valueConstraintBinding", STRUCTURAL, basePath,
          "Bound field must be a JSON object."));
      return out;
    }
    JsonNode ref = boundField.get(ValueConstraintValidation.VALUE_CONSTRAINT_REF);
    String refPath = basePath + "/" + ValueConstraintValidation.VALUE_CONSTRAINT_REF;
    if (ref == null || !ref.isObject()) {
      out.add(new ValidationFinding("valueConstraintBinding", STRUCTURAL, refPath,
          "Field does not declare _valueConstraintRef."));
      return out;
    }
    if (sourceDefinition == null || !sourceDefinition.isObject()) {
      out.add(new ValidationFinding("bindingSourceMissing", STRUCTURAL, refPath,
          "No source value-constraint definition was supplied for verification."));
      return out;
    }

    String sourceType = sourceDefinition.path("@type").asText("");
    if (!ValueConstraintValidation.VALUE_CONSTRAINT_TYPE_URI.equals(sourceType)) {
      out.add(new ValidationFinding("bindingIdentityMismatch", STRUCTURAL, refPath + "/id",
          "Referenced artifact is not a ValueConstraint definition."));
      return out;
    }

    String status = sourceDefinition.path("bibo:status").asText("");
    if (!"bibo:published".equals(status)) {
      out.add(new ValidationFinding("bindingSourceNotPublished", STRUCTURAL, refPath,
          "A field binding must target a published value-constraint revision, not '" + status + "'."));
    }

    String refId = ref.path("id").asText("");
    String sourceId = sourceDefinition.path("@id").asText("");
    if (!refId.equals(sourceId)) {
      out.add(new ValidationFinding("bindingIdentityMismatch", STRUCTURAL, refPath + "/id",
          "Referenced id '" + refId + "' does not match source definition @id '" + sourceId + "'."));
    }

    String refVersion = ref.path("version").asText("");
    String sourceVersion = sourceDefinition.path("pav:version").asText("");
    if (!refVersion.equals(sourceVersion)) {
      out.add(new ValidationFinding("bindingVersionMismatch", STRUCTURAL, refPath + "/version",
          "Referenced version '" + refVersion + "' does not match source definition pav:version '"
              + sourceVersion + "'."));
    }

    JsonNode sourceConstraints = sourceDefinition.path(ValueConstraintValidation.VALUE_CONSTRAINTS);
    String datatype = sourceConstraints.path("datatype").asText("");
    if (!isFieldCompatibleWithDatatype(boundField, datatype)) {
      out.add(new ValidationFinding("bindingDatatypeMismatch", STRUCTURAL, refPath,
          "Field kind is incompatible with value-constraint datatype '" + datatype + "'."));
      return out;
    }

    JsonNode actualConstraints = boundField.path(ValueConstraintValidation.VALUE_CONSTRAINTS);
    String constraintsPath = basePath + "/" + ValueConstraintValidation.VALUE_CONSTRAINTS;
    ObjectNode expectedRules = projectDefinitionRules(sourceConstraints);
    ObjectNode actualRules = extractFieldRuleProjection(boundField);
    if (isComposedDefinition(sourceConstraints)) {
      int before = out.size();
      compareRuleSnapshots(stripResolved(expectedRules), stripResolved(actualRules), constraintsPath, out);
      if (out.size() == before) {
        Deque<String> stack = new ArrayDeque<>();
        stack.push(revisionKey(sourceId, sourceVersion));
        new ReferenceVerification(dependencies, out).verifyOperands(actualConstraints, constraintsPath, stack);
      }
      return out;
    }
    compareRuleSnapshots(expectedRules, actualRules, constraintsPath, out);
    if (FieldValuePolicy.isBooleanDatatype(datatype)) {
      if (sourceConstraints.size() != 1)
        out.add(new ValidationFinding("templateConstraint", STRUCTURAL, refPath, "Expected a datatype-only Boolean definition."));
      out.addAll(FieldValuePolicy.validateConfiguration(boundField, basePath));
    } else if (DurationPolicy.isDatatype(datatype) || TemporalRules.migrated(expectedRules)) {
      out.addAll(FieldValuePolicy.validateConfiguration(boundField, basePath));
      JsonNode defaultValue = actualConstraints.get("defaultValue");
      if (defaultValue != null && defaultValue.isTextual())
        out.addAll(FieldValuePolicy.validate(defaultValue.asText(), boundField,
            constraintsPath + "/defaultValue", true));
    }
    return out;
  }

  /**
   * Checks that a submitted field has not silently dropped a {@code _valueConstraintRef} that was
   * present on the prior persisted field.
   */
  public static List<ValidationFinding> verifyRetainedBindings(@Nullable JsonNode priorField,
                                                               @Nullable JsonNode submittedField,
                                                               String path) {
    List<ValidationFinding> out = new ArrayList<>();
    String basePath = path == null ? "" : path;
    if (priorField == null || !priorField.isObject() || submittedField == null || !submittedField.isObject()) {
      return out;
    }
    JsonNode priorDef = unwrapItems(priorField);
    JsonNode submittedDef = unwrapItems(submittedField);
    String defPath = basePath + (submittedField.has("items") ? "/items" : "");
    verifyRetainedField(priorDef, submittedDef, defPath, out);
    return out;
  }

  private static void verifyRetainedField(JsonNode prior, JsonNode submitted, String path,
                                           List<ValidationFinding> out) {
    JsonNode before = prior.get(ValueConstraintValidation.VALUE_CONSTRAINT_REF);
    if (before == null || before.isNull()) {
      return;
    }
    JsonNode after = submitted.get(ValueConstraintValidation.VALUE_CONSTRAINT_REF);
    if (after == null || after.isNull()) {
      out.add(new ValidationFinding("bindingDetached", STRUCTURAL,
          path + "/" + ValueConstraintValidation.VALUE_CONSTRAINT_REF,
          "Cannot silently detach _valueConstraintRef from an existing bound field."));
    } else if (before.equals(after)) {
      // The stored projection is trusted even when the caller no longer has access to its definition.
      ObjectNode retained = extractFieldRuleProjection(submitted);
      compareRuleSnapshots(extractFieldRuleProjection(prior), retained,
          path + "/" + ValueConstraintValidation.VALUE_CONSTRAINTS, out);
      if (retained.has("booleanType"))
        out.addAll(FieldValuePolicy.validateConfiguration(submitted, path));
      if (retained.has("temporalType") && TemporalRules.migrated(retained))
        TemporalRules.validate(submitted, path, out);
    }
    // A changed reference is a new use. The caller must resolve and authorize it separately.
  }

  private record Occurrence(JsonNode field, String path) {
    String id() {
      return field.path("@id").asText("");
    }
  }

  /**
   * Compare retained occurrences without relying on a field's label, UI order or array wrapper.
   * Reserve unchanged positions first so a second use of a field cannot mask a rename. Match
   * remaining occurrences by field IRI. Removal is allowed. This check never grants reuse of a
   * source to a pasted, replaced or rebound field.
   */
  public static List<ValidationFinding> verifyRetainedBindingsInSchema(@Nullable JsonNode priorSchema,
                                                                      @Nullable JsonNode submittedSchema,
                                                                      String path) {
    List<ValidationFinding> out = new ArrayList<>();
    String base = path == null ? "" : path;
    Map<String, Occurrence> prior = new LinkedHashMap<>();
    Map<String, Occurrence> submitted = new LinkedHashMap<>();
    collectFields(priorSchema, "", base, prior);
    collectFields(submittedSchema, "", base, submitted);

    Map<String, Occurrence> unmatched = new LinkedHashMap<>();
    Set<String> ambiguous = new LinkedHashSet<>();
    for (var entry : prior.entrySet()) {
      Occurrence old = entry.getValue();
      Occurrence current = submitted.get(entry.getKey());
      if (current != null && (old.id().isEmpty() || current.id().isEmpty() || old.id().equals(current.id()))) {
        verifyRetainedField(old.field(), current.field(), current.path(), out);
        submitted.remove(entry.getKey());
      } else if (!old.id().isEmpty()) {
        Occurrence previous = unmatched.putIfAbsent(old.id(), old);
        if (previous != null && (previous.field().hasNonNull(ValueConstraintValidation.VALUE_CONSTRAINT_REF)
            || old.field().hasNonNull(ValueConstraintValidation.VALUE_CONSTRAINT_REF))) {
          ambiguous.add(old.id());
        }
      }
    }
    for (Occurrence current : submitted.values()) {
      Occurrence old = unmatched.get(current.id());
      if (old == null) {
        continue;
      }
      if (!ambiguous.contains(current.id())) {
        verifyRetainedField(old.field(), current.field(), current.path(), out);
      } else {
        out.add(new ValidationFinding("bindingAmbiguous", STRUCTURAL, current.path(),
            "Multiple prior fields share this identifier. Cannot verify the retained binding after renaming."));
      }
    }
    return out;
  }

  private static void collectFields(@Nullable JsonNode node, String key, String path, Map<String, Occurrence> out) {
    if (node == null || !node.isObject()) {
      return;
    }
    JsonNode def = unwrapItems(node);
    String here = def == node ? path : path + "/items";
    if (def.has(ValueConstraintValidation.VALUE_CONSTRAINT_REF) || def.has(ValueConstraintValidation.VALUE_CONSTRAINTS)
        || "https://schema.metadatacenter.org/core/TemplateField".equals(def.path("@type").asText())) {
      out.put(key, new Occurrence(def, here));
      return;
    }
    for (var property : def.path("properties").properties()) {
      if (!CedarModelVocabulary.CommonPropertiesInnerFields.contains(property.getKey())) {
        String segment = escapePointer(property.getKey());
        collectFields(property.getValue(), key + "/" + segment, here + "/properties/" + segment, out);
      }
    }
  }

  /**
   * Projects a standalone definition's {@code _valueConstraints} block into the canonical field-side
   * rule keys (excluding field-local flags and default).
   */
  static ObjectNode projectDefinitionRules(JsonNode sourceConstraints) {
    ObjectNode projected = MAPPER.createObjectNode();
    String datatype = sourceConstraints.path("datatype").asText("");
    if ("xsd:string".equals(datatype)) {
      copyIfPresent(sourceConstraints, projected, "minLength", "minLength");
      copyIfPresent(sourceConstraints, projected, "maxLength", "maxLength");
      copyIfPresent(sourceConstraints, projected, "regex", "regex");
    } else if (FieldValuePolicy.isSupportedNumericDatatype(datatype)) {
      projected.put("numberType", datatype);
      copyIfPresent(sourceConstraints, projected, "minValue", "minValue");
      copyIfPresent(sourceConstraints, projected, "maxValue", "maxValue");
      copyIfPresent(sourceConstraints, projected, "unit", "unitOfMeasure");
      copyIfPresent(sourceConstraints, projected, "decimalPlaces", "decimalPlace");
    } else if (ValueConstraintValidation.TEMPORAL_DATATYPES.contains(datatype)) {
      projected.put("temporalType", datatype);
      copyIfPresent(sourceConstraints, projected, "granularity", "temporalGranularity");
      copyIfPresent(sourceConstraints, projected, "timezoneEnabled", "timezoneEnabled");
    } else if (FieldValuePolicy.isBooleanDatatype(datatype)) {
      projected.put("booleanType", "xsd:boolean");
    } else if (DurationPolicy.isDatatype(datatype)) {
      projected.put("durationType", "xsd:duration");
      for (String key : DurationPolicy.RULES) copyIfPresent(sourceConstraints, projected, key, key);
    } else if ("iri".equals(datatype) && isComposedDefinition(sourceConstraints)) {
      return projectComposedRules(sourceConstraints);
    } else if ("iri".equals(datatype)) {
      ArrayNode ontologies = projected.putArray("ontologies");
      ArrayNode classes = projected.putArray("classes");
      ArrayNode branches = projected.putArray("branches");
      projected.putArray("valueSets");
      JsonNode values = sourceConstraints.path("values");
      if (values.isArray()) {
        for (JsonNode entry : values) {
          String type = entry.path("type").asText("");
          switch (type) {
            case "branch" -> {
              ObjectNode b = MAPPER.createObjectNode();
              copyIfPresent(entry, b, "termBaseIri", "uri");
              copyIfPresent(entry, b, "sourceName", "source");
              copyIfPresent(entry, b, "sourceAcronym", "acronym");
              copyIfPresent(entry, b, "termBaseLabel", "name");
              copyIfPresent(entry, b, "termMaxDepth", "maxDepth");
              copyIfPresent(entry, b, ValueConstraintValidation.BRANCH_OPERATOR,
                  ValueConstraintValidation.BRANCH_OPERATOR);
              copyIfPresent(entry, b, "sourceIri", "iri");
              copyIfPresent(entry, b, "sourceSystem", "sourceSystem");
              copyIfPresent(entry, b, "links", "links");
              copyIfPresent(entry, b, "version", "version");
              branches.add(b);
            }
            case "class" -> {
              ObjectNode c = MAPPER.createObjectNode();
              copyIfPresent(entry, c, "termIri", "uri");
              copyIfPresent(entry, c, "termLabel", "prefLabel");
              copyIfPresent(entry, c, entry.has("termDisplayLabel") ? "termDisplayLabel" : "termLabel", "label");
              switch (entry.path("termType").asText()) {
                case "class" -> c.put("type", "OntologyClass");
                case "value" -> c.put("type", "Value");
              }
              copyIfPresent(entry, c, "sourceAcronym", "source");
              copyIfPresent(entry, c, "sourceIri", "iri");
              copyIfPresent(entry, c, "sourceSystem", "sourceSystem");
              copyIfPresent(entry, c, "links", "links");
              copyIfPresent(entry, c, "version", "version");
              classes.add(c);
            }
            case "ontology" -> {
              ObjectNode o = MAPPER.createObjectNode();
              copyIfPresent(entry, o, "sourceUri", "uri");
              copyIfPresent(entry, o, "sourceAcronym", "acronym");
              copyIfPresent(entry, o, "sourceName", "name");
              copyIfPresent(entry, o, "termCount", "numTerms");
              copyIfPresent(entry, o, "sourceIri", "iri");
              copyIfPresent(entry, o, "sourceSystem", "sourceSystem");
              copyIfPresent(entry, o, "exclusions", "exclusions");
              copyIfPresent(entry, o, "links", "links");
              copyIfPresent(entry, o, "version", "version");
              ontologies.add(o);
            }
            default -> {
              // Unsupported operators are refused by structural validation.
            }
          }
        }
      }
      copyIncludeInactive(sourceConstraints, projected);
    }
    return projected;
  }

  /**
   * Whether a coded definition is composed: it states {@code exclude}, or one of its {@code values}
   * is a reference or an intersection. A composed definition projects into a bound field's
   * {@code values} and {@code exclude}. Any other projects into the legacy grouped arrays.
   */
  static boolean isComposedDefinition(JsonNode sourceConstraints) {
    if (sourceConstraints.has(ValueConstraintValidation.EXCLUDE)) {
      return true;
    }
    for (JsonNode entry : sourceConstraints.path(ValueConstraintValidation.VALUES)) {
      String type = entry.path("type").asText("");
      if (ValueConstraintValidation.REFERENCE.equals(type) || ValueConstraintValidation.INTERSECTION.equals(type)) {
        return true;
      }
    }
    return false;
  }

  /** A composed definition's rules as a snapshot states them, before any reference is resolved. */
  static ObjectNode projectComposedRules(JsonNode sourceConstraints) {
    ObjectNode projected = MAPPER.createObjectNode();
    copyIfPresent(sourceConstraints, projected, ValueConstraintValidation.VALUES, ValueConstraintValidation.VALUES);
    copyIfPresent(sourceConstraints, projected, ValueConstraintValidation.EXCLUDE, ValueConstraintValidation.EXCLUDE);
    copyIncludeInactive(sourceConstraints, projected);
    return projected;
  }

  /** Verifies the resolved rules of every reference in a composed snapshot against its revision. */
  private static final class ReferenceVerification {
    private final DefinitionSource dependencies;
    private final List<ValidationFinding> out;
    private final Map<String, JsonNode> looked = new HashMap<>();
    private final Set<String> unavailable = new LinkedHashSet<>();

    ReferenceVerification(DefinitionSource dependencies, List<ValidationFinding> out) {
      this.dependencies = dependencies;
      this.out = out;
    }

    void verifyOperands(JsonNode block, String blockPath, Deque<String> stack) {
      for (String key : List.of(ValueConstraintValidation.VALUES, ValueConstraintValidation.EXCLUDE)) {
        JsonNode operands = block.get(key);
        if (operands == null || !operands.isArray()) {
          continue;
        }
        for (int i = 0; i < operands.size(); i++) {
          JsonNode operand = operands.get(i);
          String operandPath = blockPath + "/" + key + "/" + i;
          if (ValueConstraintValidation.INTERSECTION.equals(operand.path("type").asText(""))) {
            JsonNode of = operand.path(ValueConstraintValidation.OF);
            for (int j = 0; j < of.size(); j++) {
              verifyOperand(of.get(j), operandPath + "/" + ValueConstraintValidation.OF + "/" + j, stack);
            }
          } else {
            verifyOperand(operand, operandPath, stack);
          }
        }
      }
    }

    private void verifyOperand(JsonNode operand, String operandPath, Deque<String> stack) {
      if (!ValueConstraintValidation.REFERENCE.equals(operand.path("type").asText(""))) {
        return;
      }
      String id = operand.path("id").asText("");
      String version = operand.path("version").asText("");
      String key = revisionKey(id, version);
      if (stack.contains(key)) {
        out.add(new ValidationFinding("bindingDependencyCycle", STRUCTURAL, operandPath,
            "The reference to " + key + " returns to a revision it depends on."));
        return;
      }
      if (stack.size() > ValueConstraintValidation.MAX_REFERENCE_DEPTH) {
        out.add(new ValidationFinding("bindingDependencyLimit", STRUCTURAL, operandPath,
            "References nest deeper than " + ValueConstraintValidation.MAX_REFERENCE_DEPTH + "."));
        return;
      }
      String resolvedPath = operandPath + "/" + ValueConstraintValidation.RESOLVED;
      JsonNode resolved = operand.get(ValueConstraintValidation.RESOLVED);
      if (resolved == null || !resolved.isObject()) {
        out.add(new ValidationFinding("bindingSnapshotMismatch", STRUCTURAL, resolvedPath,
            "The snapshot does not hold the rules of " + key + "."));
        return;
      }
      JsonNode dependency = looked.get(key);
      if (dependency == null && !unavailable.contains(key)) {
        if (looked.size() + unavailable.size() >= MAX_DEPENDENCIES) {
          out.add(new ValidationFinding("bindingDependencyLimit", STRUCTURAL, operandPath,
              "The snapshot references more than " + MAX_DEPENDENCIES + " distinct value constraints."));
          return;
        }
        dependency = dependencies.find(id, version);
        if (dependency != null && dependency.isObject()) {
          looked.put(key, dependency);
        } else {
          unavailable.add(key);
        }
      }
      if (dependency == null || !dependency.isObject()) {
        out.add(new ValidationFinding("bindingSourceMissing", STRUCTURAL, resolvedPath,
            "The referenced value constraint " + key + " was not supplied for verification."));
        return;
      }
      if (!ValueConstraintValidation.VALUE_CONSTRAINT_TYPE_URI.equals(dependency.path("@type").asText(""))
          || !id.equals(dependency.path("@id").asText(""))) {
        out.add(new ValidationFinding("bindingIdentityMismatch", STRUCTURAL, operandPath + "/id",
            "The supplied revision is not the value constraint " + id + "."));
        return;
      }
      if (!version.equals(dependency.path("pav:version").asText(""))) {
        out.add(new ValidationFinding("bindingVersionMismatch", STRUCTURAL, operandPath + "/version",
            "The reference names version '" + version + "' but the supplied revision is '"
                + dependency.path("pav:version").asText("") + "'."));
        return;
      }
      if (!"bibo:published".equals(dependency.path("bibo:status").asText(""))) {
        out.add(new ValidationFinding("bindingSourceNotPublished", STRUCTURAL, operandPath,
            "A reference must identify a published value-constraint revision."));
        return;
      }
      JsonNode dependencyConstraints = dependency.path(ValueConstraintValidation.VALUE_CONSTRAINTS);
      if (!"iri".equals(dependencyConstraints.path("datatype").asText(""))) {
        out.add(new ValidationFinding("bindingDatatypeMismatch", STRUCTURAL, operandPath,
            "A coded value constraint can reference only a coded (iri) value constraint."));
        return;
      }
      int before = out.size();
      compareRuleSnapshots(stripResolved(projectComposedRules(dependencyConstraints)),
          stripResolved(normalizeComposedRules(resolved)), resolvedPath, out);
      if (out.size() == before) {
        stack.push(key);
        verifyOperands(resolved, resolvedPath, stack);
        stack.pop();
      }
    }
  }

  private static String revisionKey(String id, String version) {
    return id + "@" + version;
  }

  /**
   * A copy of composed rules without the {@code resolved} member of any reference, at the top level
   * or inside an intersection, so that a snapshot compares with the definition it was projected from.
   */
  static ObjectNode stripResolved(ObjectNode rules) {
    ObjectNode copy = rules.deepCopy();
    for (String key : List.of(ValueConstraintValidation.VALUES, ValueConstraintValidation.EXCLUDE)) {
      JsonNode operands = copy.get(key);
      if (operands == null || !operands.isArray()) {
        continue;
      }
      for (JsonNode operand : operands) {
        if (operand instanceof ObjectNode object) {
          object.remove(ValueConstraintValidation.RESOLVED);
          for (JsonNode atomic : object.path(ValueConstraintValidation.OF)) {
            if (atomic instanceof ObjectNode atomicObject) {
              atomicObject.remove(ValueConstraintValidation.RESOLVED);
            }
          }
        }
      }
    }
    return copy;
  }

  /**
   * A copy of composed rules in which an explicit {@code includeInactive: false}, the default, is
   * absent, in the rules themselves and in every nested {@code resolved} block.
   */
  private static ObjectNode normalizeComposedRules(JsonNode rules) {
    ObjectNode copy = rules.deepCopy();
    normalizeInPlace(copy);
    return copy;
  }

  private static void normalizeInPlace(ObjectNode rules) {
    JsonNode flag = rules.get(ValueConstraintValidation.INCLUDE_INACTIVE);
    if (flag != null && flag.isBoolean() && !flag.booleanValue()) {
      rules.remove(ValueConstraintValidation.INCLUDE_INACTIVE);
    }
    for (String key : List.of(ValueConstraintValidation.VALUES, ValueConstraintValidation.EXCLUDE)) {
      for (JsonNode operand : rules.path(key)) {
        normalizeResolved(operand);
        for (JsonNode atomic : operand.path(ValueConstraintValidation.OF)) {
          normalizeResolved(atomic);
        }
      }
    }
  }

  private static void normalizeResolved(JsonNode operand) {
    if (operand.get(ValueConstraintValidation.RESOLVED) instanceof ObjectNode resolved) {
      normalizeInPlace(resolved);
    }
  }

  private static ObjectNode extractFieldRuleProjection(JsonNode field) {
    JsonNode actualConstraints = field.path(ValueConstraintValidation.VALUE_CONSTRAINTS);
    ObjectNode rules = MAPPER.createObjectNode();
    if (!actualConstraints.isObject()) {
      return rules;
    }
    for (Iterator<Map.Entry<String, JsonNode>> it = actualConstraints.fields(); it.hasNext(); ) {
      Map.Entry<String, JsonNode> entry = it.next();
      if (!FIELD_LOCAL_KEYS.contains(entry.getKey())) {
        rules.set(entry.getKey(), entry.getValue().deepCopy());
      }
    }
    // A split snapshot owns both applicable settings. In an entirely legacy field they are
    // field-local, so never let moving the last owned setting to _ui detach a shared rule.
    if (rules.has("temporalType") && TemporalRules.migrated(rules)) {
      for (String key : List.of("temporalGranularity", "timezoneEnabled")) {
        if (!rules.has(key)) copyIfPresent(field.path("_ui"), rules, key, key);
      }
    }
    // An explicit false is the default, so it agrees with an absent flag on the other side, here and
    // in every resolved block of a composed snapshot.
    normalizeInPlace(rules);
    // A composed snapshot may carry empty grouped arrays beside values. They state no rule.
    if (rules.has(ValueConstraintValidation.VALUES) || rules.has(ValueConstraintValidation.EXCLUDE)) {
      for (String key : ValueConstraintValidation.GROUPED_CODED_KEYS) {
        JsonNode grouped = rules.get(key);
        if (grouped != null && grouped.isArray() && grouped.isEmpty()) {
          rules.remove(key);
        }
      }
    }
    if (FieldValuePolicy.isBooleanDatatype(rules.path("booleanType").asText())) rules.put("booleanType", "xsd:boolean");
    if (DurationPolicy.isDatatype(rules.path("durationType").asText())) rules.put("durationType", "xsd:duration");
    return rules;
  }

  private static void compareRuleSnapshots(ObjectNode expected, ObjectNode actual, String constraintsPath,
                                           List<ValidationFinding> out) {
    Set<String> allKeys = new LinkedHashSet<>();
    expected.fieldNames().forEachRemaining(allKeys::add);
    actual.fieldNames().forEachRemaining(allKeys::add);
    for (String key : allKeys) {
      JsonNode expVal = expected.get(key);
      JsonNode actVal = actual.get(key);
      String keyPath = constraintsPath + "/" + escapePointer(key);
      if (expVal == null && actVal != null) {
        out.add(new ValidationFinding("bindingSnapshotMismatch", STRUCTURAL, keyPath,
            "Bound field snapshot carries unexpected rule key '" + key + "'."));
      } else if (expVal != null && actVal == null) {
        out.add(new ValidationFinding("bindingSnapshotMismatch", STRUCTURAL, keyPath,
            "Bound field snapshot is missing required rule key '" + key + "'."));
      } else if (expVal != null && !jsonNodesEquivalent(expVal, actVal)) {
        out.add(new ValidationFinding("bindingSnapshotMismatch", STRUCTURAL, keyPath,
            "Bound field snapshot value for '" + key + "' does not match the source value constraint."));
      }
    }
  }

  private static boolean jsonNodesEquivalent(JsonNode left, JsonNode right) {
    if (left.isNumber() && right.isNumber()) {
      BigDecimal a = left.decimalValue();
      BigDecimal b = right.decimalValue();
      return a.compareTo(b) == 0;
    }
    if (left.isArray() && right.isArray()) {
      if (left.size() != right.size()) {
        return false;
      }
      for (int i = 0; i < left.size(); i++) {
        if (!jsonNodesEquivalent(left.get(i), right.get(i))) {
          return false;
        }
      }
      return true;
    }
    if (left.isObject() && right.isObject()) {
      if (left.size() != right.size()) {
        return false;
      }
      for (Iterator<Map.Entry<String, JsonNode>> it = left.fields(); it.hasNext(); ) {
        Map.Entry<String, JsonNode> entry = it.next();
        JsonNode other = right.get(entry.getKey());
        if (other == null || !jsonNodesEquivalent(entry.getValue(), other)) {
          return false;
        }
      }
      return true;
    }
    return left.equals(right);
  }

  private static boolean isFieldCompatibleWithDatatype(JsonNode fieldNode, String datatype) {
    String inputType = fieldNode.path(CedarModelVocabulary.UI).path(CedarModelVocabulary.INPUT_TYPE).asText("");
    JsonNode properties = fieldNode.path("properties");
    if ("xsd:string".equals(datatype)) {
      return "textfield".equals(inputType) && properties.has("@value") && !properties.has("@id");
    }
    if (FieldValuePolicy.isSupportedNumericDatatype(datatype)) {
      return "numeric".equals(inputType) && properties.has("@value") && !properties.has("@id");
    }
    if (FieldValuePolicy.isBooleanDatatype(datatype))
      return "boolean".equals(inputType) && properties.has("@value") && !properties.has("@id");
    if (DurationPolicy.isDatatype(datatype))
      return "duration".equals(inputType) && properties.has("@value") && !properties.has("@id");
    if (ValueConstraintValidation.TEMPORAL_DATATYPES.contains(datatype)) {
      return "temporal".equals(inputType) && properties.has("@value") && !properties.has("@id");
    }
    if ("iri".equals(datatype)) {
      return "textfield".equals(inputType) && properties.has("@id") && !properties.has("@value");
    }
    return false;
  }

  /**
   * Projects the inactive-term flag. An explicit false is the default and projects as absent, so it
   * agrees with a snapshot that omits the flag. Any other value is copied, so a malformed flag on
   * either side is a mismatch.
   */
  private static void copyIncludeInactive(JsonNode source, ObjectNode target) {
    JsonNode flag = source.get(ValueConstraintValidation.INCLUDE_INACTIVE);
    if (flag != null && !flag.isNull() && !(flag.isBoolean() && !flag.booleanValue())) {
      target.set(ValueConstraintValidation.INCLUDE_INACTIVE, flag.deepCopy());
    }
  }

  private static void copyIfPresent(JsonNode source, ObjectNode target, String fromKey, String toKey) {
    if (source.has(fromKey) && !source.get(fromKey).isNull()) {
      target.set(toKey, source.get(fromKey).deepCopy());
    }
  }

  private static JsonNode unwrapItems(JsonNode node) {
    JsonNode items = node.get("items");
    return items != null && items.isObject() ? items : node;
  }

  private static String escapePointer(String component) {
    return component.replace("~", "~0").replace("/", "~1");
  }
}
