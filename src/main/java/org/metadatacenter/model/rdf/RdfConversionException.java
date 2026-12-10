package org.metadatacenter.model.rdf;

/**
 * A document that cannot be expressed as RDF. The message says which construct stands in the way:
 * a relative identifier, a literal carrying both a value and an identifier, a keyword RDF cannot
 * hold, and so on.
 */
public class RdfConversionException extends Exception {

  public RdfConversionException(String message, Throwable cause) {
    super(message, cause);
  }
}
