package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Composed coded value constraints: a standalone definition's {@code values}, {@code exclude},
 * references and one-level intersections, the composed snapshot a bound controlled-term field
 * holds, and the verification of that snapshot against its source and every revision the source
 * references. The contract expression is an embedded copy, so the tests read no shared checkout.
 */
class CompositionValidationTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private final CedarValidator validator = new CedarValidator();

  static final String COMPOSED_ID =
      "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000010";
  static final String APPROVED_ID =
      "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000004";
  static final String WITHDRAWN_ID =
      "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000005";
  static final String CONTROL_ID =
      "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000011";

  /** The {@code _valueConstraints} of the composition contract's JSON fragment, verbatim. */
  private static final String CONTRACT_RULES = """
      {
        "datatype": "iri",
        "values": [
          {
            "type": "intersection",
            "of": [
              {
                "type": "branch",
                "sourceAcronym": "CL",
                "sourceName": "Cell Ontology",
                "termBaseIri": "http://purl.obolibrary.org/obo/CL_0000066",
                "termBaseLabel": "epithelial cell",
                "termMaxDepth": 0
              },
              {
                "type": "reference",
                "id": "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000004",
                "version": "2.0.0"
              }
            ]
          },
          {
            "type": "class",
            "sourceAcronym": "CL",
            "termIri": "http://purl.obolibrary.org/obo/CL_0000540",
            "termType": "class",
            "termLabel": "neuron"
          }
        ],
        "exclude": [
          {
            "type": "reference",
            "id": "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000005",
            "version": "1.1.0"
          }
        ]
      }
      """;

  // ---- Standalone definitions ----

  @Test
  void acceptsTheContractExpressionWithAndWithoutIncludeInactive() throws Exception {
    assertValid(validator.validateValueConstraint(composedDefinition()));

    ObjectNode inactive = composedDefinition();
    rules(inactive).put("includeInactive", true);
    assertValid(validator.validateValueConstraint(inactive));

    ObjectNode malformedFlag = composedDefinition();
    rules(malformedFlag).put("includeInactive", "yes");
    assertInvalid(validator.validateValueConstraint(malformedFlag));
  }

  @Test
  void acceptsEachOperandKindInValuesAndExclude() throws Exception {
    ObjectNode definition = composedDefinition();
    ArrayNode exclude = (ArrayNode) rules(definition).get("exclude");
    exclude.add(classOperand("http://purl.obolibrary.org/obo/CL_0000236", "B cell"));
    exclude.add(ontologyOperand());
    ObjectNode intersection = exclude.addObject().put("type", "intersection");
    intersection.putArray("of").add(ontologyOperand()).add(reference(CONTROL_ID, "1.0.0"));
    assertValid(validator.validateValueConstraint(definition));
  }

  @Test
  void refusesANestedIntersection() throws Exception {
    ObjectNode definition = composedDefinition();
    ObjectNode nested = MAPPER.createObjectNode().put("type", "intersection");
    nested.putArray("of").add(classOperand("http://purl.obolibrary.org/obo/CL_0000236", "B cell"))
        .add(reference(CONTROL_ID, "1.0.0"));
    of(definition, 0).set(1, nested);
    assertFinding(validator.validateValueConstraint(definition), "unsupportedOperator",
        "/_valueConstraints/values/0/of/1/type");
  }

  @Test
  void refusesAnIntersectionOfFewerThanTwoOperands() throws Exception {
    ObjectNode single = composedDefinition();
    of(single, 0).remove(1);
    assertFinding(validator.validateValueConstraint(single), "templateConstraint", "/_valueConstraints/values/0/of");

    ObjectNode missing = composedDefinition();
    ((ObjectNode) rules(missing).path("values").get(0)).remove("of");
    assertFinding(validator.validateValueConstraint(missing), "templateConstraint", "/_valueConstraints/values/0/of");
  }

  @Test
  void refusesAMalformedReference() throws Exception {
    String versionPath = "/_valueConstraints/exclude/0/version";
    ObjectNode noVersion = composedDefinition();
    excludeOperand(noVersion, 0).remove("version");
    assertFinding(validator.validateValueConstraint(noVersion), "valueShape", versionPath);

    for (String version : List.of("latest", "0.0.0", "1.1", "v1.1.0")) {
      ObjectNode bad = composedDefinition();
      excludeOperand(bad, 0).put("version", version);
      assertFinding(validator.validateValueConstraint(bad), "valueShape", versionPath);
    }

    ObjectNode scalarMap = composedDefinition();
    excludeOperand(scalarMap, 0).putObject("version").put("id", "1.1.0");
    assertFinding(validator.validateValueConstraint(scalarMap), "valueShape", versionPath);

    ObjectNode wrongKind = composedDefinition();
    excludeOperand(wrongKind, 0)
        .put("id", "https://repo.metadatacenter.org/template-fields/30000000-0000-4000-8000-000000000001");
    assertFinding(validator.validateValueConstraint(wrongKind), "valueShape", "/_valueConstraints/exclude/0/id");

    ObjectNode noId = composedDefinition();
    excludeOperand(noId, 0).remove("id");
    assertFinding(validator.validateValueConstraint(noId), "valueShape", "/_valueConstraints/exclude/0/id");
  }

  @Test
  void refusesResolvedRulesOnADefinitionsReference() throws Exception {
    ObjectNode definition = composedDefinition();
    excludeOperand(definition, 0).set("resolved", resolvedRules(withdrawnDefinition()));
    assertFinding(validator.validateValueConstraint(definition), "valueShape",
        "/_valueConstraints/exclude/0/resolved");
  }

  @Test
  void refusesPerOntologyExclusionsOnADefinition() throws Exception {
    ObjectNode definition = composedDefinition();
    ObjectNode ontology = ontologyOperand();
    ontology.putArray("exclusions").add("http://purl.obolibrary.org/obo/CL_0000000");
    ((ArrayNode) rules(definition).get("values")).add(ontology);
    assertFinding(validator.validateValueConstraint(definition), "templateConstraint",
        "/_valueConstraints/values/2/exclusions");

    ObjectNode flat = ValueConstraintValidatorTest.validBranchDefinition();
    ObjectNode flatOntology = ontologyOperand();
    flatOntology.putArray("exclusions").add("http://purl.obolibrary.org/obo/CL_0000000");
    ((ArrayNode) rules(flat).get("values")).add(flatOntology);
    assertFinding(validator.validateValueConstraint(flat), "templateConstraint",
        "/_valueConstraints/values/1/exclusions");
  }

  @Test
  void refusesUnknownOperatorsWhereverTheyAppear() throws Exception {
    ObjectNode inValues = composedDefinition();
    ((ObjectNode) rules(inValues).path("values").get(1)).put("type", "union");
    assertFinding(validator.validateValueConstraint(inValues), "unsupportedOperator",
        "/_valueConstraints/values/1/type");

    ObjectNode inExclude = composedDefinition();
    excludeOperand(inExclude, 0).put("type", "difference");
    assertFinding(validator.validateValueConstraint(inExclude), "unsupportedOperator",
        "/_valueConstraints/exclude/0/type");

    ObjectNode inOf = composedDefinition();
    ((ObjectNode) of(inOf, 0).get(0)).put("type", "valueSet");
    assertFinding(validator.validateValueConstraint(inOf), "unsupportedOperator",
        "/_valueConstraints/values/0/of/0/type");
  }

  @Test
  void refusesAnEmptyOrMalformedExclude() throws Exception {
    ObjectNode empty = composedDefinition();
    rules(empty).putArray("exclude");
    assertFinding(validator.validateValueConstraint(empty), "templateConstraint", "/_valueConstraints/exclude");

    ObjectNode scalar = composedDefinition();
    rules(scalar).put("exclude", "withdrawn");
    assertFinding(validator.validateValueConstraint(scalar), "templateConstraint", "/_valueConstraints/exclude");
  }

  @Test
  void refusesValuesAndExcludeOnANonCodedDefinition() throws Exception {
    ObjectNode text = ValueConstraintValidatorTest.validTextDefinition();
    rules(text).putArray("exclude").add(reference(WITHDRAWN_ID, "1.1.0"));
    assertFinding(validator.validateValueConstraint(text), "templateConstraint", "/_valueConstraints/exclude");

    ObjectNode numeric = ValueConstraintValidatorTest.validNumericDefinition();
    rules(numeric).putArray("values").add(classOperand("http://purl.obolibrary.org/obo/CL_0000540", "neuron"));
    assertFinding(validator.validateValueConstraint(numeric), "templateConstraint", "/_valueConstraints/values");
  }

  // ---- Fields ----

  @Test
  void refusesValuesAndExcludeOnAnInlineField() throws Exception {
    for (String key : List.of("values", "exclude")) {
      ObjectNode inline = ValueConstraintValidatorTest.inlineBranchField();
      ((ObjectNode) inline.get("_valueConstraints")).putArray(key)
          .add(classOperand("http://purl.obolibrary.org/obo/CL_0000540", "neuron"));
      assertFinding(validator.validateTemplateField(inline), "unsupportedOperator", "/_valueConstraints/" + key);
    }
  }

  @Test
  void acceptsAComposedSnapshotOnABoundFieldElementAndTemplate() throws Exception {
    ObjectNode field = boundComposedField();
    assertValid(validator.validateTemplateField(field));

    ObjectNode element = ValueConstraintValidatorTest.elementWithChild("1.7.0", "cellType", boundComposedField());
    assertValid(validator.validateTemplateElement(element));
    assertValid(validator.validateTemplate(ValueConstraintValidatorTest.templateWithChildren("1.7.0", "assay", element)));

    ObjectNode repeated = MAPPER.createObjectNode().put("type", "array").put("minItems", 0);
    repeated.set("items", boundComposedField());
    assertValid(validator.validateTemplate(ValueConstraintValidatorTest.templateWithChildren("1.7.0", "cells", repeated)));

    ObjectNode inactive = boundComposedField();
    snapshot(inactive).put("includeInactive", true);
    resolvedOf(inactive, "/values/0/of/1").put("includeInactive", false);
    assertValid(validator.validateTemplateField(inactive));
  }

  @Test
  void toleratesEmptyGroupedArraysButRefusesMixingThemWithValues() throws Exception {
    // Both writers keep the grouped arrays, empty, beside values.
    ObjectNode tolerated = boundComposedField();
    for (String key : List.of("ontologies", "classes", "branches", "valueSets"))
      assertTrue(snapshot(tolerated).path(key).isArray() && snapshot(tolerated).path(key).isEmpty(), key);
    assertValid(validator.validateTemplateField(tolerated));
    assertTrue(FieldValuePolicy.isControlled(tolerated));

    // A snapshot without them is still a controlled-term field's.
    ObjectNode bare = boundComposedField();
    for (String key : List.of("ontologies", "classes", "branches", "valueSets"))
      snapshot(bare).remove(key);
    assertValid(validator.validateTemplateField(bare));
    assertTrue(FieldValuePolicy.isControlled(bare));

    ObjectNode mixed = boundComposedField();
    snapshot(mixed).putArray("classes").addObject()
        .put("uri", "http://purl.obolibrary.org/obo/CL_0000540")
        .put("prefLabel", "neuron").put("type", "OntologyClass").put("label", "neuron").put("source", "CL");
    assertFinding(validator.validateTemplateField(mixed), "valueConstraintBinding", "/_valueConstraints/classes");

    ObjectNode excludeOnly = boundComposedField();
    snapshot(excludeOnly).remove("values");
    assertFinding(validator.validateTemplateField(excludeOnly), "valueConstraintBinding", "/_valueConstraints/exclude");
  }

  @Test
  void refusesASnapshotReferenceWithoutResolvedRules() throws Exception {
    ObjectNode field = boundComposedField();
    ((ObjectNode) at(snapshot(field), "/exclude/0")).remove("resolved");
    assertFinding(validator.validateTemplateField(field), "valueConstraintBinding",
        "/_valueConstraints/exclude/0/resolved");
  }

  @Test
  void refusesMalformedSnapshotOperandsAndResolvedRules() throws Exception {
    ObjectNode nested = boundComposedField();
    ObjectNode inner = MAPPER.createObjectNode().put("type", "intersection");
    inner.putArray("of").add(classOperand("http://purl.obolibrary.org/obo/CL_0000236", "B cell"))
        .add(classOperand("http://purl.obolibrary.org/obo/CL_0000540", "neuron"));
    ((ArrayNode) at(snapshot(nested), "/values/0/of")).set(0, inner);
    assertFinding(validator.validateTemplateField(nested), "unsupportedOperator",
        "/_valueConstraints/values/0/of/0/type");

    ObjectNode unknown = boundComposedField();
    ((ObjectNode) at(snapshot(unknown), "/values/1")).put("type", "union");
    assertFinding(validator.validateTemplateField(unknown), "unsupportedOperator", "/_valueConstraints/values/1/type");

    ObjectNode extraKey = boundComposedField();
    resolvedOf(extraKey, "/exclude/0").put("datatype", "iri");
    assertFinding(validator.validateTemplateField(extraKey), "valueConstraintBinding",
        "/_valueConstraints/exclude/0/resolved/datatype");

    ObjectNode badFlag = boundComposedField();
    resolvedOf(badFlag, "/exclude/0").put("includeInactive", "no");
    assertFinding(validator.validateTemplateField(badFlag), "valueConstraintBinding",
        "/_valueConstraints/exclude/0/resolved/includeInactive");

    // Resolved rules state includeInactive even when it is false.
    ObjectNode noFlag = boundComposedField();
    resolvedOf(noFlag, "/exclude/0").remove("includeInactive");
    assertFinding(validator.validateTemplateField(noFlag), "valueConstraintBinding",
        "/_valueConstraints/exclude/0/resolved/includeInactive");

    ObjectNode emptyExclude = boundComposedField();
    snapshot(emptyExclude).putArray("exclude");
    assertFinding(validator.validateTemplateField(emptyExclude), "valueConstraintBinding",
        "/_valueConstraints/exclude");

    ObjectNode repeated = boundComposedField();
    ((ArrayNode) snapshot(repeated).get("values")).add(at(snapshot(repeated), "/values/1").deepCopy());
    assertFalse(validator.validateTemplateField(repeated).getErrors().isEmpty());

    ObjectNode emptyResolved = boundComposedField();
    resolvedOf(emptyResolved, "/exclude/0").putArray("values");
    assertFinding(validator.validateTemplateField(emptyResolved), "valueConstraintBinding",
        "/_valueConstraints/exclude/0/resolved/values");

    ObjectNode badVersion = boundComposedField();
    ((ObjectNode) at(snapshot(badVersion), "/exclude/0")).put("version", "latest");
    assertFinding(validator.validateTemplateField(badVersion), "valueConstraintBinding",
        "/_valueConstraints/exclude/0/version");

    ObjectNode exclusions = boundComposedField();
    ObjectNode ontology = ontologyOperand();
    ontology.putArray("exclusions").add("http://purl.obolibrary.org/obo/CL_0000000");
    ((ArrayNode) snapshot(exclusions).get("values")).add(ontology);
    assertFinding(validator.validateTemplateField(exclusions), "valueConstraintBinding",
        "/_valueConstraints/values/2/exclusions");

    ObjectNode badOperator = boundComposedField();
    ((ObjectNode) at(snapshot(badOperator), "/values/0/of/0")).put("operator", "child-of");
    assertFinding(validator.validateTemplateField(badOperator), "templateConstraint",
        "/_valueConstraints/values/0/of/0/operator");
  }

  @Test
  void refusesComposedKeysOnBoundFieldsOfAnotherKind() throws Exception {
    ObjectNode text = ValueConstraintValidatorTest.boundTextField();
    ((ObjectNode) text.get("_valueConstraints")).putArray("values")
        .add(classOperand("http://purl.obolibrary.org/obo/CL_0000540", "neuron"));
    assertFinding(validator.validateTemplateField(text), "valueConstraintBinding", "/_valueConstraints/values");
  }

  // ---- Binding verification ----

  @Test
  void flatDefinitionsKeepTheirGroupedProjection() {
    ObjectNode branchDefinition = ValueConstraintValidatorTest.validBranchDefinition();
    ObjectNode field = ValueConstraintValidatorTest.boundBranchField();
    assertTrue(ValueConstraintBindingValidator.verifyBindingAgainstSource(field, branchDefinition, "").isEmpty());

    // A flat source projects into grouped arrays, so a composed spelling of the same rules differs.
    ObjectNode composedSpelling = ValueConstraintValidatorTest.boundBranchField();
    ObjectNode constraints = MAPPER.createObjectNode().put("requiredValue", false);
    constraints.set("values", rules(branchDefinition).get("values").deepCopy());
    composedSpelling.set("_valueConstraints", constraints);
    assertHasCode(ValueConstraintBindingValidator.verifyBindingAgainstSource(composedSpelling, branchDefinition, ""),
        "bindingSnapshotMismatch");
  }

  @Test
  void verifiesAComposedSnapshotAgainstEveryReferencedRevision() {
    ObjectNode field = boundComposedField();
    assertEquals(List.of(), ValueConstraintBindingValidator.verifyBindingAgainstSource(
        field, composedDefinition(), source(registry()), ""));

    // An explicit false is the default, so it agrees with the absent flag of the source.
    ObjectNode explicitDefault = boundComposedField();
    resolvedOf(explicitDefault, "/exclude/0").put("includeInactive", false);
    assertEquals(List.of(), ValueConstraintBindingValidator.verifyBindingAgainstSource(
        explicitDefault, composedDefinition(), source(registry()), ""));
  }

  @Test
  void refusesAReferenceNoSourceSupplies() {
    List<ValidationFinding> findings =
        ValueConstraintBindingValidator.verifyBindingAgainstSource(boundComposedField(), composedDefinition(), "");
    assertEquals(Set.of("/_valueConstraints/values/0/of/1/resolved", "/_valueConstraints/exclude/0/resolved"),
        paths(findings, "bindingSourceMissing"));

    // A composed definition that references nothing needs no source.
    ObjectNode classesOnly = composedDefinition();
    ArrayNode values = rules(classesOnly).putArray("values");
    values.add(classOperand("http://purl.obolibrary.org/obo/CL_0000540", "neuron"));
    rules(classesOnly).putArray("exclude").add(classOperand("http://purl.obolibrary.org/obo/CL_0000236", "B cell"));
    ObjectNode field = boundComposedField();
    field.set("_valueConstraints", snapshotOf(classesOnly, Map.of()));
    assertEquals(List.of(), ValueConstraintBindingValidator.verifyBindingAgainstSource(field, classesOnly, ""));
  }

  @Test
  void refusesATamperedSnapshot() {
    ObjectNode droppedTerm = boundComposedField();
    ((ArrayNode) resolvedOf(droppedTerm, "/values/0/of/1").get("values")).remove(2);
    assertFinding(ValueConstraintBindingValidator.verifyBindingAgainstSource(
        droppedTerm, composedDefinition(), source(registry()), ""), "bindingSnapshotMismatch",
        "/_valueConstraints/values/0/of/1/resolved/values");

    ObjectNode widened = boundComposedField();
    resolvedOf(widened, "/values/0/of/1").remove("includeInactive");
    assertFinding(ValueConstraintBindingValidator.verifyBindingAgainstSource(
        widened, composedDefinition(), source(registry()), ""), "bindingSnapshotMismatch",
        "/_valueConstraints/values/0/of/1/resolved/includeInactive");

    ObjectNode droppedExclude = boundComposedField();
    snapshot(droppedExclude).remove("exclude");
    assertFinding(ValueConstraintBindingValidator.verifyBindingAgainstSource(
        droppedExclude, composedDefinition(), source(registry()), ""), "bindingSnapshotMismatch", "/_valueConstraints/exclude");

    ObjectNode retargeted = boundComposedField();
    ((ObjectNode) at(snapshot(retargeted), "/exclude/0")).put("version", "1.2.0");
    assertFinding(ValueConstraintBindingValidator.verifyBindingAgainstSource(
        retargeted, composedDefinition(), source(registry()), ""), "bindingSnapshotMismatch", "/_valueConstraints/exclude");
  }

  @Test
  void refusesADraftForeignOrMisversionedDependency() {
    ObjectNode draft = withdrawnDefinition().put("bibo:status", "bibo:draft");
    assertFinding(verifyWith(Map.of(WITHDRAWN_ID + "@1.1.0", draft)), "bindingSourceNotPublished",
        "/_valueConstraints/exclude/0");

    ObjectNode text = ValueConstraintValidatorTest.validTextDefinition();
    text.put("@id", WITHDRAWN_ID).put("pav:version", "1.1.0");
    assertFinding(verifyWith(Map.of(WITHDRAWN_ID + "@1.1.0", text)), "bindingDatatypeMismatch",
        "/_valueConstraints/exclude/0");

    ObjectNode misversioned = withdrawnDefinition().put("pav:version", "1.1.1");
    assertFinding(verifyWith(Map.of(WITHDRAWN_ID + "@1.1.0", misversioned)), "bindingVersionMismatch",
        "/_valueConstraints/exclude/0/version");

    ObjectNode other = withdrawnDefinition().put("@id", CONTROL_ID);
    assertFinding(verifyWith(Map.of(WITHDRAWN_ID + "@1.1.0", other)), "bindingIdentityMismatch",
        "/_valueConstraints/exclude/0/id");
  }

  @Test
  void verifiesReferencesAtEveryDepth() {
    // The approved identifiers themselves exclude the control definition.
    Map<String, ObjectNode> registry = new HashMap<>(registry());
    ObjectNode approved = approvedDefinition();
    rules(approved).putArray("exclude").add(reference(CONTROL_ID, "1.0.0"));
    registry.put(APPROVED_ID + "@2.0.0", approved);
    registry.put(CONTROL_ID + "@1.0.0", controlDefinition());

    ObjectNode field = boundComposedField();
    field.set("_valueConstraints", snapshotOf(composedDefinition(), registry));
    assertEquals(List.of(), ValueConstraintBindingValidator.verifyBindingAgainstSource(
        field, composedDefinition(), source(registry), ""));

    ObjectNode tampered = field.deepCopy();
    resolvedOf(tampered, "/values/0/of/1/resolved/exclude/0").putArray("values")
        .add(classOperand("http://purl.obolibrary.org/obo/CL_0000236", "B cell"));
    assertFinding(ValueConstraintBindingValidator.verifyBindingAgainstSource(
        tampered, composedDefinition(), source(registry), ""), "bindingSnapshotMismatch",
        "/_valueConstraints/values/0/of/1/resolved/exclude/0/resolved/values");

    Map<String, ObjectNode> withoutControl = new HashMap<>(registry);
    withoutControl.remove(CONTROL_ID + "@1.0.0");
    assertFinding(ValueConstraintBindingValidator.verifyBindingAgainstSource(
        field, composedDefinition(), source(withoutControl), ""), "bindingSourceMissing",
        "/_valueConstraints/values/0/of/1/resolved/exclude/0/resolved");
  }

  @Test
  void refusesACycle() {
    // The approved identifiers reference the composed definition that references them.
    Map<String, ObjectNode> registry = new HashMap<>(registry());
    ObjectNode approved = approvedDefinition();
    rules(approved).putArray("exclude").add(reference(COMPOSED_ID, "1.0.0"));
    registry.put(APPROVED_ID + "@2.0.0", approved);

    ObjectNode field = boundComposedField();
    ObjectNode approvedResolved = resolvedOf(field, "/values/0/of/1");
    ObjectNode back = reference(COMPOSED_ID, "1.0.0");
    back.putObject("resolved").putArray("values").add(classOperand("http://purl.obolibrary.org/obo/CL_0000540", "neuron"));
    approvedResolved.putArray("exclude").add(back);

    assertFinding(ValueConstraintBindingValidator.verifyBindingAgainstSource(
        field, composedDefinition(), source(registry), ""), "bindingDependencyCycle",
        "/_valueConstraints/values/0/of/1/resolved/exclude/0");
  }

  @Test
  void refusesAChainDeeperThanTheLimit() {
    Map<String, ObjectNode> registry = new HashMap<>();
    int length = ValueConstraintValidation.MAX_REFERENCE_DEPTH + 3;
    ObjectNode first = null;
    for (int i = 0; i < length; i++) {
      String id = chainId(i);
      ObjectNode definition = ValueConstraintValidatorTest.baseDefinition(id, "Link " + i, "Chain link.", "1.0.0");
      ArrayNode values = definition.putObject("_valueConstraints").put("datatype", "iri").putArray("values");
      if (i + 1 < length)
        values.add(reference(chainId(i + 1), "1.0.0"));
      else
        values.add(classOperand("http://purl.obolibrary.org/obo/CL_0000540", "neuron"));
      registry.put(id + "@1.0.0", definition);
      if (first == null)
        first = definition;
    }
    ObjectNode source = java.util.Objects.requireNonNull(first);
    ObjectNode field = boundComposedField();
    ((ObjectNode) field.get("_valueConstraintRef")).put("id", chainId(0)).put("version", "1.0.0");
    field.set("_valueConstraints", snapshotOf(source, registry));
    assertHasCode(ValueConstraintBindingValidator.verifyBindingAgainstSource(field, source, source(registry), ""),
        "bindingDependencyLimit");
  }

  @Test
  void aPrivateReferenceInAPublicTemplateVerifiesWithItsSourceAndIsRetainedWithout() throws Exception {
    // The resource service resolves the private withdrawn list once, with the binding author's access.
    ObjectNode template = ValueConstraintValidatorTest.templateWithChildren("1.7.0", "cellType", boundComposedField());
    assertValid(validator.validateTemplate(template));
    JsonNode field = template.path("properties").path("cellType");
    assertEquals(List.of(), ValueConstraintBindingValidator.verifyBindingAgainstSource(
        field, composedDefinition(), source(registry()), "/properties/cellType"));

    // A later editor without access to the private list keeps the stored snapshot unchanged.
    ObjectNode edited = template.deepCopy();
    edited.put("schema:description", "Edited by a collaborator without access to the withdrawn list");
    assertEquals(List.of(), ValueConstraintBindingValidator.verifyRetainedBindingsInSchema(template, edited, ""));

    // Altering the copied private rules is refused without any source.
    ObjectNode altered = template.deepCopy();
    ((ArrayNode) at(altered, "/properties/cellType/_valueConstraints/exclude/0/resolved/values")).removeAll()
        .add(classOperand("http://purl.obolibrary.org/obo/CL_0000084", "T cell"));
    assertHasCode(ValueConstraintBindingValidator.verifyRetainedBindingsInSchema(template, altered, ""),
        "bindingSnapshotMismatch");
  }

  // ---- Fixtures ----

  static ObjectNode contractRules() {
    try {
      return (ObjectNode) MAPPER.readTree(CONTRACT_RULES);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static ObjectNode composedDefinition() {
    ObjectNode definition = ValueConstraintValidatorTest.baseDefinition(COMPOSED_ID,
        "Approved epithelial cells and control",
        "Restrict the branch to approved identifiers and remove withdrawals from the entire selection.", "1.0.0");
    definition.set("_valueConstraints", contractRules());
    return definition;
  }

  /** Approved identifiers, admitting inactive ones, so the parent's absent flag differs from the child's. */
  static ObjectNode approvedDefinition() {
    ObjectNode definition = ValueConstraintValidatorTest.baseDefinition(APPROVED_ID, "Approved identifiers",
        "Approved epithelial cell identifiers.", "2.0.0");
    ObjectNode rules = definition.putObject("_valueConstraints").put("datatype", "iri").put("includeInactive", true);
    rules.putArray("values")
        .add(classOperand("http://purl.obolibrary.org/obo/CL_0000066", "epithelial cell"))
        .add(classOperand("http://purl.obolibrary.org/obo/CL_0000236", "B cell"))
        .add(classOperand("http://purl.obolibrary.org/obo/CL_0000084", "T cell"));
    return definition;
  }

  static ObjectNode withdrawnDefinition() {
    ObjectNode definition = ValueConstraintValidatorTest.baseDefinition(WITHDRAWN_ID, "Withdrawn identifiers",
        "Identifiers withdrawn from use.", "1.1.0");
    definition.putObject("_valueConstraints").put("datatype", "iri").putArray("values")
        .add(classOperand("http://purl.obolibrary.org/obo/CL_0000236", "B cell"));
    return definition;
  }

  static ObjectNode controlDefinition() {
    ObjectNode definition = ValueConstraintValidatorTest.baseDefinition(CONTROL_ID, "Control identifiers",
        "Identifiers reserved for controls.", "1.0.0");
    definition.putObject("_valueConstraints").put("datatype", "iri").putArray("values")
        .add(classOperand("http://purl.obolibrary.org/obo/CL_0000084", "T cell"));
    return definition;
  }

  static Map<String, ObjectNode> registry() {
    return Map.of(APPROVED_ID + "@2.0.0", approvedDefinition(), WITHDRAWN_ID + "@1.1.0", withdrawnDefinition());
  }

  static ValueConstraintBindingValidator.DefinitionSource source(Map<String, ObjectNode> registry) {
    return (id, version) -> registry.get(id + "@" + version);
  }

  /** The bound field a projection of the composed definition writes, with every reference resolved. */
  static ObjectNode boundComposedField() {
    ObjectNode field = ValueConstraintValidatorTest.boundBranchField();
    ((ObjectNode) field.get("_valueConstraintRef")).put("id", COMPOSED_ID).put("version", "1.0.0");
    field.set("_valueConstraints", snapshotOf(composedDefinition(), registry()));
    return field;
  }

  /**
   * A bound field's composed {@code _valueConstraints} for {@code definition}: the empty grouped arrays, values,
   * exclude when the definition excludes anything, and includeInactive when it is true.
   */
  static ObjectNode snapshotOf(ObjectNode definition, Map<String, ObjectNode> registry) {
    ObjectNode snapshot = MAPPER.createObjectNode().put("requiredValue", false);
    for (String group : List.of("ontologies", "valueSets", "classes", "branches"))
      snapshot.putArray(group);
    snapshot.setAll(composedRules(definition, registry));
    if (definition.path("_valueConstraints").path("includeInactive").asBoolean(false))
      snapshot.put("includeInactive", true);
    return snapshot;
  }

  static ObjectNode resolvedRules(ObjectNode definition) {
    return resolvedRules(definition, Map.of());
  }

  /** A definition's rules as a reference in a snapshot holds them: includeInactive, always, then its operands. */
  static ObjectNode resolvedRules(ObjectNode definition, Map<String, ObjectNode> registry) {
    ObjectNode resolved = MAPPER.createObjectNode()
        .put("includeInactive", definition.path("_valueConstraints").path("includeInactive").asBoolean(false));
    resolved.setAll(composedRules(definition, registry));
    return resolved;
  }

  /** A definition's values and exclude, each reference carrying its target's resolved rules. */
  private static ObjectNode composedRules(ObjectNode definition, Map<String, ObjectNode> registry) {
    JsonNode rules = definition.path("_valueConstraints");
    ObjectNode composed = MAPPER.createObjectNode();
    for (String key : List.of("values", "exclude")) {
      if (rules.has(key)) {
        ArrayNode operands = composed.putArray(key);
        for (JsonNode operand : rules.get(key))
          operands.add(resolveOperand(operand, registry));
      }
    }
    return composed;
  }

  private static JsonNode resolveOperand(JsonNode operand, Map<String, ObjectNode> registry) {
    ObjectNode copy = operand.deepCopy();
    String type = operand.path("type").asText();
    if (type.equals("intersection")) {
      ArrayNode of = copy.putArray("of");
      for (JsonNode atomic : operand.path("of"))
        of.add(resolveOperand(atomic, registry));
    } else if (type.equals("reference")) {
      ObjectNode target = registry.get(operand.path("id").asText() + "@" + operand.path("version").asText());
      if (target != null)
        copy.set("resolved", resolvedRules(target, registry));
    }
    return copy;
  }

  static ObjectNode classOperand(String iri, String label) {
    return MAPPER.createObjectNode().put("type", "class").put("sourceAcronym", "CL").put("termIri", iri)
        .put("termType", "class").put("termLabel", label);
  }

  static ObjectNode ontologyOperand() {
    return MAPPER.createObjectNode().put("type", "ontology").put("sourceAcronym", "CL")
        .put("sourceName", "Cell Ontology").put("sourceUri", "https://data.bioontology.org/ontologies/CL");
  }

  static ObjectNode reference(String id, String version) {
    return MAPPER.createObjectNode().put("type", "reference").put("id", id).put("version", version);
  }

  private static String chainId(int i) {
    return String.format("https://repo.metadatacenter.org/value-constraints/20000000-0000-4000-8000-%012d", i);
  }

  private List<ValidationFinding> verifyWith(Map<String, ObjectNode> overrides) {
    Map<String, ObjectNode> registry = new HashMap<>(registry());
    registry.putAll(overrides);
    return ValueConstraintBindingValidator.verifyBindingAgainstSource(boundComposedField(), composedDefinition(),
        source(registry), "");
  }

  private static ObjectNode rules(ObjectNode definition) {
    return (ObjectNode) definition.get("_valueConstraints");
  }

  private static ObjectNode snapshot(ObjectNode field) {
    return (ObjectNode) field.get("_valueConstraints");
  }

  private static ArrayNode of(ObjectNode definition, int index) {
    return (ArrayNode) rules(definition).path("values").get(index).get("of");
  }

  private static ObjectNode excludeOperand(ObjectNode definition, int index) {
    return (ObjectNode) rules(definition).path("exclude").get(index);
  }

  private static JsonNode at(JsonNode node, String pointer) {
    JsonNode found = node.at(pointer);
    assertFalse(found.isMissingNode(), pointer);
    return found;
  }

  private static ObjectNode resolvedOf(ObjectNode field, String operandPointer) {
    return (ObjectNode) at(snapshot(field), operandPointer + "/resolved");
  }

  private static void assertValid(ValidationReport report) {
    assertEquals("true", report.getValidationStatus(), () -> report.getErrors().toString());
    assertTrue(report.canSave());
  }

  private static void assertInvalid(ValidationReport report) {
    assertEquals("false", report.getValidationStatus());
    assertFalse(report.canSave());
  }

  private static void assertFinding(ValidationReport report, String code, String path) {
    assertInvalid(report);
    assertFinding(report.getFindings(), code, path);
  }

  private static void assertFinding(java.util.Collection<ValidationFinding> findings, String code, String path) {
    assertTrue(findings.stream().anyMatch(f -> f.code().equals(code) && f.path().equals(path)),
        () -> "Expected " + code + " at " + path + " in " + describe(findings));
  }

  private static void assertHasCode(List<ValidationFinding> findings, String code) {
    assertTrue(findings.stream().anyMatch(f -> f.code().equals(code)),
        () -> "Expected " + code + " in " + describe(findings));
  }

  private static Set<String> paths(List<ValidationFinding> findings, String code) {
    return findings.stream().filter(f -> f.code().equals(code)).map(ValidationFinding::path)
        .collect(Collectors.toSet());
  }

  private static String describe(java.util.Collection<ValidationFinding> findings) {
    return findings.stream().map(f -> f.code() + "@" + f.path())
        .collect(Collectors.joining(", "));
  }
}
