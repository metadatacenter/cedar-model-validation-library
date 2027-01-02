package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Self-contained normative tests for standalone value-constraint definitions, 1.7.0 bound fields,
 * ancestor version propagation, defaults, and legacy 1.6.0 regression behavior (VC01-VC06).
 */
class ValueConstraintValidatorTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private final CedarValidator validator = new CedarValidator();

  @Test
  void standaloneDefinitionsRejectCustomPrefixesAndTopLevelNest() throws Exception {
    ObjectNode definition = validTextDefinition();
    ObjectNode context = (ObjectNode) definition.get("@context");
    context.put("@language", "en").put("_annotations", "@nest");
    assertTrue(validator.validateValueConstraint(definition).canSave());

    definition.putObject("@nest");
    assertInvalid(validator.validateValueConstraint(definition));
    definition.remove("@nest");
    context.put("sample", "https://example.org/sample/");
    assertInvalid(validator.validateValueConstraint(definition));
    context.remove("sample");
    context.put("schema", "https://example.org/shadow/");
    assertInvalid(validator.validateValueConstraint(definition));
  }

  @Test
  void temporalDefinitionsProjectOnlyTheExactDatatype() throws Exception {
    for (String datatype : Set.of("xsd:date", "xsd:time", "xsd:dateTime")) {
      ObjectNode definition = validTextDefinition();
      definition.putObject("_valueConstraints").put("datatype", datatype);
      assertTrue(validator.validateValueConstraint(definition).canSave(), datatype);

      ObjectNode field = boundTextField();
      ((ObjectNode) field.get("_ui")).put("inputType", "temporal")
          .put("temporalGranularity", datatype.equals("xsd:date") ? "day" : "second");
      ObjectNode snapshot = field.putObject("_valueConstraints").put("temporalType", datatype).put("requiredValue", true);
      ValidationReport valid = validator.validateTemplateField(field);
      assertTrue(valid.canSave(), () -> valid.getErrors().toString());
      assertTrue(ValueConstraintBindingValidator.verifyBindingAgainstSource(field, definition, "").isEmpty());
      assertFalse(ValueConstraintBindingValidator.verifyBindingAgainstSource(boundTextField(), definition, "").isEmpty());

      snapshot.put("temporalType", datatype.equals("xsd:time") ? "xsd:date" : "xsd:time");
      assertFalse(ValueConstraintBindingValidator.verifyBindingAgainstSource(field, definition, "").isEmpty());
      snapshot.remove("temporalType");
      assertInvalid(validator.validateTemplateField(field));
      snapshot.put("temporalType", datatype).put("minValue", 0);
      assertInvalid(validator.validateTemplateField(field));
      ((ObjectNode) definition.get("_valueConstraints")).put("defaultValue", "2024-02-29");
      assertInvalid(validator.validateValueConstraint(definition));
    }
  }

  @Test
  void temporalDefinitionDoesNotGuessDatatypeOrAdoptFieldDisplayOptions() throws Exception {
    ObjectNode definition = validTextDefinition();
    ObjectNode rules = definition.putObject("_valueConstraints");
    for (String unsupported : Set.of("xsd:datetime", "date", "xsd:Duration", "xsd:gYear")) {
      rules.put("datatype", unsupported);
      assertInvalid(validator.validateValueConstraint(definition));
    }
    rules.put("datatype", "xsd:duration");
    assertValid(validator.validateValueConstraint(definition));
    rules.put("datatype", "xsd:date").put("granularity", "day");
    assertValid(validator.validateValueConstraint(definition));
    rules.put("granularity", "hour");
    assertInvalid(validator.validateValueConstraint(definition));
  }

  // ---- Standalone definitions: valid shapes ----

  @Test
  void acceptsValidStandaloneTextDefinition() throws Exception {
    ObjectNode def = validTextDefinition();
    ValidationReport report = validator.validateValueConstraint(def);
    assertEquals("true", report.getValidationStatus(), () -> report.getErrors().toString());
    assertTrue(report.canSave());
    assertTrue(report.isValid());
  }

  @Test
  void acceptsValidStandaloneNumericDefinition() throws Exception {
    ObjectNode def = validNumericDefinition();
    ValidationReport report = validator.validateValueConstraint(def);
    assertEquals("true", report.getValidationStatus(), () -> report.getErrors().toString());
    assertTrue(report.canSave());
  }

  @Test
  void acceptsValidStandaloneCodedDefinitionsAcrossAllFlatKinds() throws Exception {
    ObjectNode branchDef = validBranchDefinition();
    ValidationReport branchReport = validator.validateValueConstraint(branchDef);
    assertEquals("true", branchReport.getValidationStatus(), () -> branchReport.getErrors().toString());

    ObjectNode mixedDef = validBranchDefinition();
    ArrayNode values = (ArrayNode) mixedDef.path("_valueConstraints").path("values");
    ObjectNode cls = values.addObject();
    cls.put("type", "class");
    cls.put("sourceAcronym", "CL");
    cls.put("sourceSystem", "bioportal");
    cls.put("termIri", "http://purl.obolibrary.org/obo/CL_0000540");
    cls.put("termType", "class");
    cls.put("termLabel", "neuron");
    cls.put("termDisplayLabel", "Nerve cell");

    ObjectNode onto = values.addObject();
    onto.put("type", "ontology");
    onto.put("sourceAcronym", "CL");
    onto.put("sourceName", "Cell Ontology");
    onto.put("sourceUri", "https://data.bioontology.org/ontologies/CL");
    onto.put("termCount", 2500);
    onto.put("version", "latest");
    ObjectNode links = onto.putObject("links");
    links.put("landingPage", "https://bioportal.bioontology.org/ontologies/CL");

    ValidationReport mixedReport = validator.validateValueConstraint(mixedDef);
    assertEquals("true", mixedReport.getValidationStatus(), () -> mixedReport.getErrors().toString());
  }

  @Test
  void acceptsStandaloneOntologyOperandWithOrWithoutServiceAddress() throws Exception {
    ObjectNode def = validBranchDefinition();
    ObjectNode onto = ((ArrayNode) def.path("_valueConstraints").path("values")).addObject();
    onto.put("type", "ontology");
    onto.put("sourceAcronym", "CL");
    onto.put("sourceName", "Cell Ontology");
    onto.put("sourceIri", "http://purl.obolibrary.org/obo/cl");
    onto.put("sourceSystem", "bioportal");
    assertValid(validator.validateValueConstraint(def));

    onto.put("sourceUri", "https://data.bioontology.org/ontologies/CL");
    assertValid(validator.validateValueConstraint(def));

    onto.put("sourceUri", "ontologies/CL");
    assertInvalid(validator.validateValueConstraint(def));
  }

  @Test
  void rejectsValueSetOperandOnStandaloneCodedDefinition() throws Exception {
    ObjectNode def = validBranchDefinition();
    ArrayNode values = (ArrayNode) def.path("_valueConstraints").path("values");
    ObjectNode vs = values.addObject();
    vs.put("type", "valueSet");
    vs.put("termBaseLabel", "Sample Value Set");
    vs.put("termBaseIri", "https://data.bioontology.org/ontologies/SAMPLEVS/classes/root");
    vs.put("sourceAcronym", "SAMPLEVS");

    assertInvalid(validator.validateValueConstraint(def));
  }

  // ---- Standalone definitions: rejected shapes (negative.json + strict checks) ----

  @Test
  void rejectsFieldLocalPropertiesAndBoilerplateOnStandaloneDefinition() throws Exception {
    // definition-field-flag
    ObjectNode withRequired = validTextDefinition();
    ((ObjectNode) withRequired.get("_valueConstraints")).put("requiredValue", true);
    assertInvalid(validator.validateValueConstraint(withRequired));

    // definition-default
    ObjectNode withDefault = validTextDefinition();
    ((ObjectNode) withDefault.get("_valueConstraints")).put("defaultValue", "SP-A12");
    assertInvalid(validator.validateValueConstraint(withDefault));

    // _ui on standalone
    ObjectNode withUi = validTextDefinition();
    withUi.putObject("_ui").put("inputType", "textfield");
    assertInvalid(validator.validateValueConstraint(withUi));

    // field projection key numberType instead of datatype
    ObjectNode withFieldKey = validNumericDefinition();
    ((ObjectNode) withFieldKey.get("_valueConstraints")).put("numberType", "xsd:decimal");
    assertInvalid(validator.validateValueConstraint(withFieldKey));
  }

  @Test
  void rejectsMissingDatatypeAndOldSchemaVersionOnStandaloneDefinition() throws Exception {
    // missing-datatype
    ObjectNode missingDatatype = validTextDefinition();
    ((ObjectNode) missingDatatype.get("_valueConstraints")).remove("datatype");
    assertInvalid(validator.validateValueConstraint(missingDatatype));

    // old-schema-on-definition
    ObjectNode oldVersion = validTextDefinition();
    oldVersion.put("schema:schemaVersion", "1.6.0");
    ValidationReport report = validator.validateValueConstraint(oldVersion);
    assertInvalid(report);
    assertTrue(findingCodes(report).contains("schemaVersion"));

    // wrong @id collection kind
    ObjectNode wrongId = validTextDefinition();
    wrongId.put("@id", "https://repo.metadatacenter.org/template-fields/10000000-0000-4000-8000-000000000001");
    assertInvalid(validator.validateValueConstraint(wrongId));
    for (String suffix : new String[] {"?revision=2", "#copy"}) {
      ObjectNode def = validTextDefinition();
      def.put("@id", def.path("@id").asText() + suffix);
      assertInvalid(validator.validateValueConstraint(def));
    }
  }

  @Test
  void rejectsInvalidTextAndNumericRulesOnStandaloneDefinition() throws Exception {
    // negative-length
    ObjectNode negLen = validTextDefinition();
    ((ObjectNode) negLen.get("_valueConstraints")).put("minLength", -1);
    assertInvalid(validator.validateValueConstraint(negLen));

    // inverted-lengths
    ObjectNode invLen = validTextDefinition();
    ((ObjectNode) invLen.get("_valueConstraints")).put("minLength", 17);
    ValidationReport invLenReport = validator.validateValueConstraint(invLen);
    assertInvalid(invLenReport);
    assertTrue(findingCodes(invLenReport).contains("templateConstraint"));

    // bad-regex
    ObjectNode badRegex = validTextDefinition();
    ((ObjectNode) badRegex.get("_valueConstraints")).put("regex", "[");
    ValidationReport badRegexReport = validator.validateValueConstraint(badRegex);
    assertInvalid(badRegexReport);
    assertTrue(findingCodes(badRegexReport).contains("templateConstraint"));

    // inverted-range
    ObjectNode invRange = validNumericDefinition();
    ((ObjectNode) invRange.get("_valueConstraints")).put("minValue", 101);
    ValidationReport invRangeReport = validator.validateValueConstraint(invRange);
    assertInvalid(invRangeReport);
    assertTrue(findingCodes(invRangeReport).contains("templateConstraint"));

    // negative-precision
    ObjectNode negPrec = validNumericDefinition();
    ((ObjectNode) negPrec.get("_valueConstraints")).put("decimalPlaces", -1);
    assertInvalid(validator.validateValueConstraint(negPrec));

    // integer datatype with non-zero decimalPlaces
    ObjectNode intWithDecimals = validNumericDefinition();
    ((ObjectNode) intWithDecimals.get("_valueConstraints")).put("datatype", "xsd:int").put("decimalPlaces", 2);
    ValidationReport intDecReport = validator.validateValueConstraint(intWithDecimals);
    assertInvalid(intDecReport);
    assertTrue(findingCodes(intDecReport).contains("templateConstraint"));

    // bound outside xsd:byte range
    ObjectNode byteOverflow = validNumericDefinition();
    ((ObjectNode) byteOverflow.get("_valueConstraints"))
        .put("datatype", "xsd:byte")
        .put("minValue", 0)
        .put("maxValue", 200)
        .remove("decimalPlaces");
    assertInvalid(validator.validateValueConstraint(byteOverflow));

    // bound exceeding declared decimalPlaces
    ObjectNode boundTooPrecise = validNumericDefinition();
    ((ObjectNode) boundTooPrecise.get("_valueConstraints")).put("minValue", 0.25);
    assertInvalid(validator.validateValueConstraint(boundTooPrecise));
  }

  @Test
  void rejectsInvalidCodedEntriesAndUnknownOperators() throws Exception {
    // missing-operands
    ObjectNode emptyValues = validBranchDefinition();
    ((ObjectNode) emptyValues.get("_valueConstraints")).putArray("values");
    assertInvalid(validator.validateValueConstraint(emptyValues));

    // negative-depth
    ObjectNode negDepth = validBranchDefinition();
    ((ObjectNode) negDepth.path("_valueConstraints").path("values").get(0)).put("termMaxDepth", -1);
    assertInvalid(validator.validateValueConstraint(negDepth));

    // missing-pin-id
    ObjectNode missingPinId = validBranchDefinition();
    ((ObjectNode) missingPinId.path("_valueConstraints").path("values").get(0).path("version")).remove("id");
    assertInvalid(validator.validateValueConstraint(missingPinId));

    // bad-operator
    ObjectNode badOp = validBranchDefinition();
    ((ObjectNode) badOp.path("_valueConstraints").path("values").get(0)).put("type", "future");
    ValidationReport badOpReport = validator.validateValueConstraint(badOp);
    assertInvalid(badOpReport);
    assertTrue(findingCodes(badOpReport).contains("unsupportedOperator"));

    // an intersection needs at least two atomic operands under of
    ObjectNode intersection = validBranchDefinition();
    ((ObjectNode) intersection.path("_valueConstraints").path("values").get(0)).put("type", "intersection");
    ValidationReport interReport = validator.validateValueConstraint(intersection);
    assertInvalid(interReport);
    assertTrue(findingCodes(interReport).contains("templateConstraint"));
  }

  /** A term and a branch's root are IRIs written in full, in an operand as in an entry of its own. */
  @Test
  void rejectsPrefixedNamesForTermsAndBranchRoots() throws Exception {
    for (String iri : new String[] {"http://purl.obolibrary.org/obo/CL_0000540", "urn:example:cell", "CL:0000540"}) {
      boolean full = !iri.equals("CL:0000540");
      ObjectNode definition = validBranchDefinition();
      ArrayNode values = (ArrayNode) definition.path("_valueConstraints").path("values");
      ((ObjectNode) values.get(0)).put("termBaseIri", iri);
      assertEquals(full, validator.validateValueConstraint(definition).canSave(), iri);

      ObjectNode term = validBranchDefinition();
      ((ArrayNode) term.path("_valueConstraints").path("values")).addObject().put("type", "class")
          .put("sourceSystem", "bioportal").put("sourceAcronym", "CL").put("termIri", iri)
          .put("termType", "class").put("termLabel", "neuron");
      assertEquals(full, validator.validateValueConstraint(term).canSave(), iri);
    }
  }

  @Test
  void acceptsWellFormedIntersectionReferenceAndExclude() throws Exception {
    ObjectNode composed = validBranchDefinition();
    ObjectNode rules = (ObjectNode) composed.get("_valueConstraints");
    ObjectNode branch = (ObjectNode) rules.path("values").get(0);
    ArrayNode values = rules.putArray("values");
    ObjectNode intersection = values.addObject().put("type", "intersection");
    intersection.putArray("of").add(branch).addObject()
        .put("type", "reference")
        .put("id", "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000004")
        .put("version", "2.0.0");
    rules.putArray("exclude").addObject()
        .put("type", "reference")
        .put("id", "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000005")
        .put("version", "1.1.0");
    assertValid(validator.validateValueConstraint(composed));
  }

  // ---- Bound fields & 1.6.0 baseline (VC01, VC02, VC03, VC04, VC06) ----

  @Test
  void preservesOrdinary160FieldsAndRejectsSpurious170Version() throws Exception {
    // VC01: ordinary 1.6.0 text, numeric, controlled-term fields remain valid
    assertValid(validator.validateTemplateField(inlineTextField()));
    assertValid(validator.validateTemplateField(inlineNumericField()));
    assertValid(validator.validateTemplateField(inlineBranchField()));

    // Ordinary unbound field wrongly stamped 1.7.0 must be rejected
    ObjectNode unbound170 = inlineTextField();
    unbound170.put("schema:schemaVersion", "1.7.0");
    ValidationReport report = validator.validateTemplateField(unbound170);
    assertInvalid(report);
    assertTrue(findingCodes(report).contains("schemaVersion"));
  }

  @Test
  void acceptsValidBoundFieldsAndValidatesDefaultsAndVerificationPolicy() throws Exception {
    // VC02: bound text field + receipt field with valid local default
    assertValid(validator.validateTemplateField(boundTextField()));

    ObjectNode receipt = boundTextField();
    receipt.put("schema:name", "Specimen ID at receipt");
    ((ObjectNode) receipt.get("_valueConstraints")).put("defaultValue", "SP-A12");
    assertValid(validator.validateTemplateField(receipt));

    // VC02: invalid text defaults (short, lowercase) fail with exact codes
    ObjectNode shortDefault = boundTextField();
    ((ObjectNode) shortDefault.get("_valueConstraints")).put("defaultValue", "SP-A1");
    ValidationReport shortReport = validator.validateTemplateField(shortDefault);
    assertInvalid(shortReport);
    assertTrue(findingCodes(shortReport).contains("minLength"));

    ObjectNode lowercaseDefault = boundTextField();
    ((ObjectNode) lowercaseDefault.get("_valueConstraints")).put("defaultValue", "SP-a12");
    ValidationReport regexReport = validator.validateTemplateField(lowercaseDefault);
    assertInvalid(regexReport);
    assertTrue(findingCodes(regexReport).contains("regex"));

    // VC03: bound numeric field + valid/invalid defaults
    assertValid(validator.validateTemplateField(boundNumericField()));

    ObjectNode tooHighDefault = boundNumericField();
    ((ObjectNode) tooHighDefault.get("_valueConstraints")).put("defaultValue", "100.1");
    ValidationReport maxValReport = validator.validateTemplateField(tooHighDefault);
    assertInvalid(maxValReport);
    assertTrue(findingCodes(maxValReport).contains("maxValue"));

    ObjectNode extraPrecisionDefault = boundNumericField();
    ((ObjectNode) extraPrecisionDefault.get("_valueConstraints")).put("defaultValue", "50.12");
    ValidationReport precReport = validator.validateTemplateField(extraPrecisionDefault);
    assertInvalid(precReport);
    assertTrue(findingCodes(precReport).contains("decimalPlace"));

    // VC04/VC05: bound controlled-term field passes without fetching terminology; default yields semanticNotChecked
    assertValid(validator.validateTemplateField(boundBranchField()));

    ObjectNode branchWithDefault = boundBranchField();
    ObjectNode defaultTerm = ((ObjectNode) branchWithDefault.get("_valueConstraints")).putObject("defaultValue");
    defaultTerm.put("termUri", "http://purl.obolibrary.org/obo/CL_0000066");
    defaultTerm.put("rdfs:label", "epithelial cell");
    ValidationReport termDefaultReport = validator.validateTemplateField(branchWithDefault);
    assertEquals("true", termDefaultReport.getValidationStatus(), () -> termDefaultReport.getErrors().toString());
    assertTrue(termDefaultReport.canSave());
    assertFalse(termDefaultReport.isValid());
    assertTrue(findingCodes(termDefaultReport).contains("semanticNotChecked"));
  }

  @Test
  void rejectsMalformedBindingsUnsupportedFieldKindsAndBadSnapshots() throws Exception {
    // old-schema-on-binding
    ObjectNode oldBinding = boundTextField();
    oldBinding.put("schema:schemaVersion", "1.6.0");
    ValidationReport oldReport = validator.validateTemplateField(oldBinding);
    assertInvalid(oldReport);
    assertTrue(findingCodes(oldReport).contains("schemaVersion"));

    // missing id
    ObjectNode missingId = boundTextField();
    ((ObjectNode) missingId.get("_valueConstraintRef")).remove("id");
    assertInvalid(validator.validateTemplateField(missingId));

    // missing version
    ObjectNode missingVer = boundTextField();
    ((ObjectNode) missingVer.get("_valueConstraintRef")).remove("version");
    assertInvalid(validator.validateTemplateField(missingVer));

    // version as map
    ObjectNode mapVer = boundTextField();
    ((ObjectNode) mapVer.get("_valueConstraintRef")).putObject("version").put("id", "1.2.2");
    assertInvalid(validator.validateTemplateField(mapVer));

    // version = "latest"
    ObjectNode latestVer = boundTextField();
    ((ObjectNode) latestVer.get("_valueConstraintRef")).put("version", "latest");
    assertInvalid(validator.validateTemplateField(latestVer));

    // version = "0.0.0"
    ObjectNode zeroVer = boundTextField();
    ((ObjectNode) zeroVer.get("_valueConstraintRef")).put("version", "0.0.0");
    assertInvalid(validator.validateTemplateField(zeroVer));

    // wrong-id-kind
    ObjectNode wrongKind = boundTextField();
    ((ObjectNode) wrongKind.get("_valueConstraintRef"))
        .put("id", "https://repo.metadatacenter.org/template-fields/30000000-0000-4000-8000-000000000001");
    assertInvalid(validator.validateTemplateField(wrongKind));

    // A temporal field must not retain text constraints.
    ObjectNode temporalBound = boundTextField();
    ((ObjectNode) temporalBound.get("_ui")).put("inputType", "temporal");
    ((ObjectNode) temporalBound.get("_valueConstraints")).put("temporalType", "xsd:date");
    ValidationReport tempReport = validator.validateTemplateField(temporalBound);
    assertInvalid(tempReport);
    assertTrue(findingCodes(tempReport).contains("valueConstraintBinding"));

    // bound controlled-term field with empty snapshot (all four arrays empty)
    ObjectNode emptyBranchSnapshot = boundBranchField();
    ((ObjectNode) emptyBranchSnapshot.get("_valueConstraints")).putArray("branches");
    ValidationReport emptySnapReport = validator.validateTemplateField(emptyBranchSnapshot);
    assertInvalid(emptySnapReport);
    assertTrue(findingCodes(emptySnapReport).contains("valueConstraintBinding"));

    // bound text field carrying numeric rule key
    ObjectNode mixedSnapshot = boundTextField();
    ((ObjectNode) mixedSnapshot.get("_valueConstraints")).put("numberType", "xsd:decimal");
    ValidationReport mixedSnapReport = validator.validateTemplateField(mixedSnapshot);
    assertInvalid(mixedSnapReport);
    assertTrue(findingCodes(mixedSnapReport).contains("valueConstraintBinding"));
  }

  // ---- Container & ancestor 1.7.0 propagation + instance validation ----

  @Test
  void enforces170PropagationAcrossElementsRepeatedChildrenAndTemplates() throws Exception {
    // 1.6.0 template with only 1.6.0 fields -> valid
    ObjectNode legacyTemplate = templateWithChildren("1.6.0", "specimenId", inlineTextField());
    assertValid(validator.validateTemplate(legacyTemplate));

    // 1.7.0 template with only 1.6.0 fields -> rejected
    ObjectNode overVersionedTemplate = templateWithChildren("1.7.0", "specimenId", inlineTextField());
    ValidationReport overReport = validator.validateTemplate(overVersionedTemplate);
    assertInvalid(overReport);
    assertTrue(findingCodes(overReport).contains("schemaVersion"));

    // 1.7.0 template with a 1.7.0 bound field and an unaffected 1.6.0 sibling -> valid
    ObjectNode mixedTemplate = templateWithChildren("1.7.0", "specimenId", boundTextField());
    addChildToContainer(mixedTemplate, "notes", inlineTextField());
    assertValid(validator.validateTemplate(mixedTemplate));

    // 1.6.0 template containing a 1.7.0 bound field -> rejected
    ObjectNode underVersionedTemplate = templateWithChildren("1.6.0", "specimenId", boundTextField());
    ValidationReport underReport = validator.validateTemplate(underVersionedTemplate);
    assertInvalid(underReport);
    assertTrue(findingCodes(underReport).contains("schemaVersion"));

    // 1.7.0 template containing a repeated (items) bound field -> valid; 1.6.0 -> rejected
    ObjectNode repeatedBound = MAPPER.createObjectNode();
    repeatedBound.put("type", "array");
    repeatedBound.put("minItems", 0);
    repeatedBound.set("items", boundTextField());
    assertValid(validator.validateTemplate(templateWithChildren("1.7.0", "specimenIds", repeatedBound)));
    assertInvalid(validator.validateTemplate(templateWithChildren("1.6.0", "specimenIds", repeatedBound)));

    // Nested element propagation: 1.7.0 element in 1.7.0 template -> valid; 1.6.0 parent -> rejected
    ObjectNode boundElement = elementWithChild("1.7.0", "viability", boundNumericField());
    assertValid(validator.validateTemplateElement(boundElement));
    assertValid(validator.validateTemplate(templateWithChildren("1.7.0", "assay", boundElement)));
    assertInvalid(validator.validateTemplate(templateWithChildren("1.6.0", "assay", boundElement)));
  }

  @Test
  void validatesInstanceAgainstBound170TemplateUsingEffectiveRules() throws Exception {
    ObjectNode template = templateWithChildren("1.7.0", "specimenId", boundTextField());
    addChildToContainer(template, "viability", boundNumericField());

    ObjectNode validInstance = validTemplateInstance("SP-A12", "99.5");
    ValidationReport validReport = validator.validateTemplateInstance(validInstance, template);
    assertTrue(validReport.canSave());
    assertTrue(validReport.isValid(), () -> validReport.getFindings().toString());

    ObjectNode badInstance = validTemplateInstance("sp-1", "100.25");
    ValidationReport badReport = validator.validateTemplateInstance(badInstance, template);
    assertTrue(badReport.canSave());
    assertFalse(badReport.isValid());
    Set<String> codes = findingCodes(badReport);
    assertTrue(codes.contains("minLength"));
    assertTrue(codes.contains("regex"));
    assertTrue(codes.contains("maxValue"));
    assertTrue(codes.contains("decimalPlace"));
  }

  // ---- Synthetic fixture builders (no external file dependency) ----

  static ObjectNode validTextDefinition() {
    ObjectNode def = baseDefinition(
        "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000001",
        "Specimen identifier",
        "Study specimen codes.",
        "1.2.2");
    ObjectNode vc = def.putObject("_valueConstraints");
    vc.put("datatype", "xsd:string");
    vc.put("minLength", 6);
    vc.put("maxLength", 16);
    vc.put("regex", "^SP-[A-Z0-9]+$");
    return def;
  }

  static ObjectNode validNumericDefinition() {
    ObjectNode def = baseDefinition(
        "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000002",
        "Percentage to one decimal place",
        "Percentage from zero through one hundred.",
        "1.3.3");
    ObjectNode vc = def.putObject("_valueConstraints");
    vc.put("datatype", "xsd:decimal");
    vc.put("unit", "%");
    vc.put("minValue", 0);
    vc.put("maxValue", 100);
    vc.put("decimalPlaces", 1);
    return def;
  }

  static ObjectNode validBranchDefinition() {
    ObjectNode def = baseDefinition(
        "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000003",
        "Epithelial cell types",
        "Cell Ontology branch used for epithelial cell typing.",
        "1.0.0");
    ObjectNode vc = def.putObject("_valueConstraints");
    vc.put("datatype", "iri");
    ObjectNode branch = vc.putArray("values").addObject();
    branch.put("type", "branch");
    branch.put("sourceAcronym", "CL");
    branch.put("sourceName", "Cell Ontology");
    branch.put("sourceSystem", "bioportal");
    branch.put("termBaseIri", "http://purl.obolibrary.org/obo/CL_0000066");
    branch.put("termBaseLabel", "epithelial cell");
    branch.put("termMaxDepth", 0);
    ObjectNode pin = branch.putObject("version");
    pin.put("id", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
    pin.put("effectiveDate", "2026-07-01");
    pin.put("declaredVersion", "2026-07-01");
    return def;
  }

  static ObjectNode baseDefinition(String id, String name, String description, String version) {
    ObjectNode def = MAPPER.createObjectNode();
    def.put("@id", id);
    def.put("@type", "https://schema.metadatacenter.org/core/ValueConstraint");
    def.set("@context", fieldContext());
    def.put("schema:name", name);
    def.put("schema:description", description);
    def.putNull("pav:createdOn");
    def.putNull("pav:createdBy");
    def.putNull("pav:lastUpdatedOn");
    def.putNull("oslc:modifiedBy");
    def.put("pav:version", version);
    def.put("bibo:status", "bibo:published");
    def.put("schema:schemaVersion", "1.7.0");
    return def;
  }

  static ObjectNode inlineTextField() {
    ObjectNode field = baseField(
        "https://repo.metadatacenter.org/template-fields/20000000-0000-4000-8000-000000000001",
        "Specimen ID at collection",
        "Enter the identifier on the collection tube.",
        "textfield",
        "1.6.0",
        false);
    ObjectNode vc = field.putObject("_valueConstraints");
    vc.put("requiredValue", false);
    vc.put("minLength", 6);
    vc.put("maxLength", 16);
    vc.put("regex", "^SP-[A-Z0-9]+$");
    return field;
  }

  static ObjectNode boundTextField() {
    ObjectNode field = inlineTextField();
    field.put("@id", "https://repo.metadatacenter.org/template-fields/30000000-0000-4000-8000-000000000001");
    field.put("schema:schemaVersion", "1.7.0");
    ObjectNode ref = field.putObject("_valueConstraintRef");
    ref.put("id", "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000001");
    ref.put("version", "1.2.2");
    return field;
  }

  static ObjectNode inlineNumericField() {
    ObjectNode field = baseField(
        "https://repo.metadatacenter.org/template-fields/20000000-0000-4000-8000-000000000002",
        "Cell viability after thawing",
        "Report viable cells as a percentage.",
        "numeric",
        "1.6.0",
        false);
    field.putArray("required").add("@value").add("@type");
    ObjectNode vc = field.putObject("_valueConstraints");
    vc.put("requiredValue", false);
    vc.put("numberType", "xsd:decimal");
    vc.put("minValue", 0);
    vc.put("maxValue", 100);
    vc.put("unitOfMeasure", "%");
    vc.put("decimalPlace", 1);
    return field;
  }

  static ObjectNode boundNumericField() {
    ObjectNode field = inlineNumericField();
    field.put("@id", "https://repo.metadatacenter.org/template-fields/30000000-0000-4000-8000-000000000002");
    field.put("schema:schemaVersion", "1.7.0");
    ObjectNode ref = field.putObject("_valueConstraintRef");
    ref.put("id", "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000002");
    ref.put("version", "1.3.3");
    return field;
  }

  static ObjectNode inlineBranchField() {
    ObjectNode field = baseField(
        "https://repo.metadatacenter.org/template-fields/20000000-0000-4000-8000-000000000003",
        "Cell type",
        "Identify the epithelial cell type observed in the specimen.",
        "textfield",
        "1.6.0",
        true);
    ObjectNode vc = field.putObject("_valueConstraints");
    vc.put("requiredValue", false);
    vc.putArray("ontologies");
    vc.putArray("classes");
    vc.putArray("valueSets");
    ObjectNode branch = vc.putArray("branches").addObject();
    branch.put("uri", "http://purl.obolibrary.org/obo/CL_0000066");
    branch.put("source", "Cell Ontology");
    branch.put("acronym", "CL");
    branch.put("name", "epithelial cell");
    branch.put("maxDepth", 0);
    branch.put("sourceSystem", "bioportal");
    ObjectNode pin = branch.putObject("version");
    pin.put("id", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
    pin.put("effectiveDate", "2026-07-01");
    pin.put("declaredVersion", "2026-07-01");
    return field;
  }

  static ObjectNode boundBranchField() {
    ObjectNode field = inlineBranchField();
    field.put("@id", "https://repo.metadatacenter.org/template-fields/30000000-0000-4000-8000-000000000003");
    field.put("schema:schemaVersion", "1.7.0");
    ObjectNode ref = field.putObject("_valueConstraintRef");
    ref.put("id", "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000003");
    ref.put("version", "1.0.0");
    return field;
  }

  private static ObjectNode baseField(String id, String name, String description, String inputType,
                                      String schemaVersion, boolean controlled) {
    ObjectNode field = MAPPER.createObjectNode();
    field.put("@id", id);
    field.put("@type", "https://schema.metadatacenter.org/core/TemplateField");
    field.set("@context", fieldContext());
    field.put("type", "object");
    field.put("title", name + " field schema");
    field.put("description", name + " field schema");
    field.putObject("_ui").put("inputType", inputType);
    ObjectNode props = field.putObject("properties");
    props.putObject("@type").put("type", "string").put("format", "uri");
    if (controlled) {
      props.putObject("@id").put("type", "string").put("format", "uri");
      props.putObject("rdfs:label").putArray("type").add("string").add("null");
      props.putObject("skos:notation").putArray("type").add("string").add("null");
    } else {
      props.putObject("rdfs:label").putArray("type").add("string").add("null");
      props.putObject("@value").putArray("type").add("string").add("null");
      ObjectNode lang = props.putObject("@language");
      lang.putArray("type").add("string").add("null");
      lang.put("minLength", 1);
      field.putArray("required").add("@value");
    }
    field.put("schema:name", name);
    field.put("schema:description", description);
    field.putNull("pav:createdOn");
    field.putNull("pav:createdBy");
    field.putNull("pav:lastUpdatedOn");
    field.putNull("oslc:modifiedBy");
    field.put("pav:version", "0.0.1");
    field.put("bibo:status", "bibo:draft");
    field.put("schema:schemaVersion", schemaVersion);
    field.put("additionalProperties", false);
    field.put("$schema", "http://json-schema.org/draft-04/schema#");
    return field;
  }

  static ObjectNode elementWithChild(String schemaVersion, String childKey, ObjectNode childSchema) {
    ObjectNode element = MAPPER.createObjectNode();
    element.put("$schema", "http://json-schema.org/draft-04/schema#");
    element.put("@id", "https://repo.metadatacenter.org/template-elements/40000000-0000-4000-8000-000000000001");
    element.put("@type", "https://schema.metadatacenter.org/core/TemplateElement");
    element.set("@context", containerContext());
    element.put("type", "object");
    element.put("title", "Assay element schema");
    element.put("description", "Assay element schema");
    ObjectNode ui = element.putObject("_ui");
    ui.putArray("order").add(childKey);
    ui.putObject("propertyLabels").put(childKey, childKey);
    ObjectNode props = element.putObject("properties");
    props.putObject("@type").put("type", "string").put("format", "uri");
    props.putObject("@id").put("type", "string").put("format", "uri");
    ObjectNode ctxProp = props.putObject("@context");
    ctxProp.put("type", "object");
    ctxProp.putObject("properties").putObject(childKey).putArray("enum").add("https://schema.metadatacenter.org/properties/" + childKey);
    ctxProp.putArray("required").add(childKey);
    ctxProp.put("additionalProperties", false);
    props.set(childKey, childSchema);
    element.putArray("required").add("@context").add("@id").add(childKey);
    element.put("schema:name", "Assay");
    element.put("schema:description", "Assay element");
    element.putNull("pav:createdOn");
    element.putNull("pav:createdBy");
    element.putNull("pav:lastUpdatedOn");
    element.putNull("oslc:modifiedBy");
    element.put("pav:version", "0.0.1");
    element.put("bibo:status", "bibo:draft");
    element.put("schema:schemaVersion", schemaVersion);
    element.put("additionalProperties", false);
    return element;
  }

  static ObjectNode templateWithChildren(String schemaVersion, String childKey, ObjectNode childSchema) {
    ObjectNode template = MAPPER.createObjectNode();
    template.put("$schema", "http://json-schema.org/draft-04/schema#");
    template.put("@id", "https://repo.metadatacenter.org/templates/50000000-0000-4000-8000-000000000001");
    template.put("@type", "https://schema.metadatacenter.org/core/Template");
    template.set("@context", containerContext());
    template.put("type", "object");
    template.put("title", "Specimen template schema");
    template.put("description", "Specimen template schema");
    ObjectNode ui = template.putObject("_ui");
    ui.putArray("order");
    ui.putObject("propertyLabels");
    ObjectNode props = template.putObject("properties");
    props.putObject("@type").put("type", "string").put("format", "uri");
    props.putObject("@id").put("format", "uri").putArray("type").add("string").add("null");
    ObjectNode ctxProp = props.putObject("@context");
    ctxProp.put("type", "object");
    ObjectNode ctxProps = ctxProp.putObject("properties");
    ctxProps.putObject("rdfs").put("type", "string").put("format", "uri").putArray("enum").add("http://www.w3.org/2000/01/rdf-schema#");
    ctxProps.putObject("xsd").put("type", "string").put("format", "uri").putArray("enum").add("http://www.w3.org/2001/XMLSchema#");
    ctxProps.putObject("pav").put("type", "string").put("format", "uri").putArray("enum").add("http://purl.org/pav/");
    ctxProps.putObject("schema").put("type", "string").put("format", "uri").putArray("enum").add("http://schema.org/");
    ctxProps.putObject("oslc").put("type", "string").put("format", "uri").putArray("enum").add("http://open-services.net/ns/core#");
    ctxProps.putObject("skos").put("type", "string").put("format", "uri").putArray("enum").add("http://www.w3.org/2004/02/skos/core#");
    putContextTypedPropertySchema(ctxProps, "rdfs:label", "xsd:string");
    putContextTypedPropertySchema(ctxProps, "schema:isBasedOn", "@id");
    putContextTypedPropertySchema(ctxProps, "schema:name", "xsd:string");
    putContextTypedPropertySchema(ctxProps, "schema:description", "xsd:string");
    putContextTypedPropertySchema(ctxProps, "pav:createdOn", "xsd:dateTime");
    putContextTypedPropertySchema(ctxProps, "pav:createdBy", "@id");
    putContextTypedPropertySchema(ctxProps, "pav:lastUpdatedOn", "xsd:dateTime");
    putContextTypedPropertySchema(ctxProps, "oslc:modifiedBy", "@id");
    putContextTypedPropertySchema(ctxProps, "skos:notation", "xsd:string");
    putContextTypedPropertySchema(ctxProps, "pav:derivedFrom", "@id");
    ctxProp.putArray("required").add("xsd").add("pav").add("schema").add("oslc")
        .add("schema:isBasedOn").add("schema:name").add("schema:description")
        .add("pav:createdOn").add("pav:createdBy").add("pav:lastUpdatedOn").add("oslc:modifiedBy");
    ctxProp.put("additionalProperties", false);
    props.putObject("schema:isBasedOn").put("type", "string").put("format", "uri");
    props.putObject("schema:name").put("type", "string").put("minLength", 1);
    props.putObject("schema:description").put("type", "string");
    props.putObject("pav:derivedFrom").put("type", "string").put("format", "uri");
    props.putObject("pav:createdOn").put("format", "date-time").putArray("type").add("string").add("null");
    props.putObject("pav:createdBy").put("format", "uri").putArray("type").add("string").add("null");
    props.putObject("pav:lastUpdatedOn").put("format", "date-time").putArray("type").add("string").add("null");
    props.putObject("oslc:modifiedBy").put("format", "uri").putArray("type").add("string").add("null");
    template.putArray("required").add("@context").add("@id").add("schema:isBasedOn").add("schema:name")
        .add("schema:description").add("pav:createdOn").add("pav:createdBy")
        .add("pav:lastUpdatedOn").add("oslc:modifiedBy");
    template.put("schema:name", "Specimen protocol");
    template.put("schema:description", "Specimen protocol template");
    template.putNull("pav:createdOn");
    template.putNull("pav:createdBy");
    template.putNull("pav:lastUpdatedOn");
    template.putNull("oslc:modifiedBy");
    template.put("pav:version", "0.0.1");
    template.put("bibo:status", "bibo:draft");
    template.put("schema:schemaVersion", schemaVersion);
    template.put("additionalProperties", false);
    addChildToContainer(template, childKey, childSchema);
    return template;
  }

  static void addChildToContainer(ObjectNode template, String childKey, ObjectNode childSchema) {
    ((ArrayNode) template.path("_ui").path("order")).add(childKey);
    ((ObjectNode) template.path("_ui").path("propertyLabels")).put(childKey, childKey);
    ((ObjectNode) template.path("properties")).set(childKey, childSchema);
    ((ObjectNode) template.path("properties").path("@context").path("properties"))
        .putObject(childKey).putArray("enum").add("https://schema.metadatacenter.org/properties/" + childKey);
    ((ArrayNode) template.path("properties").path("@context").path("required")).add(childKey);
    ((ArrayNode) template.path("required")).add(childKey);
  }

  private static void putContextTypedPropertySchema(ObjectNode ctxProps, String key, String typeEnum) {
    ObjectNode entry = ctxProps.putObject(key);
    entry.put("type", "object");
    ObjectNode atType = entry.putObject("properties").putObject("@type");
    atType.put("type", "string");
    atType.putArray("enum").add(typeEnum);
  }

  static ObjectNode validTemplateInstance(String specimenId, String viability) {
    ObjectNode instance = MAPPER.createObjectNode();
    ObjectNode ctx = instance.putObject("@context");
    ctx.put("rdfs", "http://www.w3.org/2000/01/rdf-schema#");
    ctx.put("xsd", "http://www.w3.org/2001/XMLSchema#");
    ctx.put("pav", "http://purl.org/pav/");
    ctx.put("schema", "http://schema.org/");
    ctx.put("oslc", "http://open-services.net/ns/core#");
    ctx.put("skos", "http://www.w3.org/2004/02/skos/core#");
    ctx.putObject("rdfs:label").put("@type", "xsd:string");
    ctx.putObject("schema:isBasedOn").put("@type", "@id");
    ctx.putObject("schema:name").put("@type", "xsd:string");
    ctx.putObject("schema:description").put("@type", "xsd:string");
    ctx.putObject("pav:createdOn").put("@type", "xsd:dateTime");
    ctx.putObject("pav:createdBy").put("@type", "@id");
    ctx.putObject("pav:lastUpdatedOn").put("@type", "xsd:dateTime");
    ctx.putObject("oslc:modifiedBy").put("@type", "@id");
    ctx.putObject("skos:notation").put("@type", "xsd:string");
    ctx.putObject("pav:derivedFrom").put("@type", "@id");
    ctx.put("specimenId", "https://schema.metadatacenter.org/properties/specimenId");
    ctx.put("viability", "https://schema.metadatacenter.org/properties/viability");
    instance.putNull("@id");
    instance.put("schema:isBasedOn", "https://repo.metadatacenter.org/templates/50000000-0000-4000-8000-000000000001");
    instance.put("schema:name", "Specimen instance");
    instance.put("schema:description", "Specimen instance");
    instance.putNull("pav:createdOn");
    instance.putNull("pav:createdBy");
    instance.putNull("pav:lastUpdatedOn");
    instance.putNull("oslc:modifiedBy");
    instance.putObject("specimenId").put("@value", specimenId);
    instance.putObject("viability").put("@value", viability).put("@type", "xsd:decimal");
    return instance;
  }

  private static ObjectNode fieldContext() {
    ObjectNode ctx = MAPPER.createObjectNode();
    ctx.put("xsd", "http://www.w3.org/2001/XMLSchema#");
    ctx.put("pav", "http://purl.org/pav/");
    ctx.put("bibo", "http://purl.org/ontology/bibo/");
    ctx.put("oslc", "http://open-services.net/ns/core#");
    ctx.put("schema", "http://schema.org/");
    ctx.put("skos", "http://www.w3.org/2004/02/skos/core#");
    ctx.putObject("schema:name").put("@type", "xsd:string");
    ctx.putObject("schema:description").put("@type", "xsd:string");
    ctx.putObject("skos:prefLabel").put("@type", "xsd:string");
    ctx.putObject("skos:altLabel").put("@type", "xsd:string");
    ctx.putObject("pav:createdOn").put("@type", "xsd:dateTime");
    ctx.putObject("pav:createdBy").put("@type", "@id");
    ctx.putObject("pav:lastUpdatedOn").put("@type", "xsd:dateTime");
    ctx.putObject("oslc:modifiedBy").put("@type", "@id");
    return ctx;
  }

  private static ObjectNode containerContext() {
    ObjectNode ctx = MAPPER.createObjectNode();
    ctx.put("xsd", "http://www.w3.org/2001/XMLSchema#");
    ctx.put("pav", "http://purl.org/pav/");
    ctx.put("bibo", "http://purl.org/ontology/bibo/");
    ctx.put("oslc", "http://open-services.net/ns/core#");
    ctx.put("schema", "http://schema.org/");
    ctx.putObject("schema:name").put("@type", "xsd:string");
    ctx.putObject("schema:description").put("@type", "xsd:string");
    ctx.putObject("pav:createdOn").put("@type", "xsd:dateTime");
    ctx.putObject("pav:createdBy").put("@type", "@id");
    ctx.putObject("pav:lastUpdatedOn").put("@type", "xsd:dateTime");
    ctx.putObject("oslc:modifiedBy").put("@type", "@id");
    return ctx;
  }

  private static void assertValid(ValidationReport report) {
    assertEquals("true", report.getValidationStatus(), () -> report.getErrors().toString());
    assertTrue(report.canSave());
  }

  private static void assertInvalid(ValidationReport report) {
    assertEquals("false", report.getValidationStatus());
    assertFalse(report.canSave());
  }

  private static Set<String> findingCodes(ValidationReport report) {
    return report.getFindings().stream().map(ValidationFinding::code).collect(Collectors.toSet());
  }
}
