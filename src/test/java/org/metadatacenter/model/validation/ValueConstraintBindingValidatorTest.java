package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Self-contained tests for pure offline source verification, snapshot comparison, and update
 * binding-retention checks (VC02-VC04, VC06, VC10). Performs no network I/O.
 */
class ValueConstraintBindingValidatorTest {

  @Test
  void acceptsMatchingTextNumericAndCodedSnapshotsWithIndependentLocalMetadata() {
    // Text field and receipt field with local default
    ObjectNode textDef = ValueConstraintValidatorTest.validTextDefinition();
    ObjectNode textField = ValueConstraintValidatorTest.boundTextField();
    assertTrue(ValueConstraintBindingValidator.verifyBindingAgainstSource(textField, textDef, "").isEmpty());

    ObjectNode receiptField = ValueConstraintValidatorTest.boundTextField();
    receiptField.put("schema:name", "Specimen ID at receipt");
    ((ObjectNode) receiptField.get("_valueConstraints")).put("defaultValue", "SP-A12");
    ((ObjectNode) receiptField.get("_valueConstraints")).put("requiredValue", true);
    assertTrue(ValueConstraintBindingValidator.verifyBindingAgainstSource(receiptField, textDef, "").isEmpty());

    // Numeric field
    ObjectNode numDef = ValueConstraintValidatorTest.validNumericDefinition();
    ObjectNode numField = ValueConstraintValidatorTest.boundNumericField();
    assertTrue(ValueConstraintBindingValidator.verifyBindingAgainstSource(numField, numDef, "").isEmpty());

    // Branch field
    ObjectNode branchDef = ValueConstraintValidatorTest.validBranchDefinition();
    ObjectNode branchField = ValueConstraintValidatorTest.boundBranchField();
    assertTrue(ValueConstraintBindingValidator.verifyBindingAgainstSource(branchField, branchDef, "").isEmpty());
  }

  @Test
  void projectsClassOntologyAndValueSetEntriesForSourceComparison() {
    ObjectNode def = ValueConstraintValidatorTest.validBranchDefinition();
    ArrayNode values = (ArrayNode) def.path("_valueConstraints").path("values");
    ObjectNode cls = values.addObject();
    cls.put("type", "class");
    cls.put("sourceAcronym", "CL");
    cls.put("termIri", "http://purl.obolibrary.org/obo/CL_0000540");
    cls.put("termType", "class");
    cls.put("termLabel", "neuron");
    cls.put("termDisplayLabel", "Nerve cell");

    ObjectNode onto = values.addObject();
    onto.put("type", "ontology");
    onto.put("sourceUri", "https://data.bioontology.org/ontologies/CL");
    onto.put("sourceAcronym", "CL");
    onto.put("sourceName", "Cell Ontology");
    onto.put("termCount", 2500);
    onto.putArray("exclusions").add("http://purl.obolibrary.org/obo/CL_0000000");

    ObjectNode vs = values.addObject();
    vs.put("type", "valueSet");
    vs.put("termBaseIri", "https://data.bioontology.org/ontologies/SAMPLEVS/classes/root");
    vs.put("termBaseLabel", "Sample Value Set");
    vs.put("sourceAcronym", "SAMPLEVS");

    ObjectNode field = ValueConstraintValidatorTest.boundBranchField();
    ObjectNode vc = (ObjectNode) field.get("_valueConstraints");
    ObjectNode fieldClass = ((ArrayNode) vc.get("classes")).addObject();
    fieldClass.put("uri", "http://purl.obolibrary.org/obo/CL_0000540");
    fieldClass.put("prefLabel", "neuron");
    fieldClass.put("type", "OntologyClass");
    fieldClass.put("label", "Nerve cell");
    fieldClass.put("source", "CL");

    ObjectNode fieldOnto = ((ArrayNode) vc.get("ontologies")).addObject();
    fieldOnto.put("uri", "https://data.bioontology.org/ontologies/CL");
    fieldOnto.put("acronym", "CL");
    fieldOnto.put("name", "Cell Ontology");
    fieldOnto.put("numTerms", 2500);
    fieldOnto.putArray("exclusions").add("http://purl.obolibrary.org/obo/CL_0000000");

    ObjectNode fieldVs = ((ArrayNode) vc.get("valueSets")).addObject();
    fieldVs.put("uri", "https://data.bioontology.org/ontologies/SAMPLEVS/classes/root");
    fieldVs.put("name", "Sample Value Set");
    fieldVs.put("vsCollection", "SAMPLEVS");

    assertTrue(ValueConstraintBindingValidator.verifyBindingAgainstSource(field, def, "").isEmpty());
  }

  @Test
  void rejectsDraftSourceWrongVersionWrongIdAndWrongFamily() {
    ObjectNode textDef = ValueConstraintValidatorTest.validTextDefinition();
    ObjectNode textField = ValueConstraintValidatorTest.boundTextField();

    // Draft source refused
    ObjectNode draftDef = textDef.deepCopy();
    draftDef.put("bibo:status", "bibo:draft");
    assertHasCode(ValueConstraintBindingValidator.verifyBindingAgainstSource(textField, draftDef, ""),
        "bindingSourceNotPublished");

    // wrong-version
    ObjectNode wrongVerField = textField.deepCopy();
    ((ObjectNode) wrongVerField.get("_valueConstraintRef")).put("version", "1.2.3");
    assertHasCode(ValueConstraintBindingValidator.verifyBindingAgainstSource(wrongVerField, textDef, ""),
        "bindingVersionMismatch");

    // unknown / mismatched id
    ObjectNode wrongIdField = textField.deepCopy();
    ((ObjectNode) wrongIdField.get("_valueConstraintRef"))
        .put("id", "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000099");
    assertHasCode(ValueConstraintBindingValidator.verifyBindingAgainstSource(wrongIdField, textDef, ""),
        "bindingIdentityMismatch");

    // wrong-family (text definition bound to numeric field)
    ObjectNode numericField = ValueConstraintValidatorTest.boundNumericField();
    ((ObjectNode) numericField.get("_valueConstraintRef"))
        .put("id", textDef.get("@id").asText())
        .put("version", textDef.get("pav:version").asText());
    assertHasCode(ValueConstraintBindingValidator.verifyBindingAgainstSource(numericField, textDef, ""),
        "bindingDatatypeMismatch");

    // missing source
    assertHasCode(ValueConstraintBindingValidator.verifyBindingAgainstSource(textField, null, ""),
        "bindingSourceMissing");
  }

  @Test
  void rejectsAlteredSnapshotLostPinAndAlteredUnit() {
    // snapshot-altered
    ObjectNode textDef = ValueConstraintValidatorTest.validTextDefinition();
    ObjectNode alteredText = ValueConstraintValidatorTest.boundTextField();
    ((ObjectNode) alteredText.get("_valueConstraints")).put("minLength", 5);
    List<ValidationFinding> textFindings =
        ValueConstraintBindingValidator.verifyBindingAgainstSource(alteredText, textDef, "");
    assertHasCode(textFindings, "bindingSnapshotMismatch");
    assertEquals("/_valueConstraints/minLength", textFindings.get(0).path());

    // lost-pin
    ObjectNode branchDef = ValueConstraintValidatorTest.validBranchDefinition();
    ObjectNode lostPinBranch = ValueConstraintValidatorTest.boundBranchField();
    ((ObjectNode) lostPinBranch.path("_valueConstraints").path("branches").get(0)).remove("version");
    List<ValidationFinding> pinFindings =
        ValueConstraintBindingValidator.verifyBindingAgainstSource(lostPinBranch, branchDef, "");
    assertHasCode(pinFindings, "bindingSnapshotMismatch");
    assertEquals("/_valueConstraints/branches", pinFindings.get(0).path());

    // unit-altered
    ObjectNode numDef = ValueConstraintValidatorTest.validNumericDefinition();
    ObjectNode alteredUnit = ValueConstraintValidatorTest.boundNumericField();
    ((ObjectNode) alteredUnit.get("_valueConstraints")).put("unitOfMeasure", "mm");
    List<ValidationFinding> unitFindings =
        ValueConstraintBindingValidator.verifyBindingAgainstSource(alteredUnit, numDef, "");
    assertHasCode(unitFindings, "bindingSnapshotMismatch");
    assertEquals("/_valueConstraints/unitOfMeasure", unitFindings.get(0).path());
  }

  @Test
  void detectsSilentDetachmentOfBindingOnUpdateAndAllowsSafeMetadataEdits() {
    // Safe metadata edit preserves binding
    ObjectNode priorField = ValueConstraintValidatorTest.boundTextField();
    ObjectNode safeEdit = priorField.deepCopy();
    safeEdit.put("schema:description", "Updated question instructions.");
    assertTrue(ValueConstraintBindingValidator.verifyRetainedBindings(priorField, safeEdit, "").isEmpty());

    // dropped-reference on standalone field
    ObjectNode detachedField = priorField.deepCopy();
    detachedField.remove("_valueConstraintRef");
    List<ValidationFinding> fieldFindings =
        ValueConstraintBindingValidator.verifyRetainedBindings(priorField, detachedField, "");
    assertHasCode(fieldFindings, "bindingDetached");
    assertEquals("/_valueConstraintRef", fieldFindings.get(0).path());

    // dropped-reference inside a template
    ObjectNode priorTemplate = ValueConstraintValidatorTest.templateWithChildren("1.7.0", "specimenId", priorField);
    ObjectNode submittedTemplate =
        ValueConstraintValidatorTest.templateWithChildren("1.7.0", "specimenId", detachedField);
    List<ValidationFinding> templateFindings =
        ValueConstraintBindingValidator.verifyRetainedBindingsInSchema(priorTemplate, submittedTemplate, "");
    assertHasCode(templateFindings, "bindingDetached");
    assertEquals("/properties/specimenId/_valueConstraintRef", templateFindings.get(0).path());
  }

  @Test
  void detectsDetachedBindingOnARenamedRepeatedFieldAndReportsSubmittedPath() {
    ObjectNode field = ValueConstraintValidatorTest.boundTextField();
    ObjectNode before = ValueConstraintValidatorTest.templateWithChildren("1.7.0", "sample", field);
    ObjectNode renamed = field.deepCopy();
    renamed.remove("_valueConstraintRef");
    renamed.put("schema:name", "New label");
    ObjectNode repeated = field.objectNode().put("type", "array");
    repeated.set("items", renamed);
    ObjectNode after = ValueConstraintValidatorTest.templateWithChildren("1.6.0", "tube/id~1", repeated);
    var findings = ValueConstraintBindingValidator.verifyRetainedBindingsInSchema(before, after, "");
    assertHasCode(findings, "bindingDetached");
    assertEquals("/properties/tube~1id~01/items/_valueConstraintRef", findings.get(0).path());
  }

  @Test
  void comparesRulesAgainstStoredSnapshotWhilePermittingLocalOverrides() {
    ObjectNode old = ValueConstraintValidatorTest.boundTextField();
    ObjectNode edited = old.deepCopy();
    var rules = (ObjectNode) edited.required("_valueConstraints");
    rules.put("requiredValue", true).put("defaultValue", "SP-A12");
    assertTrue(ValueConstraintBindingValidator.verifyRetainedBindings(old, edited, "").isEmpty());
    rules.put("minLength", 2);
    var findings = ValueConstraintBindingValidator.verifyRetainedBindings(old, edited, "/field");
    assertHasCode(findings, "bindingSnapshotMismatch");
    assertEquals("/field/_valueConstraints/minLength", findings.get(0).path());
    ((ObjectNode) edited.required("_valueConstraintRef")).put("version", "2.0.0");
    assertTrue(ValueConstraintBindingValidator.verifyRetainedBindings(old, edited, "").isEmpty());
  }

  @Test
  void distinguishesRemovalAndReplacementFromDroppingABindingOnAnotherUse() {
    ObjectNode bound = ValueConstraintValidatorTest.boundTextField();
    ObjectNode before = ValueConstraintValidatorTest.templateWithChildren("1.7.0", "a", bound);
    ObjectNode replacement = ValueConstraintValidatorTest.inlineNumericField();
    var replaced = ValueConstraintValidatorTest.templateWithChildren("1.6.0", "a", replacement);
    var removed = ValueConstraintValidatorTest.templateWithChildren("1.6.0", "other", replacement);
    assertTrue(ValueConstraintBindingValidator.verifyRetainedBindingsInSchema(before, replaced, "").isEmpty());
    assertTrue(ValueConstraintBindingValidator.verifyRetainedBindingsInSchema(before, removed, "").isEmpty());

    ValueConstraintValidatorTest.addChildToContainer(before, "b", bound.deepCopy());
    ObjectNode after = ValueConstraintValidatorTest.templateWithChildren("1.7.0", "b", bound.deepCopy());
    ObjectNode detached = bound.deepCopy();
    detached.remove("_valueConstraintRef");
    ValueConstraintValidatorTest.addChildToContainer(after, "renamed", detached);
    var findings = ValueConstraintBindingValidator.verifyRetainedBindingsInSchema(before, after, "");
    assertEquals(1, findings.size());
    assertEquals("/properties/renamed/_valueConstraintRef", findings.get(0).path());

    var ambiguous = ValueConstraintValidatorTest.templateWithChildren("1.6.0", "new", detached);
    assertHasCode(ValueConstraintBindingValidator.verifyRetainedBindingsInSchema(before, ambiguous, ""),
        "bindingAmbiguous");
  }

  private static void assertHasCode(List<ValidationFinding> findings, String expectedCode) {
    Set<String> codes = findings.stream().map(ValidationFinding::code).collect(Collectors.toSet());
    assertTrue(codes.contains(expectedCode), () -> "Expected " + expectedCode + " in " + findings);
  }
}
