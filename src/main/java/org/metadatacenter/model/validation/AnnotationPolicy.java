package org.metadatacenter.model.validation;

import org.jspecify.annotations.Nullable;

import java.util.regex.Pattern;

/** Predicate keys must stand alone even where JSON-LD could interpret a prefix. */
public final class AnnotationPolicy {
  private AnnotationPolicy() {}

  // A bare scheme:word is indistinguishable from a CURIE. Reserve urn: (including short
  // CEDAR URNs), and recognize opaque schemes only with their characteristic syntax.
  private static final Pattern PREDICATE = Pattern.compile(
      "^(?:https?://[^/?#]+|(?!https?:)[a-z][a-z0-9+.-]*:/|urn:[^/?#]|mailto:[^@]+@.+|"
          + "did:[a-z0-9]+:.+|doi:10\\.[0-9]+/.+|tag:[^,]+,[0-9]{4}[^:]*:.+|tel:\\+[0-9]|data:[^,]*,)",
      Pattern.CASE_INSENSITIVE);

  public static boolean isValidKey(@Nullable String key) {
    return key != null && IdentifierPolicy.isValid(key) && PREDICATE.matcher(key).find();
  }
}
