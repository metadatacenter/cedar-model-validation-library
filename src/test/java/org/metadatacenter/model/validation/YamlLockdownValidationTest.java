package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YamlLockdownValidationTest {
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private final ModelValidator validator = new CedarValidator();

  private static ObjectNode resource(String path) throws Exception {
    try (InputStream in = YamlLockdownValidationTest.class.getResourceAsStream("/" + path)) {
      return (ObjectNode) MAPPER.readTree(in);
    }
  }

  @Test
  void refusesBooleanDatatypeInAttributeValueGroup() throws Exception {
    ObjectNode template = resource("templates/attribute-value-template.json");
    ObjectNode instance = resource("instances/attribute-value-instance.jsonld");
    String attr = instance.get("Additional Information").get(0).asText();
    ObjectNode attrNode = (ObjectNode) instance.get(attr);
    attrNode.putNull("@value");
    attrNode.put("@type", "xsd:boolean");
    ValidationReport report = validator.validateTemplateInstance(instance, template);
    assertEquals("false", report.getValidationStatus());
    assertTrue(report.getErrors().stream().anyMatch(e -> e.getMessage().contains("xsd:boolean")));
  }

  @Test
  void refusesValueRecommendationEnabledAndActions() throws Exception {
    ObjectNode field = resource("fields/constrained-text-field.json");
    ((ObjectNode) field.get("_ui")).put("valueRecommendationEnabled", true);
    assertEquals("false", validator.validateTemplateField(field).getValidationStatus());

    ObjectNode controlled = resource("fields/controlled-text-field-actions.json");
    assertEquals("false", validator.validateTemplateField(controlled).getValidationStatus());
  }

  @Test
  void refusesEmptyDefaultBlankRegexAndBlankUnit() throws Exception {
    ObjectNode text = resource("fields/constrained-text-field.json");
    ((ObjectNode) text.get("_valueConstraints")).put("defaultValue", "");
    assertEquals("false", validator.validateTemplateField(text).getValidationStatus());

    ObjectNode regexField = resource("fields/constrained-text-field.json");
    ((ObjectNode) regexField.get("_valueConstraints")).put("regex", "   ");
    assertEquals("false", validator.validateTemplateField(regexField).getValidationStatus());

    ObjectNode numeric = resource("fields/numeric-field.json");
    ((ObjectNode) numeric.get("_valueConstraints")).put("unitOfMeasure", " ");
    assertEquals("false", validator.validateTemplateField(numeric).getValidationStatus());
  }

  @Test
  void refusesNonStandaloneIrisEverywhere() throws Exception {
    ObjectNode template = resource("templates/attribute-value-template.json");
    template.put("pav:createdBy", "users/alice");
    assertEquals("false", validator.validateTemplate(template).getValidationStatus());

    ObjectNode embedded = resource("templates/attribute-value-template.json");
    ((ObjectNode) embedded.get("properties").get("Name")).put("@id", "schema:field");
    assertEquals("false", validator.validateTemplate(embedded).getValidationStatus());

    ObjectNode img = resource("templates/static-field-template.json");
    img.get("properties").fields().forEachRemaining(e -> {
      JsonNode ui = e.getValue().path("_ui");
      if ("richtext".equals(ui.path("inputType").asText())) {
        ((ObjectNode) ui).put("inputType", "image");
        ((ObjectNode) ui).put("_content", "www.example.com/pic.png");
      }
    });
    assertEquals("false", validator.validateTemplate(img).getValidationStatus());

    ObjectNode instance = resource("instances/attribute-value-instance.jsonld");
    instance.put("oslc:modifiedBy", "org:user");
    assertEquals("false", validator.validateTemplateInstance(instance, resource("templates/attribute-value-template.json"))
        .getValidationStatus());
  }

  @Test
  void refusesRepeatedOperandsInsideIntersectionOf() throws Exception {
    JsonNode vc = MAPPER.readTree("""
        {
          "@context": {
            "xsd": "http://www.w3.org/2001/XMLSchema#",
            "pav": "http://purl.org/pav/",
            "bibo": "http://purl.org/ontology/bibo/",
            "oslc": "http://open-services.net/ns/core#",
            "schema": "http://schema.org/",
            "skos": "http://www.w3.org/2004/02/skos/core#",
            "schema:name": {"@type": "xsd:string"},
            "schema:description": {"@type": "xsd:string"},
            "skos:prefLabel": {"@type": "xsd:string"},
            "skos:altLabel": {"@type": "xsd:string"},
            "pav:createdOn": {"@type": "xsd:dateTime"},
            "pav:createdBy": {"@type": "@id"},
            "pav:lastUpdatedOn": {"@type": "xsd:dateTime"},
            "oslc:modifiedBy": {"@type": "@id"}
          },
          "@id": "https://repo.metadatacenter.org/value-constraints/10000000-0000-4000-8000-000000000001",
          "@type": "https://schema.metadatacenter.org/core/ValueConstraint",
          "schema:name": "Duplicate intersection",
          "schema:description": "Test",
          "pav:version": "1.0.0",
          "bibo:status": "bibo:published",
          "schema:schemaVersion": "1.7.0",
          "_valueConstraints": {
            "datatype": "iri",
            "values": [
              {
                "type": "intersection",
                "of": [
                  {"type": "ontology", "sourceAcronym": "DOID", "sourceName": "Human Disease Ontology"},
                  {"type": "ontology", "sourceAcronym": "DOID", "sourceName": "Human Disease Ontology", "version": "latest"}
                ]
              }
            ]
          }
        }
        """);
    assertEquals("false", validator.validateValueConstraint(vc).getValidationStatus());
  }

  @Test
  void validatesFieldLevelAnswerTypes() throws Exception {
    JsonNode typeRestriction = MAPPER.readTree("""
        {
          "oneOf": [
            { "type": "string", "format": "uri", "enum": ["https://schema.org/Person", "https://schema.org/Organization"] },
            { "type": "array", "minItems": 1, "items": { "type": "string", "format": "uri", "enum": ["https://schema.org/Person", "https://schema.org/Organization"] }, "uniqueItems": true }
          ]
        }
        """);

    ObjectNode text = resource("fields/constrained-text-field.json");
    ((ObjectNode) text.get("properties")).set("@type", typeRestriction.deepCopy());
    assertEquals("true", validator.validateTemplateField(text).getValidationStatus());

    // Numeric field cannot restrict answer @type
    ObjectNode numeric = resource("fields/numeric-field.json");
    ((ObjectNode) numeric.get("properties")).set("@type", typeRestriction.deepCopy());
    assertEquals("false", validator.validateTemplateField(numeric).getValidationStatus());

    // Mismatched oneOf enums refused
    ObjectNode mismatched = resource("fields/constrained-text-field.json");
    ObjectNode badArms = (ObjectNode) typeRestriction.deepCopy();
    ((com.fasterxml.jackson.databind.node.ArrayNode) badArms.at("/oneOf/1/items/enum")).remove(1);
    ((ObjectNode) mismatched.get("properties")).set("@type", badArms);
    assertEquals("false", validator.validateTemplateField(mismatched).getValidationStatus());

    // CURIE in field-level answer @type refused
    ObjectNode curie = resource("fields/constrained-text-field.json");
    JsonNode curieRestriction = MAPPER.readTree("""
        {
          "oneOf": [
            { "type": "string", "format": "uri", "enum": ["schema:Person"] },
            { "type": "array", "minItems": 1, "items": { "type": "string", "format": "uri", "enum": ["schema:Person"] }, "uniqueItems": true }
          ]
        }
        """);
    ((ObjectNode) curie.get("properties")).set("@type", curieRestriction);
    assertEquals("false", validator.validateTemplateField(curie).getValidationStatus());
  }
}
