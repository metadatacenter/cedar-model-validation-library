package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.metadatacenter.model.validation.ValueConstraintBindingValidator.verifyBindingAgainstSource;
import static org.metadatacenter.model.validation.ValueConstraintBindingValidator.verifyRetainedBindings;
import static org.metadatacenter.model.validation.ValueConstraintBindingValidator.verifyRetainedBindingsInSchema;

/**
 * The decisions binding verification reaches, each asserted as the complete list of findings with its paths.
 * A check that only looks for one code among the findings passes when a guard is removed and a later check
 * happens to report something else, or nothing.
 */
class ValueConstraintBindingDecisionTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String FIELD_TYPE = "https://schema.metadatacenter.org/core/TemplateField";
  private static final String REF = "/field/_valueConstraintRef";
  private static final String RULES = "/field/_valueConstraints";
  private static final String SHARED_FIELD_ID =
      "https://repo.metadatacenter.org/template-fields/30000000-0000-4000-8000-000000000077";

  // ---- The source a binding is verified against ----

  @Test
  void aSourceOfAnotherArtifactTypeIsRefusedWhateverElseMatches() {
    ObjectNode field = ValueConstraintValidatorTest.boundTextField();
    assertFindings(verifyBindingAgainstSource(field, ValueConstraintValidatorTest.validTextDefinition(), "/field"));

    for (String type : List.of(FIELD_TYPE, "https://schema.metadatacenter.org/core/Template", "")) {
      ObjectNode source = ValueConstraintValidatorTest.validTextDefinition().put("@type", type);
      assertFindings(verifyBindingAgainstSource(field, source, "/field"), "bindingIdentityMismatch@" + REF + "/id");
    }
    ObjectNode untyped = ValueConstraintValidatorTest.validTextDefinition();
    untyped.remove("@type");
    assertFindings(verifyBindingAgainstSource(field, untyped, "/field"), "bindingIdentityMismatch@" + REF + "/id");

    // Nothing else about a foreign artifact is examined, so its status and version add no finding.
    ObjectNode foreignDraft = ValueConstraintValidatorTest.validTextDefinition().put("@type", FIELD_TYPE)
        .put("bibo:status", "bibo:draft").put("pav:version", "9.9.9");
    List<ValidationFinding> findings = verifyBindingAgainstSource(field, foreignDraft, "/field");
    assertFindings(findings, "bindingIdentityMismatch@" + REF + "/id");
    assertEquals("Referenced artifact is not a ValueConstraint definition.", findings.get(0).message());
  }

  @Test
  void aMalformedFieldReferenceOrSourceIsReportedWhereItIs() {
    ObjectNode source = ValueConstraintValidatorTest.validTextDefinition();
    for (JsonNode notAField : new JsonNode[]{null, TextNode.valueOf("field"), MAPPER.createArrayNode()}) {
      List<ValidationFinding> findings = verifyBindingAgainstSource(notAField, source, "/field");
      assertFindings(findings, "valueConstraintBinding@/field");
      assertEquals("Bound field must be a JSON object.", findings.get(0).message());
    }

    ObjectNode unbound = ValueConstraintValidatorTest.inlineTextField();
    ObjectNode nullReference = ValueConstraintValidatorTest.boundTextField();
    nullReference.putNull("_valueConstraintRef");
    ObjectNode scalarReference = ValueConstraintValidatorTest.boundTextField();
    scalarReference.put("_valueConstraintRef", source.path("@id").asText());
    for (ObjectNode field : List.of(unbound, nullReference, scalarReference)) {
      List<ValidationFinding> findings = verifyBindingAgainstSource(field, source, "/field");
      assertFindings(findings, "valueConstraintBinding@" + REF);
      assertEquals("Field does not declare _valueConstraintRef.", findings.get(0).message());
    }

    ObjectNode bound = ValueConstraintValidatorTest.boundTextField();
    for (JsonNode notASource : new JsonNode[]{null, TextNode.valueOf(source.path("@id").asText()),
        MAPPER.createArrayNode().add(source)}) {
      assertFindings(verifyBindingAgainstSource(bound, notASource, "/field"), "bindingSourceMissing@" + REF);
    }
  }

  @Test
  @SuppressWarnings("NullAway") // A caller that passes no path locates findings from the document root.
  void anAbsentPathLocatesFindingsFromTheDocumentRoot() {
    ObjectNode detached = ValueConstraintValidatorTest.boundTextField();
    detached.remove("_valueConstraintRef");
    assertFindings(verifyBindingAgainstSource(detached, ValueConstraintValidatorTest.validTextDefinition(), null),
        "valueConstraintBinding@/_valueConstraintRef");
    assertFindings(verifyRetainedBindings(ValueConstraintValidatorTest.boundTextField(), detached, null),
        "bindingDetached@/_valueConstraintRef");

    ObjectNode before = ValueConstraintValidatorTest.templateWithChildren("1.7.0", "specimenId",
        ValueConstraintValidatorTest.boundTextField());
    ObjectNode after = ValueConstraintValidatorTest.templateWithChildren("1.7.0", "specimenId", detached);
    assertFindings(verifyRetainedBindingsInSchema(before, after, null),
        "bindingDetached@/properties/specimenId/_valueConstraintRef");
  }

  // ---- The kind of field a definition suits ----

  @Test
  void aNumericSnapshotOnATextWidgetIsRefused() {
    ObjectNode field = ValueConstraintValidatorTest.boundNumericField();
    ((ObjectNode) field.path("_ui")).put("inputType", "textfield");
    assertFindings(verifyBindingAgainstSource(field, ValueConstraintValidatorTest.validNumericDefinition(), "/field"),
        "bindingDatatypeMismatch@" + REF);
  }

  @Test
  void aCodedSnapshotOnALiteralWidgetIsRefused() {
    ObjectNode field = ValueConstraintValidatorTest.boundBranchField();
    ObjectNode properties = (ObjectNode) field.path("properties");
    properties.remove("@id");
    properties.putObject("@value").put("type", "string");
    assertFindings(verifyBindingAgainstSource(field, ValueConstraintValidatorTest.validBranchDefinition(), "/field"),
        "bindingDatatypeMismatch@" + REF);
  }

  @Test
  void eachDatatypeFamilyBindsOnlyItsOwnKindOfField() {
    Map<String, ObjectNode> definitions = definitionsByFamily();
    Map<String, ObjectNode> fields = fieldsByFamily();
    assertEquals(definitions.keySet(), fields.keySet());

    for (Map.Entry<String, ObjectNode> definition : definitions.entrySet()) {
      for (Map.Entry<String, ObjectNode> field : fields.entrySet()) {
        String pair = definition.getKey() + " definition on a " + field.getKey() + " field";
        ObjectNode candidate = boundTo(field.getValue().deepCopy(), definition.getValue());
        List<ValidationFinding> findings = verifyBindingAgainstSource(candidate, definition.getValue(), "/field");
        if (definition.getKey().equals(field.getKey())) {
          assertEquals(List.of(), describe(findings), pair);
        } else {
          // The mismatch is the only finding: a field of another kind is never compared rule by rule.
          assertEquals(List.of("bindingDatatypeMismatch@" + REF), describe(findings), pair);
        }
      }
    }
  }

  @Test
  void aFieldOfTheRightWidgetStillNeedsTheRightValueShape() {
    Map<String, ObjectNode> definitions = definitionsByFamily();
    Map<String, ObjectNode> fields = fieldsByFamily();
    for (String family : definitions.keySet()) {
      ObjectNode definition = definitions.get(family);
      boolean coded = family.equals("coded");

      ObjectNode swapped = fields.get(family).deepCopy();
      ObjectNode swappedProperties = (ObjectNode) swapped.path("properties");
      swappedProperties.remove(coded ? "@id" : "@value");
      swappedProperties.putObject(coded ? "@value" : "@id").put("type", "string");
      assertEquals(List.of("bindingDatatypeMismatch@" + REF),
          describe(verifyBindingAgainstSource(swapped, definition, "/field")), family + " with the other value shape");

      ObjectNode both = fields.get(family).deepCopy();
      ((ObjectNode) both.path("properties")).putObject(coded ? "@value" : "@id").put("type", "string");
      assertEquals(List.of("bindingDatatypeMismatch@" + REF),
          describe(verifyBindingAgainstSource(both, definition, "/field")), family + " with both value shapes");

      ObjectNode neither = fields.get(family).deepCopy();
      ((ObjectNode) neither.path("properties")).remove(coded ? "@id" : "@value");
      assertEquals(List.of("bindingDatatypeMismatch@" + REF),
          describe(verifyBindingAgainstSource(neither, definition, "/field")), family + " with no value shape");
    }
  }

  @Test
  void aSourceOfAnUnknownDatatypeSuitsNoField() {
    for (ObjectNode field : fieldsByFamily().values()) {
      for (String datatype : List.of("xsd:gYear", "xsd:anyURI", "string", "")) {
        ObjectNode definition = ValueConstraintValidatorTest.validTextDefinition();
        definition.putObject("_valueConstraints").put("datatype", datatype);
        List<ValidationFinding> findings =
            verifyBindingAgainstSource(boundTo(field.deepCopy(), definition), definition, "/field");
        assertFindings(findings, "bindingDatatypeMismatch@" + REF);
        assertEquals("Field kind is incompatible with value-constraint datatype '" + datatype + "'.",
            findings.get(0).message());
      }
      ObjectNode noRules = ValueConstraintValidatorTest.validTextDefinition();
      noRules.remove("_valueConstraints");
      assertFindings(verifyBindingAgainstSource(boundTo(field.deepCopy(), noRules), noRules, "/field"),
          "bindingDatatypeMismatch@" + REF);
    }
  }

  // ---- The snapshot a bound field holds ----

  @Test
  void aBoundFieldWithoutASnapshotIsMissingEveryRuleOfItsSource() {
    ObjectNode field = ValueConstraintValidatorTest.boundTextField();
    field.remove("_valueConstraints");
    List<ValidationFinding> findings =
        verifyBindingAgainstSource(field, ValueConstraintValidatorTest.validTextDefinition(), "/field");
    assertFindings(findings, "bindingSnapshotMismatch@" + RULES + "/minLength",
        "bindingSnapshotMismatch@" + RULES + "/maxLength", "bindingSnapshotMismatch@" + RULES + "/regex");
    assertEquals("Bound field snapshot is missing required rule key 'minLength'.", findings.get(0).message());

    // An update that keeps the reference and drops the snapshot loses the same rules.
    assertFindings(verifyRetainedBindings(ValueConstraintValidatorTest.boundTextField(), field, "/field"),
        "bindingSnapshotMismatch@" + RULES + "/minLength", "bindingSnapshotMismatch@" + RULES + "/maxLength",
        "bindingSnapshotMismatch@" + RULES + "/regex");

    ObjectNode scalarSnapshot = ValueConstraintValidatorTest.boundTextField().put("_valueConstraints", "none");
    assertEquals(3, verifyBindingAgainstSource(scalarSnapshot, ValueConstraintValidatorTest.validTextDefinition(),
        "/field").size());
  }

  @Test
  void numbersAgreeByValueAtEveryDepthAndNeverWithText() {
    ObjectNode numericDefinition = ValueConstraintValidatorTest.validNumericDefinition();
    ObjectNode respelled = ValueConstraintValidatorTest.boundNumericField();
    ObjectNode rules = (ObjectNode) respelled.get("_valueConstraints");
    rules.put("minValue", 0.0).put("maxValue", new BigDecimal("100.00")).put("decimalPlace", 1L);
    assertFindings(verifyBindingAgainstSource(respelled, numericDefinition, "/field"));

    rules.put("maxValue", 100.5);
    assertFindings(verifyBindingAgainstSource(respelled, numericDefinition, "/field"),
        "bindingSnapshotMismatch@" + RULES + "/maxValue");
    rules.put("maxValue", "100");
    assertFindings(verifyBindingAgainstSource(respelled, numericDefinition, "/field"),
        "bindingSnapshotMismatch@" + RULES + "/maxValue");

    // A number inside an entry of a grouped array is compared the same way.
    ObjectNode branchDefinition = ValueConstraintValidatorTest.validBranchDefinition();
    ObjectNode branchField = ValueConstraintValidatorTest.boundBranchField();
    ObjectNode branch = (ObjectNode) branchField.at("/_valueConstraints/branches/0");
    branch.put("maxDepth", 0.0);
    assertFindings(verifyBindingAgainstSource(branchField, branchDefinition, "/field"));
    branch.put("maxDepth", 1);
    assertFindings(verifyBindingAgainstSource(branchField, branchDefinition, "/field"),
        "bindingSnapshotMismatch@" + RULES + "/branches");
    branch.put("maxDepth", "0");
    assertFindings(verifyBindingAgainstSource(branchField, branchDefinition, "/field"),
        "bindingSnapshotMismatch@" + RULES + "/branches");
  }

  @Test
  void everyPropertyAFlatCodedEntryStatesIsPartOfItsProjection() {
    ObjectNode definition = ValueConstraintValidatorTest.validBranchDefinition();
    ArrayNode values = (ArrayNode) definition.at("/_valueConstraints/values");
    ObjectNode sourceBranch = (ObjectNode) values.get(0);
    sourceBranch.put("operator", "descendant-of").put("sourceIri", "http://purl.obolibrary.org/obo/cl.owl");
    sourceBranch.putObject("links").put("ontology", "https://data.bioontology.org/ontologies/CL");
    ObjectNode sourceClass = values.addObject().put("type", "class").put("sourceAcronym", "CL")
        .put("termIri", "http://purl.obolibrary.org/obo/CL_0000540").put("termType", "class")
        .put("termLabel", "neuron").put("termDisplayLabel", "Nerve cell")
        .put("sourceIri", "http://purl.obolibrary.org/obo/cl.owl").put("sourceSystem", "bioportal");
    sourceClass.putObject("links").put("self", "https://data.bioontology.org/ontologies/CL/classes/CL_0000540");
    sourceClass.set("version", sourceBranch.get("version").deepCopy());
    ObjectNode sourceOntology = values.addObject().put("type", "ontology")
        .put("sourceUri", "https://data.bioontology.org/ontologies/DOID").put("sourceAcronym", "DOID")
        .put("sourceName", "Human Disease Ontology").put("termCount", 11000)
        .put("sourceIri", "http://purl.obolibrary.org/obo/doid.owl").put("sourceSystem", "bioportal");
    sourceOntology.putArray("exclusions").add("http://purl.obolibrary.org/obo/DOID_4");
    sourceOntology.putObject("links").put("self", "https://data.bioontology.org/ontologies/DOID");
    sourceOntology.putObject("version").put("id", "b".repeat(64)).put("effectiveDate", "2026-08-01");

    ObjectNode field = ValueConstraintValidatorTest.boundBranchField();
    ObjectNode snapshot = (ObjectNode) field.get("_valueConstraints");
    ObjectNode branch = (ObjectNode) snapshot.at("/branches/0");
    branch.put("operator", "descendant-of").put("iri", "http://purl.obolibrary.org/obo/cl.owl");
    branch.set("links", sourceBranch.get("links").deepCopy());
    ObjectNode cls = ((ArrayNode) snapshot.get("classes")).addObject()
        .put("uri", "http://purl.obolibrary.org/obo/CL_0000540").put("prefLabel", "neuron")
        .put("label", "Nerve cell").put("type", "OntologyClass").put("source", "CL")
        .put("iri", "http://purl.obolibrary.org/obo/cl.owl").put("sourceSystem", "bioportal");
    cls.set("links", sourceClass.get("links").deepCopy());
    cls.set("version", sourceClass.get("version").deepCopy());
    ObjectNode ontology = ((ArrayNode) snapshot.get("ontologies")).addObject()
        .put("uri", "https://data.bioontology.org/ontologies/DOID").put("acronym", "DOID")
        .put("name", "Human Disease Ontology").put("numTerms", 11000)
        .put("iri", "http://purl.obolibrary.org/obo/doid.owl").put("sourceSystem", "bioportal");
    ontology.set("exclusions", sourceOntology.get("exclusions").deepCopy());
    ontology.set("links", sourceOntology.get("links").deepCopy());
    ontology.set("version", sourceOntology.get("version").deepCopy());

    assertFindings(verifyBindingAgainstSource(field, definition, "/field"));

    // A snapshot that drops or alters any one of them no longer states the source's rules.
    Map<String, List<String>> projected = new LinkedHashMap<>();
    projected.put("branches", List.of("uri", "source", "acronym", "name", "maxDepth", "operator", "iri",
        "sourceSystem", "links", "version"));
    projected.put("classes", List.of("uri", "prefLabel", "label", "type", "source", "iri", "sourceSystem", "links",
        "version"));
    projected.put("ontologies", List.of("uri", "acronym", "name", "numTerms", "iri", "sourceSystem", "exclusions",
        "links", "version"));
    for (Map.Entry<String, List<String>> group : projected.entrySet()) {
      ObjectNode entry = (ObjectNode) snapshot.at("/" + group.getKey() + "/0");
      assertEquals(group.getValue().size(), entry.size(), group.getKey() + " states only projected properties");
      for (String key : group.getValue()) {
        JsonNode stated = entry.get(key);
        assertTrue(stated != null, group.getKey() + "/" + key);
        entry.remove(key);
        assertEquals(List.of("bindingSnapshotMismatch@" + RULES + "/" + group.getKey()),
            describe(verifyBindingAgainstSource(field, definition, "/field")), group.getKey() + " without " + key);
        entry.put(key, "altered");
        assertEquals(List.of("bindingSnapshotMismatch@" + RULES + "/" + group.getKey()),
            describe(verifyBindingAgainstSource(field, definition, "/field")), group.getKey() + " with another " + key);
        entry.set(key, stated);
      }
    }
    assertFindings(verifyBindingAgainstSource(field, definition, "/field"));
  }

  @Test
  void anIntersectionAloneMakesADefinitionComposed() {
    ObjectNode definition = ValueConstraintValidatorTest.baseDefinition(CompositionValidationTest.COMPOSED_ID,
        "Epithelial neurons", "Terms that are both epithelial cells and neurons.", "1.0.0");
    ObjectNode intersection = definition.putObject("_valueConstraints").put("datatype", "iri")
        .putArray("values").addObject().put("type", "intersection");
    intersection.putArray("of")
        .add(CompositionValidationTest.classOperand("http://purl.obolibrary.org/obo/CL_0000066", "epithelial cell"))
        .add(CompositionValidationTest.classOperand("http://purl.obolibrary.org/obo/CL_0000540", "neuron"));

    ObjectNode field = CompositionValidationTest.boundComposedField();
    field.set("_valueConstraints", CompositionValidationTest.snapshotOf(definition, Map.of()));
    assertFindings(verifyBindingAgainstSource(field, definition, "/field"));

    // The same two classes in a union admit more terms than the intersection.
    ObjectNode union = field.deepCopy();
    ObjectNode rules = (ObjectNode) union.get("_valueConstraints");
    rules.set("values", rules.at("/values/0/of").deepCopy());
    assertFindings(verifyBindingAgainstSource(union, definition, "/field"),
        "bindingSnapshotMismatch@" + RULES + "/values");
  }

  @Test
  void aFieldLocalDefaultOutsideTheRulesIsNotADisagreementWithTheSource() throws Exception {
    ObjectNode field = ValueConstraintValidatorTest.boundTextField();
    ((ObjectNode) field.get("_valueConstraints")).put("defaultValue", "x");
    assertFindings(verifyBindingAgainstSource(field, ValueConstraintValidatorTest.validTextDefinition(), "/field"));

    // Structural validation of the field reports the default.
    assertTrue(new CedarValidator().validateTemplateField(field).getFindings().stream()
        .anyMatch(finding -> finding.code().equals("minLength")));
  }

  // ---- Retained bindings on one field ----

  @Test
  void onlyTwoFieldObjectsAreComparedForRetention() {
    ObjectNode bound = ValueConstraintValidatorTest.boundTextField();
    ObjectNode detached = bound.deepCopy();
    detached.remove("_valueConstraintRef");
    assertFindings(verifyRetainedBindings(bound, detached, "/field"), "bindingDetached@" + REF);

    assertFindings(verifyRetainedBindings(null, detached, "/field"));
    assertFindings(verifyRetainedBindings(bound, null, "/field"));
    assertFindings(verifyRetainedBindings(TextNode.valueOf("field"), detached, "/field"));
    assertFindings(verifyRetainedBindings(bound, TextNode.valueOf("field"), "/field"));
    assertFindings(verifyRetainedBindings(bound, MAPPER.createArrayNode().add(detached), "/field"));
  }

  @Test
  void aNullReferenceIsNoBindingBeforeAndADetachedOneAfter() {
    ObjectNode bound = ValueConstraintValidatorTest.boundTextField();
    ObjectNode inline = ValueConstraintValidatorTest.inlineTextField();
    ObjectNode nulled = bound.deepCopy();
    nulled.putNull("_valueConstraintRef");

    // A field that had no binding may gain one, change its rules or stay unbound.
    assertFindings(verifyRetainedBindings(nulled, inline, "/field"));
    assertFindings(verifyRetainedBindings(nulled, bound, "/field"));
    assertFindings(verifyRetainedBindings(inline, bound, "/field"));
    ObjectNode edited = inline.deepCopy();
    ((ObjectNode) edited.get("_valueConstraints")).put("minLength", 1);
    assertFindings(verifyRetainedBindings(inline, edited, "/field"));

    // Replacing the reference with null removes it as much as deleting the key does.
    assertFindings(verifyRetainedBindings(bound, nulled, "/field"), "bindingDetached@" + REF);
  }

  @Test
  void aRepeatedFieldIsLocatedUnderItems() {
    ObjectNode bound = ValueConstraintValidatorTest.boundTextField();
    ObjectNode before = MAPPER.createObjectNode().put("type", "array");
    before.set("items", bound);

    ObjectNode detached = bound.deepCopy();
    detached.remove("_valueConstraintRef");
    ObjectNode after = MAPPER.createObjectNode().put("type", "array");
    after.set("items", detached);
    assertFindings(verifyRetainedBindings(before, after, "/field"), "bindingDetached@/field/items/_valueConstraintRef");

    ObjectNode altered = bound.deepCopy();
    ((ObjectNode) altered.get("_valueConstraints")).put("maxLength", 64);
    after.set("items", altered);
    assertFindings(verifyRetainedBindings(before, after, "/field"),
        "bindingSnapshotMismatch@/field/items/_valueConstraints/maxLength");

    // A field that stops repeating is located where it now is.
    assertFindings(verifyRetainedBindings(before, detached, "/field"), "bindingDetached@" + REF);
  }

  @Test
  void anExplicitFalseAgreesWithAnAbsentFlagInEveryResolvedBlock() {
    Map<String, ObjectNode> registry = new HashMap<>(CompositionValidationTest.registry());
    ObjectNode approved = CompositionValidationTest.approvedDefinition();
    ((ObjectNode) approved.get("_valueConstraints")).remove("includeInactive");
    ((ObjectNode) approved.get("_valueConstraints")).putArray("exclude")
        .add(CompositionValidationTest.reference(CompositionValidationTest.CONTROL_ID, "1.0.0"));
    registry.put(CompositionValidationTest.APPROVED_ID + "@2.0.0", approved);
    registry.put(CompositionValidationTest.CONTROL_ID + "@1.0.0", CompositionValidationTest.controlDefinition());
    ObjectNode stored = CompositionValidationTest.boundComposedField();
    stored.set("_valueConstraints",
        CompositionValidationTest.snapshotOf(CompositionValidationTest.composedDefinition(), registry));

    // The flag of a reference among the values, of one inside an intersection, and of one nested in another.
    List<String> resolvedBlocks = List.of("/_valueConstraints/exclude/0/resolved",
        "/_valueConstraints/values/0/of/1/resolved", "/_valueConstraints/values/0/of/1/resolved/exclude/0/resolved");
    for (String pointer : resolvedBlocks) {
      assertFalse(stored.at(pointer + "/includeInactive").booleanValue(), pointer);
      assertTrue(stored.at(pointer + "/includeInactive").isBoolean(), pointer);

      ObjectNode omitted = stored.deepCopy();
      ((ObjectNode) omitted.at(pointer)).remove("includeInactive");
      assertEquals(List.of(), describe(verifyRetainedBindings(stored, omitted, "/field")), pointer);
      assertEquals(List.of(), describe(verifyRetainedBindings(omitted, stored, "/field")), pointer);

      ObjectNode widened = stored.deepCopy();
      ((ObjectNode) widened.at(pointer)).put("includeInactive", true);
      String operands = pointer.startsWith("/_valueConstraints/exclude") ? "/exclude" : "/values";
      assertEquals(List.of("bindingSnapshotMismatch@" + RULES + operands),
          describe(verifyRetainedBindings(stored, widened, "/field")), pointer);
    }
  }

  // ---- Retained bindings across a schema ----

  @Test
  void retentionIgnoresEmptyGroupedArraysAlongsideExclusionsButKeepsTheExclusions() {
    ObjectNode stored = CompositionValidationTest.boundComposedField();
    ((ObjectNode) stored.get("_valueConstraints")).remove(List.of("values", "classes"));
    assertTrue(stored.at("/_valueConstraints/exclude/0").isObject());
    ObjectNode submitted = stored.deepCopy();
    ObjectNode rules = (ObjectNode) submitted.get("_valueConstraints");
    rules.putArray("classes");
    assertFindings(verifyRetainedBindings(stored, submitted, "/field"));
    rules.putArray("exclude");
    assertFindings(verifyRetainedBindings(stored, submitted, "/field"), "bindingSnapshotMismatch@" + RULES + "/exclude");
  }

  @Test
  void strippingResolvedBlocksDoesNotRewriteMalformedOperandMaps() {
    ObjectNode rules = (ObjectNode) CompositionValidationTest.boundComposedField().get("_valueConstraints");
    rules.putObject("values").putObject("unexpected").putObject("resolved").put("includeInactive", true);
    rules.remove("exclude");
    ObjectNode original = rules.deepCopy();
    assertEquals(original, ValueConstraintBindingValidator.stripResolved(rules));
  }

  @Test
  void aFieldStrippedOfItsReferenceAndItsRulesIsStillADetachedField() {
    ObjectNode bound = ValueConstraintValidatorTest.boundTextField();
    ObjectNode stripped = bound.deepCopy();
    stripped.remove("_valueConstraintRef");
    stripped.remove("_valueConstraints");
    ObjectNode before = ValueConstraintValidatorTest.templateWithChildren("1.7.0", "specimenId", bound);
    ObjectNode after = ValueConstraintValidatorTest.templateWithChildren("1.7.0", "specimenId", stripped);
    assertFindings(verifyRetainedBindingsInSchema(before, after, ""),
        "bindingDetached@/properties/specimenId/_valueConstraintRef");

    // The same field moved to another key is found by its identifier.
    ObjectNode moved = ValueConstraintValidatorTest.templateWithChildren("1.7.0", "renamed", stripped);
    assertFindings(verifyRetainedBindingsInSchema(before, moved, ""),
        "bindingDetached@/properties/renamed/_valueConstraintRef");

    assertFindings(verifyRetainedBindingsInSchema(null, after, ""));
    assertFindings(verifyRetainedBindingsInSchema(before, null, ""));
    assertFindings(verifyRetainedBindingsInSchema(before, TextNode.valueOf("template"), ""));
  }

  @Test
  void aRenamedFieldIsAmbiguousOnlyWhenOneOfItsPriorUsesWasBound() {
    ObjectNode bound = ValueConstraintValidatorTest.boundTextField().put("@id", SHARED_FIELD_ID);
    ObjectNode inline = ValueConstraintValidatorTest.inlineTextField().put("@id", SHARED_FIELD_ID);
    ObjectNode renamed = ValueConstraintValidatorTest.templateWithChildren("1.6.0", "renamed", inline.deepCopy());

    // Two unbound uses of one field have no binding to lose, so a rename needs no disambiguation.
    assertFindings(verifyRetainedBindingsInSchema(twoUses(inline, inline), renamed, ""));

    // With either use bound, the renamed field may be the one that lost its binding.
    for (ObjectNode before : List.of(twoUses(inline, bound), twoUses(bound, inline), twoUses(bound, bound))) {
      List<ValidationFinding> findings = verifyRetainedBindingsInSchema(before, renamed, "");
      assertFindings(findings, "bindingAmbiguous@/properties/renamed");
      assertEquals("Multiple prior fields share this identifier. Cannot verify the retained binding after renaming.",
          findings.get(0).message());
    }

    // One prior use is unambiguous: its binding must survive the rename.
    ObjectNode single = ValueConstraintValidatorTest.templateWithChildren("1.7.0", "first", bound.deepCopy());
    assertFindings(verifyRetainedBindingsInSchema(single, renamed, ""),
        "bindingDetached@/properties/renamed/_valueConstraintRef");
    ObjectNode kept = ValueConstraintValidatorTest.templateWithChildren("1.7.0", "renamed", bound.deepCopy());
    assertFindings(verifyRetainedBindingsInSchema(single, kept, ""));
  }

  // ---- Fixtures ----

  private static ObjectNode twoUses(ObjectNode first, ObjectNode second) {
    ObjectNode template = ValueConstraintValidatorTest.templateWithChildren("1.7.0", "first", first.deepCopy());
    ValueConstraintValidatorTest.addChildToContainer(template, "second", second.deepCopy());
    return template;
  }

  /** One published definition for each family of datatype a field can bind. */
  private static Map<String, ObjectNode> definitionsByFamily() {
    Map<String, ObjectNode> definitions = new LinkedHashMap<>();
    definitions.put("text", ValueConstraintValidatorTest.validTextDefinition());
    definitions.put("numeric", ValueConstraintValidatorTest.validNumericDefinition());
    definitions.put("boolean", datatypeOnly("xsd:boolean"));
    definitions.put("duration", datatypeOnly("xsd:duration"));
    definitions.put("temporal", datatypeOnly("xsd:date"));
    definitions.put("coded", ValueConstraintValidatorTest.validBranchDefinition());
    return definitions;
  }

  /** The bound field of each family, holding the snapshot of that family's definition. */
  private static Map<String, ObjectNode> fieldsByFamily() {
    Map<String, ObjectNode> fields = new LinkedHashMap<>();
    fields.put("text", ValueConstraintValidatorTest.boundTextField());
    fields.put("numeric", ValueConstraintValidatorTest.boundNumericField());
    fields.put("boolean", literalField("boolean", "booleanType", "xsd:boolean", null));
    fields.put("duration", literalField("duration", "durationType", "xsd:duration", null));
    fields.put("temporal", literalField("temporal", "temporalType", "xsd:date", "day"));
    fields.put("coded", ValueConstraintValidatorTest.boundBranchField());
    return fields;
  }

  private static ObjectNode datatypeOnly(String datatype) {
    ObjectNode definition = ValueConstraintValidatorTest.validTextDefinition();
    definition.putObject("_valueConstraints").put("datatype", datatype);
    return definition;
  }

  private static ObjectNode literalField(String inputType, String typeKey, String datatype,
                                         @Nullable String granularity) {
    ObjectNode field = ValueConstraintValidatorTest.boundTextField();
    ObjectNode ui = field.putObject("_ui").put("inputType", inputType);
    if (granularity != null) {
      ui.put("temporalGranularity", granularity);
    }
    field.putObject("_valueConstraints").put(typeKey, datatype).put("requiredValue", false);
    return field;
  }

  private static ObjectNode boundTo(ObjectNode field, ObjectNode definition) {
    ((ObjectNode) field.get("_valueConstraintRef")).put("id", definition.path("@id").asText())
        .put("version", definition.path("pav:version").asText());
    return field;
  }

  private static List<String> describe(List<ValidationFinding> findings) {
    return findings.stream().map(finding -> finding.code() + "@" + finding.path()).collect(Collectors.toList());
  }

  /** Asserts the complete findings, in order, each written as {@code code@path}. */
  private static void assertFindings(List<ValidationFinding> findings, String... expected) {
    assertEquals(List.of(expected), describe(findings),
        () -> findings.stream().map(ValidationFinding::message).collect(Collectors.joining(" | ")));
    assertFalse(findings.stream().anyMatch(finding -> finding.category() != ValidationFinding.Category.STRUCTURAL));
  }
}
