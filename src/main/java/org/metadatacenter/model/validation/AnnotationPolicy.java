package org.metadatacenter.model.validation;

import org.jspecify.annotations.Nullable;

/** Predicate keys must stand alone even where JSON-LD could interpret a prefix. */
public final class AnnotationPolicy {
  private AnnotationPolicy() {}

  public static boolean isValidKey(@Nullable String key) {
    return IdentifierPolicy.isStandalone(key);
  }
}
