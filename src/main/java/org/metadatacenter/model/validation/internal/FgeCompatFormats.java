package org.metadatacenter.model.validation.internal;

import com.networknt.schema.ExecutionContext;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.dialect.Dialect;
import com.networknt.schema.dialect.Dialects;
import com.networknt.schema.format.Format;
import com.networknt.schema.i18n.DefaultMessageSource;
import com.networknt.schema.i18n.MessageSource;
import com.networknt.schema.path.PathType;

import org.metadatacenter.model.validation.IriReference;
import java.net.URISyntaxException;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.function.Supplier;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;

/**
 * Draft-04 {@code uri} and {@code date-time} format checkers retaining CEDAR's FGE compatibility rules. The legacy
 * {@code uri} format additionally accepts RFC 3987 Unicode IRI characters without rewriting values.
 *
 * <p>FGE's formats are more permissive than networknt's strict RFC 3986 / RFC 3339 built-ins:
 * <ul>
 *   <li>{@code uri} accepted any value that {@link java.net.URI} could parse, including relative
 *       references such as {@code tmp-1542047882174-1714355} that CEDAR uses for unsaved
 *       artifacts. networknt's built-in requires an absolute URI and would reject them.</li>
 *   <li>{@code date-time} was parsed with the Joda patterns {@code yyyy-MM-dd'T'HH:mm:ssZ} and
 *       {@code yyyy-MM-dd'T'HH:mm:ss.[0-9]{1,12}Z}, whose {@code Z} token accepts a numeric offset
 *       written with or without a colon (for example {@code -0800} as well as {@code -08:00}) and
 *       the literal {@code Z}. networknt's built-in requires the RFC 3339 colon form and would
 *       reject the offsets CEDAR timestamps carry.</li>
 * </ul>
 */
public final class FgeCompatFormats {

  private FgeCompatFormats() {
  }

  /**
   * Format assertion is enabled explicitly, so that the {@code uri} and {@code date-time} formats the
   * meta-schemas declare are enforced, and locations are reported as JSON Pointers.
   */
  public static final SchemaRegistryConfig CONFIG = SchemaRegistryConfig.builder()
      .pathType(PathType.JSON_POINTER)
      .formatAssertionsEnabled(true)
      .messageSource(new CedarMessages())
      .build();

  /**
   * A networknt {@link SchemaRegistry} for JSON Schema Draft-04 whose {@code uri} and
   * {@code date-time} format checkers retain FGE compatibility and accept Unicode IRI references.
   */
  public static final SchemaRegistry REGISTRY = buildRegistry();

  private static final DateTimeFormat DATE_TIME = new DateTimeFormat();

  /** Whether the {@code date-time} format admits a value, as the meta-schemas check it. */
  public static boolean acceptsDateTime(String value) {
    return DATE_TIME.matches(value);
  }

  private static SchemaRegistry buildRegistry() {
    Dialect v4 = Dialect.builder(Dialects.getDraft4())
        .format(new UriFormat())
        .format(new DateTimeFormat())
        .build();
    return SchemaRegistry.withDefaultDialect(v4, builder -> builder.schemaRegistryConfig(CONFIG));
  }

  /**
   * The validator's own messages, except that a {@code uri} format failure keeps the wording CEDAR has
   * always reported, which names IRIs as well as URIs.
   */
  private static final class CedarMessages implements MessageSource {

    private static final String URI_KEY = "cedar.format.uri";
    private static final String URI_MESSAGE = "does not match the {0} pattern must be a valid URI or IRI";

    @Override
    public String getMessage(String key, Supplier<String> defaultMessage, Locale locale, Object... arguments) {
      if (URI_KEY.equals(key)) {
        return new MessageFormat(URI_MESSAGE, locale).format(arguments);
      }
      return DefaultMessageSource.getInstance().getMessage(key, defaultMessage, locale, arguments);
    }
  }

  private static final class UriFormat implements Format {

    @Override
    public String getName() {
      return "uri";
    }

    @Override
    public String getMessageKey() {
      return CedarMessages.URI_KEY;
    }

    @Override
    public boolean matches(ExecutionContext executionContext, String value) {
      if (value == null) {
        return true;
      }
      try {
        IriReference.toUri(value);
        return true;
      } catch (URISyntaxException e) {
        return false;
      }
    }
  }

  private static final class DateTimeFormat implements Format {

    // The base civil time, matching Joda's yyyy-MM-dd'T'HH:mm:ss with an optional fractional part.
    // The trailing offset is required, as in FGE's Joda patterns; the two accepted spellings — with
    // or without a colon, or the literal Z — are covered by trying each formatter in turn.
    private static final DateTimeFormatter[] FORMATS = {
        buildFormatter("+HH:MM:ss"),
        buildFormatter("+HHMM")
    };

    @Override
    public String getName() {
      return "date-time";
    }

    @Override
    public String getMessageKey() {
      return "format.date-time";
    }

    private static DateTimeFormatter buildFormatter(String offsetPattern) {
      return new DateTimeFormatterBuilder()
          .appendPattern("yyyy-MM-dd'T'HH:mm:ss")
          .optionalStart()
          .appendFraction(ChronoField.NANO_OF_SECOND, 1, 9, true)
          .optionalEnd()
          .appendOffset(offsetPattern, "Z")
          .toFormatter();
    }

    @Override
    public boolean matches(ExecutionContext executionContext, String value) {
      return matches(value);
    }

    boolean matches(String value) {
      if (value == null) {
        return true;
      }
      for (DateTimeFormatter formatter : FORMATS) {
        try {
          formatter.parse(value);
          return true;
        } catch (RuntimeException e) {
          // Try the next accepted spelling.
        }
      }
      return false;
    }
  }
}
