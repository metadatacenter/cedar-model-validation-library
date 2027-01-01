package org.metadatacenter.model.validation;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The names a child may not take, and those an attribute of an attribute-value field may not take. */
class ReservedNamesTest {

  @ParameterizedTest(name = "{0}: child {1}, attribute {2}")
  @CsvSource({
      "@id, true, true",
      "pav:createdOn, true, true",
      "__proto__, true, true",
      "value, false, true",
      "id, false, true",
      "label, false, true",
      "notation, false, true",
      "prefLabel, false, true",
      "language, false, true",
      "datatype, false, true",
      "instanceType, false, true",
      "sourceSystem, false, true",
      "sourceIri, false, true",
      "sourceVersion, false, true",
      "type, false, true",
      "children, false, true",
      "annotations, false, true",
      "Language, false, false",
      "Type, false, false",
      "name, false, false",
      "propertyIri, false, false",
      "url, false, false",
      "Study Name, false, false"})
  void shouldReserveANameByWhatTakesIt(String name, boolean child, boolean attribute) {
    assertEquals(child, ReservedNames.isReservedName(name));
    assertEquals(attribute, ReservedNames.isReservedAttributeName(name));
  }
}
