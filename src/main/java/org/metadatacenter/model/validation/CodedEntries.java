package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.DecimalNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Finds the entries of a controlled-term list that repeat an earlier one, in JSON or in YAML. Two entries are the
 * same when they differ only by a stated default, a key whose absence means what the key states:
 * <ul>
 * <li>{@code version: "latest"}, or any other text, which pins no release;
 * <li>{@code sourceSystem: "bioportal"}, or blank text;
 * <li>{@code operator: "is-a"} on a branch;
 * <li>an empty {@code exclusions} list;
 * <li>{@code selectedByDefault: false};
 * <li>a {@code termDisplayLabel} equal to the {@code termLabel};
 * <li>in YAML, {@code termMaxDepth: 0} on a branch and {@code source: "CEDAR"} on a term.
 * </ul>
 * The meta-schemas refuse two identical entries with {@code uniqueItems}, which cannot express a default. The
 * TypeScript library's {@code CodedEntries} applies the same defaults.
 */
public final class CodedEntries {
  private CodedEntries() {}

  /** The position of each entry that is the same as an earlier entry of the list. */
  public static List<Integer> repeats(JsonNode entries) {
    return repeats(entries, CodedEntries::withoutDefaults);
  }

  /** The repeats that differ from every earlier entry only by a default, so that {@code uniqueItems} accepts them. */
  static List<Integer> restatements(JsonNode entries) {
    List<Integer> repeats = repeats(entries);
    repeats.removeAll(repeats(entries, entry -> entry));
    return repeats;
  }

  private static List<Integer> repeats(JsonNode entries, UnaryOperator<JsonNode> key) {
    List<Integer> repeats = new ArrayList<>();
    Set<JsonNode> seen = new HashSet<>();
    for (int i = 0; i < entries.size(); i++)
      if (entries.get(i).isObject() && !seen.add(key.apply(entries.get(i)))) repeats.add(i);
    return repeats;
  }

  /** The value without the defaults an entry states, at any depth, and with each number written one way. */
  private static JsonNode withoutDefaults(JsonNode value) {
    if (value.isArray()) {
      ArrayNode result = JsonNodeFactory.instance.arrayNode();
      value.forEach(item -> result.add(withoutDefaults(item)));
      return result;
    }
    if (value.isObject()) {
      ObjectNode result = JsonNodeFactory.instance.objectNode();
      for (var member : value.properties())
        if (!isDefault(value, member.getKey(), member.getValue()))
          result.set(member.getKey(), withoutDefaults(member.getValue()));
      return result;
    }
    return value.isNumber() ? DecimalNode.valueOf(value.decimalValue().stripTrailingZeros()) : value;
  }

  private static boolean isDefault(JsonNode entry, String key, JsonNode value) {
    String type = entry.path("type").asText();
    return switch (key) {
      // A reference's version identifies a revision. Any other entry pins a release with an object.
      case "version" -> value.isTextual() && !"reference".equals(type);
      case "sourceSystem" -> value.isTextual() && (TextPolicy.isBlank(value.asText()) || "bioportal".equals(value.asText()));
      case "operator" -> value.isTextual() && "is-a".equals(value.asText());
      case "exclusions" -> value.isArray() && value.isEmpty();
      case "selectedByDefault" -> value.isBoolean() && !value.booleanValue();
      case "termDisplayLabel" -> value.isTextual() && value.equals(entry.get("termLabel"));
      case "termMaxDepth" -> value.isNumber() && value.decimalValue().signum() == 0;
      case "source" -> value.isTextual() && "CEDAR".equals(value.asText()) && "term".equals(type);
      default -> false;
    };
  }
}
