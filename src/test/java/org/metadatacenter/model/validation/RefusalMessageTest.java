package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.metadatacenter.model.validation.report.ValidationReport;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A rule that a generated schema enforces by structure alone is also stated in words. */
class RefusalMessageTest {
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static ObjectNode resource(String path) throws Exception {
    return (ObjectNode) MAPPER.readTree(TestResourcesUtils.getStringContent(path));
  }

  private static void assertRefused(ValidationReport report, String location, String message) {
    assertFalse(report.canSave());
    assertTrue(report.getErrors().stream().anyMatch(error -> message.equals(error.getMessage())
        && location.equals(error.getLocation())), report.toString());
  }

  @Test void anAttributeTakesAValue() throws Exception {
    ObjectNode instance = resource("instances/attribute-value-instance.jsonld");
    String attribute = instance.get("Additional Information").get(0).asText();
    instance.putObject(attribute).put("@id", "https://example.org/1");
    assertRefused(new CedarValidator().validateTemplateInstance(instance, resource("templates/attribute-value-template.json")),
        "/" + attribute, "An attribute takes a value, not an IRI");
  }

  @Test void anInstanceStatesAClassOnce() throws Exception {
    ObjectNode instance = resource("instances/nested-element-instance.jsonld");
    instance.putArray("@type").add("https://example.org/Study").add("https://example.org/Study");
    assertRefused(new CedarValidator().validateTemplateInstance(instance, resource("templates/nested-element-template.json")),
        "/@type/1", "@type states the class https://example.org/Study more than once");
  }

  @ParameterizedTest @ValueSource(strings = {"a.b", "$a"})
  void aChildKeyHasNoPeriodAndNoLeadingDollarSign(String key) throws Exception {
    ObjectNode template = resource("templates/attribute-value-template.json");
    ((ObjectNode) template.get("properties")).set(key, template.at("/properties/Name"));
    assertRefused(new CedarValidator().validateTemplate(template), "/properties/" + key,
        "Child key '" + key + "' must not begin with '$' or contain a period");
  }
}
