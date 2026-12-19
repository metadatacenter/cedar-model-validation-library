package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.metadatacenter.model.validation.report.CedarValidationReport;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.metadatacenter.model.validation.ValueConstraintValidatorTest.boundBranchField;
import static org.metadatacenter.model.validation.ValueConstraintValidatorTest.boundNumericField;
import static org.metadatacenter.model.validation.ValueConstraintValidatorTest.boundTextField;
import static org.metadatacenter.model.validation.ValueConstraintValidatorTest.inlineBranchField;
import static org.metadatacenter.model.validation.ValueConstraintValidatorTest.inlineNumericField;
import static org.metadatacenter.model.validation.ValueConstraintValidatorTest.inlineTextField;
import static org.metadatacenter.model.validation.ValueConstraintValidatorTest.validBranchDefinition;
import static org.metadatacenter.model.validation.ValueConstraintValidatorTest.validNumericDefinition;
import static org.metadatacenter.model.validation.ValueConstraintValidatorTest.validTextDefinition;

/**
 * A branch entry's hierarchy operator and a coded constraint's inactive-term flag, on a standalone
 * definition, on an inline field and on a bound field's snapshot. An absent operator means is-a and an
 * absent flag means false, so a document that predates both reads unchanged.
 */
class HierarchyOperatorAndInactiveValidationTest {

  private static final List<String> OPERATORS = List.of("is-a", "descendant-of", "descendant-leaf");
  private static final List<String> MISSPELLED_OPERATORS = List.of("child-of", "descendent-of", "descendent-leaf",
      "IS-A", "is_a", "");
  private final CedarValidator validator = new CedarValidator();

  // ---- Standalone definitions ----

  @Test
  void aDefinitionAcceptsEachOperatorAndAnAbsentOne() throws Exception {
    assertValid(validator.validateValueConstraint(validBranchDefinition()));
    for (String operator : OPERATORS) {
      ObjectNode definition = validBranchDefinition();
      definitionBranch(definition).put("operator", operator);
      assertValid(validator.validateValueConstraint(definition));
    }
  }

  @Test
  void aDefinitionRefusesAnUnknownOrNonStringOperator() throws Exception {
    for (String operator : MISSPELLED_OPERATORS) {
      ObjectNode definition = validBranchDefinition();
      definitionBranch(definition).put("operator", operator);
      assertInvalid(validator.validateValueConstraint(definition), operator);
    }
    for (Consumer<ObjectNode> nonString : List.<Consumer<ObjectNode>>of(
        b -> b.put("operator", 1), b -> b.put("operator", true), b -> b.putNull("operator"),
        b -> b.putArray("operator").add("is-a"), b -> b.putObject("operator"))) {
      ObjectNode definition = validBranchDefinition();
      nonString.accept(definitionBranch(definition));
      assertInvalid(validator.validateValueConstraint(definition), definitionBranch(definition).toString());
    }
  }

  @Test
  void anOperatorBelongsOnlyToABranchEntry() throws Exception {
    ObjectNode definition = validBranchDefinition();
    ArrayNode values = (ArrayNode) definition.path("_valueConstraints").path("values");
    values.addObject().put("type", "class").put("sourceAcronym", "CL")
        .put("termIri", "http://purl.obolibrary.org/obo/CL_0000540").put("termType", "class")
        .put("termLabel", "neuron").put("operator", "is-a");
    assertInvalid(validator.validateValueConstraint(definition), "class entry");

    ObjectNode rules = validBranchDefinition();
    ((ObjectNode) rules.get("_valueConstraints")).put("operator", "is-a");
    assertInvalid(validator.validateValueConstraint(rules), "top-level operator");
  }

  @Test
  void aCodedDefinitionAcceptsABooleanInactiveFlag() throws Exception {
    for (boolean flag : List.of(true, false)) {
      ObjectNode definition = validBranchDefinition();
      ((ObjectNode) definition.get("_valueConstraints")).put("includeInactive", flag);
      assertValid(validator.validateValueConstraint(definition));
    }
  }

  @Test
  void aCodedDefinitionRefusesANonBooleanInactiveFlag() throws Exception {
    for (Consumer<ObjectNode> bad : List.<Consumer<ObjectNode>>of(
        r -> r.put("includeInactive", "true"), r -> r.put("includeInactive", "false"),
        r -> r.put("includeInactive", 1), r -> r.put("includeInactive", 0), r -> r.putNull("includeInactive"),
        r -> r.putObject("includeInactive"))) {
      ObjectNode definition = validBranchDefinition();
      ObjectNode rules = (ObjectNode) definition.get("_valueConstraints");
      bad.accept(rules);
      ValidationReport report = validator.validateValueConstraint(definition);
      assertInvalid(report, rules.get("includeInactive").toString());
    }
  }

  @Test
  void anInactiveFlagBelongsOnlyToACodedDefinition() throws Exception {
    for (String datatype : List.of("xsd:string", "xsd:decimal", "xsd:int", "xsd:date", "xsd:time",
        "xsd:dateTime", "xsd:duration", "xsd:boolean")) {
      for (boolean flag : List.of(true, false)) {
        ObjectNode definition = validTextDefinition();
        definition.putObject("_valueConstraints").put("datatype", datatype).put("includeInactive", flag);
        ValidationReport report = validator.validateValueConstraint(definition);
        assertInvalid(report, datatype + " " + flag);
        assertTrue(report.getFindings().stream().anyMatch(f ->
            "/_valueConstraints/includeInactive".equals(f.path())), () -> datatype + " " + report.getFindings());
      }
    }
    ObjectNode numeric = validNumericDefinition();
    ((ObjectNode) numeric.get("_valueConstraints")).put("includeInactive", true);
    assertInvalid(validator.validateValueConstraint(numeric), "numeric with rules");
  }

  // ---- Inline and bound fields ----

  @Test
  void anInlineControlledTermFieldAcceptsTheOperatorAndTheFlag() throws Exception {
    for (String operator : OPERATORS) {
      ObjectNode field = inlineBranchField();
      fieldBranch(field).put("operator", operator);
      assertValid(validator.validateTemplateField(field));
    }
    for (boolean flag : List.of(true, false)) {
      ObjectNode field = inlineBranchField();
      ((ObjectNode) field.get("_valueConstraints")).put("includeInactive", flag);
      assertValid(validator.validateTemplateField(field));
    }
  }

  @Test
  void anInlineControlledTermFieldRefusesAnUnknownOperatorOrANonBooleanFlag() throws Exception {
    for (String operator : MISSPELLED_OPERATORS) {
      ObjectNode field = inlineBranchField();
      fieldBranch(field).put("operator", operator);
      assertInvalid(validator.validateTemplateField(field), operator);
    }
    ObjectNode numericOperator = inlineBranchField();
    fieldBranch(numericOperator).put("operator", 2);
    assertInvalid(validator.validateTemplateField(numericOperator), "numeric operator");

    ObjectNode stringFlag = inlineBranchField();
    ((ObjectNode) stringFlag.get("_valueConstraints")).put("includeInactive", "true");
    assertInvalid(validator.validateTemplateField(stringFlag), "string flag");
  }

  @Test
  void aLiteralFieldRefusesTheInactiveFlag() throws Exception {
    for (ObjectNode field : List.of(inlineTextField(), inlineNumericField(), boundTextField(), boundNumericField())) {
      ((ObjectNode) field.get("_valueConstraints")).put("includeInactive", false);
      assertInvalid(validator.validateTemplateField(field), field.path("_ui").toString());
    }
  }

  @Test
  void aLinkFieldRefusesTheInactiveFlag() throws Exception {
    ObjectNode link = inlineBranchField();
    ((ObjectNode) link.get("_ui")).put("inputType", "link");
    link.putObject("_valueConstraints").put("requiredValue", false).put("includeInactive", true);
    ValidationReport report = validator.validateTemplateField(link);
    assertInvalid(report, "link");
    assertTrue(report.getFindings().stream().anyMatch(f ->
        "/_valueConstraints/includeInactive".equals(f.path())), () -> report.getFindings().toString());
  }

  @Test
  void aBoundLiteralSnapshotNamesTheInactiveFlagAsForeign() {
    for (ObjectNode field : List.of(boundTextField(), boundNumericField(), boundTemporalField(),
        boundBooleanField(), boundDurationField())) {
      ((ObjectNode) field.get("_valueConstraints")).put("includeInactive", true);
      CedarValidationReport report = CedarValidationReport.newEmptyReport();
      ValueConstraintValidation.validateSchemaBindingsAndVersions(field, "", report);
      assertTrue(report.getFindings().stream().anyMatch(f -> "valueConstraintBinding".equals(f.code())
              && "/_valueConstraints/includeInactive".equals(f.path())),
          () -> field.path("_ui") + " " + report.getFindings());
    }
  }

  @Test
  void aBoundControlledTermFieldAcceptsTheOperatorAndTheFlag() throws Exception {
    ObjectNode field = boundBranchField();
    fieldBranch(field).put("operator", "descendant-leaf");
    ((ObjectNode) field.get("_valueConstraints")).put("includeInactive", true);
    assertValid(validator.validateTemplateField(field));
  }

  // ---- Snapshot parity against the source definition ----

  @Test
  void aSnapshotThatCopiesTheOperatorAndTheFlagAgreesWithItsSource() {
    for (String operator : OPERATORS) {
      ObjectNode definition = validBranchDefinition();
      definitionBranch(definition).put("operator", operator);
      ((ObjectNode) definition.get("_valueConstraints")).put("includeInactive", true);
      ObjectNode field = boundBranchField();
      fieldBranch(field).put("operator", operator);
      ((ObjectNode) field.get("_valueConstraints")).put("includeInactive", true);
      assertTrue(ValueConstraintBindingValidator.verifyBindingAgainstSource(field, definition, "").isEmpty(),
          operator);
    }
  }

  @Test
  void anExplicitFalseFlagAgreesWithAnAbsentOne() {
    ObjectNode definition = validBranchDefinition();
    ((ObjectNode) definition.get("_valueConstraints")).put("includeInactive", false);
    assertTrue(ValueConstraintBindingValidator.verifyBindingAgainstSource(boundBranchField(), definition, "")
        .isEmpty());

    ObjectNode field = boundBranchField();
    ((ObjectNode) field.get("_valueConstraints")).put("includeInactive", false);
    assertTrue(ValueConstraintBindingValidator.verifyBindingAgainstSource(field, validBranchDefinition(), "")
        .isEmpty());
  }

  @Test
  void aSnapshotThatDropsOrAddsTheFlagDisagreesWithItsSource() {
    ObjectNode definition = validBranchDefinition();
    ((ObjectNode) definition.get("_valueConstraints")).put("includeInactive", true);
    assertMismatchAt(ValueConstraintBindingValidator.verifyBindingAgainstSource(boundBranchField(), definition, ""),
        "/_valueConstraints/includeInactive");

    ObjectNode field = boundBranchField();
    ((ObjectNode) field.get("_valueConstraints")).put("includeInactive", true);
    assertMismatchAt(ValueConstraintBindingValidator.verifyBindingAgainstSource(field, validBranchDefinition(), ""),
        "/_valueConstraints/includeInactive");

    ObjectNode stringFlag = boundBranchField();
    ((ObjectNode) stringFlag.get("_valueConstraints")).put("includeInactive", "false");
    assertMismatchAt(ValueConstraintBindingValidator.verifyBindingAgainstSource(stringFlag, validBranchDefinition(),
        ""), "/_valueConstraints/includeInactive");
  }

  @Test
  void aSnapshotThatChangesDropsOrAddsTheOperatorDisagreesWithItsSource() {
    ObjectNode definition = validBranchDefinition();
    definitionBranch(definition).put("operator", "descendant-of");

    ObjectNode dropped = boundBranchField();
    assertMismatchAt(ValueConstraintBindingValidator.verifyBindingAgainstSource(dropped, definition, ""),
        "/_valueConstraints/branches");

    ObjectNode changed = boundBranchField();
    fieldBranch(changed).put("operator", "descendant-leaf");
    assertMismatchAt(ValueConstraintBindingValidator.verifyBindingAgainstSource(changed, definition, ""),
        "/_valueConstraints/branches");

    ObjectNode added = boundBranchField();
    fieldBranch(added).put("operator", "descendant-of");
    assertMismatchAt(ValueConstraintBindingValidator.verifyBindingAgainstSource(added, validBranchDefinition(), ""),
        "/_valueConstraints/branches");
  }

  @Test
  void theProjectionCarriesTheOperatorOntoTheBranchAndTheFlagOntoTheRules() {
    ObjectNode definition = validBranchDefinition();
    definitionBranch(definition).put("operator", "descendant-of");
    ((ObjectNode) definition.get("_valueConstraints")).put("includeInactive", true);
    ObjectNode projected = ValueConstraintBindingValidator.projectDefinitionRules(definition.get("_valueConstraints"));
    assertEquals("descendant-of", projected.path("branches").get(0).path("operator").asText());
    assertTrue(projected.path("includeInactive").booleanValue());

    ObjectNode plain = ValueConstraintBindingValidator.projectDefinitionRules(
        validBranchDefinition().get("_valueConstraints"));
    assertFalse(plain.path("branches").get(0).has("operator"));
    assertFalse(plain.has("includeInactive"));
  }

  @Test
  void aRetainedBindingCannotChangeTheOperatorOrTheFlag() {
    ObjectNode prior = boundBranchField();
    fieldBranch(prior).put("operator", "descendant-of");
    ((ObjectNode) prior.get("_valueConstraints")).put("includeInactive", true);

    ObjectNode unchanged = prior.deepCopy();
    ((ObjectNode) unchanged.get("_valueConstraints")).put("requiredValue", true);
    assertTrue(ValueConstraintBindingValidator.verifyRetainedBindings(prior, unchanged, "").isEmpty());

    ObjectNode changedOperator = prior.deepCopy();
    fieldBranch(changedOperator).put("operator", "is-a");
    assertMismatchAt(ValueConstraintBindingValidator.verifyRetainedBindings(prior, changedOperator, ""),
        "/_valueConstraints/branches");

    ObjectNode droppedFlag = prior.deepCopy();
    ((ObjectNode) droppedFlag.get("_valueConstraints")).remove("includeInactive");
    assertMismatchAt(ValueConstraintBindingValidator.verifyRetainedBindings(prior, droppedFlag, ""),
        "/_valueConstraints/includeInactive");
  }

  // ---- Fixtures ----

  private static ObjectNode definitionBranch(ObjectNode definition) {
    return (ObjectNode) definition.path("_valueConstraints").path("values").get(0);
  }

  private static ObjectNode fieldBranch(ObjectNode field) {
    return (ObjectNode) field.path("_valueConstraints").path("branches").get(0);
  }

  private static ObjectNode boundTemporalField() {
    ObjectNode field = boundTextField();
    ((ObjectNode) field.get("_ui")).put("inputType", "temporal").put("temporalGranularity", "day");
    field.putObject("_valueConstraints").put("temporalType", "xsd:date").put("requiredValue", false);
    return field;
  }

  private static ObjectNode boundBooleanField() {
    ObjectNode field = boundTextField();
    field.putObject("_ui").put("inputType", "boolean");
    field.putObject("_valueConstraints").put("booleanType", "xsd:boolean").put("requiredValue", false);
    ObjectNode props = field.putObject("properties");
    props.putObject("@type").put("type", "string").put("format", "uri");
    props.putObject("@value").putArray("type").add("boolean").add("null");
    return field;
  }

  private static ObjectNode boundDurationField() {
    ObjectNode field = boundTextField();
    field.putObject("_ui").put("inputType", "duration");
    field.putObject("_valueConstraints").put("durationType", "xsd:duration").put("requiredValue", false);
    return field;
  }

  private static void assertMismatchAt(List<ValidationFinding> findings, String path) {
    assertTrue(findings.stream().anyMatch(f -> "bindingSnapshotMismatch".equals(f.code()) && path.equals(f.path())),
        () -> "Expected a snapshot mismatch at " + path + " in " + findings);
  }

  private static void assertValid(ValidationReport report) {
    assertEquals("true", report.getValidationStatus(), () -> report.getErrors().toString());
    assertTrue(report.canSave());
  }

  private static void assertInvalid(ValidationReport report, String label) {
    assertEquals("false", report.getValidationStatus(), label);
    assertFalse(report.canSave(), label);
  }
}
