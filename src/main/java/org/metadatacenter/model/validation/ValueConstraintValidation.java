package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;
import org.metadatacenter.model.core.CedarModelVocabulary;
import org.metadatacenter.model.validation.report.CedarValidationReport;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.metadatacenter.model.validation.ValidationFinding.Category.STRUCTURAL;

/**
 * Structural and semantic rules for standalone value-constraint definitions, 1.7.0 model-version
 * propagation, and bound-field snapshot structure. Performs zero network I/O and never fetches
 * referenced artifacts, repository history, permissions, or terminology membership.
 */
final class ValueConstraintValidation {
  private ValueConstraintValidation() {}

  // Private equivalents of Session A's shared constants until integration wires cedar-model-library.
  static final String VALUE_CONSTRAINT_TYPE_URI = "https://schema.metadatacenter.org/core/ValueConstraint";
  static final String VALUE_CONSTRAINT_REF = "_valueConstraintRef";
  static final String SCHEMA_VERSION_PROPERTY = "schema:schemaVersion";
  static final String SCHEMA_VERSION_1_6_0 = "1.6.0";
  static final String SCHEMA_VERSION_1_7_0 = "1.7.0";
  static final String VALUE_CONSTRAINTS = "_valueConstraints";

  private static final Pattern SEMVER = Pattern.compile("^(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)$");
  private static final Pattern VALUE_CONSTRAINT_PATH = Pattern.compile("^.*/value-constraints/[^/\\s]+$");

  static final Set<String> TEMPORAL_DATATYPES = Set.of("xsd:date", "xsd:time", "xsd:dateTime");
  private static final Set<String> FLAT_CODED_OPERATORS = Set.of("class", "branch", "ontology");
  static final String VALUES = "values";
  static final String EXCLUDE = "exclude";
  static final String REFERENCE = "reference";
  static final String INTERSECTION = "intersection";
  static final String OF = "of";
  static final String RESOLVED = "resolved";
  static final String EXCLUSIONS = "exclusions";
  static final Set<String> GROUPED_CODED_KEYS = Set.of("ontologies", "branches", "classes", "valueSets");
  /** The lists of a field or a definition whose entries choose terms. A nonempty {@code valueSets} is refused. */
  private static final List<String> TERM_LISTS = List.of("ontologies", "branches", "classes", VALUES, EXCLUDE);
  private static final Set<String> RESOLVED_KEYS = Set.of(VALUES, EXCLUDE, "includeInactive");
  /** The deepest chain of resolved references a bound field's snapshot may hold. */
  static final int MAX_REFERENCE_DEPTH = 32;
  static final String INCLUDE_INACTIVE = "includeInactive";
  static final String BRANCH_OPERATOR = "operator";
  static final Set<String> BRANCH_OPERATORS = Set.of("is-a", "descendant-of", "descendant-leaf");

  private static final Set<String> TEXT_FORBIDDEN_BOUND_KEYS = Set.of(
      "numberType", "minValue", "maxValue", "decimalPlace", "unitOfMeasure", "temporalType",
      "temporalGranularity", "timezoneEnabled", "booleanType", "durationType",
      "coarsestGranularity", "finestGranularity",
      "ontologies", "branches", "classes", "valueSets", "literals", "values", "exclude",
      INCLUDE_INACTIVE);
  private static final Set<String> NUMERIC_FORBIDDEN_BOUND_KEYS = Set.of(
      "minLength", "maxLength", "regex", "temporalType",
      "temporalGranularity", "timezoneEnabled", "booleanType", "durationType",
      "coarsestGranularity", "finestGranularity",
      "ontologies", "branches", "classes", "valueSets", "literals", "values", "exclude",
      INCLUDE_INACTIVE);
  private static final Set<String> TEMPORAL_FORBIDDEN_BOUND_KEYS = Set.of(
      "minLength", "maxLength", "regex", "numberType", "minValue", "maxValue", "decimalPlace",
      "unitOfMeasure", "booleanType", "durationType", "coarsestGranularity", "finestGranularity",
      "ontologies", "branches", "classes", "valueSets", "literals", "values", "exclude",
      INCLUDE_INACTIVE);
  // Boolean and duration snapshots hold only their datatype and, for a duration, its rules. Their
  // meta-schemas refuse every other key, and this set names the coded keys for a clear finding.
  private static final Set<String> CODED_ONLY_BOUND_KEYS = Set.of(
      "ontologies", "branches", "classes", "valueSets", "values", "exclude", INCLUDE_INACTIVE);
  private static final Set<String> CODED_FORBIDDEN_BOUND_KEYS = Set.of(
      "minLength", "maxLength", "regex", "numberType", "minValue", "maxValue", "decimalPlace",
      "unitOfMeasure", "temporalType", "temporalGranularity", "timezoneEnabled",
      "booleanType", "durationType", "coarsestGranularity", "finestGranularity",
      "literals");

  /**
   * Where a coded operand appears. A standalone definition names each reference by its IRI and
   * version. A bound field's snapshot also carries each referenced revision's rules under
   * {@code resolved}, so that the field is evaluated without looking the reference up.
   */
  private enum OperandSite { DEFINITION, SNAPSHOT }

  /**
   * Validates semantic rules on a standalone {@code ValueConstraint} artifact beyond what its
   * JSON meta-schema can express.
   */
  static void validateDefinition(@Nullable JsonNode definition, String path, CedarValidationReport report) {
    if (definition == null || !definition.isObject()) {
      return;
    }

    JsonNode idNode = definition.get("@id");
    if (idNode != null && idNode.isTextual() && !isValueConstraintId(idNode.asText())) {
      report.addFinding(new ValidationFinding("valueShape", STRUCTURAL, path + "/@id",
          "A standalone value constraint @id must be an absolute value-constraints IRI."));
    }
    requireStandaloneIri(definition.get("pav:createdBy"), path + "/pav:createdBy", "pav:createdBy", report);
    requireStandaloneIri(definition.get("oslc:modifiedBy"), path + "/oslc:modifiedBy", "oslc:modifiedBy", report);
    requireStandaloneIri(definition.get("pav:previousVersion"), path + "/pav:previousVersion", "pav:previousVersion", report);
    requireStandaloneIri(definition.get("pav:derivedFrom"), path + "/pav:derivedFrom", "pav:derivedFrom", report);

    JsonNode schemaVersion = definition.get(SCHEMA_VERSION_PROPERTY);
    if (schemaVersion != null && schemaVersion.isTextual() && !SCHEMA_VERSION_1_7_0.equals(schemaVersion.asText())) {
      report.addFinding(new ValidationFinding("schemaVersion", STRUCTURAL, path + "/" + SCHEMA_VERSION_PROPERTY,
          "A standalone value constraint requires schema:schemaVersion 1.7.0."));
    }

    JsonNode constraints = definition.get(VALUE_CONSTRAINTS);
    if (constraints == null || !constraints.isObject()) {
      return;
    }
    VocabularySystem.validate(definition, path, report);

    JsonNode datatypeNode = constraints.get("datatype");
    if (datatypeNode == null || !datatypeNode.isTextual()) {
      return;
    }

    String datatype = datatypeNode.asText();
    String constraintsPath = path + "/" + VALUE_CONSTRAINTS;
    if (constraints.has(INCLUDE_INACTIVE) && !"iri".equals(datatype)) {
      report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath + "/" + INCLUDE_INACTIVE,
          "includeInactive applies only to a coded (iri) value constraint."));
    }
    if (!"iri".equals(datatype)) {
      for (String key : List.of(VALUES, EXCLUDE)) {
        if (constraints.has(key)) {
          report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath + "/" + key,
              key + " applies only to a coded (iri) value constraint."));
        }
      }
    }
    boolean duration = DurationPolicy.isDatatype(datatype);
    boolean temporal = TEMPORAL_DATATYPES.contains(datatype);
    boolean sharedPrecision = temporal && (constraints.has("granularity") || constraints.has("timezoneEnabled"));
    if (duration) {
      DurationPolicy.validateRules(constraints).ifPresent(message ->
          report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath, message)));
    } else if (sharedPrecision) {
      TemporalRules.check(datatype, constraints.path("granularity").asText(), constraints.path("timezoneEnabled"))
          .ifPresent(message -> report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL,
              constraintsPath, message)));
    } else if ("xsd:string".equals(datatype)) {
      validateStringDefinition(definition, constraints, path, constraintsPath, report);
    } else if (FieldValuePolicy.isSupportedNumericDatatype(datatype)) {
      validateNumericDefinition(datatype, constraints, constraintsPath, report);
    } else if ("iri".equals(datatype)) {
      validateCodedDefinition(constraints, constraintsPath, report);
    } else if (!temporal && !FieldValuePolicy.isBooleanDatatype(datatype)) {
      report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath + "/datatype",
          "Unsupported value-constraint datatype '" + datatype + "'."));
    }
  }

  private static void validateStringDefinition(JsonNode definition, JsonNode constraints, String rootPath,
                                               String constraintsPath, CedarValidationReport report) {
    for (String key : List.of("minLength", "maxLength")) {
      JsonNode node = constraints.get(key);
      if (node != null && (!node.isIntegralNumber() || !node.canConvertToInt() || node.intValue() < 0)) {
        report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath + "/" + key,
            key + " must be a nonnegative integer."));
      }
    }
    JsonNode minLength = constraints.path("minLength");
    JsonNode maxLength = constraints.path("maxLength");
    if (minLength.isNumber() && maxLength.isNumber()
        && minLength.decimalValue().compareTo(maxLength.decimalValue()) > 0) {
      report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath + "/maxLength",
          "The minimum exceeds the maximum."));
    }
    List<ValidationFinding> regexFindings = new ArrayList<>();
    FieldRegexValidation.validateConfiguration(definition, rootPath, regexFindings);
    regexFindings.forEach(report::addFinding);
  }

  private static void validateNumericDefinition(String datatype, JsonNode constraints,
                                                String constraintsPath, CedarValidationReport report) {
    for (String key : List.of("minValue", "maxValue")) {
      JsonNode node = constraints.get(key);
      if (node != null && !node.isNumber()) {
        report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath + "/" + key,
            "Numeric bounds must be finite decimal values."));
      }
    }
    JsonNode minValue = constraints.path("minValue");
    JsonNode maxValue = constraints.path("maxValue");
    if (minValue.isNumber() && maxValue.isNumber()
        && minValue.decimalValue().compareTo(maxValue.decimalValue()) > 0) {
      report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath + "/maxValue",
          "The minimum exceeds the maximum."));
    }

    JsonNode precision = constraints.get("decimalPlaces");
    boolean validPrecision = false;
    if (precision != null) {
      if (!precision.isIntegralNumber() || !precision.canConvertToInt() || precision.intValue() < 0) {
        report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath + "/decimalPlaces",
            "decimalPlaces must be a nonnegative integer."));
      } else {
        validPrecision = true;
        if (FieldValuePolicy.isIntegralNumericDatatype(datatype) && precision.intValue() != 0) {
          report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath + "/decimalPlaces",
              "An integer datatype cannot have decimal places."));
        }
      }
    }

    for (String key : List.of("minValue", "maxValue")) {
      if (!constraints.path(key).isNumber()) {
        continue;
      }
      BigDecimal value = constraints.get(key).decimalValue();
      if (!FieldValuePolicy.fitsDatatype(value, datatype)) {
        report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath + "/" + key,
            "The bound is outside the range or precision of " + datatype + "."));
      } else if (validPrecision && Math.max(0, value.stripTrailingZeros().scale()) > precision.intValue()) {
        report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath + "/" + key,
            "The bound exceeds the declared number of decimal places."));
      }
    }
  }

  private static void validateCodedDefinition(JsonNode constraints, String constraintsPath,
                                              CedarValidationReport report) {
    validateIncludeInactive(constraints, constraintsPath, report);
    refuseRepeats(constraints, constraintsPath, "templateConstraint", report);
    JsonNode values = constraints.get(VALUES);
    if (values == null || !values.isArray() || values.isEmpty()) {
      report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath + "/values",
          "A coded value constraint requires at least one entry in values."));
    } else {
      validateOperands(values, constraintsPath + "/" + VALUES, OperandSite.DEFINITION, 0, report);
    }
    JsonNode exclude = constraints.get(EXCLUDE);
    if (exclude != null) {
      if (!exclude.isArray() || exclude.isEmpty()) {
        report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath + "/" + EXCLUDE,
            "exclude must be a non-empty list of operands; omit it to exclude nothing."));
      } else {
        validateOperands(exclude, constraintsPath + "/" + EXCLUDE, OperandSite.DEFINITION, 0, report);
      }
    }
  }

  /**
   * Refuses an entry of a term list or an intersection's {@code of} list that differs from an earlier
   * one only by a stated default. The meta-schemas refuse an identical one. The lists under
   * {@code resolved} are held to the same rule.
   */
  private static void refuseRepeats(JsonNode rules, String path, String code, CedarValidationReport report) {
    for (String list : TERM_LISTS) {
      JsonNode entries = rules.path(list);
      if (!entries.isArray()) continue;
      String listPath = path + "/" + list + "/";
      for (int i : CodedEntries.restatements(entries))
        report.addFinding(new ValidationFinding(code, STRUCTURAL, listPath + i, "This entry repeats an earlier one."));
      for (int i = 0; i < entries.size(); i++) {
        JsonNode entry = entries.get(i);
        refuseRepeats(entry.path(RESOLVED), listPath + i + "/" + RESOLVED, code, report);
        JsonNode of = entry.path(OF);
        if (of.isArray()) {
          for (int j : CodedEntries.restatements(of))
            report.addFinding(new ValidationFinding(code, STRUCTURAL, listPath + i + "/" + OF + "/" + j,
                "This entry repeats an earlier one."));
          for (int j = 0; j < of.size(); j++)
            refuseRepeats(of.path(j).path(RESOLVED), listPath + i + "/" + OF + "/" + j + "/" + RESOLVED, code,
                report);
        }
      }
    }
  }

  private static void validateOperands(JsonNode operands, String path, OperandSite site, int depth,
                                       CedarValidationReport report) {
    for (int i = 0; i < operands.size(); i++) {
      validateOperand(operands.get(i), path + "/" + i, site, true, depth, report);
    }
  }

  /**
   * Validates one operand of {@code values}, {@code exclude} or an intersection's {@code of}. Only a
   * top-level operand may be an intersection, and an intersection lists at least two atomic operands.
   */
  private static void validateOperand(@Nullable JsonNode item, String itemPath, OperandSite site, boolean topLevel,
                                      int depth, CedarValidationReport report) {
    if (item == null || !item.isObject()) {
      return;
    }
    String structuralCode = site == OperandSite.DEFINITION ? "templateConstraint" : "valueConstraintBinding";
    String opType = item.path("type").asText("");
    if (INTERSECTION.equals(opType)) {
      if (!topLevel) {
        report.addFinding(new ValidationFinding("unsupportedOperator", STRUCTURAL, itemPath + "/type",
            "An intersection lists atomic operands; a nested intersection is not supported."));
        return;
      }
      JsonNode of = item.get(OF);
      if (of == null || !of.isArray() || of.size() < 2) {
        report.addFinding(new ValidationFinding(structuralCode, STRUCTURAL, itemPath + "/" + OF,
            "An intersection lists at least two atomic operands under of."));
      }
      if (of != null && of.isArray()) {
        for (int j = 0; j < of.size(); j++) {
          validateOperand(of.get(j), itemPath + "/" + OF + "/" + j, site, false, depth, report);
        }
      }
      return;
    }
    if (REFERENCE.equals(opType)) {
      validateReferenceOperand(item, itemPath, site, depth, report);
      return;
    }
    if (!FLAT_CODED_OPERATORS.contains(opType)) {
      report.addFinding(new ValidationFinding("unsupportedOperator", STRUCTURAL, itemPath + "/type",
          "Unsupported coded value-constraint operator '" + opType + "'."));
      return;
    }
    if ("ontology".equals(opType) && item.has(EXCLUSIONS)) {
      report.addFinding(new ValidationFinding(structuralCode, STRUCTURAL, itemPath + "/" + EXCLUSIONS,
          "A standalone value constraint removes terms with exclude, not with exclusions on an ontology entry."));
    }
    validateCodedEntryIrisAndRules(opType, item, itemPath, report);
  }

  /**
   * A reference names one exact published value-constraint revision. In a definition it states only
   * its type, IRI and version. In a bound field's snapshot it also carries the revision's rules.
   */
  private static void validateReferenceOperand(JsonNode item, String itemPath, OperandSite site, int depth,
                                               CedarValidationReport report) {
    String code = site == OperandSite.DEFINITION ? "valueShape" : "valueConstraintBinding";
    JsonNode id = item.get("id");
    if (id == null || !id.isTextual() || !isValueConstraintId(id.asText())) {
      report.addFinding(new ValidationFinding(code, STRUCTURAL, itemPath + "/id",
          "A reference identifies a revision by its absolute value-constraints IRI."));
    }
    JsonNode version = item.get("version");
    if (version == null || !version.isTextual() || !isValidArtifactVersion(version.asText())) {
      report.addFinding(new ValidationFinding(code, STRUCTURAL, itemPath + "/version",
          "A reference names one exact version, such as 1.2.2."));
    }
    JsonNode resolved = item.get(RESOLVED);
    if (site == OperandSite.DEFINITION) {
      if (resolved != null) {
        report.addFinding(new ValidationFinding("valueShape", STRUCTURAL, itemPath + "/" + RESOLVED,
            "A standalone value constraint names a reference only. A bound field's snapshot holds its rules."));
      }
    } else if (resolved == null || !resolved.isObject()) {
      report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, itemPath + "/" + RESOLVED,
          "A reference in a bound field's snapshot holds the referenced revision's rules under resolved."));
    } else {
      validateSnapshotRules(resolved, itemPath + "/" + RESOLVED, depth + 1, true, report);
    }
  }

  /**
   * Validates a snapshot's composed rules: the bound field's own {@code values} and {@code exclude},
   * or the {@code resolved} rules of a reference, which hold nothing else but {@code includeInactive}.
   */
  private static void validateSnapshotRules(JsonNode block, String blockPath, int depth, boolean resolvedBlock,
                                            CedarValidationReport report) {
    if (depth > MAX_REFERENCE_DEPTH) {
      report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, blockPath,
          "The snapshot nests resolved references deeper than " + MAX_REFERENCE_DEPTH + "."));
      return;
    }
    if (resolvedBlock) {
      for (Iterator<String> keys = block.fieldNames(); keys.hasNext(); ) {
        String key = keys.next();
        if (!RESOLVED_KEYS.contains(key)) {
          report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, blockPath + "/" + escapePointer(key),
              "Resolved rules hold only values, exclude and includeInactive, not '" + key + "'."));
        }
      }
      // A snapshot states each referenced revision's includeInactive, false included, so that it reads alone.
      JsonNode flag = block.get(INCLUDE_INACTIVE);
      if (flag == null || !flag.isBoolean()) {
        report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, blockPath + "/" + INCLUDE_INACTIVE,
            "Resolved rules state includeInactive as a boolean."));
      }
    }
    JsonNode values = block.get(VALUES);
    if (values == null || !values.isArray() || values.isEmpty()) {
      report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, blockPath + "/" + VALUES,
          "Composed snapshot rules require at least one entry in values."));
    } else {
      validateOperands(values, blockPath + "/" + VALUES, OperandSite.SNAPSHOT, depth, report);
    }
    JsonNode exclude = block.get(EXCLUDE);
    if (exclude != null) {
      if (!exclude.isArray() || exclude.isEmpty()) {
        report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, blockPath + "/" + EXCLUDE,
            "exclude must be a non-empty list of operands; omit it to exclude nothing."));
      } else {
        validateOperands(exclude, blockPath + "/" + EXCLUDE, OperandSite.SNAPSHOT, depth, report);
      }
    }
  }

  private static void validateCodedEntryIrisAndRules(String opType, JsonNode item, String itemPath,
                                                     CedarValidationReport report) {
    switch (opType) {
      case "branch" -> {
        requireStandaloneIri(item.get("termBaseIri"), itemPath + "/termBaseIri", "termBaseIri", report);
        requireStandaloneIri(item.get("sourceIri"), itemPath + "/sourceIri", "sourceIri", report);
        JsonNode depth = item.get("termMaxDepth");
        if (depth != null && (!depth.isIntegralNumber() || !depth.canConvertToInt() || depth.intValue() < 0)) {
          report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, itemPath + "/termMaxDepth",
              "termMaxDepth must be a nonnegative integer."));
        }
        validateBranchOperator(item, itemPath, report);
      }
      case "class" -> {
        requireStandaloneIri(item.get("termIri"), itemPath + "/termIri", "termIri", report);
        requireStandaloneIri(item.get("sourceIri"), itemPath + "/sourceIri", "sourceIri", report);
      }
      case "ontology" -> {
        requireStandaloneIri(item.get("sourceUri"), itemPath + "/sourceUri", "sourceUri", report);
        requireStandaloneIri(item.get("sourceIri"), itemPath + "/sourceIri", "sourceIri", report);
      }
      default -> {
        // Already checked above.
      }
    }

    JsonNode version = item.get("version");
    if (version != null && !version.isNull()) {
      if (version.isTextual()) {
        if (!"latest".equals(version.asText())) {
          report.addFinding(new ValidationFinding("valueShape", STRUCTURAL, itemPath + "/version",
              "A scalar terminology version pin must be 'latest' or a version object with id."));
        }
      } else if (version.isObject()) {
        JsonNode pinId = version.get("id");
        if (pinId == null || !pinId.isTextual() || TextPolicy.isBlank(pinId.asText())) {
          report.addFinding(new ValidationFinding("missingProperty", STRUCTURAL, itemPath + "/version/id",
              "A structured terminology version pin requires a non-blank id."));
        }
      }
    }

    JsonNode links = item.get("links");
    if (links != null && links.isObject()) {
      requireAbsoluteIri(links.get("landingPage"), itemPath + "/links/landingPage", "links.landingPage", report);
      requireAbsoluteIri(links.get("icon"), itemPath + "/links/icon", "links.icon", report);
    }
  }

  /** An explicit inactive-term flag must be a boolean. Absent means false. */
  private static void validateIncludeInactive(JsonNode constraints, String constraintsPath,
                                              CedarValidationReport report) {
    JsonNode flag = constraints.get(INCLUDE_INACTIVE);
    if (flag != null && !flag.isBoolean()) {
      report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, constraintsPath + "/" + INCLUDE_INACTIVE,
          "includeInactive must be a boolean."));
    }
  }

  /** A branch's hierarchy operator, when present, must be one of the defined tokens. Absent means is-a. */
  private static void validateBranchOperator(JsonNode branch, String branchPath, CedarValidationReport report) {
    JsonNode operator = branch.get(BRANCH_OPERATOR);
    if (operator != null && (!operator.isTextual() || !BRANCH_OPERATORS.contains(operator.asText()))) {
      report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, branchPath + "/" + BRANCH_OPERATOR,
          "A branch operator must be is-a, descendant-of or descendant-leaf."));
    }
  }

  /**
   * Validates 1.7.0 feature-version propagation and bound-field structural rules across a template,
   * template element, or template field (including repeated {@code items} and nested elements).
   */
  static boolean validateSchemaBindingsAndVersions(@Nullable JsonNode schemaNode, String path,
                                                   CedarValidationReport report) {
    if (schemaNode == null || !schemaNode.isObject()) {
      return false;
    }

    JsonNode items = schemaNode.get("items");
    if (items != null && items.isObject()) {
      return validateSchemaBindingsAndVersions(items, path + "/items", report);
    }

    String atType = schemaNode.path("@type").asText("");
    if ("https://schema.metadatacenter.org/core/Template".equals(atType)
        || "https://schema.metadatacenter.org/core/TemplateElement".equals(atType)) {
      boolean anyChildRequires170 = false;
      JsonNode properties = schemaNode.get("properties");
      if (properties != null && properties.isObject()) {
        for (Iterator<Map.Entry<String, JsonNode>> it = properties.fields(); it.hasNext(); ) {
          Map.Entry<String, JsonNode> entry = it.next();
          if (CedarModelVocabulary.CommonPropertiesInnerFields.contains(entry.getKey())) {
            continue;
          }
          String childPath = path + "/properties/" + escapePointer(entry.getKey());
          if (validateSchemaBindingsAndVersions(entry.getValue(), childPath, report)) {
            anyChildRequires170 = true;
          }
        }
      }
      checkSchemaVersionCoupling(schemaNode, path, anyChildRequires170,
          "An artifact containing a 1.7.0 feature or bound field must declare schema:schemaVersion 1.7.0.",
          "An artifact with no 1.7.0 features must remain at schema:schemaVersion 1.6.0.", report);
      return anyChildRequires170;
    }

    boolean hasBinding = schemaNode.has(VALUE_CONSTRAINT_REF) && !schemaNode.get(VALUE_CONSTRAINT_REF).isNull();
    JsonNode constraints = schemaNode.path(VALUE_CONSTRAINTS);
    if (!hasBinding && constraints.isObject()) {
      for (String key : List.of(VALUES, EXCLUDE)) {
        if (constraints.has(key)) {
          report.addFinding(new ValidationFinding("unsupportedOperator", STRUCTURAL,
              path + "/" + VALUE_CONSTRAINTS + "/" + key,
              "An inline field states flat entries only. Composed values and exclude belong to a bound field's snapshot."));
        }
      }
    }

    if (!hasBinding && constraints.isObject() && constraints.has(INCLUDE_INACTIVE)) {
      String constraintsPath = path + "/" + VALUE_CONSTRAINTS;
      validateIncludeInactive(constraints, constraintsPath, report);
      if (!FieldValuePolicy.takesTermDefault(schemaNode)) {
        report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL,
            constraintsPath + "/" + INCLUDE_INACTIVE,
            "includeInactive applies only to a controlled-term field."));
      }
    }

    refuseRepeats(constraints, path + "/" + VALUE_CONSTRAINTS, hasBinding ? "valueConstraintBinding" : "templateConstraint",
        report);

    checkSchemaVersionCoupling(schemaNode, path, hasBinding,
        "A field with _valueConstraintRef must declare schema:schemaVersion 1.7.0.",
        "An ordinary unbound field must remain at schema:schemaVersion 1.6.0.", report);

    if (hasBinding) {
      validateBoundFieldStructure(schemaNode, path, report);
    }
    return hasBinding;
  }

  private static void checkSchemaVersionCoupling(JsonNode node, String path, boolean requires170,
                                                 String need170Message, String need160Message,
                                                 CedarValidationReport report) {
    JsonNode versionNode = node.get(SCHEMA_VERSION_PROPERTY);
    if (versionNode == null || !versionNode.isTextual()) {
      return;
    }
    String version = versionNode.asText();
    if (requires170 && SCHEMA_VERSION_1_6_0.equals(version)) {
      report.addFinding(new ValidationFinding("schemaVersion", STRUCTURAL, path + "/" + SCHEMA_VERSION_PROPERTY,
          need170Message));
    } else if (!requires170 && SCHEMA_VERSION_1_7_0.equals(version)) {
      report.addFinding(new ValidationFinding("schemaVersion", STRUCTURAL, path + "/" + SCHEMA_VERSION_PROPERTY,
          need160Message));
    }
  }

  private static void validateBoundFieldStructure(JsonNode fieldNode, String path, CedarValidationReport report) {
    String refPath = path + "/" + VALUE_CONSTRAINT_REF;
    JsonNode ref = fieldNode.get(VALUE_CONSTRAINT_REF);
    if (ref == null || !ref.isObject()) {
      report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, refPath,
          "_valueConstraintRef must be an object containing exact id and version."));
      return;
    }

    JsonNode idNode = ref.get("id");
    if (idNode == null || !idNode.isTextual() || !isValueConstraintId(idNode.asText())) {
      report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, refPath + "/id",
          "_valueConstraintRef.id must be an absolute value-constraints IRI."));
    }

    JsonNode versionNode = ref.get("version");
    if (versionNode == null || !versionNode.isTextual() || !isValidArtifactVersion(versionNode.asText())) {
      report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, refPath + "/version",
          "_valueConstraintRef.version must be an exact non-zero semantic version string."));
    }

    String inputType = fieldNode.path(CedarModelVocabulary.UI).path(CedarModelVocabulary.INPUT_TYPE).asText("");
    JsonNode properties = fieldNode.path("properties");
    JsonNode constraints = fieldNode.path(VALUE_CONSTRAINTS);
    String constraintsPath = path + "/" + VALUE_CONSTRAINTS;

    if ("numeric".equals(inputType)) {
      if (!properties.has("@value") || properties.has("@id")) {
        report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, path + "/properties",
            "A bound numeric field must declare literal @value properties."));
      }
      String numberType = constraints.path("numberType").asText("");
      if (!FieldValuePolicy.isSupportedNumericDatatype(numberType)) {
        report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, constraintsPath + "/numberType",
            "A bound numeric field snapshot requires a supported numberType."));
      }
      rejectForbiddenKeys(constraints, constraintsPath, NUMERIC_FORBIDDEN_BOUND_KEYS, "numeric", report);
    } else if ("boolean".equals(inputType)) {
      if (!properties.has("@value") || properties.has("@id")
          || !FieldValuePolicy.isBooleanDatatype(constraints.path("booleanType").asText()))
        report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, constraintsPath,
            "A bound Boolean requires literal properties and an xsd:boolean snapshot."));
      rejectForbiddenKeys(constraints, constraintsPath, CODED_ONLY_BOUND_KEYS, "Boolean", report);
    } else if ("duration".equals(inputType)) {
      if (!properties.has("@value") || properties.has("@id")
          || !DurationPolicy.isDatatype(constraints.path("durationType").asText()))
        report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, constraintsPath,
            "A bound duration requires literal properties and an xsd:duration snapshot."));
      rejectForbiddenKeys(constraints, constraintsPath, CODED_ONLY_BOUND_KEYS, "duration", report);
    } else if ("temporal".equals(inputType)) {
      if (!properties.has("@value") || properties.has("@id")) {
        report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, path + "/properties",
            "A bound temporal field must declare literal @value properties."));
      }
      if (!TEMPORAL_DATATYPES.contains(constraints.path("temporalType").asText(""))) {
        report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, constraintsPath + "/temporalType",
            "A bound temporal field snapshot requires a supported temporalType."));
      }
      rejectForbiddenKeys(constraints, constraintsPath, TEMPORAL_FORBIDDEN_BOUND_KEYS, "temporal", report);
    } else if ("textfield".equals(inputType)) {
      boolean hasId = properties.has("@id");
      boolean hasValue = properties.has("@value");
      if (hasId && !hasValue) {
        // Bound controlled-term field: must carry at least one coded operand in the projected snapshot,
        // either as legacy grouped arrays or as composed values.
        boolean composed = constraints.has(VALUES) || constraints.has(EXCLUDE);
        boolean hasAnyCodedOperand = hasNonEmptyArray(constraints, "ontologies")
            || hasNonEmptyArray(constraints, "branches")
            || hasNonEmptyArray(constraints, "classes")
            || hasNonEmptyArray(constraints, VALUES);
        if (!hasAnyCodedOperand) {
          report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, constraintsPath,
              "A bound controlled-term field snapshot must contain at least one coded constraint entry."));
        }
        if (composed) {
          validateComposedSnapshot(constraints, constraintsPath, report);
        }
        rejectForbiddenKeys(constraints, constraintsPath, CODED_FORBIDDEN_BOUND_KEYS, "controlled-term", report);
        validateIncludeInactive(constraints, constraintsPath, report);
        JsonNode branches = constraints.get("branches");
        if (branches != null && branches.isArray()) {
          for (int i = 0; i < branches.size(); i++) {
            validateBranchOperator(branches.get(i), constraintsPath + "/branches/" + i, report);
          }
        }
      } else if (hasValue && !hasId) {
        // Bound text field: text rules only (length/regex may be omitted if the definition has none).
        rejectForbiddenKeys(constraints, constraintsPath, TEXT_FORBIDDEN_BOUND_KEYS, "text", report);
      } else {
        report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, path + "/properties",
            "A bound textfield must declare either @value (text) or @id (controlled-term), not both."));
      }
    } else {
      report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, refPath,
          "Field inputType '" + inputType + "' does not support _valueConstraintRef in this increment."));
    }
  }

  /**
   * A composed snapshot states {@code values} and an optional {@code exclude} in place of the legacy
   * grouped arrays. Empty grouped arrays are tolerated. Each reference holds its resolved rules.
   */
  private static void validateComposedSnapshot(JsonNode constraints, String constraintsPath,
                                               CedarValidationReport report) {
    for (String key : GROUPED_CODED_KEYS) {
      if (hasNonEmptyArray(constraints, key)) {
        report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, constraintsPath + "/" + key,
            "A composed snapshot states values and exclude, not grouped '" + key + "' entries."));
      }
    }
    if (constraints.has(EXCLUDE) && !constraints.has(VALUES)) {
      report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, constraintsPath + "/" + EXCLUDE,
          "A composed snapshot that states exclude also states values."));
      return;
    }
    validateSnapshotRules(constraints, constraintsPath, 0, false, report);
  }

  private static void rejectForbiddenKeys(JsonNode constraints, String constraintsPath, Set<String> forbidden,
                                          String family, CedarValidationReport report) {
    if (!constraints.isObject()) {
      return;
    }
    for (String key : forbidden) {
      if (constraints.has(key)) {
        report.addFinding(new ValidationFinding("valueConstraintBinding", STRUCTURAL, constraintsPath + "/" + key,
            "Bound " + family + " field snapshot cannot contain '" + key + "'."));
      }
    }
  }

  private static boolean hasNonEmptyArray(JsonNode obj, String key) {
    JsonNode node = obj.get(key);
    return node != null && node.isArray() && !node.isEmpty();
  }

  private static void requireAbsoluteIri(@Nullable JsonNode value, String location, String what,
                                         CedarValidationReport report) {
    if (value != null && value.isTextual() && !CedarValidator.isIdentifierIri(value.asText())) {
      report.addFinding(new ValidationFinding("valueShape", STRUCTURAL, location,
          what + " must be an absolute IRI."));
    }
  }

  private static void requireStandaloneIri(@Nullable JsonNode value, String location, String what,
                                           CedarValidationReport report) {
    if (value != null && value.isTextual() && !IdentifierPolicy.isStandalone(value.asText())) {
      report.addFinding(new ValidationFinding("valueShape", STRUCTURAL, location,
          what + " " + IdentifierPolicy.standaloneRequirement(value.asText()) + "."));
    }
  }

  static boolean isValueConstraintId(@Nullable String value) {
    if (value == null || !CedarValidator.isIdentifierIri(value)) {
      return false;
    }
    try {
      URI uri = new URI(value);
      String scheme = uri.getScheme();
      String path = uri.getRawPath();
      return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
          && uri.getRawAuthority() != null && !uri.getRawAuthority().isEmpty()
          && uri.getRawQuery() == null && uri.getRawFragment() == null
          && path != null && VALUE_CONSTRAINT_PATH.matcher(path).matches();
    } catch (URISyntaxException e) {
      return false;
    }
  }

  static boolean isValidArtifactVersion(@Nullable String version) {
    if (version == null || !SEMVER.matcher(version).matches() || "0.0.0".equals(version)) {
      return false;
    }
    String[] parts = version.split("\\.");
    for (String part : parts) {
      if (part.length() > 10 || (part.length() == 10 && part.compareTo(String.valueOf(Integer.MAX_VALUE)) > 0)) {
        return false;
      }
    }
    return true;
  }

  private static String escapePointer(String component) {
    return component.replace("~", "~0").replace("/", "~1");
  }
}
