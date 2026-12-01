package org.metadatacenter.model.validation;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The names an attribute-value field may not take: every reserved name, and the metadata keys of its
 * parent's YAML mapping. An element reserves the keys of its standalone mapping.
 */
class ReservedNamesTest {

  @ParameterizedTest(name = "{0} in a {1}: {2}")
  @CsvSource({
      "@id, TEMPLATE, true",
      "@id, ELEMENT, true",
      "pav:createdOn, ELEMENT, true",
      "__proto__, TEMPLATE, true",
      "name, TEMPLATE, true",
      "isBasedOn, TEMPLATE, true",
      "annotations, TEMPLATE, true",
      "createdOn, ELEMENT, true",
      "children, ELEMENT, true",
      "isBasedOn, ELEMENT, false",
      "annotations, ELEMENT, false",
      "Study Name, TEMPLATE, false",
      "Study Name, ELEMENT, false"})
  void shouldReserveAnAttributeValueFieldNameByItsParent(String name, ReservedNames.Parent parent, boolean reserved) {
    assertEquals(reserved, ReservedNames.isReservedAttributeValueFieldName(name, parent));
  }
}
