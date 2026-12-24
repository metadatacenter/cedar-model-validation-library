package org.metadatacenter.model.validation;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Exact decimal values. No locale, Java numeric suffixes, hex floats or implicit trimming. */
public final class NumericPolicy {
  private NumericPolicy() {}
  private static final Pattern DECIMAL = Pattern.compile(
      "[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE](?<exponent>[+-]?[0-9]+))?");
  private static final int EXPONENT_BITS = 31;

  /**
   * Refuses an exponent beyond 2147483647 in either direction. BigDecimal itself accepts 2147483648 since JDK 21,
   * and the TypeScript library does not.
   */
  public static BigDecimal parse(String text) {
    Matcher decimal = DECIMAL.matcher(text);
    if (!decimal.matches()) throw new NumberFormatException("Expected a decimal number");
    BigDecimal exact = new BigDecimal(text);
    String exponent = decimal.group("exponent");
    if (exponent != null && new BigInteger(exponent).abs().bitLength() > EXPONENT_BITS)
      throw new NumberFormatException("Exponent outside the shared numeric range");
    return exact;
  }

  /** Retain the established integral Number shape without rounding larger integers or decimals. */
  public static Number number(String text) {
    BigDecimal exact = parse(text);
    if (text.indexOf('.') < 0 && text.indexOf('e') < 0 && text.indexOf('E') < 0) {
      BigInteger integer = exact.toBigIntegerExact();
      try { return integer.longValueExact(); }
      catch (ArithmeticException large) { return integer; }
    }
    return exact;
  }

  public static int compare(String left, String right) {
    return parse(left).compareTo(parse(right));
  }
}
