package org.metadatacenter.model.validation;

import org.jspecify.annotations.Nullable;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Pattern;

/** Identifier positions use Java URI spelling; field values use IriReference and retain RDF spelling. */
public final class IdentifierPolicy {
  private IdentifierPolicy() {}

  // A bare scheme:word is indistinguishable from a CURIE. Reserve urn: (including short
  // CEDAR URNs), and recognize opaque schemes only with their characteristic syntax.
  private static final Pattern STANDALONE = Pattern.compile(
      "^(?:https?://[^/?#]+|(?!https?:)[a-z][a-z0-9+.-]*:/|urn:[^/?#]|mailto:[^@]+@.+|"
          + "did:[a-z0-9]+:.+|doi:10\\.[0-9]+/.+|tag:[^,]+,[0-9]{4}[^:]*:.+|tel:\\+[0-9]|data:[^,]*,)",
      Pattern.CASE_INSENSITIVE);

  public static URI reference(String value) throws URISyntaxException {
    IriReference.toUri(value);
    return new URI(value);
  }

  public static URI absolute(String value) throws URISyntaxException {
    URI uri = reference(value);
    if (!uri.isAbsolute()) throw new URISyntaxException(value, "An identifier must be an absolute IRI");
    return uri;
  }

  public static boolean isValid(@Nullable String value) {
    if (value == null) return false;
    try { absolute(value); return true; }
    catch (URISyntaxException e) { return false; }
  }

  /**
   * Whether the value is an absolute IRI that nothing could take for a prefixed name. An annotation's key
   * is one, and so is the IRI of a property, a term or a class that an artifact states. A prefixed name
   * such as {@code schema:name} is a valid IRI whose scheme is {@code schema}, so {@link #isValid} takes it.
   */
  public static boolean isStandalone(@Nullable String value) {
    return value != null && isValid(value) && STANDALONE.matcher(value).find();
  }

  /**
   * Whether a field-value IRI is a standalone absolute RFC 3987 IRI, preserving valid Unicode space
   * separators that {@link IriReference} allows while refusing relative references and prefixed names.
   */
  public static boolean isStandaloneReference(@Nullable String value) {
    if (value == null || value.isEmpty() || !STANDALONE.matcher(value).find()) return false;
    try {
      return IriReference.toUri(value).isAbsolute();
    } catch (URISyntaxException e) {
      return false;
    }
  }

  /** What is wrong with a value that {@link #isStandalone} refuses, to follow the name of its position. */
  public static String standaloneRequirement(String value) {
    return isValid(value) ? "must be an IRI written in full, not a prefixed name such as schema:name"
        : "must be an absolute IRI";
  }

  /** The value as a URI, refused unless {@link #isStandalone} takes it. */
  public static URI standalone(String value) throws URISyntaxException {
    URI uri = absolute(value);
    if (!isStandalone(value)) throw new URISyntaxException(value, "An identifier " + standaloneRequirement(value));
    return uri;
  }
}
