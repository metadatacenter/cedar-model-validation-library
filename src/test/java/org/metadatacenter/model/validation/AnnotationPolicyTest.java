package org.metadatacenter.model.validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class AnnotationPolicyTest {
  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", " ", "note", "relative/path", "_:b0", "rdfs:comment", "ex:note", "other:note",
      "https://example.org/bad name", "https://example.org/%xy", "urn:", "https:/note", "https:note"})
  void rejectsAmbiguousOrInvalidKeys(String key) {
    assertFalse(AnnotationPolicy.isValidKey(key));
  }

  @ParameterizedTest
  @ValueSource(strings = {"https://例え.org/名#語", "custom:/note", "ftp://example.org/n", "urn:note", "URN:isbn:42",
      "mailto:user@example.org", "did:example:123", "doi:10.1234/abc", "tag:example.org,2026:key", "tel:+123", "data:,x"})
  void acceptsPredicate(String key) {
    assertTrue(AnnotationPolicy.isValidKey(key));
  }

  @Test void leavesOtherIdentifiersAlone() {
    assertTrue(IdentifierPolicy.isValid("ex:note"));
  }
}
