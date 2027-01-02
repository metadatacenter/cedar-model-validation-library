package org.metadatacenter.model.validation;

import com.fasterxml.jackson.core.JsonPointer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.base.Strings;
import com.google.common.collect.Multimap;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import org.jspecify.annotations.Nullable;
import org.metadatacenter.model.core.CedarConstants;
import org.metadatacenter.model.validation.internal.FgeCompatFormats;
import org.metadatacenter.model.validation.internal.Jackson3Trees;
import org.metadatacenter.model.core.CedarModelVocabulary;
import org.metadatacenter.model.validation.internal.ChildShapeReport;
import org.metadatacenter.model.validation.internal.ParsedProcessingMessage;
import org.metadatacenter.model.validation.internal.SchemaResources;
import org.metadatacenter.model.validation.report.CedarValidationReport;
import org.metadatacenter.model.validation.report.ErrorItem;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.io.IOException;
import java.time.DateTimeException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.google.common.base.Preconditions.checkNotNull;

public class CedarValidator implements ModelValidator {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  // CEDAR meta-schemas and template-derived instance schemas are JSON Schema Draft-04. Format
  // assertion is enabled explicitly so that the `uri` and `date-time` formats the meta-schemas
  // declare are enforced; the registry supplies FGE-compatible checkers for those two formats so
  // that assertion accepts exactly what the former engine accepted.
  private static final SchemaRegistry SCHEMA_REGISTRY = FgeCompatFormats.REGISTRY;

  private static final String JSON_SCHEMA_PROPERTIES = "properties";
  private static final String JSON_SCHEMA_TYPE = "type";
  private static final String JSON_SCHEMA_ITEMS = "items";
  private static final String JSON_SCHEMA_MIN_ITEMS = "minItems";

  private static final String JSON_SCHEMA_ARRAY = "array";

  private static final String JSON_LD_TYPE = "@type";

  private static final String INPUT_TYPE_LINK = "link";
  private static final String INPUT_TYPE_EXT_ROR = "ext-ror";
  private static final String INPUT_TYPE_EXT_ORCID = "ext-orcid";
  private static final String INPUT_TYPE_EXT_PFAS = "ext-pfas";
  private static final String INPUT_TYPE_EXT_RRID = "ext-rrid";
  private static final String INPUT_TYPE_EXT_PUBMED = "ext-pubmed";
  private static final String INPUT_TYPE_EXT_NIH_GRANT_ID = "ext-nih-grant-id";
  private static final String INPUT_TYPE_EXT_DOI = "ext-doi";

  private static Set<String> IRI_INPUT_TYPES = Set.of(INPUT_TYPE_LINK, INPUT_TYPE_EXT_ROR,
      INPUT_TYPE_EXT_ORCID, INPUT_TYPE_EXT_PFAS, INPUT_TYPE_EXT_RRID, INPUT_TYPE_EXT_PUBMED,
      INPUT_TYPE_EXT_NIH_GRANT_ID, INPUT_TYPE_EXT_DOI);

  private static final String INPUT_TYPE_ATTRIBUTE_VALUE = "attribute-value";
  private static final String INPUT_TYPE_CHECK_BOX = "checkbox";
  private static final String INPUT_TYPE_LIST = "list";
  private static final String VALUE_CONSTRAINTS = "_valueConstraints";
  private static final String MULTIPLE_CHOICE = "multipleChoice";
  private static final String PAV_VERSION = "pav:version";
  private static final String PAV_PREVIOUS_VERSION = "pav:previousVersion";

  private static final Set<String> PROVENANCE_TIMESTAMPS = Set.of("pav:createdOn", "pav:lastUpdatedOn");
  private static final String ANNOTATIONS = "_annotations";
  private static final String JSON_LD_CONTEXT = "@context";

  private static final Set<String> NON_SERIALIZING_INPUT_TYPES = Set.of(
      "page-break", "section-break", "richtext", "image", "youtube", "attribute-value");

  private static final Set<String> NO_INSTANCE_TYPE_INPUT_TYPES = Set.of(
      "numeric", "temporal", "duration", "boolean",
      "page-break", "section-break", "richtext", "image", "youtube", "attribute-value");

  private static final Map<String, String> TERM_TYPES = Map.of(
      "schema:isBasedOn", "@id", "pav:derivedFrom", "@id", "pav:createdBy", "@id", "oslc:modifiedBy", "@id",
      "pav:createdOn", "xsd:dateTime", "pav:lastUpdatedOn", "xsd:dateTime", "schema:name", "xsd:string",
      "schema:description", "xsd:string", "rdfs:label", "xsd:string", "skos:notation", "xsd:string");
  private static final Map<String, String> PREFIXES = Map.of(
      "schema", "http://schema.org/", "xsd", "http://www.w3.org/2001/XMLSchema#",
      "pav", "http://purl.org/pav/", "oslc", "http://open-services.net/ns/core#",
      "rdfs", "http://www.w3.org/2000/01/rdf-schema#", "skos", "http://www.w3.org/2004/02/skos/core#");

  private final JsonPointer startingLocation;

  public CedarValidator() {
    this("/");
  }

  public CedarValidator(String startingLocation) {
    checkNotNull(startingLocation);
    this.startingLocation = JsonPointer.compile(startingLocation);
  }

  public ValidationReport validateTemplate(JsonNode templateNode) throws IOException {
    CedarValidationReport report = CedarValidationReport.newEmptyReport();
    try {
      doTemplateValidation(templateNode, startingLocation);
    } catch (CedarModelValidationException thrownException) {
      collectErrorMessages(thrownException, templateNode, report);
    }
    collectSchemaPropertyIriErrors(templateNode, "", report);
    collectInherentlyMultipleFieldErrors(templateNode, "", report);
    collectDerivedFromErrors(templateNode, "", report);
    collectChildKeyErrors(templateNode, true, "", report);
    collectLinkDefaultErrors(templateNode, "", report);
    collectFieldInstanceTypeErrors(templateNode, "", report);
    collectSchemaIdentifierErrors(templateNode, "", true, report);
    collectVersionErrors(templateNode, "", report);
    FieldValueValidation.validateSchema(templateNode, "", report);
    ValueConstraintValidation.validateSchemaBindingsAndVersions(templateNode, "", report);
    collectTimestampErrors(templateNode, "", report);
    collectAnnotationErrors(templateNode, "", AnnotationScope.SCHEMA, report);
    return report;
  }

  public ValidationReport validateTemplateElement(JsonNode elementNode) throws IOException {
    CedarValidationReport report = CedarValidationReport.newEmptyReport();
    try {
      doElementValidation(elementNode, startingLocation);
    } catch (CedarModelValidationException thrownException) {
      collectErrorMessages(thrownException, elementNode, report);
    }
    collectSchemaPropertyIriErrors(elementNode, "", report);
    collectInherentlyMultipleFieldErrors(elementNode, "", report);
    collectDerivedFromErrors(elementNode, "", report);
    collectChildKeyErrors(elementNode, false, "", report);
    collectLinkDefaultErrors(elementNode, "", report);
    collectFieldInstanceTypeErrors(elementNode, "", report);
    collectSchemaIdentifierErrors(elementNode, "", true, report);
    collectVersionErrors(elementNode, "", report);
    FieldValueValidation.validateSchema(elementNode, "", report);
    ValueConstraintValidation.validateSchemaBindingsAndVersions(elementNode, "", report);
    collectTimestampErrors(elementNode, "", report);
    collectAnnotationErrors(elementNode, "", AnnotationScope.SCHEMA, report);
    return report;
  }

  public ValidationReport validateTemplateField(JsonNode fieldNode) throws IOException {
    CedarValidationReport report = CedarValidationReport.newEmptyReport();
    try {
      doFieldValidation(fieldNode, startingLocation);
    } catch (CedarModelValidationException thrownException) {
      collectErrorMessages(thrownException, fieldNode, report);
    }
    collectDerivedFromErrors(fieldNode, "", report);
    collectAttributeValueMinimumError(fieldNode, "", report);
    collectLinkDefaultErrors(fieldNode, "", report);
    collectFieldInstanceTypeErrors(fieldNode, "", report);
    collectSchemaIdentifierErrors(fieldNode, "", true, report);
    collectVersionErrors(fieldNode, "", report);
    FieldValueValidation.validateSchema(fieldNode, "", report);
    ValueConstraintValidation.validateSchemaBindingsAndVersions(fieldNode, "", report);
    collectTimestampErrors(fieldNode, "", report);
    collectAnnotationErrors(fieldNode, "", AnnotationScope.SCHEMA, report);
    return report;
  }

  @Override
  public ValidationReport validateValueConstraint(JsonNode valueConstraintNode) throws IOException {
    CedarValidationReport report = CedarValidationReport.newEmptyReport();
    try {
      doValueConstraintValidation(valueConstraintNode, startingLocation);
    } catch (CedarModelValidationException thrownException) {
      collectErrorMessages(thrownException, valueConstraintNode, report);
    }
    collectDerivedFromErrors(valueConstraintNode, "", report);
    collectSchemaIdentifierErrors(valueConstraintNode, "", true, report);
    collectVersionErrors(valueConstraintNode, "", report);
    collectTimestampErrors(valueConstraintNode, "", report);
    collectAnnotationErrors(valueConstraintNode, "", AnnotationScope.SCHEMA, report);
    ValueConstraintValidation.validateDefinition(valueConstraintNode, "", report);
    return report;
  }

  public ValidationReport validateTemplateInstance(JsonNode templateInstance, JsonNode instanceSchema)
      throws IOException {
    CedarValidationReport report = CedarValidationReport.newInstanceReport();
    JsonNode judgedSchema = TermProvenancePolicy.declared(instanceSchema);
    try {
      doInstanceValidation(templateInstance, judgedSchema, startingLocation);
    } catch (CedarModelValidationException thrownException) {
      collectInstanceErrors(thrownException, judgedSchema, report);
    }
    TermProvenancePolicy.collectErrors(templateInstance, instanceSchema, "", report);
    collectContainerErrors(templateInstance, instanceSchema, "", report);
    collectDerivedFromErrors(templateInstance, "", report);
    collectInstanceIdentifierErrors(templateInstance, report);
    FieldValueValidation.validateInstance(templateInstance, instanceSchema, "", report);
    collectTimestampErrors(templateInstance, "", report);
    collectAnnotationErrors(templateInstance, "", AnnotationScope.INSTANCE, report);
    collectInstanceTypeErrors(templateInstance, "", report);
    return report;
  }

  public ValidationReport validateElementInstance(JsonNode elementInstance, JsonNode elementSchema)
      throws IOException {
    CedarValidationReport report = CedarValidationReport.newInstanceReport();
    JsonNode judgedSchema = TermProvenancePolicy.declared(elementSchema);
    try {
      doInstanceValidation(elementInstance, judgedSchema, startingLocation);
    } catch (CedarModelValidationException thrownException) {
      collectInstanceErrors(thrownException, judgedSchema, report);
    }
    TermProvenancePolicy.collectErrors(elementInstance, elementSchema, "", report);
    collectElementOccurrenceIdErrors(elementInstance, "", report);
    collectContainerErrors(elementInstance, elementSchema, "", report);
    FieldValueValidation.validateInstance(elementInstance, elementSchema, "", report);
    collectDerivedFromErrors(elementInstance, "", report);
    collectTimestampErrors(elementInstance, "", report);
    collectAnnotationErrors(elementInstance, "", AnnotationScope.INSTANCE, report);
    collectInstanceTypeErrors(elementInstance, "", report);
    return report;
  }

  private static void doValidation(JsonNode schemaNode, JsonNode instanceNode, JsonPointer location)
      throws CedarModelValidationException {
    doValidation(schemaNode, instanceNode, location, null);
  }

  private static void doValidation(JsonNode schemaNode, JsonNode instanceNode, JsonPointer location,
                                   @Nullable String schemaResourceName) throws CedarModelValidationException {
    Schema schema = SCHEMA_REGISTRY.getSchema(Jackson3Trees.copySchema(schemaNode));
    List<Error> messages = schema.validate(Jackson3Trees.copy(instanceNode));
    if (!messages.isEmpty()) {
      throw newCedarModelValidationException(messages, location, schemaResourceName);
    }
  }

  private void doTemplateValidation(JsonNode templateNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    validateTemplate(templateNode, location);
    checkUserSpecifiedFieldsRecursively(templateNode, location);
  }

  private void doElementValidation(JsonNode elementNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    validateTemplateElement(elementNode, location);
    checkUserSpecifiedFieldsRecursively(elementNode, location);
  }

  private void doFieldValidation(JsonNode fieldNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    validateNodeStructureAgainstFieldSchema(fieldNode, location);
  }

  private void doValueConstraintValidation(JsonNode valueConstraintNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    validateResource(SchemaResources.VALUE_CONSTRAINT_META_SCHEMA, valueConstraintNode, location);
  }

  private void doInstanceValidation(JsonNode instanceDocument, JsonNode instanceSchema, JsonPointer location)
      throws CedarModelValidationException, IOException {
    doValidation(instanceSchema, instanceDocument, location);
  }

  private void checkUserSpecifiedFieldsRecursively(JsonNode resourceNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    JsonNode propertiesNode = resourceNode.get(JSON_SCHEMA_PROPERTIES);
    for (Iterator<String> iter = propertiesNode.fieldNames(); iter.hasNext(); ) {
      String fieldItem = iter.next();
      if (isUserSpecifiedField(fieldItem)) {
        JsonNode fieldNode = propertiesNode.get(fieldItem);
        JsonPointer fieldLocation = createJsonPointer(location, getFieldPath(fieldItem));
        validateUserSpecifiedField(fieldNode, fieldLocation);
      }
    }
  }

  private void validateUserSpecifiedField(JsonNode fieldNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    if (isMultiInstanceTemplateField(fieldNode)) {
      validateMultiInstanceTemplateField(fieldNode, location);
    } else {
      if (isUsingMultipleOption(fieldNode)) {
        validateFieldWithMultipleOption(fieldNode, location);
      } else {
        validateFieldWithoutMultipleOption(fieldNode, location);
      }
    }
  }

  private void validateFieldWithMultipleOption(JsonNode fieldNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    JsonNode resourceNode = fieldNode.get(JSON_SCHEMA_ITEMS);
    JsonPointer newLocation = createJsonPointer(location, "/items");
    if (isTemplateElement(resourceNode)) {
      checkUserSpecifiedFieldsRecursively(resourceNode, newLocation);
    } else {
      validateTemplateField(resourceNode, newLocation);
    }
  }

  private void validateFieldWithoutMultipleOption(JsonNode resourceNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    if (isTemplateElement(resourceNode)) {
      checkUserSpecifiedFieldsRecursively(resourceNode, location);
    } else {
      validateTemplateField(resourceNode, location);
    }
  }

  private void validateTemplateField(JsonNode fieldNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    if (isStaticTemplateField(fieldNode)) {
      validateStaticTemplateField(fieldNode, location);
    } else {
      validateIRIorLiteralTemplateField(fieldNode, location);
    }
  }

  private void validateTemplate(JsonNode templateNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    validateResource(SchemaResources.TEMPLATE_META_SCHEMA, templateNode, location);
  }

  private void validateTemplateElement(JsonNode templateElementNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    validateResource(SchemaResources.ELEMENT_META_SCHEMA, templateElementNode, location);
  }

  private void validateNodeStructureAgainstFieldSchema(JsonNode fieldNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    if (isStaticTemplateField(fieldNode)) {
      validateStaticTemplateField(fieldNode, location);
    } else if (isMultiInstanceTemplateField(fieldNode)) {
      validateMultiInstanceTemplateField(fieldNode, location);
    } else {
      validateIRIorLiteralTemplateField(fieldNode, location);
    }
  }

  private void validateIRIorLiteralTemplateField(JsonNode fieldNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    if (isIRIField(fieldNode)) {
      validateResource(SchemaResources.IRI_FIELD_META_SCHEMA, fieldNode, location);
    } else {
      validateResource(SchemaResources.LITERAL_FIELD_META_SCHEMA, fieldNode, location);
    }
  }

  private void validateMultiInstanceTemplateField(JsonNode fieldNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    validateResource(SchemaResources.MULTI_INSTANCE_FIELD_META_SCHEMA, fieldNode, location);
  }

  private void validateStaticTemplateField(JsonNode fieldNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    validateResource(SchemaResources.STATIC_FIELD_SCHEMA, fieldNode, location);
  }

  private void validateResource(String schemaFile, JsonNode resourceNode, JsonPointer location)
      throws CedarModelValidationException, IOException {
    final JsonNode schemaNode = loadSchemaFromFile(schemaFile);
    doValidation(schemaNode, resourceNode, location, schemaFile);
  }

  /**
   * The meta-schema's errors, with each defective child of a template or element reported on its own
   * terms rather than as the failure of every shape a child may take. {@link ChildShapeReport} says how.
   */
  private void collectErrorMessages(CedarModelValidationException exception, JsonNode artifact,
                                    final CedarValidationReport report) throws IOException {
    Multimap<JsonPointer, Error> errorDetails = exception.getDetails();
    String schemaResourceName = exception.getSchemaResourceName();
    List<ChildShapeReport.Located> located = new ArrayList<>();
    for (JsonPointer errorLocation : errorDetails.keySet()) {
      for (Error validationMessage : errorDetails.get(errorLocation)) {
        ParsedProcessingMessage parsedMessage = new ParsedProcessingMessage(validationMessage, schemaResourceName);
        for (ParsedProcessingMessage.ReportItem reportItem : parsedMessage.getReportItems()) {
          located.add(new ChildShapeReport.Located(createLocation(errorLocation.toString(), reportItem.getLocation()),
              validationMessage.getKeyword(), reportItem.getMessage(), reportItem.getSchemaPointer()));
        }
      }
    }
    if (schemaResourceName != null && artifact != null) {
      located = new ChildShapeReport(loadSchemaFromFile(schemaResourceName), schemaResourceName, SCHEMA_REGISTRY,
          CedarValidator::isUserSpecifiedField)
          .report(artifact, startingLocation.toString().equals("/") ? "" : startingLocation.toString(), located);
    }
    for (ChildShapeReport.Located error : located) {
      String messageText = error.message() != null ? error.message() : "";
      ErrorItem errorItem = createErrorItem(messageText, error.location(), schemaResourceName, error.schemaPointer());
      String code = error.keyword().equals("childShape") ? "childShape"
          : error.keyword().equals("required") ? "missingProperty" : "valueShape";
      report.addFinding(new ValidationFinding(code, ValidationFinding.Category.STRUCTURAL, error.location(),
          messageText), errorItem);
    }
  }

  private void collectInstanceErrors(CedarModelValidationException exception, JsonNode schema,
                                      CedarValidationReport report) {
    for (JsonPointer base : exception.getDetails().keySet()) {
      for (Error message : exception.getDetails().get(base)) {
        for (var item : new ParsedProcessingMessage(message, exception.getSchemaResourceName()).getReportItems()) {
          String path = createLocation(base.toString(), item.getLocation());
          String keyword = message.getKeyword();
          JsonNode position = schemaAtInstancePath(schema, message.getInstanceLocation().toString());
          var category = ValidationFinding.Category.STRUCTURAL;
          String code = keyword.equals("required") ? "missingProperty" : "valueShape";
          // Only declared field answers and child occurrence arrays can carry value-quality keywords.
          // A required property or @type array remains structural even beside a quality violation.
          if ((keyword.equals("minItems") || keyword.equals("maxItems"))
              && FieldValueValidation.isChild(position) && position.path("items").isObject()) {
            code = keyword;
            category = ValidationPolicy.category(code);
          } else if (message.getInstanceLocation().toString().endsWith("/@value")) {
            JsonNode owner = schemaAtInstancePath(schema, message.getInstanceLocation().toString()
                .substring(0, message.getInstanceLocation().toString().length() - 7));
            if (FieldValueValidation.isChild(owner) && Set.of("minLength", "maxLength", "pattern", "enum").contains(keyword)) {
              code = keyword.equals("pattern") ? "regex" : keyword.equals("enum") ? "choiceMembership" : keyword;
              category = ValidationPolicy.category(code);
            }
          }
          String messageText = item.getMessage() != null ? item.getMessage() : "";
          report.addFinding(new ValidationFinding(code, category, path, messageText),
              createErrorItem(messageText, path, item.getSchemaResource(), item.getSchemaPointer()));
        }
      }
    }
  }

  private static JsonNode schemaAtInstancePath(JsonNode schema, String path) {
    if (path.isEmpty()) return schema;
    for (String segment : path.substring(1).split("/", -1)) {
      String key = segment.replace("~1", "/").replace("~0", "~");
      if (schema.path("items").isObject() && key.matches("[0-9]+")) schema = schema.path("items");
      else schema = schema.path("properties").path(key);
    }
    return schema;
  }

  /**
   * Enforces the namespace rules for attribute-value fields at every instance
   * container. The template identifies the string arrays that are really
   * attribute-value fields, avoiding the false positive of treating every
   * textual array as one.
   */
  private void collectContainerErrors(JsonNode instanceNode, JsonNode schemaNode, String path,
                                      CedarValidationReport report) {
    collectContainerErrors(instanceNode, schemaNode, path, Map.of(), report);
  }

  private static boolean populated(JsonNode answer) {
    if (answer.isArray()) {
      for (JsonNode item : answer) if (populated(item)) return true;
      return false;
    }
    return answer.hasNonNull("@id") || answer.hasNonNull("@value") || answer.has("@context");
  }

  private void collectContainerErrors(JsonNode instanceNode, JsonNode schemaNode, String path,
                                      Map<String, JsonNode> inherited, CedarValidationReport report) {
    if (instanceNode == null || !instanceNode.isObject() || schemaNode == null || !schemaNode.isObject()) {
      return;
    }
    JsonNode schemaProperties = schemaNode.get(JSON_SCHEMA_PROPERTIES);
    if (schemaProperties == null || !schemaProperties.isObject()) {
      return;
    }

    Map<String, JsonNode> declaredChildren = new LinkedHashMap<>();
    Set<String> attributeValueGroups = new LinkedHashSet<>();
    Set<String> serializingChildren = new LinkedHashSet<>();
    schemaProperties.fields().forEachRemaining(entry -> {
      JsonNode child = childDefinition(entry.getValue());
      if (child == null || !child.path(CedarModelVocabulary.UI).isObject()) {
        return;
      }
      declaredChildren.put(entry.getKey(), child);
      String inputType = child.path(CedarModelVocabulary.UI).path(CedarModelVocabulary.INPUT_TYPE).asText();
      if (INPUT_TYPE_ATTRIBUTE_VALUE.equals(inputType)) {
        attributeValueGroups.add(entry.getKey());
      } else if (!NON_SERIALIZING_INPUT_TYPES.contains(inputType)) {
        serializingChildren.add(entry.getKey());
      }
    });

    Map<String, String> firstGroupForName = new HashMap<>();
    for (String groupName : attributeValueGroups) {
      JsonNode names = instanceNode.get(groupName);
      if (names == null || !names.isArray()) {
        continue;
      }
      Set<String> namesInGroup = new HashSet<>();
      for (JsonNode nameNode : names) {
        if (!nameNode.isTextual()) {
          continue; // The JSON Schema report owns the type error.
        }
        String name = nameNode.asText();
        String location = path + "/" + escapePointer(groupName) + "/" + escapePointer(name);
        if (TextPolicy.isBlank(name)) {
          report.addError(new ErrorItem("Attribute-value names must not be blank", location));
          continue;
        }
        if (ReservedNames.isReservedAttributeName(name)) {
          report.addError(new ErrorItem("Attribute-value name '" + name + "' is reserved for instance metadata",
              location));
        } else if (attributeValueGroups.contains(name) || serializingChildren.contains(name)) {
          report.addError(new ErrorItem("Attribute-value name '" + name
              + "' collides with a template child in the same object", location));
        }
        if (!namesInGroup.add(name)) {
          report.addError(new ErrorItem("Attribute-value name '" + name
              + "' occurs more than once in field '" + groupName + "'", location));
        }
        String firstGroup = firstGroupForName.putIfAbsent(name, groupName);
        if (firstGroup != null && !firstGroup.equals(groupName)) {
          report.addError(new ErrorItem("Attribute-value name '" + name + "' is also used by field '"
              + firstGroup + "'", location));
        }
      }
    }

    Map<String, JsonNode> mappings = new HashMap<>(inherited);
    if (schemaProperties.has("@context")) {
      JsonNode context = instanceNode.path("@context");
      context.fields().forEachRemaining(entry -> {
        String key = entry.getKey();
        JsonNode value = entry.getValue();
        mappings.put(key, value);
        // additionalProperties permits attribute IRIs, never a new meaning for inherited terms.
        boolean declared = schemaProperties.path("@context").path("properties").has(key);
        String location = path + "/@context/" + escapePointer(key);
        String prefix = PREFIXES.get(key);
        if (prefix != null && (!path.isEmpty() || !declared) && !prefix.equals(value.textValue()))
          report.addError(new ErrorItem("Cannot rebind a standard namespace", location));
        else if (!declared && !firstGroupForName.containsKey(key) && prefix == null && !TERM_TYPES.containsKey(key))
          report.addError(new ErrorItem("Mapping names no declared child or attribute", location));
        if ("@language".equals(key) && !value.isNull() && !value.asText("").matches("[a-zA-Z]+(-[a-zA-Z0-9]+)*"))
          report.addError(new ErrorItem("Expected a language tag", location));
        // Older templates describe @type but do not require it or forbid an @id override.
        String type = TERM_TYPES.get(key);
        if (type != null && (value.size() != 1 || !type.equals(value.path("@type").textValue())))
          report.addError(new ErrorItem("Expected exactly @type " + type, path + "/@context/" + escapePointer(key)));
        // A named attribute or a populated answer without an absolute IRI is reported with its value.
        boolean judgedWithValue = firstGroupForName.containsKey(key)
            || serializingChildren.contains(key) && instanceNode.has(key) && populated(instanceNode.get(key));
        if (value.isTextual() && !"@language".equals(key) && !ANNOTATIONS.equals(key)
            && (isIdentifierIri(value.asText()) || !judgedWithValue))
          requireStandalone(value, location, "A property IRI", report);
      });
      for (String prefixed : List.of("rdfs:label", "skos:notation")) {
        String prefix = prefixed.substring(0, prefixed.indexOf(':'));
        if (context.has(prefixed) && !mappings.containsKey(prefix))
          report.addError(new ErrorItem("A compact term requires its prefix", path + "/@context/" + prefix));
      }
      if (instanceNode.hasNonNull("pav:derivedFrom") && !mappings.containsKey("pav:derivedFrom"))
        report.addError(new ErrorItem("Missing IRI coercion for pav:derivedFrom", path + "/@context/pav:derivedFrom"));
      for (String name : firstGroupForName.keySet()) {
        if (!instanceNode.has(name))
          report.addError(new ErrorItem("An attribute name requires a sibling value", path + "/" + escapePointer(name)));
        else if (instanceNode.path(name).has("@id"))
          report.addError(new ErrorItem("An attribute takes a value, not an IRI", path + "/" + escapePointer(name)));
        else if (instanceNode.path(name).has("@type")) {
          JsonNode attrType = instanceNode.path(name).get("@type");
          String attrTypePath = path + "/" + escapePointer(name) + "/@type";
          if (attrType.isTextual() && FieldValuePolicy.isBooleanDatatype(attrType.asText()))
            report.addError(new ErrorItem("An attribute cannot have datatype xsd:boolean", attrTypePath));
          else
            requireIdentifier(attrType, attrTypePath, "An attribute datatype", report);
        }
        JsonNode localMapping = context.get(name);
        if (localMapping == null || !localMapping.isTextual() || !IdentifierPolicy.isStandalone(localMapping.asText()))
          report.addError(new ErrorItem("A named attribute requires a property IRI", path + "/@context/" + escapePointer(name)));
      }
      Set<String> order = names(schemaNode.path("_ui").path("order"));
      instanceNode.fields().forEachRemaining(entry -> {
        String name = entry.getKey();
        String location = path + "/" + escapePointer(name);
        if (!schemaProperties.has(name) && !firstGroupForName.containsKey(name))
          report.addError(new ErrorItem("Undeclared answer or attribute without a group", location));
        if (declaredChildren.containsKey(name) && TextPolicy.isBlank(name))
          report.addError(new ErrorItem("Child keys must not be blank", location));
        if (declaredChildren.containsKey(name) && schemaNode.path("_ui").has("order") && !order.contains(name))
          report.addError(new ErrorItem("Answer is missing from the template's display order", location));
        if (serializingChildren.contains(name) && !firstGroupForName.containsKey(name) && populated(entry.getValue())) {
          JsonNode mapping = mappings.get(name);
          if (mapping == null || !mapping.isTextual() || !IdentifierPolicy.isStandalone(mapping.asText()))
            report.addError(new ErrorItem("A populated answer requires a property IRI", path + "/@context/" + escapePointer(name)));
        }
      });
    }

    for (Map.Entry<String, JsonNode> child : declaredChildren.entrySet()) {
      if (attributeValueGroups.contains(child.getKey())) {
        continue;
      }
      JsonNode childInstance = instanceNode.get(child.getKey());
      if (childInstance == null) {
        continue;
      }
      String childPath = path + "/" + escapePointer(child.getKey());
      if (isTemplateElement(child.getValue())) {
        collectElementOccurrenceIdErrors(childInstance, childPath, report);
      }
      if (childInstance.isArray()) {
        for (int index = 0; index < childInstance.size(); index++) {
          collectContainerErrors(childInstance.get(index), child.getValue(), childPath + "/" + index,
              mappings, report);
        }
      } else {
        collectContainerErrors(childInstance, child.getValue(), childPath, mappings, report);
      }
    }
  }

  /**
   * Enforces the names a child may take, which become property names of every instance and so share
   * a namespace with JSON-LD keywords, CEDAR's instance properties and JavaScript object internals.
   * The meta-schema distinguishes exact metadata keys from ordinary names; this semantic check
   * also rejects reserved child names and blank keys. {@code root} says whether the container is a template.
   */
  private void collectChildKeyErrors(JsonNode container, boolean root, String path,
                                     CedarValidationReport report) {
    if (container == null || !container.isObject()) {
      return;
    }
    JsonNode properties = container.get(JSON_SCHEMA_PROPERTIES);
    if (properties == null || !properties.isObject()) {
      return;
    }
    Set<String> children = new LinkedHashSet<>();
    Set<String> ordinary = new LinkedHashSet<>();
    Set<String> groups = new LinkedHashSet<>();
    properties.fields().forEachRemaining(entry -> {
      JsonNode child = childDefinition(entry.getValue());
      if (child == null || !child.path(CedarModelVocabulary.UI).isObject()) {
        return;
      }
      String key = entry.getKey();
      String location = path + "/properties/" + escapePointer(key);
      boolean attributeValue = INPUT_TYPE_ATTRIBUTE_VALUE.equals(
          child.path(CedarModelVocabulary.UI).path(CedarModelVocabulary.INPUT_TYPE).asText());
      children.add(key);
      if (attributeValue) groups.add(key);
      else if (!NON_SERIALIZING_INPUT_TYPES.contains(child.path("_ui").path("inputType").asText())) ordinary.add(key);
      if (TextPolicy.isBlank(key)) {
        report.addError(new ErrorItem("Child keys must not be blank", location));
      } else if (ReservedNames.isReservedName(key)) {
        report.addError(new ErrorItem("Child key '" + key + "' is reserved for instance metadata", location));
      } else if (key.startsWith("$") || key.contains(".")) {
        report.addError(new ErrorItem("Child key '" + key + "' must not begin with '$' or contain a period", location));
      }
      if (isTemplateElement(child)) {
        collectChildKeyErrors(child, false, location, report);
      }
    });
    // A malformed child already has its own diagnostic. Its absence from these sets
    // would otherwise produce misleading errors about the parent's layout.
    if (!report.canSave()) return;
    JsonNode ui = container.path("_ui");
    if (!children.equals(names(ui.path("order"))) || children.size() != ui.path("order").size())
      report.addError(new ErrorItem("Display order must list every child exactly once", path + "/_ui/order"));
    for (String map : List.of("propertyLabels", "propertyDescriptions"))
      ui.path(map).fieldNames().forEachRemaining(key -> {
        if (!children.contains(key))
          report.addError(new ErrorItem("Unknown child", path + "/_ui/" + map + "/" + escapePointer(key)));
      });

    // The meta-schema checks the fixed tuple at the start of required.
    JsonNode required = container.path("required");
    int fixed = root ? 9 : 2;
    Set<String> tail = new HashSet<>();
    for (int i = fixed; i < required.size(); i++) tail.add(required.path(i).asText());
    if (!ordinary.equals(tail))
      report.addError(new ErrorItem("Required children must be exactly the data fields and elements", path + "/required"));

    JsonNode context = properties.path("@context");
    for (String subpath : List.of("", "/properties/@context")) {
      JsonNode additional = (subpath.isEmpty() ? container : context).path("additionalProperties");
      if (groups.isEmpty() ? !additional.isBoolean() || additional.asBoolean() : !additional.isObject())
        report.addError(new ErrorItem("Only a direct attribute-value parent admits dynamic properties",
            path + subpath + "/additionalProperties"));
    }
    JsonNode mappings = context.path("properties");
    String base = path + "/properties/@context";
    mappings.fieldNames().forEachRemaining(key -> {
      String prefix = PREFIXES.get(key);
      boolean standard = TERM_TYPES.containsKey(key) || prefix != null || "@language".equals(key);
      if (!root && prefix != null && !prefix.equals(mappings.path(key).path("enum").path(0).textValue()))
        report.addError(new ErrorItem("Cannot rebind a standard namespace", base + "/properties/" + escapePointer(key)));
      else if (!children.contains(key) && !ANNOTATIONS.equals(key) && !(root && standard))
        report.addError(new ErrorItem("Mapping names no child", base + "/properties/" + escapePointer(key)));
    });
    for (String key : names(context.path("required")))
      if (!mappings.has(key))
        report.addError(new ErrorItem("Required context key has no declaration", base + "/required"));
    JsonNode arms = properties.path("@type").path("oneOf");
    if (!arms.path(0).path("enum").equals(arms.path(1).path("items").path("enum")))
      report.addError(new ErrorItem("Both forms of @type must allow the same types", path + "/properties/@type"));
    for (JsonNode type : arms.path(0).path("enum")) {
      requireStandalone(type, path + "/properties/@type/oneOf/0/enum", "An instance's class", report);
    }
  }

  private static Set<String> names(JsonNode list) {
    Set<String> result = new HashSet<>();
    if (list.isArray()) list.forEach(name -> result.add(name.asText()));
    return result;
  }

  /**
   * A link field's default is stored as a string, which the meta-schema cannot tell from a text
   * field's, so only its input type says that it must be an IRI. The readers take an empty default
   * as no default, which is how production stores one, so only a stated default must be an
   * identifier.
   */
  private void collectLinkDefaultErrors(JsonNode declaredNode, String path, CedarValidationReport report) {
    JsonNode node = childDefinition(declaredNode);
    if (node == null) {
      return;
    }
    JsonNode defaultValue = node.path(VALUE_CONSTRAINTS).path("defaultValue");
    if (IRI_INPUT_TYPES.contains(node.path(CedarModelVocabulary.UI).path(CedarModelVocabulary.INPUT_TYPE).asText())
        && defaultValue.isTextual() && !defaultValue.asText().isEmpty() && !IdentifierPolicy.isStandalone(defaultValue.asText())) {
      String message = isIdentifierIri(defaultValue.asText())
          ? "A link field's default value " + IdentifierPolicy.standaloneRequirement(defaultValue.asText())
          : "A link field's default value must be an IRI";
      report.addError(new ErrorItem(message, path + "/" + VALUE_CONSTRAINTS + "/defaultValue"));
    }
    JsonNode properties = node.get(JSON_SCHEMA_PROPERTIES);
    if (properties == null || !properties.isObject()) {
      return;
    }
    properties.fields().forEachRemaining(entry -> {
      JsonNode child = childDefinition(entry.getValue());
      if (child != null && child.path(CedarModelVocabulary.UI).isObject()) {
        collectLinkDefaultErrors(entry.getValue(), path + "/properties/" + escapePointer(entry.getKey()), report);
      }
    });
  }

  /**
   * A field that collects text or a resource may restrict the {@code @type} of its answers through
   * {@code properties.@type.oneOf}. Numeric, temporal, duration and Boolean fields fix their XSD
   * datatype and cannot state such a restriction, nor can static or attribute-value fields.
   */
  private void collectFieldInstanceTypeErrors(JsonNode declaredNode, String path, CedarValidationReport report) {
    JsonNode node = childDefinition(declaredNode);
    if (node == null) {
      return;
    }
    JsonNode ui = node.path(CedarModelVocabulary.UI);
    String inputType = ui.path(CedarModelVocabulary.INPUT_TYPE).asText();
    if (!inputType.isEmpty()) {
      JsonNode arms = node.path(JSON_SCHEMA_PROPERTIES).path(JSON_LD_TYPE).path("oneOf");
      JsonNode singleEnum = arms.path(0).path("enum");
      JsonNode arrayEnum = arms.path(1).path("items").path("enum");
      boolean restricts = !singleEnum.isMissingNode() || !arrayEnum.isMissingNode();
      if (restricts) {
        if (NO_INSTANCE_TYPE_INPUT_TYPES.contains(inputType)) {
          report.addError(new ErrorItem("This field type cannot restrict answer @type", path + "/properties/@type"));
        } else {
          if (!singleEnum.equals(arrayEnum)) {
            report.addError(new ErrorItem("Both forms of @type must allow the same types", path + "/properties/@type"));
          }
          Set<String> seen = new HashSet<>();
          for (JsonNode type : singleEnum) {
            requireStandalone(type, path + "/properties/@type/oneOf/0/enum", "An answer's class", report);
            if (type.isTextual() && !seen.add(type.textValue())) {
              report.addError(new ErrorItem("An answer's class " + type.textValue() + " is listed more than once",
                  path + "/properties/@type/oneOf/0/enum"));
            }
          }
        }
      }
    }
    JsonNode properties = node.get(JSON_SCHEMA_PROPERTIES);
    if (properties == null || !properties.isObject()) {
      return;
    }
    properties.fields().forEachRemaining(entry -> {
      JsonNode child = childDefinition(entry.getValue());
      if (child != null && child.path(CedarModelVocabulary.UI).isObject()) {
        collectFieldInstanceTypeErrors(entry.getValue(), path + "/properties/" + escapePointer(entry.getKey()),
            report);
      }
    });
  }

  private void collectElementOccurrenceIdErrors(JsonNode occurrence, String path, CedarValidationReport report) {
    if (occurrence == null) {
      return;
    }
    if (occurrence.isArray()) {
      for (int index = 0; index < occurrence.size(); index++) {
        collectElementOccurrenceIdErrors(occurrence.get(index), path + "/" + index, report);
      }
      return;
    }
    if (!occurrence.isObject()) {
      return;
    }
    JsonNode id = occurrence.get("@id");
    // Null is the intentional draft spelling. The artifact server replaces it
    // before calling this validator on a write; a stated non-null value must be
    // an actual absolute IRI, not the empty relative URI accepted by format:uri.
    if (id != null && !id.isNull() && id.isTextual() && !IdentifierPolicy.isStandalone(id.asText())) {
      String message = isIdentifierIri(id.asText())
          ? "Element occurrence @id " + IdentifierPolicy.standaloneRequirement(id.asText())
          : "Element occurrence @id must be an absolute IRI or null";
      report.addError(new ErrorItem(message, path + "/@id"));
    }
  }

  /**
   * Every provenance timestamp, at any depth, as the model reads it. The meta-schemas' `date-time`
   * format resolves a value leniently, so it admits the 30th of February and 24:00:00, which
   * `TimestampPolicy` and both libraries' readers refuse. A value the format already refuses is left
   * to its own error.
   */
  private static void collectTimestampErrors(JsonNode node, String path, CedarValidationReport report) {
    if (node == null) {
      return;
    }
    if (node.isArray()) {
      for (int index = 0; index < node.size(); index++) {
        collectTimestampErrors(node.get(index), path + "/" + index, report);
      }
      return;
    }
    if (!node.isObject()) {
      return;
    }
    node.fields().forEachRemaining(entry -> {
      String childPath = path + "/" + escapePointer(entry.getKey());
      JsonNode value = entry.getValue();
      if (PROVENANCE_TIMESTAMPS.contains(entry.getKey()) && value.isTextual()
          && FgeCompatFormats.acceptsDateTime(value.asText())) {
        try {
          TimestampPolicy.parse(value.asText());
        } catch (DateTimeException notReal) {
          report.addError(new ErrorItem("Not a real calendar date and time", childPath));
        }
      } else {
        collectTimestampErrors(value, childPath, report);
      }
    });
  }

  private enum AnnotationScope { SCHEMA, DECLARATIONS, INSTANCE }

  /**
   * Every annotation, at any depth, as the model reads it. Its key is an absolute IRI, an IRI
   * annotation's `@id` is an absolute IRI, and a literal annotation's `@value` is a string. The schema
   * a template gives `_annotations` admits any key, and a relative reference, a number, a boolean and
   * null as a value, none of which the model reads. A node that carries annotations also maps
   * `_annotations` to `@nest` in its own `@context`, without which JSON-LD reads the annotations as an
   * undefined term rather than as statements about the node. The `_annotations` a template declares
   * among its `properties` is that schema, not annotations, and is passed over.
   */
  private static void collectAnnotationErrors(JsonNode node, String path, AnnotationScope scope,
                                              CedarValidationReport report) {
    if (node == null) {
      return;
    }
    if (node.isArray()) {
      for (int index = 0; index < node.size(); index++) {
        collectAnnotationErrors(node.get(index), path + "/" + index, scope, report);
      }
      return;
    }
    if (!node.isObject()) {
      return;
    }
    JsonNode annotations = node.get(ANNOTATIONS);
    if (scope != AnnotationScope.DECLARATIONS && annotations != null) {
      String base = path + "/" + ANNOTATIONS;
      if (!annotations.isObject()) {
        report.addError(new ErrorItem("Annotations must be an object", base));
      } else {
        if (!annotations.isEmpty() && !nestsAnnotations(node.get(JSON_LD_CONTEXT))) {
          report.addError(new ErrorItem("@context must map _annotations to @nest when _annotations is present",
              path + "/" + JSON_LD_CONTEXT + "/" + ANNOTATIONS));
        }
        annotations.fields().forEachRemaining(entry -> {
          String location = base + "/" + escapePointer(entry.getKey());
          if (!AnnotationPolicy.isValidKey(entry.getKey())) {
            report.addError(new ErrorItem("An annotation key must be an absolute IRI", location));
          }
          JsonNode body = entry.getValue();
          if (!body.isObject() || body.size() != 1 || !(body.has("@id") || body.has("@value"))) {
            report.addError(new ErrorItem("An annotation must contain exactly one of @id or @value", location));
          } else if (body.has("@id") && (!body.get("@id").isTextual() || !IdentifierPolicy.isStandalone(body.get("@id").asText()))) {
            String message = body.get("@id").isTextual() && isIdentifierIri(body.get("@id").asText())
                ? "An annotation's @id " + IdentifierPolicy.standaloneRequirement(body.get("@id").asText())
                : "An annotation's @id must be an absolute IRI";
            report.addError(new ErrorItem(message, location + "/@id"));
          } else if (body.has("@value") && !body.get("@value").isTextual()) {
            report.addError(new ErrorItem("An annotation's @value must be a string", location + "/@value"));
          }
        });
      }
    }
    node.fields().forEachRemaining(entry -> {
      String key = entry.getKey();
      if (ANNOTATIONS.equals(key) || JSON_LD_CONTEXT.equals(key)) return;
      AnnotationScope child = switch (scope) {
        case INSTANCE -> AnnotationScope.INSTANCE;
        case DECLARATIONS -> AnnotationScope.SCHEMA;
        case SCHEMA -> JSON_SCHEMA_PROPERTIES.equals(key) ? AnnotationScope.DECLARATIONS : AnnotationScope.SCHEMA;
      };
      collectAnnotationErrors(entry.getValue(), path + "/" + escapePointer(key), child, report);
    });
  }

  /** Whether a node's own {@code @context} maps {@code _annotations} to {@code @nest}. */
  private static boolean nestsAnnotations(@Nullable JsonNode context) {
    if (context == null || !context.isObject()) {
      return false;
    }
    JsonNode term = context.get(ANNOTATIONS);
    return term != null && term.isTextual() && "@nest".equals(term.asText());
  }

  /**
   * Each class on an instance, occurrence or resource answer must be a standalone IRI, even if
   * the answer has no @id yet. Literal datatypes are checked against the field separately.
   */
  private static void collectInstanceTypeErrors(JsonNode node, String path, CedarValidationReport report) {
    if (node == null) {
      return;
    }
    if (node.isArray()) {
      for (int index = 0; index < node.size(); index++) {
        collectInstanceTypeErrors(node.get(index), path + "/" + index, report);
      }
      return;
    }
    if (!node.isObject()) {
      return;
    }
    JsonNode types = node.has("@value") && !node.has("@id") ? null : node.get(JSON_LD_TYPE);
    if (types != null && types.isTextual()) {
      requireStandalone(types, path + "/" + JSON_LD_TYPE, "@type", report);
    } else if (types != null && types.isArray()) {
      Set<String> classes = new HashSet<>();
      for (int index = 0; index < types.size(); index++) {
        String location = path + "/" + JSON_LD_TYPE + "/" + index;
        requireStandalone(types.get(index), location, "@type", report);
        if (types.get(index).isTextual() && !classes.add(types.get(index).textValue()))
          report.addError(new ErrorItem("@type states the class " + types.get(index).textValue() + " more than once",
              location));
      }
    }
    node.fields().forEachRemaining(entry -> {
      if (!JSON_LD_CONTEXT.equals(entry.getKey())) {
        collectInstanceTypeErrors(entry.getValue(), path + "/" + escapePointer(entry.getKey()), report);
      }
    });
  }

  private void collectSchemaPropertyIriErrors(JsonNode container, String path, CedarValidationReport report) {
    if (container == null || !container.isObject()) {
      return;
    }
    JsonNode properties = container.get(JSON_SCHEMA_PROPERTIES);
    if (properties == null || !properties.isObject()) {
      return;
    }
    JsonNode contextProperties = properties.path("@context").path(JSON_SCHEMA_PROPERTIES);
    properties.fields().forEachRemaining(entry -> {
      JsonNode child = childDefinition(entry.getValue());
      if (child == null || !child.path(CedarModelVocabulary.UI).isObject()) {
        return;
      }
      String key = entry.getKey();
      String childPath = path + "/properties/" + escapePointer(key);
      String inputType = child.path(CedarModelVocabulary.UI).path(CedarModelVocabulary.INPUT_TYPE).asText();
      boolean requiresPropertyIri = !NON_SERIALIZING_INPUT_TYPES.contains(inputType) && !isStaticTemplateField(child);
      JsonNode mapping = contextProperties.path(key).path("enum");
      if (mapping.isArray() && !mapping.isEmpty()) {
        for (JsonNode iri : mapping) {
          requireStandalone(iri, path + "/properties/@context/properties/" + escapePointer(key) + "/enum",
              "Property IRI for child '" + key + "'", report);
        }
      } else if (requiresPropertyIri) {
        report.addError(new ErrorItem("Child '" + key + "' requires a property IRI",
            path + "/properties/@context/properties/" + escapePointer(key)));
      }
      collectSchemaPropertyIriErrors(child, childPath, report);
    });
  }

  /**
   * Some field kinds are arrays whenever they are deployed in a template or
   * element, rather than because an optional deployment flag made them
   * repeatable. Their editor discriminator and their instance JSON Schema must
   * describe the same cardinality. A standalone field artifact is the reusable
   * inner field definition and is therefore legitimately object-shaped.
   *
   * <p>The meta-schema historically accepted an object-shaped list field with
   * {@code multipleChoice: true}.  Editors correctly serialize its selected
   * values as an array, so such a template cannot have a populated valid
   * instance.  Check the relationship explicitly at every nesting depth.
   */
  private void collectInherentlyMultipleFieldErrors(JsonNode declaredNode, String path,
                                                     CedarValidationReport report) {
    if (declaredNode == null || !declaredNode.isObject()) {
      return;
    }

    JsonNode fieldNode = childDefinition(declaredNode);
    if (fieldNode == null) {
      return;
    }
    JsonNode ui = fieldNode.path(CedarModelVocabulary.UI);
    if (ui.isObject() && isInherentlyMultipleField(fieldNode)
        && !JSON_SCHEMA_ARRAY.equals(declaredNode.path(JSON_SCHEMA_TYPE).asText())) {
      report.addError(new ErrorItem(
          "Checkbox, attribute-value, and multiple-choice list fields must be declared as arrays",
          path + "/type"));
    }
    collectAttributeValueMinimumError(declaredNode, path, report);

    JsonNode properties = fieldNode.get(JSON_SCHEMA_PROPERTIES);
    if (properties == null || !properties.isObject()) {
      return;
    }
    properties.fields().forEachRemaining(entry -> {
      JsonNode child = childDefinition(entry.getValue());
      if (child != null && child.path(CedarModelVocabulary.UI).isObject()) {
        collectInherentlyMultipleFieldErrors(entry.getValue(),
            path + "/properties/" + escapePointer(entry.getKey()), report);
      }
    });
  }

  /**
   * An attribute-value field's minimum must be 0, as the artifact libraries require. Whoever fills in
   * an instance names its attributes, so no template can require some and no inflater can supply
   * them. The field's key is never required either, so a higher minimum would accept an instance with
   * no attributes and refuse one with fewer than the minimum.
   */
  private void collectAttributeValueMinimumError(JsonNode declaredNode, String path,
                                                 CedarValidationReport report) {
    JsonNode fieldNode = childDefinition(declaredNode);
    if (fieldNode == null || fieldNode == declaredNode
        || !INPUT_TYPE_ATTRIBUTE_VALUE.equals(fieldNode.path(CedarModelVocabulary.UI)
            .path(CedarModelVocabulary.INPUT_TYPE).asText())) {
      return;
    }
    JsonNode minItems = declaredNode.get(JSON_SCHEMA_MIN_ITEMS);
    if (minItems != null && minItems.isNumber() && minItems.asLong() > 0) {
      report.addError(new ErrorItem("An attribute-value field's minItems must be 0",
          path + "/" + JSON_SCHEMA_MIN_ITEMS));
    }
  }

  private static boolean isInherentlyMultipleField(JsonNode fieldNode) {
    String inputType = fieldNode.path(CedarModelVocabulary.UI)
        .path(CedarModelVocabulary.INPUT_TYPE).asText();
    if (INPUT_TYPE_CHECK_BOX.equals(inputType) || INPUT_TYPE_ATTRIBUTE_VALUE.equals(inputType)) {
      return true;
    }
    return INPUT_TYPE_LIST.equals(inputType)
        && fieldNode.path(VALUE_CONSTRAINTS).path(MULTIPLE_CHOICE).asBoolean(false);
  }

  /**
   * {@code format: uri} accepts relative URI references, including the empty
   * string. Provenance, when stated, names another artifact and must therefore
   * be an absolute IRI. This explicit walk also reaches embedded fields and
   * elements whose provenance is validated by a nested meta-schema.
   */
  private void collectDerivedFromErrors(JsonNode node, String path, CedarValidationReport report) {
    if (node == null) {
      return;
    }
    if (node.isArray()) {
      for (int index = 0; index < node.size(); index++) {
        collectDerivedFromErrors(node.get(index), path + "/" + index, report);
      }
      return;
    }
    if (!node.isObject()) {
      return;
    }
    JsonNode derivedFrom = node.get(CedarModelVocabulary.PAV_DERIVED_FROM);
    if (derivedFrom != null && derivedFrom.isTextual() && !IdentifierPolicy.isStandalone(derivedFrom.asText())) {
      String message = isIdentifierIri(derivedFrom.asText())
          ? "pav:derivedFrom " + IdentifierPolicy.standaloneRequirement(derivedFrom.asText())
          : "pav:derivedFrom must be an absolute IRI when present";
      report.addError(new ErrorItem(message, path + "/" + CedarModelVocabulary.PAV_DERIVED_FROM));
    }
    node.fields().forEachRemaining(entry -> collectDerivedFromErrors(entry.getValue(),
        path + "/" + escapePointer(entry.getKey()), report));
  }

  /**
   * The identifiers a schema artifact states outside its children's values: its own {@code @id},
   * embedded child {@code @id}s, provenance user IRIs, a previous version, the terms and vocabularies
   * its constraints name, a static image URL and an IRI default. Every IRI in CEDAR is written in full.
   */
  private void collectSchemaIdentifierErrors(JsonNode declaredNode, String path, boolean root,
                                             CedarValidationReport report) {
    JsonNode node = childDefinition(declaredNode);
    if (node == null) {
      return;
    }
    requireStandalone(node.get("@id"), path + "/@id", "@id", report);
    requireStandalone(node.get(PAV_PREVIOUS_VERSION),
        path + "/" + PAV_PREVIOUS_VERSION, PAV_PREVIOUS_VERSION, report);
    requireStandalone(node.get(CedarModelVocabulary.PAV_CREATED_BY),
        path + "/" + CedarModelVocabulary.PAV_CREATED_BY, CedarModelVocabulary.PAV_CREATED_BY, report);
    requireStandalone(node.get(CedarModelVocabulary.OSLC_MODIFIED_BY),
        path + "/" + CedarModelVocabulary.OSLC_MODIFIED_BY, CedarModelVocabulary.OSLC_MODIFIED_BY, report);
    JsonNode ui = node.path(CedarModelVocabulary.UI);
    if ("image".equals(ui.path(CedarModelVocabulary.INPUT_TYPE).asText())) {
      JsonNode content = ui.get("_content");
      if (content != null && content.isTextual() && !content.asText().isEmpty()) {
        requireStandalone(content, path + "/_ui/_content", "A static image URL", report);
      }
    }
    JsonNode constraints = node.path(VALUE_CONSTRAINTS);
    String constraintsPath = path + "/" + VALUE_CONSTRAINTS;
    JsonNode reserved = constraints.get(CedarModelVocabulary.VALUE_SETS);
    if (reserved != null && (!reserved.isArray() || !reserved.isEmpty()))
      report.addError(new ErrorItem("Expected an empty array", constraintsPath + "/valueSets"));
    for (String group : new String[] {"ontologies", "classes", "branches"}) {
      JsonNode entries = constraints.path(group);
      for (int index = 0; index < entries.size(); index++) {
        String entryPath = constraintsPath + "/" + group + "/" + index;
        requireStandalone(entries.get(index).get("uri"), entryPath + "/uri",
            "A " + group + " constraint's uri", report);
        requireStandalone(entries.get(index).get("iri"), entryPath + "/iri",
            "A " + group + " constraint's iri", report);
        JsonNode exclusions = entries.get(index).path("exclusions");
        for (int i = 0; i < exclusions.size(); i++)
          requireStandalone(exclusions.get(i), entryPath + "/exclusions/" + i,
              "An excluded term", report);
      }
    }
    JsonNode defaultValue = constraints.path("defaultValue");
    if (defaultValue.isObject()) {
      requireStandalone(defaultValue.get("termUri"), constraintsPath + "/defaultValue/termUri",
          "A default value's termUri", report);
    }
    JsonNode properties = node.get(JSON_SCHEMA_PROPERTIES);
    if (properties == null || !properties.isObject()) {
      return;
    }
    properties.fields().forEachRemaining(entry -> {
      JsonNode child = childDefinition(entry.getValue());
      if (child != null && child.path(CedarModelVocabulary.UI).isObject()) {
        collectSchemaIdentifierErrors(entry.getValue(), path + "/properties/" + escapePointer(entry.getKey()), false,
            report);
      }
    });
  }

  /**
   * An instance's own {@code @id}, user provenance IRIs and the template it is based on. Null asks
   * the server for an identifier and the meta-schema decides whether one may be missing; a stated one
   * must be a standalone absolute IRI.
   */
  private void collectInstanceIdentifierErrors(JsonNode instance, CedarValidationReport report) {
    if (instance == null || !instance.isObject()) {
      return;
    }
    for (String key : List.of("@id", "pav:createdBy", "oslc:modifiedBy")) {
      JsonNode value = instance.get(key);
      if (value != null && !value.isNull() && !value.isTextual())
        report.addError(new ErrorItem(key + " must be an absolute IRI or null", "/" + key));
      requireStandalone(value, "/" + key, key, report);
    }
    requireStandalone(instance.get(CedarModelVocabulary.SCHEMA_IS_BASED_ON),
        "/" + CedarModelVocabulary.SCHEMA_IS_BASED_ON, CedarModelVocabulary.SCHEMA_IS_BASED_ON, report);
  }

  private static void requireIdentifier(JsonNode value, String location, String what, CedarValidationReport report) {
    if (value != null && value.isTextual() && !isIdentifierIri(value.asText())) {
      report.addError(new ErrorItem(what + " must be an absolute IRI", location));
    }
  }

  private static void requireStandalone(JsonNode value, String location, String what, CedarValidationReport report) {
    if (value != null && value.isTextual() && !IdentifierPolicy.isStandalone(value.asText())) {
      report.addError(new ErrorItem(what + " " + IdentifierPolicy.standaloneRequirement(value.asText()), location));
    }
  }

  /**
   * A version is three numbers without leading zeros, each of which fits an int, and is not
   * {@code 0.0.0}. The meta-schemas' pattern refuses a leading zero; it cannot state the other two,
   * which the readers and the server's {@code ResourceVersion} both hold.
   */
  private void collectVersionErrors(JsonNode node, String path, CedarValidationReport report) {
    if (node == null) {
      return;
    }
    if (node.isArray()) {
      for (int index = 0; index < node.size(); index++) {
        collectVersionErrors(node.get(index), path + "/" + index, report);
      }
      return;
    }
    if (!node.isObject()) {
      return;
    }
    JsonNode version = node.get(PAV_VERSION);
    if (version != null && version.isTextual() && version.asText().matches("\\d+\\.\\d+\\.\\d+")) {
      String location = path + "/" + PAV_VERSION;
      String[] parts = version.asText().split("\\.");
      boolean fits = true;
      for (String part : parts) {
        fits &= part.length() < 10 || part.length() == 10 && part.compareTo(String.valueOf(Integer.MAX_VALUE)) <= 0;
      }
      if (!fits) {
        report.addError(new ErrorItem("Each part of pav:version must fit an int", location));
      } else if (version.asText().equals("0.0.0")) {
        report.addError(new ErrorItem("pav:version must not be 0.0.0", location));
      }
    }
    node.fields().forEachRemaining(entry -> collectVersionErrors(entry.getValue(),
        path + "/" + escapePointer(entry.getKey()), report));
  }

  private static @Nullable JsonNode childDefinition(@Nullable JsonNode declared) {
    if (declared == null || !declared.isObject()) {
      return null;
    }
    JsonNode items = declared.get(JSON_SCHEMA_ITEMS);
    return items != null && items.isObject() ? items : declared;
  }

  private static String escapePointer(String component) {
    return component.replace("~", "~0").replace("/", "~1");
  }

  /** An IRI as {@code format: uri} reads one: RFC 3987 characters, relative references included. */
  private static boolean isIri(String value) {
    try {
      IriReference.toUri(value);
      return true;
    } catch (URISyntaxException e) {
      return false;
    }
  }

  /**
   * An identifier: an absolute RFC 3987 IRI that java.net.URI can hold as spelled, which refuses a
   * no-break space and the other space separators RFC 3987 allows.
   */
  static boolean isIdentifierIri(String value) {
    return isIri(value) && isAbsoluteIri(value);
  }

  private static boolean isAbsoluteIri(String value) {
    if (value == null || TextPolicy.isBlank(value)) {
      return false;
    }
    try {
      return new URI(value).isAbsolute();
    } catch (URISyntaxException e) {
      return false;
    }
  }

  /*
   * Private helper methods
   */

  private ErrorItem createErrorItem(String message, String errorLocation,
                                    @Nullable String schemaName, @Nullable String schemaLocation) {
    ErrorItem errorItem = new ErrorItem(message, errorLocation);
    errorItem.addAdditionalInfo("schemaPointer", schemaLocation);
    errorItem.addAdditionalInfo("schemaFile", schemaName);
    return errorItem;
  }

  private static String createLocation(String baseLocation, String relativeLocation) {
    String absoluteLocation = relativeLocation;
    if (!baseLocation.equals("/")) {
      absoluteLocation = baseLocation.toString();
      if (!Strings.isNullOrEmpty(relativeLocation)) {
        absoluteLocation += relativeLocation;
      }
    }
    return absoluteLocation;
  }

  private static boolean isUserSpecifiedField(String fieldName) {
    return !CedarModelVocabulary.CommonPropertiesInnerFields.contains(fieldName);
  }

  private static CedarModelValidationException newCedarModelValidationException(
      List<Error> messages, JsonPointer location, @Nullable String schemaResourceName) {
    CedarModelValidationException exception = new CedarModelValidationException();
    exception.setSchemaResourceName(schemaResourceName);
    exception.addValidationMessages(messages, location);
    return exception;
  }

  private JsonNode loadSchemaFromFile(String resourceName) throws IOException {
    ClassLoader classLoader = getClass().getClassLoader();
    URL resource = classLoader.getResource(resourceName);
    return MAPPER.readTree(resource);
  }

  private static boolean isTemplateElement(JsonNode resourceNode) {
    return resourceNode.path(JSON_LD_TYPE).asText().equals(CedarConstants.TEMPLATE_ELEMENT_TYPE_URI);
  }

  private static boolean isStaticTemplateField(JsonNode resourceNode) {
    return resourceNode.path(JSON_LD_TYPE).asText().equals(CedarConstants.STATIC_TEMPLATE_FIELD_TYPE_URI);
  }

  private static boolean isMultiInstanceTemplateField(JsonNode resourceNode) {
    if (isTypedArray(resourceNode)) {
      JsonNode fieldNode = resourceNode.path(JSON_SCHEMA_ITEMS);
      if (fieldNode.has(CedarModelVocabulary.UI)) {
        JsonNode uiNode = fieldNode.get(CedarModelVocabulary.UI);
        String inputType = uiNode.path(CedarModelVocabulary.INPUT_TYPE).asText();
        return inputType.equals(INPUT_TYPE_CHECK_BOX) || inputType.equals(INPUT_TYPE_ATTRIBUTE_VALUE);
      }
    }
    return false;
  }

  private static boolean isUsingMultipleOption(JsonNode resourceNode) {
    return isTypedArray(resourceNode);
  }

  private static boolean isTypedArray(JsonNode node) {
    return node.path(JSON_SCHEMA_TYPE).asText().equals(JSON_SCHEMA_ARRAY);
  }

  private static String getFieldPath(String fieldName) {
    return String.format("/%s/%s", JSON_SCHEMA_PROPERTIES, fieldName);
  }

  private static boolean isIRIField(JsonNode node) {
    if (node.has(CedarModelVocabulary.UI)) {
      JsonNode uiNode = node.get(CedarModelVocabulary.UI);
      String inputType = uiNode.path(CedarModelVocabulary.INPUT_TYPE).asText();
      if (IRI_INPUT_TYPES.contains(inputType)) {
        return true;
      }
      if ("textfield".equals(inputType)) {
        if (hasControlledTermConstraints(node)) {
          return true;
        }
        return node.has("_valueConstraintRef") && node.path(JSON_SCHEMA_PROPERTIES).has("@id");
      }
    }
    return false;
  }

  private static boolean hasControlledTermConstraints(JsonNode node) {
    JsonNode vc = node.path(VALUE_CONSTRAINTS);
    if (!vc.isObject()) {
      return false;
    }
    for (String key : List.of("ontologies", "classes", "branches", "valueSets", "values")) {
      JsonNode arr = vc.get(key);
      if (arr != null && arr.isArray() && !arr.isEmpty()) {
        return true;
      }
    }
    return false;
  }

  private static JsonPointer createJsonPointer(JsonPointer basePointer, String relativeDestination) {
    JsonPointer destinationPointer = JsonPointer.compile(relativeDestination);
    // This class spells the document root "/", as its default constructor does. As a JSON Pointer, "/"
    // identifies the member named "", so appending to it would put a second slash before every path.
    return basePointer.toString().equals("/") ? destinationPointer : basePointer.append(destinationPointer);
  }
}
