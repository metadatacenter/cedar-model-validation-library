package org.metadatacenter.model.validation;

import com.fasterxml.jackson.core.JsonPointer;
import com.google.common.collect.Maps;
import com.google.common.collect.Multimap;
import com.google.common.collect.Multimaps;
import com.networknt.schema.Error;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * Carries the outcome of a single failed schema validation. Each instance corresponds to one
 * {@code doValidation} call, so it holds the messages from validating one node against one schema,
 * keyed by the base location of that node within the enclosing artifact. The optional schema
 * resource name identifies the meta-schema file the node was validated against, when one applies.
 */
public class CedarModelValidationException extends Exception {

  private final Multimap<JsonPointer, Error> validationMessages =
      Multimaps.newSetMultimap(Maps.newHashMap(), HashSet::new);

  private @Nullable String schemaResourceName;

  public CedarModelValidationException() {
    super();
  }

  public void addValidationMessages(Collection<Error> messages, JsonPointer baseLocation) {
    checkNotNull(messages);
    checkNotNull(baseLocation);
    for (Error message : messages) {
      validationMessages.put(baseLocation, message);
    }
  }

  public void setSchemaResourceName(@Nullable String schemaResourceName) {
    this.schemaResourceName = schemaResourceName;
  }

  public @Nullable String getSchemaResourceName() {
    return schemaResourceName;
  }

  public Collection<Error> getValidationMessages() {
    return validationMessages.values();
  }

  public Multimap<JsonPointer, Error> getDetails() {
    return validationMessages;
  }

  @Override
  public String getMessage() {
    StringBuilder sb = new StringBuilder();
    boolean needSeparator = false;
    for (Error message : getValidationMessages()) {
      if (needSeparator) {
        sb.append("\n");
      }
      sb.append(message.getMessage());
      needSeparator = true;
    }
    return sb.toString();
  }
}
