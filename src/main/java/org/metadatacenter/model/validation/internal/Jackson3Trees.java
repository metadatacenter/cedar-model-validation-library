package org.metadatacenter.model.validation.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.POJONode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Set;

/**
 * Copies a Jackson 2 tree into the Jackson 3 tree the networknt validator reads. CEDAR's documents and
 * its public API stay on Jackson 2; the validator has moved to Jackson 3, whose classes live in another
 * package. Each node is copied with the same node type, so a number keeps the representation the
 * Jackson 2 reader gave it, and nothing passes through text on the way.
 */
public final class Jackson3Trees {

  private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

  // The Draft-04 keywords whose value is a schema, an array of schemas, or a map of names to schemas.
  private static final Set<String> SCHEMA_KEYWORDS = Set.of("additionalItems", "additionalProperties", "not");
  private static final Set<String> SCHEMA_ARRAY_KEYWORDS = Set.of("allOf", "anyOf", "oneOf");
  private static final Set<String> SCHEMA_MAP_KEYWORDS = Set.of("properties", "patternProperties", "definitions");

  private Jackson3Trees() {
  }

  /**
   * A copy of a Draft-04 schema in which each {@code required} entry is text. Draft-04 requires the
   * entries to be strings, and the meta-schemas refuse a stored template that holds another value, but a
   * schema given to the validator directly can still hold one. The validator requires the property an
   * entry spells as text. Jackson 2 spelled a number as its digits, a boolean or null as its literal and
   * an object or a list as the empty name; Jackson 3 spells null as the empty name and refuses an object
   * or a list. The browser's validator requires the names Jackson 2 gave, so the copy keeps them.
   */
  public static tools.jackson.databind.JsonNode copySchema(JsonNode schema) {
    tools.jackson.databind.JsonNode copy = copy(schema);
    textRequiredEntries(schema, copy);
    return copy;
  }

  private static void textRequiredEntries(JsonNode schema, tools.jackson.databind.JsonNode copy) {
    if (!schema.isObject()) {
      return;
    }
    ObjectNode object = (ObjectNode) copy;
    JsonNode required = schema.get("required");
    if (required != null && required.isArray()) {
      ArrayNode entries = NODES.arrayNode(required.size());
      required.forEach(entry -> entries.add(NODES.stringNode(entry.asText())));
      object.set("required", entries);
    }
    for (Map.Entry<String, JsonNode> property : schema.properties()) {
      String keyword = property.getKey();
      JsonNode value = property.getValue();
      if (SCHEMA_KEYWORDS.contains(keyword)) {
        textRequiredEntries(value, object.get(keyword));
      } else if (SCHEMA_ARRAY_KEYWORDS.contains(keyword) || (keyword.equals("items") && value.isArray())) {
        for (int i = 0; i < value.size(); i++) {
          textRequiredEntries(value.get(i), object.get(keyword).get(i));
        }
      } else if (keyword.equals("items")) {
        textRequiredEntries(value, object.get(keyword));
      } else if (SCHEMA_MAP_KEYWORDS.contains(keyword) || keyword.equals("dependencies")) {
        for (Map.Entry<String, JsonNode> member : value.properties()) {
          textRequiredEntries(member.getValue(), object.get(keyword).get(member.getKey()));
        }
      }
    }
  }

  public static tools.jackson.databind.JsonNode copy(JsonNode node) {
    return switch (node.getNodeType()) {
      case OBJECT -> {
        ObjectNode object = NODES.objectNode();
        for (Map.Entry<String, JsonNode> property : node.properties()) {
          object.set(property.getKey(), copy(property.getValue()));
        }
        yield object;
      }
      case ARRAY -> {
        ArrayNode array = NODES.arrayNode(node.size());
        for (JsonNode element : node) {
          array.add(copy(element));
        }
        yield array;
      }
      case STRING -> NODES.stringNode(node.textValue());
      case BOOLEAN -> NODES.booleanNode(node.booleanValue());
      case NULL -> NODES.nullNode();
      case MISSING -> NODES.missingNode();
      case NUMBER -> number(node);
      case BINARY -> binary(node);
      case POJO -> NODES.pojoNode(((POJONode) node).getPojo());
    };
  }

  private static tools.jackson.databind.JsonNode number(JsonNode node) {
    return switch (node.numberType()) {
      case INT -> NODES.numberNode(node.intValue());
      case LONG -> NODES.numberNode(node.longValue());
      case BIG_INTEGER -> NODES.numberNode(node.bigIntegerValue());
      case FLOAT -> NODES.numberNode(node.floatValue());
      case DOUBLE -> NODES.numberNode(node.doubleValue());
      case BIG_DECIMAL -> NODES.numberNode(node.decimalValue());
    };
  }

  private static tools.jackson.databind.JsonNode binary(JsonNode node) {
    try {
      return NODES.binaryNode(node.binaryValue());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
