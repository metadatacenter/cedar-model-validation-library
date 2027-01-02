package org.metadatacenter.model.validation;

import org.jspecify.annotations.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import org.metadatacenter.model.validation.report.CedarValidationReport;
import java.util.Set;
import static org.metadatacenter.model.validation.ValidationFinding.Category.*;

/** Applies local rules at every declared occurrence, including defaults in imported schemas. */
final class FieldValueValidation {
  private FieldValueValidation() {}
  private static final Set<String> STATIC = Set.of("page-break", "section-break", "richtext", "image", "youtube", "attribute-value");

  static void validateSchema(@Nullable JsonNode schema, String path, CedarValidationReport report) {
    validateSchema(schema, false, path, report);
  }

  private static void validateSchema(@Nullable JsonNode schema, boolean repeats, String path, CedarValidationReport report) {
    if (schema == null || !schema.isObject()) return;
    if (schema.path("items").isObject()) {
      if (schema.path("minItems").isNumber() && schema.path("maxItems").isNumber()
          && schema.get("minItems").decimalValue().compareTo(schema.get("maxItems").decimalValue()) > 0)
        report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, path + "/maxItems",
            "The minimum number of occurrences exceeds the maximum."));
      validateSchema(schema.get("items"), true, path + "/items", report);
      return;
    }
    FieldValuePolicy.validateConfiguration(schema, path).forEach(report::addFinding);
    ChoiceOptions.validate(schema, repeats, path, report);
    VocabularySystem.validate(schema, path, report);
    JsonNode c = schema.path("_valueConstraints");
    if (c.has("defaultValue") && !c.get("defaultValue").isNull()) {
      JsonNode value = c.get("defaultValue");
      String valuePath = path + "/_valueConstraints/defaultValue";
      boolean term = value.has("termUri");
      if (term && !FieldValuePolicy.takesTermDefault(schema))
        report.addFinding(new ValidationFinding("valueShape", STRUCTURAL, valuePath,
            "Only a controlled-term field takes a term as its default value."));
      else if (term || FieldValuePolicy.isControlled(schema)) {
        if (!value.isObject() || !value.path("termUri").isTextual() || value.path("termUri").asText().isEmpty()
            || !value.path("rdfs:label").isTextual() || value.path("rdfs:label").asText().isEmpty())
          report.addFinding(new ValidationFinding("controlledStructure", STRUCTURAL, valuePath,
              "A controlled-term default requires an IRI and a label."));
        else {
          FieldValuePolicy.validate(value.get("termUri").textValue(), schema, valuePath + "/termUri", true)
              .forEach(report::addFinding);
          notChecked(schema, valuePath + "/termUri", report);
        }
      } else if (value.isTextual() || value.isNumber()) {
        if (value.isTextual() && value.textValue().isEmpty()) {
          report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, valuePath,
              "defaultValue must not be empty; omit it when there is no default."));
        } else {
          FieldValuePolicy.validate(value.asText(), schema, valuePath, true).forEach(report::addFinding);
          if (!value.asText().isEmpty()) notChecked(schema, valuePath, report);
        }
      }
    }
    schema.path("properties").fields().forEachRemaining(child -> {
      if (isChild(child.getValue()))
        validateSchema(child.getValue(), path + "/properties/" + escape(child.getKey()), report);
    });
  }

  static void validateInstance(@Nullable JsonNode instance, @Nullable JsonNode schema, String path, CedarValidationReport report) {
    if (schema == null || !schema.isObject() || instance == null) return;
    if (schema.path("items").isObject()) {
      if (instance.isArray()) for (int i = 0; i < instance.size(); i++)
        validateInstance(instance.get(i), schema.get("items"), path + "/" + i, report);
      return;
    }
    if (!instance.isObject()) return;
    String input = schema.path("_ui").path("inputType").asText();
    if (!input.isEmpty() && !STATIC.contains(input)) {
      FieldValuePolicy.validateConfiguration(schema, path).forEach(report::addFinding);
      boolean iri = FieldValuePolicy.isIriField(schema);
      String key = iri ? "@id" : "@value";
      if (!iri && (!instance.has("@value") || instance.has("@id")))
        report.addFinding(new ValidationFinding("valueShape", STRUCTURAL, path, "This field requires a literal value."));
      if (iri && instance.has("@value") && !instance.get("@value").isNull())
        report.addFinding(new ValidationFinding("valueShape", STRUCTURAL, path, "This field requires an IRI value."));
      if (instance.has("@id") && (!instance.get("@id").isTextual() || instance.get("@id").asText().isEmpty()))
        report.addFinding(new ValidationFinding("iriMalformed", STRUCTURAL, path + "/@id", "The stored IRI is empty or malformed."));
      JsonNode value = instance.path(key);
      boolean empty = input.equals("boolean") ? value.isNull()
          : value.isMissingNode() || value.isNull() || value.isTextual() && value.textValue().isEmpty();
      if (empty && schema.path("_valueConstraints").path("requiredValue").asBoolean())
        report.addFinding(new ValidationFinding("required", COMPLETENESS, path + "/" + key,
            "A value is required."));
      JsonNode label = instance.path("rdfs:label");
      if (!iri && !value.isNull() && !value.isMissingNode()) {
        if (label.isTextual())
          report.addFinding(new ValidationFinding("valueShape", STRUCTURAL, path + "/rdfs:label",
              "A literal cannot carry a resource label."));
        if (instance.has("@language") && (instance.has("@type")
            || !instance.path("@language").asText("").matches("[a-zA-Z]+(-[a-zA-Z0-9]+)*")))
          report.addFinding(new ValidationFinding("valueShape", STRUCTURAL, path + "/@language",
              "Use a language tag without a datatype."));
        if (instance.has("@type")) {
          if (instance.get("@type").isArray())
            report.addFinding(new ValidationFinding("valueShape", STRUCTURAL, path + "/@type",
                "A literal can have only one datatype."));
          else if (!CedarValidator.isIdentifierIri(instance.path("@type").asText("")))
            report.addFinding(new ValidationFinding("valueShape", STRUCTURAL, path + "/@type",
                "A datatype must be an absolute IRI."));
        }
      }
      if (!iri && value.isNull() && instance.has("rdfs:label"))
        report.addFinding(new ValidationFinding("valueShape", STRUCTURAL, path + "/rdfs:label",
            "A label cannot supply a missing literal. Set @value or remove rdfs:label."));
      if (label.isTextual() && !label.textValue().isEmpty()) {
        if (empty && FieldValuePolicy.isControlled(schema))
          report.addFinding(new ValidationFinding("controlledStructure", STRUCTURAL, path,
              "A controlled-term label requires an IRI."));
      }
      if (!input.equals("boolean") && value.isTextual() && !value.textValue().isEmpty()) {
        FieldValuePolicy.validate(value.textValue(), schema, path + "/" + key, false).forEach(report::addFinding);
        notChecked(schema, path + "/" + key, report);
      }
      if (input.equals("boolean")) {
        if (!value.isNull() && !value.isBoolean())
          report.addFinding(new ValidationFinding("booleanType", STRUCTURAL, path + "/@value",
              "Expected a native Boolean or null."));
        if (!FieldValuePolicy.isBooleanDatatype(instance.path("@type").asText()))
          report.addFinding(new ValidationFinding("valueType", STRUCTURAL, path + "/@type", "A Boolean answer states the datatype xsd:boolean."));
        if (instance.has("@language"))
          report.addFinding(new ValidationFinding("valueShape", STRUCTURAL, path, "Boolean literals cannot have a language."));
      }
      if (input.equals("duration")) {
        if (!value.isNull() && (!value.isTextual() || value.asText().isEmpty()))
          report.addFinding(new ValidationFinding("durationType", STRUCTURAL, path + "/@value",
              "Expected a nonempty xsd:duration string or null."));
        if ((!value.isNull() || instance.has("@type")) && !DurationPolicy.isDatatype(instance.path("@type").asText()))
          report.addFinding(new ValidationFinding("valueType", STRUCTURAL, path + "/@type", "Expected xsd:duration."));
      }
      if ((input.equals("numeric") || input.equals("temporal")) && !empty) {
        String expected = schema.path("_valueConstraints").path(input.equals("numeric") ? "numberType" : "temporalType").asText();
        String actual = instance.path("@type").asText();
        if (!expected.isEmpty() && !actual.equals(expected)
            && !actual.equals(expected.replace("xsd:", "http://www.w3.org/2001/XMLSchema#")))
          report.addFinding(new ValidationFinding("valueType", STRUCTURAL, path + "/@type",
              "The literal datatype does not match " + expected + "."));
      }
    }
    schema.path("properties").fields().forEachRemaining(child -> {
      if (isChild(child.getValue()))
        validateInstance(instance.get(child.getKey()), child.getValue(), path + "/" + escape(child.getKey()), report);
    });
  }

  private static void notChecked(JsonNode field, String path, CedarValidationReport report) {
    if (FieldValuePolicy.isControlled(field) || field.path("_ui").path("inputType").asText().startsWith("ext-"))
      report.addFinding(new ValidationFinding("semanticNotChecked", VERIFICATION, path,
          "Semantic membership has not been checked.", ValidationFinding.VerificationStatus.NOT_CHECKED));
  }

  static boolean isChild(JsonNode schema) {
    return schema.path("_ui").isObject() || schema.path("items").path("_ui").isObject();
  }
  static String escape(String key) { return key.replace("~", "~0").replace("/", "~1"); }
}
