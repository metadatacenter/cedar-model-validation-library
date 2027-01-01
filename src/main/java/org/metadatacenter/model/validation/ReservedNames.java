package org.metadatacenter.model.validation;

import java.util.Set;

/**
 * The names a child of a template or element, or an attribute a form-filler invents, may not take.
 *
 * <p>Every child's key, and every attribute name of an attribute-value field, becomes a property of
 * an instance's JSON object beside the properties CEDAR writes there itself. Such a name therefore
 * may not be a JSON-LD keyword, a CEDAR instance property or an object internal that JavaScript
 * consumers of the same document cannot hold as an ordinary key.
 *
 * <p>An attribute's name has one more constraint. In YAML an attribute-value field sits under {@code
 * children} beside answers and element occurrences, and only its keys tell a reader which of the three
 * a mapping is. An attribute therefore may not take a key that an answer or an element occurrence can
 * have there.
 *
 * <p>The validator and the artifact library's readers and builders all ask this class. The
 * TypeScript model library's {@code ReservedNames} answers the same questions with the same sets.
 */
public final class ReservedNames {
  /** The properties CEDAR writes into a template, element or field instance. */
  public static final Set<String> INSTANCE_PROPERTIES = Set.of("schema:name", "schema:description",
      "schema:identifier", "schema:isBasedOn", "pav:createdOn", "pav:createdBy", "pav:lastUpdatedOn",
      "pav:derivedFrom", "oslc:modifiedBy", "_annotations", "rdfs:label", "skos:notation", "skos:prefLabel",
      "skos:altLabel");

  /** The keys a JavaScript object treats as its own machinery rather than as data. */
  public static final Set<String> OBJECT_INTERNALS = Set.of("__proto__", "constructor", "prototype");

  /** The keys an answer or an element occurrence can have under {@code children} in an instance's YAML. */
  public static final Set<String> CHILD_INSTANCE_YAML_KEYS = Set.of("value", "id", "label", "notation", "prefLabel",
      "language", "datatype", "instanceType", "sourceSystem", "sourceIri", "sourceVersion", "type", "children",
      "annotations");

  private ReservedNames() {}

  /** Whether neither a child nor an attribute may take this name. */
  public static boolean isReservedName(String name) {
    return name.startsWith("@") || INSTANCE_PROPERTIES.contains(name) || OBJECT_INTERNALS.contains(name);
  }

  /** Whether an attribute of an attribute-value field may not take this name. */
  public static boolean isReservedAttributeName(String name) {
    return isReservedName(name) || CHILD_INSTANCE_YAML_KEYS.contains(name);
  }
}
