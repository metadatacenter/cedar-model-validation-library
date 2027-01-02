package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metadatacenter.model.validation.report.ValidationReport;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

public class TemplateFieldValidationTest extends BaseValidationTest {

  private static ObjectMapper jsonObjectMapper = new ObjectMapper();

  private ModelValidator modelValidator;

  @BeforeEach
  public void createNewValidator() {
    modelValidator = new CedarValidator();
  }

  private ValidationReport runValidation(String templateDocument) {
    try {
      JsonNode templateNode = jsonObjectMapper.readTree(templateDocument);
      return modelValidator.validateTemplateField(templateNode);
    } catch (Exception e) {
      throw new RuntimeException("Programming error", e);
    }
  }

  @Test
  public void shouldAcceptObjectShapedStandaloneMultiSelectList() throws Exception {
    JsonNode arrayField = jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("fields/list-field-multi-selection.json"));
    ObjectNode objectField = (ObjectNode) arrayField.path("items").deepCopy();

    ValidationReport validationReport = modelValidator.validateTemplateField(objectField);

    assertValidationStatus(validationReport, "true");
  }

  // The fixture holds the array a multiple-choice list takes inside a parent. A standalone field is
  // never declared that way, so the same document read as a standalone field is refused.
  @Test
  public void shouldRejectArrayShapedStandaloneMultiSelectList() {
    String fieldString = TestResourcesUtils.getStringContent("fields/list-field-multi-selection.json");

    ValidationReport validationReport = runValidation(fieldString);

    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "/type: does not have a value in the enumeration ['object']", "/type");
  }

  @Test
  public void shouldPassTextField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassTextFieldWithMinMaxLengthConstraint() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field-minmax-length.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassTextFieldWithDefaultValueConstraint() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field-default-value.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassTextFieldWithQuestions() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field-with-questions.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }



  @Test
  public void shouldPassNumericFielddWithDecimalPlaceConstraint() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/numeric-field-decimal-place.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassNumericFielddWithMinMaxValueConstraint() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/numeric-field-minmax-value.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassNumericFielddWithNumberTypeConstraint() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/numeric-field-number-type.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassNumericFieldWithUnitOfMeasureConstraint() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/numeric-field-unit-of-measure.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldRejectRawNestOnMultiInstanceField() throws Exception {
    ObjectNode field = (ObjectNode) jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("fields/checkbox-field.json"));
    ObjectNode item = (ObjectNode) field.path("items");
    item.putObject("@nest").put("extension", "retained");
    assertValidationStatus(modelValidator.validateTemplateField(field), "false");
    item.put("@nest", "not an object");
    assertValidationStatus(modelValidator.validateTemplateField(field), "false");
  }

  @Test
  public void shouldPassCheckboxField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/checkbox-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassTemporalField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/temporal-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassEmailField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/email-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassImageField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/image-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassSingleSelectionListField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/list-field-single-selection.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassNumericField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/numeric-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassParagraphField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/paragraph-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassPhoneField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/phone-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassRadioField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/radio-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassRichTextField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/rich-text-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassVideoField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/video-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassLinkField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/link-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldFailLinkFieldMissingValueConstraintsAgainstTheIriFieldMetaSchema() {
    String fieldString = TestResourcesUtils.getStringContent("fields/link-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/_valueConstraints");
    ValidationReport validationReport = runValidation(fieldString);
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['_valueConstraints'])", "/");
    assertThat(printReason(validationReport), validationReport.getErrors().iterator().next().getAdditionalInfo()
        .get("schemaFile"), is("iri-field-meta-schema.json"));
  }

  @Test
  public void shouldCheckAFieldWithoutUiAgainstTheLiteralFieldMetaSchema() {
    // Without an input type nothing marks the field as an IRI field, so it is held to the literal shape.
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/_ui");
    ValidationReport validationReport = runValidation(fieldString);
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['_ui'])", "/");
    assertThat(printReason(validationReport), validationReport.getErrors().iterator().next().getAdditionalInfo()
        .get("schemaFile"), is("literal-field-meta-schema.json"));
  }

  @Test
  public void shouldPassRorField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/ror-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassOrcidField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/orcid-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassControlledTextField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/controlled-text-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  // An ontology entry names its ontology by acronym and, optionally, its canonical IRI. The service
  // address in uri is optional: newly written entries leave it out, and stored entries that carry it
  // stay valid.
  @Test
  public void shouldPassOntologyEntryWithoutServiceAddress() throws Exception {
    ObjectNode field = controlledFieldWithOntology();
    ValidationReport validationReport = modelValidator.validateTemplateField(field);
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassLegacyOntologyEntryWithServiceAddress() throws Exception {
    ObjectNode field = controlledFieldWithOntology();
    ObjectNode ontology = (ObjectNode) field.path("_valueConstraints").path("ontologies").get(0);
    ontology.put("uri", "https://data.bioontology.org/ontologies/DOID");
    assertValidationStatus(modelValidator.validateTemplateField(field), "true");

    ontology.remove("acronym");
    ontology.put("uri", "http://purl.obolibrary.org/obo/doid.owl");
    assertValidationStatus(modelValidator.validateTemplateField(field), "true");
  }

  @Test
  public void shouldRejectOntologyEntryWithNeitherAcronymNorServiceAddress() throws Exception {
    ObjectNode field = controlledFieldWithOntology();
    ((ObjectNode) field.path("_valueConstraints").path("ontologies").get(0)).remove("acronym");
    assertValidationStatus(modelValidator.validateTemplateField(field), "false");
  }

  private static ObjectNode controlledFieldWithOntology() throws Exception {
    ObjectNode field = (ObjectNode) jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("fields/controlled-text-field.json"));
    ObjectNode constraints = (ObjectNode) field.path("_valueConstraints");
    constraints.putArray("branches");
    constraints.putArray("ontologies").addObject()
        .put("acronym", "DOID")
        .put("name", "Human Disease Ontology")
        .put("numTerms", 11000)
        .put("iri", "http://purl.obolibrary.org/obo/doid")
        .put("sourceSystem", "bioportal");
    return field;
  }

  @Test
  public void shouldPassControlledTextFieldWithDefaultValueConstraint() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/controlled-text-field-default-value.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldRefuseControlledTextFieldWithActions() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/controlled-text-field-actions.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
  }

  @Test
  public void shouldRefusePopulatedReservedArray() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/controlled-text-cde-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
  }

  @Test
  public void shouldPassAttributeValueField() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/attribute-value-field.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassSectionBreak() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/section-break.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassPageBreak() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/page-break.json");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldPassFieldWithActions() {
    String fieldString = TestResourcesUtils.getStringContent("fields/SampleFieldWithActions.json");
    ValidationReport validationReport = runValidation(fieldString);
    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldFailMissingContext() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/@context");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['@context'])", "/");
  }

  @Test
  public void shouldFailMissingId() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/@id");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['@id'])", "/");
  }

  @Test
  public void shouldFailMissingType() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/@type");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['@type'])", "/");
  }

  @Test
  public void shouldFailMissingJsonType() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/type");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['type'])", "/");
  }

  @Test
  public void shouldFailMissingTitle() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/title");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['title'])", "/");
  }

  @Test
  public void shouldFailMissingDescription() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/description");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['description'])", "/");
  }

  @Test
  public void shouldFailMissingUi() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/_ui");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['_ui'])", "/");
  }

  @Test
  public void shouldFailMissingSchemaName() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/schema:name");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['schema:name'])", "/");
  }

  @Test
  public void shouldFailMissingSchemaDescription() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/schema:description");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['schema:description'])", "/");
  }

  @Test
  public void shouldFailMissingUi_InputType() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/_ui/inputType");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['inputType'])", "/_ui");
  }

  @Test
  public void shouldFailMissingProperties() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/properties");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['properties'])", "/");
  }

  @Test
  public void shouldFailMissingValueConstraints() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/_valueConstraints");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['_valueConstraints'])", "/");
  }

  @Test
  public void shouldFailMissingCreatedOn() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/pav:createdOn");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['pav:createdOn'])", "/");
  }

  @Test
  public void shouldFailMissingCreatedBy() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/pav:createdBy");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['pav:createdBy'])", "/");
  }

  @Test
  public void shouldFailMissingLastUpdatedOn() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/pav:lastUpdatedOn");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['pav:lastUpdatedOn'])", "/");
  }

  @Test
  public void shouldFailMissingModifiedBy() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/oslc:modifiedBy");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['oslc:modifiedBy'])", "/");
  }

  @Test
  public void shouldFailMissingAdditionalProperties() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/additionalProperties");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['additionalProperties'])", "/");
  }

  @Test
  public void shouldFailMissingSchema() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/$schema");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['$schema'])", "/");
  }

  @Test
  public void shouldFailMissingProperties_Value() {
    // Arrange
    String fieldString = TestResourcesUtils.getStringContent("fields/text-field.json");
    fieldString = JsonUtils.removeFieldFromDocument(fieldString, "/properties/@value");
    // Act
    ValidationReport validationReport = runValidation(fieldString);
    // Assert
    assertValidationStatus(validationReport, "false");
    assertValidationMessage(validationReport, "object has missing required properties (['@value'])", "/properties");
  }
  // The boolean field was removed from the model, and with it the only shapes that ever needed a
  // null or bare-boolean defaultValue, a nullEnabled flag, or a labels map. A literal field's
  // defaultValue is a string or a term object, and nothing else.

  @Test
  public void shouldPassTextFieldWithStringDefaultValue() throws Exception {
    ObjectNode field = readTextField();
    valueConstraintsOf(field).put("defaultValue", "a default");

    ValidationReport validationReport = modelValidator.validateTemplateField(field);

    assertValidationStatus(validationReport, "true");
  }

  @Test
  public void shouldFailNullDefaultValue() throws Exception {
    ObjectNode field = readTextField();
    valueConstraintsOf(field).putNull("defaultValue");

    ValidationReport validationReport = modelValidator.validateTemplateField(field);

    assertValidationStatus(validationReport, "false");
  }

  @Test
  public void shouldFailBooleanDefaultValue() throws Exception {
    ObjectNode field = readTextField();
    valueConstraintsOf(field).put("defaultValue", true);

    ValidationReport validationReport = modelValidator.validateTemplateField(field);

    assertValidationStatus(validationReport, "false");
  }

  @Test
  public void shouldFailNullEnabledConstraint() throws Exception {
    ObjectNode field = readTextField();
    valueConstraintsOf(field).put("nullEnabled", true);

    ValidationReport validationReport = modelValidator.validateTemplateField(field);

    assertValidationStatus(validationReport, "false");
  }

  @Test
  public void shouldFailLabelsConstraint() throws Exception {
    ObjectNode field = readTextField();
    valueConstraintsOf(field).putObject("labels").put("true", "Yes").put("false", "No");

    ValidationReport validationReport = modelValidator.validateTemplateField(field);

    assertValidationStatus(validationReport, "false");
  }

  private ObjectNode readTextField() throws Exception {
    return (ObjectNode) jsonObjectMapper.readTree(
        TestResourcesUtils.getStringContent("fields/text-field.json"));
  }

  private ObjectNode valueConstraintsOf(ObjectNode field) {
    return (ObjectNode) field.path("_valueConstraints");
  }
}
