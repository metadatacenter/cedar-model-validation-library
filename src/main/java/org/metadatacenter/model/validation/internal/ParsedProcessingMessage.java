package org.metadatacenter.model.validation.internal;

import com.networknt.schema.Error;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * Adapts a single networknt {@link Error} into the {@link ReportItem} shape the
 * validator reports. It also reproduces, for the two keywords whose wording the public API has
 * historically exposed, the exact English strings the former FGE engine emitted:
 *
 * <ul>
 *   <li>{@code required} &rarr; {@code object has missing required properties (['<field>'])}</li>
 *   <li>{@code additionalProperties} &rarr;
 *       {@code object instance has properties which are not allowed by the schema: ['<field>']}</li>
 * </ul>
 *
 * networknt reports one message per missing or disallowed property, so each adapted item names a
 * single property. For every other keyword the underlying networknt message is passed through, with
 * its doubled single-quote escaping normalised to single quotes, and preceded by the location it was
 * found at, as networknt worded it before its messages stopped naming one.
 */
public class ParsedProcessingMessage {

  private static final String KEYWORD_REQUIRED = "required";
  private static final String KEYWORD_ADDITIONAL_PROPERTIES = "additionalProperties";

  private final Error message;
  private final @Nullable String schemaResourceName;

  public ParsedProcessingMessage(Error message, @Nullable String schemaResourceName) {
    checkNotNull(message);
    this.message = message;
    this.schemaResourceName = schemaResourceName;
  }

  public Collection<ReportItem> getReportItems() {
    ReportItem reportItem = new ReportItem(
        getMessage(),
        getLocation(),
        schemaResourceName,
        getSchemaPointer());
    return Collections.singletonList(reportItem);
  }

  private @Nullable String getMessage() {
    String keyword = message.getKeyword();
    if (KEYWORD_REQUIRED.equals(keyword)) {
      return String.format("object has missing required properties (['%s'])", getSubjectProperty());
    }
    if (KEYWORD_ADDITIONAL_PROPERTIES.equals(keyword)) {
      return String.format("object instance has properties which are not allowed by the schema: ['%s']",
          getSubjectProperty());
    }
    return prettyText(message.getInstanceLocation() + ": " + message.getMessage());
  }

  /**
   * The property that a {@code required} or {@code additionalProperties} violation is about. Prefer
   * the explicit property carried on the message; fall back to the first message argument.
   */
  private @Nullable String getSubjectProperty() {
    String property = message.getProperty();
    if (property != null && !property.isEmpty()) {
      return property;
    }
    Object[] arguments = message.getArguments();
    if (arguments != null && arguments.length > 0 && arguments[0] != null) {
      return String.valueOf(arguments[0]);
    }
    return property;
  }

  private static @Nullable String prettyText(@Nullable String s) {
    return (s == null) ? null : s.replace("\"", "'");
  }

  /**
   * Where the violation is. A property the schema does not allow is reported where it is, below the
   * object holding it, so an author is taken to the key itself; networknt reports the object.
   */
  private String getLocation() {
    String location = message.getInstanceLocation().toString();
    if (KEYWORD_ADDITIONAL_PROPERTIES.equals(message.getKeyword())) {
      String property = getSubjectProperty();
      if (property != null && !property.isEmpty()) {
        return location + "/" + property.replace("~", "~0").replace("/", "~1");
      }
    }
    return location.isEmpty() ? "/" : location;
  }

  private @Nullable String getSchemaPointer() {
    return (message.getSchemaLocation() != null) ? message.getSchemaLocation().toString() : null;
  }

  public static class ReportItem {

    private final @Nullable String message;
    private final String location;
    private final @Nullable String schemaResource;
    private final @Nullable String schemaPointer;

    public ReportItem(@Nullable String message, String location, @Nullable String schemaResource,
                      @Nullable String schemaPointer) {
      this.message = message;
      this.location = location;
      this.schemaResource = schemaResource;
      this.schemaPointer = schemaPointer;
    }

    public @Nullable String getMessage() {
      return message;
    }

    public String getLocation() {
      return location;
    }

    public @Nullable String getSchemaResource() {
      return schemaResource;
    }

    public @Nullable String getSchemaPointer() {
      return schemaPointer;
    }
  }
}
