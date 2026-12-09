package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import org.metadatacenter.model.validation.internal.Jackson3Trees;

/** Uses the same links definition as saved artifact validation. */
public final class ConstraintLinksValidation {
  private static final Schema SCHEMA = load();
  private ConstraintLinksValidation() {}
  private static Schema load() {
    try (var in = ConstraintLinksValidation.class.getResourceAsStream("/iri-field-meta-schema.json")) {
      ObjectNode document = (ObjectNode) new ObjectMapper().readTree(in);
      document.put("$ref", "#/definitions/valueConstraintsLinksFieldContent");
      return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_4).getSchema(Jackson3Trees.copySchema(document));
    } catch (java.io.IOException e) { throw new ExceptionInInitializerError(e); }
  }
  public static void validate(JsonNode links) {
    if (links == null || !SCHEMA.validate(Jackson3Trees.copy(links)).isEmpty())
      throw new IllegalArgumentException("links must contain only optional landingPage and icon HTTP(S) URLs");
  }
}
