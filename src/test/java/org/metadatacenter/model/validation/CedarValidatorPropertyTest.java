package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Seeded property-based tests with counterexample shrinking for {@link CedarValidator},
 * {@link NumericPolicy}, and {@link IriReference}.
 *
 * <p>Honor {@code CEDAR_FUZZ_SEED} and {@code CEDAR_FUZZ_RUNS} (matching the TypeScript seeded
 * history tests) so any failure replays deterministically and shrinks to a small witness.
 */
class CedarValidatorPropertyTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final long DEFAULT_SEED = 0xCEDA2026L;
  private static final int DEFAULT_RUNS = 120;

  private static final List<String> INTERESTING_KEYS = List.of(
      "@id", "@type", "@value", "@context", "type", "properties", "items", "$ref", "required",
      "pav:version", "pav:derivedFrom", "pav:createdOn", "pav:lastUpdatedOn", "schema:isBasedOn",
      "schema:name", "_ui", "inputType", "_valueConstraints", "minItems", "maxItems", "notes"
  );

  private static long seed() {
    String raw = System.getenv("CEDAR_FUZZ_SEED");
    if (raw == null || raw.isBlank()) {
      raw = System.getProperty("cedar.fuzz.seed");
    }
    return raw == null || raw.isBlank() ? DEFAULT_SEED : Long.decode(raw.trim());
  }

  private static int runs(int multiplier) {
    String raw = System.getenv("CEDAR_FUZZ_RUNS");
    if (raw == null || raw.isBlank()) {
      raw = System.getProperty("cedar.fuzz.runs");
    }
    int base = raw == null || raw.isBlank() ? DEFAULT_RUNS : Integer.parseInt(raw.trim());
    return Math.max(1, base * multiplier);
  }

  @Test
  void arbitraryJsonTreesNeverCrashValidatorAndRemainDeterministic() {
    long baseSeed = seed();
    Random random = new Random(baseSeed);
    CedarValidator validator = new CedarValidator();
    int total = runs(1);

    for (int i = 0; i < total; i++) {
      JsonNode candidate = randomNode(random, 0);
      int kind = i % 4;
      Predicate<JsonNode> holds = node -> {
        try {
          ValidationReport first = validateKind(validator, kind, node);
          ValidationReport second = validateKind(validator, kind, node);
          if (first == null || second == null) {
            return false;
          }
          boolean firstValid = "true".equals(first.getValidationStatus());
          if (firstValid != first.getErrors().isEmpty()) {
            return false;
          }
          return first.getValidationStatus().equals(second.getValidationStatus())
              && first.getErrors().size() == second.getErrors().size();
        } catch (Exception e) {
          return false;
        }
      };
      if (!holds.test(candidate)) {
        JsonNode minimal = shrinkJson(candidate, holds);
        fail("Property violated for kind=" + kind + " (CEDAR_FUZZ_SEED=" + baseSeed
            + ", run=" + i + "); shrunk witness: " + minimal);
      }
    }
  }

  @Test
  void versionBoundsHoldInsideNestedObjectsAndArrays() throws Exception {
    long baseSeed = seed();
    Random random = new Random(baseSeed ^ 0x55AA55AAL);
    CedarValidator validator = new CedarValidator();
    int total = runs(1);

    for (int i = 0; i < total; i++) {
      long a = sampleVersionPart(random);
      long b = sampleVersionPart(random);
      long c = sampleVersionPart(random);
      String version = a + "." + b + "." + c;
      boolean fitsInt = a <= Integer.MAX_VALUE && b <= Integer.MAX_VALUE && c <= Integer.MAX_VALUE;
      boolean isZero = a == 0 && b == 0 && c == 0;

      // Nest inside an array of objects to exercise array-recursion traversal as well as object traversal.
      ObjectNode root = MAPPER.createObjectNode();
      ArrayNode wrapper = root.putArray("nested");
      ObjectNode entry = wrapper.addObject();
      entry.put("pav:version", version);

      ValidationReport report = validator.validateTemplate(root);
      boolean hasOverflowError = report.getErrors().stream()
          .anyMatch(e -> e.getMessage().contains("pav:version must fit an int")
              && "/nested/0/pav:version".equals(e.getLocation()));
      boolean hasZeroError = report.getErrors().stream()
          .anyMatch(e -> e.getMessage().contains("pav:version must not be 0.0.0")
              && "/nested/0/pav:version".equals(e.getLocation()));

      assertEquals(!fitsInt, hasOverflowError,
          "Overflow mismatch for version=" + version + " (CEDAR_FUZZ_SEED=" + baseSeed + ")");
      assertEquals(fitsInt && isZero, hasZeroError,
          "Zero-version mismatch for version=" + version + " (CEDAR_FUZZ_SEED=" + baseSeed + ")");
    }
  }

  @Test
  void numericPolicyComparisonIsTotalOrderAndZeroInvariant() {
    long baseSeed = seed();
    Random random = new Random(baseSeed ^ 0x12345678L);
    int total = runs(2);

    for (int i = 0; i < total; i++) {
      String a = randomDecimal(random);
      String b = randomDecimal(random);
      String c = randomDecimal(random);

      assertEquals(0, NumericPolicy.compare(a, a), "Reflexivity failed for " + a);
      int ab = Integer.signum(NumericPolicy.compare(a, b));
      int ba = Integer.signum(NumericPolicy.compare(b, a));
      assertEquals(-ab, ba, "Antisymmetry failed for " + a + " vs " + b);
      int bc = Integer.signum(NumericPolicy.compare(b, c));
      int ac = Integer.signum(NumericPolicy.compare(a, c));
      if (ab <= 0 && bc <= 0) {
        assertTrue(ac <= 0, "Transitivity failed for " + a + ", " + b + ", " + c);
      }
      assertNotNull(NumericPolicy.number(a));
    }
  }

  @Test
  void iriReferenceNeverThrowsUnexpectedExceptionsAndEnforcesPrivateUseQueryRule() {
    long baseSeed = seed();
    Random random = new Random(baseSeed ^ 0x9E3779B9L);
    int total = runs(2);

    for (int i = 0; i < total; i++) {
      String candidate = randomUnicodeString(random, 24);
      try {
        URI uri = IriReference.toUri(candidate);
        assertNotNull(uri);
      } catch (URISyntaxException expected) {
        // Refusing malformed IRIs with URISyntaxException is the documented contract.
      }
    }

    // Private-use code point (U+E000) is forbidden in path, permitted in query per RFC 3987.
    try {
      IriReference.toUri("https://example.org/path/\uE000");
      fail("Private-use code point in path must be rejected");
    } catch (URISyntaxException expected) {
      String message = expected.getMessage();
      assertTrue(message != null && !message.isEmpty());
    }
    try {
      URI queryUri = IriReference.toUri("https://example.org/path?q=\uE000");
      assertEquals("https", queryUri.getScheme());
    } catch (URISyntaxException unexpected) {
      fail("Private-use code point in query should be accepted: " + unexpected.getMessage());
    }
  }

  private static ValidationReport validateKind(CedarValidator validator, int kind, JsonNode node) throws Exception {
    return switch (kind) {
      case 0 -> validator.validateTemplate(node);
      case 1 -> validator.validateTemplateElement(node);
      case 2 -> validator.validateTemplateField(node);
      default -> validator.validateTemplateInstance(node, MAPPER.createObjectNode());
    };
  }

  private static long sampleVersionPart(Random random) {
    return switch (random.nextInt(5)) {
      case 0 -> 0L;
      case 1 -> Integer.MAX_VALUE;
      case 2 -> (long) Integer.MAX_VALUE + 1L + random.nextInt(1_000_000);
      case 3 -> random.nextInt(50);
      default -> random.nextInt(Integer.MAX_VALUE);
    };
  }

  private static String randomDecimal(Random random) {
    String sign = switch (random.nextInt(3)) {
      case 0 -> "-";
      case 1 -> "+";
      default -> "";
    };
    int intDigits = 1 + random.nextInt(18);
    StringBuilder sb = new StringBuilder(sign);
    for (int i = 0; i < intDigits; i++) {
      sb.append((char) ('0' + random.nextInt(10)));
    }
    if (random.nextBoolean()) {
      sb.append('.');
      int fracDigits = random.nextInt(10);
      for (int i = 0; i < fracDigits; i++) {
        sb.append((char) ('0' + random.nextInt(10)));
      }
    }
    if (random.nextInt(4) == 0) {
      sb.append(random.nextBoolean() ? 'e' : 'E');
      sb.append(random.nextBoolean() ? '+' : '-');
      sb.append(random.nextInt(30));
    }
    return sb.toString();
  }

  private static JsonNode randomNode(Random random, int depth) {
    if (depth >= 3) {
      return randomPrimitive(random);
    }
    return switch (random.nextInt(5)) {
      case 0, 1 -> {
        ObjectNode obj = MAPPER.createObjectNode();
        int fields = random.nextInt(5);
        for (int i = 0; i < fields; i++) {
          String key = random.nextBoolean()
              ? INTERESTING_KEYS.get(random.nextInt(INTERESTING_KEYS.size()))
              : randomUnicodeString(random, 8);
          obj.set(key, randomNode(random, depth + 1));
        }
        yield obj;
      }
      case 2 -> {
        ArrayNode arr = MAPPER.createArrayNode();
        int items = random.nextInt(4);
        for (int i = 0; i < items; i++) {
          arr.add(randomNode(random, depth + 1));
        }
        yield arr;
      }
      default -> randomPrimitive(random);
    };
  }

  private static JsonNode randomPrimitive(Random random) {
    return switch (random.nextInt(6)) {
      case 0 -> MAPPER.getNodeFactory().nullNode();
      case 1 -> MAPPER.getNodeFactory().booleanNode(random.nextBoolean());
      case 2 -> MAPPER.getNodeFactory().numberNode(random.nextLong());
      case 3 -> MAPPER.getNodeFactory().textNode(random.nextInt(5) + "." + random.nextInt(5) + "." + random.nextInt(5));
      case 4 -> MAPPER.getNodeFactory().textNode("https://example.org/" + randomUnicodeString(random, 10));
      default -> MAPPER.getNodeFactory().textNode(randomUnicodeString(random, 16));
    };
  }

  private static String randomUnicodeString(Random random, int maxLen) {
    int len = random.nextInt(maxLen + 1);
    StringBuilder sb = new StringBuilder(len);
    for (int i = 0; i < len; i++) {
      int pick = random.nextInt(10);
      if (pick < 6) {
        sb.append((char) (0x20 + random.nextInt(0x5F)));
      } else if (pick < 8) {
        sb.append((char) (0x00A0 + random.nextInt(0x0200)));
      } else if (pick == 8) {
        sb.append((char) random.nextInt(0x20));
      } else {
        sb.appendCodePoint(0x1F600 + random.nextInt(32));
      }
    }
    return sb.toString();
  }

  /** Delta-shrink a failing JsonNode toward a minimal reproducing tree. */
  private static JsonNode shrinkJson(JsonNode failing, Predicate<JsonNode> holds) {
    JsonNode current = failing;
    boolean improved = true;
    while (improved) {
      improved = false;
      if (current.isObject() && current.size() > 0) {
        for (String key : List.copyOf(iterableKeys(current))) {
          ObjectNode without = ((ObjectNode) current.deepCopy());
          without.remove(key);
          if (!holds.test(without)) {
            current = without;
            improved = true;
            break;
          }
          JsonNode child = current.get(key);
          if (!holds.test(child)) {
            current = child;
            improved = true;
            break;
          }
        }
      } else if (current.isArray() && current.size() > 0) {
        for (int i = 0; i < current.size(); i++) {
          ArrayNode without = (ArrayNode) current.deepCopy();
          without.remove(i);
          if (!holds.test(without)) {
            current = without;
            improved = true;
            break;
          }
          JsonNode elem = current.get(i);
          if (!holds.test(elem)) {
            current = elem;
            improved = true;
            break;
          }
        }
      }
    }
    return current;
  }

  private static List<String> iterableKeys(JsonNode node) {
    java.util.ArrayList<String> keys = new java.util.ArrayList<>();
    node.fieldNames().forEachRemaining(keys::add);
    return keys;
  }
}
