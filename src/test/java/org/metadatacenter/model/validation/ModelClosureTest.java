package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.metadatacenter.model.rdf.RdfConverter;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The schema describes a closed document even when a historical template omitted local checks. */
class ModelClosureTest {
  private final CedarValidator validator = new CedarValidator();
  private static final ObjectMapper JSON = new ObjectMapper();

  private static ObjectNode template(String name) throws Exception {
    return (ObjectNode) JSON.readTree(TestResourcesUtils.getStringContent("templates/" + name + "-template.json"));
  }

  private static ObjectNode instance(String name) throws Exception {
    return (ObjectNode) JSON.readTree(TestResourcesUtils.getStringContent("instances/" + name + "-instance.jsonld"));
  }

  @Test void fixedTermsAreClosedEvenUnderAnOlderTemplate() throws Exception {
    var schema = template("single-field");
    var record = instance("single-field");
    assertTrue(validator.validateTemplateInstance(record, schema).canSave());
    String graph = RdfConverter.toNQuads(record, schema);
    assertTrue(graph.contains("<http://schema.org/isBasedOn> <" + record.get("schema:isBasedOn").asText() + ">"));
    assertTrue(graph.contains("\"Lorem Ipsum\"@la"));
    for (String key : List.of("schema:isBasedOn", "schema:name", "schema:description", "pav:createdBy",
        "oslc:modifiedBy", "pav:createdOn", "pav:lastUpdatedOn", "pav:derivedFrom", "rdfs:label", "skos:notation")) {
      var declaration = schema.withObject("/properties/@context/properties/" + key);
      declaration.remove(List.of("required", "additionalProperties"));
      var changed = record.deepCopy();
      var term = changed.withObject("/@context").putObject(key);
      assertFalse(validator.validateTemplateInstance(changed, schema).canSave(), key);
      term.put("@type", declaration.at("/properties/@type/enum/0").asText()).put("@id", "https://example.org/other");
      assertFalse(validator.validateTemplateInstance(changed, schema).canSave(), key);
    }
  }

  @Test void unmodeledDeclarationsAndInconsistentChildListsAreRejected() throws Exception {
    var schema = template("single-field");
    assertTrue(validator.validateTemplate(schema).canSave());
    for (String pointer : List.of("/properties/@id", "/properties/@context/properties/schema:name/properties",
        "/properties/@context/properties/schema:name/properties/@type", "/_ui/propertyLabels", "/_ui/propertyDescriptions")) {
      var changed = schema.deepCopy();
      changed.withObject(pointer).put("unknown", "extra");
      assertFalse(validator.validateTemplate(changed).canSave(), pointer);
    }
    for (String key : List.of("additionalProperties", "required")) {
      var changed = schema.deepCopy();
      changed.remove(key);
      assertFalse(validator.validateTemplate(changed).canSave(), key);
    }
    var changed = schema.deepCopy();
    changed.withArray("/_ui/order").removeAll();
    assertFalse(validator.validateTemplate(changed).canSave());
    changed = schema.deepCopy();
    changed.withArray("/required").remove(9);
    assertFalse(validator.validateTemplate(changed).canSave());
    changed = schema.deepCopy();
    changed.withArray("/required").addObject();
    assertFalse(validator.validateTemplate(changed).canSave());
    changed = schema.deepCopy();
    changed.set("additionalProperties", template("attribute-value").get("additionalProperties"));
    assertFalse(validator.validateTemplate(changed).canSave());
  }

  @Test void defectiveSchemasCannotSilentlyChangeHowTheRecordIsJudged() throws Exception {
    var schema = template("single-field");
    var record = instance("single-field");
    var changed = schema.deepCopy();
    changed.withArray("/_ui/order").removeAll();
    assertFalse(validator.validateTemplateInstance(record, changed).canSave());
    changed = schema.deepCopy();
    changed.withObject("/properties/@context/properties/schema:name/properties/@type").put("pattern", "^other$");
    assertFalse(validator.validateTemplate(changed).canSave());
    assertFalse(validator.validateTemplateInstance(record, changed).canSave());
    changed = schema.deepCopy();
    changed.withObject("/properties").putObject("@id");
    record.putObject("@id");
    assertFalse(validator.validateTemplate(changed).canSave());
    assertFalse(validator.validateTemplateInstance(record, changed).canSave());
  }

  @Test void attributesHaveExactlyOneOwnerAndAPropertyIri() throws Exception {
    var schema = template("attribute-value");
    var record = instance("attribute-value");
    assertTrue(validator.validateTemplateInstance(record, schema).canSave());
    var changed = record.deepCopy();
    changed.withArray("/Additional Information").remove(0);
    assertFalse(validator.validateTemplateInstance(changed, schema).canSave());
    changed = record.deepCopy();
    changed.remove("Key1");
    assertFalse(validator.validateTemplateInstance(changed, schema).canSave());
    changed = record.deepCopy();
    changed.withObject("/@context").remove("Key1");
    assertFalse(validator.validateTemplateInstance(changed, schema).canSave());
    changed = record.deepCopy();
    changed.withObject("/@context").put("Key3", "https://example.org/unowned");
    assertFalse(validator.validateTemplateInstance(changed, schema).canSave());
    changed = record.deepCopy();
    changed.withObject("/Key1").put("@type", "relative");
    assertFalse(validator.validateTemplateInstance(changed, schema).canSave());
    changed = record.deepCopy();
    changed.withObject("/@context").put("Key1", "relative");
    assertFalse(validator.validateTemplateInstance(changed, schema).canSave());
  }

  @Test void resourceTypesMustBeAbsoluteEvenOnUnansweredFields() throws Exception {
    var schema = template("multiple-element-items");
    var record = instance("multiple-element-items");
    var resource = record.withObject("/Participant/0/Disease");
    for (boolean answered : List.of(true, false)) {
      if (!answered) resource.removeAll();
      resource.put("@type", "urn:example:Class");
      assertTrue(validator.validateTemplateInstance(record, schema).canSave());
      for (String bad : List.of("@id", "relative")) {
        resource.put("@type", bad);
        assertFalse(validator.validateTemplateInstance(record, schema).canSave());
        resource.putArray("@type").add("urn:example:Class").add(bad);
        assertFalse(validator.validateTemplateInstance(record, schema).canSave());
      }
    }
  }

  @Test void attributeMappingsCannotChangeTheMeaningOfInheritedTerms() throws Exception {
    var schema = template("multiple-element-items");
    var record = instance("multiple-element-items");
    var occurrence = record.withObject("/Participant/0");
    var attributeSchema = template("attribute-value");
    schema.withObject("/properties/Participant/items/properties/@context")
        .set("additionalProperties", attributeSchema.at("/properties/@context/additionalProperties"));
    assertTrue(validator.validateTemplateInstance(record, schema).canSave());
    var context = occurrence.withObject("/@context");
    for (String name : List.of("xsd", "rdfs", "skos", "pav", "schema", "oslc", "@language")) {
      context.put(name, "https://example.org/redirect/");
      assertFalse(validator.validateTemplateInstance(record, schema).canSave(), name);
      context.remove(name);
    }
    var attributes = instance("attribute-value");
    attributes.withObject("/@context").put("@language", "https://example.org/language");
    assertFalse(validator.validateTemplateInstance(attributes, attributeSchema).canSave());
  }

  @Test void aRepeatedElementCannotBeOpenedToUndeclaredAnswers() throws Exception {
    var schema = template("multiple-element-items");
    var record = instance("multiple-element-items");
    assertTrue(validator.validateTemplateInstance(record, schema).canSave());
    schema.withObject("/properties/Participant/items").remove("additionalProperties");
    assertFalse(validator.validateTemplate(schema).canSave());
    record.withObject("/Participant/0").putObject("extra").put("@value", "unmapped");
    assertFalse(validator.validateTemplateInstance(record, schema).canSave());
  }
}
