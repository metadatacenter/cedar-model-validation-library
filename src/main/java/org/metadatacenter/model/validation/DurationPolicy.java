package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.metadatacenter.model.validation.ValidationFinding.Category.*;

/** Exact XSD 1.1 duration arithmetic. Parsed amounts are never used to rewrite lexical values. */
public final class DurationPolicy {
  private DurationPolicy() {}

  private static final Pattern LITERAL = Pattern.compile(
      "-?P(?=.)(?:([0-9]++)Y)?(?:([0-9]++)M)?(?:([0-9]++)D)?"
          + "(?:T(?=.)(?:([0-9]++)H)?(?:([0-9]++)M)?(?:([0-9]++(?:\\.[0-9]*+)?|\\.[0-9]++)S)?)?");
  private static final List<String> UNITS = List.of("year", "month", "day", "hour", "minute", "second", "decimalSecond");
  static final List<String> RULES = List.of("minValue", "maxValue", "coarsestGranularity", "finestGranularity");
  private static final List<LocalDate> ANCHORS = List.of(LocalDate.of(1696, 9, 1), LocalDate.of(1697, 2, 1),
      LocalDate.of(1903, 3, 1), LocalDate.of(1903, 7, 1));

  static boolean isDatatype(String type) {
    return "xsd:duration".equals(type) || "http://www.w3.org/2001/XMLSchema#duration".equals(type);
  }

  public static boolean isValidLiteral(@Nullable String literal) {
    return literal != null && LITERAL.matcher(literal).matches();
  }

  private static BigDecimal component(Matcher matcher, int index) {
    String digits = matcher.group(index);
    return digits == null ? BigDecimal.ZERO : new BigDecimal(digits);
  }

  private enum Order { LESS, EQUAL, GREATER, INDETERMINATE }

  private record Amount(BigInteger months, BigDecimal seconds) {
    static Amount parse(String literal) {
      Matcher m = LITERAL.matcher(literal);
      if (!m.matches()) throw new IllegalArgumentException("Invalid xsd:duration");
      BigInteger months = component(m, 1).toBigIntegerExact().multiply(BigInteger.valueOf(12))
          .add(component(m, 2).toBigIntegerExact());
      BigDecimal seconds = component(m, 3).multiply(BigDecimal.valueOf(86400))
          .add(component(m, 4).multiply(BigDecimal.valueOf(3600)))
          .add(component(m, 5).multiply(BigDecimal.valueOf(60))).add(component(m, 6));
      return literal.startsWith("-") ? new Amount(months.negate(), seconds.negate()) : new Amount(months, seconds);
    }

    boolean representable(int first, int last) {
      if (months.signum() != 0 && (first > 1 || last == 0 && months.remainder(BigInteger.valueOf(12)).signum() != 0))
        return false;
      if (seconds.signum() == 0 || last == 6) return true;
      if (last < 2) return false;
      int unit = switch (last) {
        case 2 -> 86400;
        case 3 -> 3600;
        case 4 -> 60;
        default -> 1;
      };
      return seconds.remainder(BigDecimal.valueOf(unit)).signum() == 0;
    }

    // A Gregorian 400-year cycle contains exactly 146097 days. Only the remainder enters LocalDate.
    BigDecimal at(LocalDate date) {
      BigInteger[] cycles = months.divideAndRemainder(BigInteger.valueOf(4800));
      BigInteger days = cycles[0].multiply(BigInteger.valueOf(146097))
          .add(BigInteger.valueOf(date.plusMonths(cycles[1].longValueExact()).toEpochDay()));
      return new BigDecimal(days).multiply(BigDecimal.valueOf(86400)).add(seconds);
    }

    Order compare(Amount other) {
      int sign = at(ANCHORS.get(0)).compareTo(other.at(ANCHORS.get(0)));
      for (int i = 1; i < ANCHORS.size(); i++) {
        LocalDate date = ANCHORS.get(i);
        int next = at(date).compareTo(other.at(date));
        if (next != sign) return Order.INDETERMINATE;
      }
      return sign < 0 ? Order.LESS : sign > 0 ? Order.GREATER : Order.EQUAL;
    }
  }

  /** Null endpoints are unrestricted. An empty result means the rule set is consistent. */
  public static Optional<String> validateRules(@Nullable String min, @Nullable String max,
                                                @Nullable String coarse, @Nullable String fine) {
    int first = coarse == null ? 0 : UNITS.indexOf(coarse);
    int last = fine == null ? UNITS.size() - 1 : UNITS.indexOf(fine);
    if (first < 0 || last < first) return Optional.of("Unsupported or reversed duration granularity range.");
    if (min != null && !isValidLiteral(min)) return Optional.of("Invalid xsd:duration minValue.");
    if (max != null && !isValidLiteral(max)) return Optional.of("Invalid xsd:duration maxValue.");
    if (min != null && max != null) {
      Order order = Amount.parse(min).compare(Amount.parse(max));
      if (order == Order.INDETERMINATE) return Optional.of("Duration bounds are incomparable.");
      if (order == Order.GREATER) return Optional.of("Duration minimum exceeds maximum.");
    }
    return Optional.empty();
  }

  public static Optional<String> validateDefault(String literal, @Nullable String min, @Nullable String max,
                                                 @Nullable String coarse, @Nullable String fine) {
    return validate(literal, min, max, coarse, fine, "").stream().map(ValidationFinding::message).findFirst();
  }

  static Optional<String> validateRules(JsonNode rules) {
    for (String key : RULES)
      if (rules.has(key) && !rules.path(key).isTextual()) return Optional.of(key + " must be a string.");
    return validateRules(rules.path("minValue").textValue(), rules.path("maxValue").textValue(),
        rules.path("coarsestGranularity").textValue(), rules.path("finestGranularity").textValue());
  }

  static List<ValidationFinding> validate(String literal, JsonNode c, String path) {
    return validate(literal, c.path("minValue").textValue(), c.path("maxValue").textValue(),
        c.path("coarsestGranularity").textValue(), c.path("finestGranularity").textValue(), path);
  }

  private static List<ValidationFinding> validate(String literal, @Nullable String min, @Nullable String max,
                                                  @Nullable String coarse, @Nullable String fine, String path) {
    if (!isValidLiteral(literal))
      return List.of(new ValidationFinding("durationType", STRUCTURAL, path, "Invalid xsd:duration literal."));
    Optional<String> error = validateRules(min, max, coarse, fine);
    if (error.isPresent()) return List.of(new ValidationFinding("templateConstraint", STRUCTURAL, path, error.get()));
    Amount amount = Amount.parse(literal);
    List<ValidationFinding> out = new ArrayList<>();
    if (!amount.representable(coarse == null ? 0 : UNITS.indexOf(coarse), fine == null ? 6 : UNITS.indexOf(fine)))
      out.add(new ValidationFinding("durationGranularity", CONSTRAINT, path,
          "The permitted duration components cannot express this amount exactly."));
    if (min != null) checkBound(amount, min, true, path, out);
    if (max != null) checkBound(amount, max, false, path, out);
    return out;
  }

  private static void checkBound(Amount amount, String bound, boolean minimum, String path, List<ValidationFinding> out) {
    Order order = amount.compare(Amount.parse(bound));
    String key = minimum ? "minValue" : "maxValue";
    if (order == Order.INDETERMINATE)
      out.add(new ValidationFinding(key, CONSTRAINT, path,
          "Cannot establish compliance with " + key + " because the durations are incomparable."));
    else if (order == (minimum ? Order.LESS : Order.GREATER))
      out.add(new ValidationFinding(key, CONSTRAINT, path, minimum ? "Below the minimum." : "Above the maximum."));
  }
}
