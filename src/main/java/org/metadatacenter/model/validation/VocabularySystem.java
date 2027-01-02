package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import org.metadatacenter.model.validation.report.CedarValidationReport;

import java.util.List;
import java.util.regex.Pattern;

import static org.metadatacenter.model.validation.ValidationFinding.Category.STRUCTURAL;

/**
 * The system that holds a vocabulary, as an entry of a controlled-term definition and an answer identify it: {@code
 * system} under {@code vocabulary} in YAML, and {@code sourceSystem} in JSON. CEDAR looks a definition's vocabulary up
 * by this text and its acronym, so the text is a token with one spelling. The schemas require only a nonempty string.
 * The artifact library's readers apply {@link #isValid}, {@link TermProvenancePolicy} applies it to an answer, and the
 * TypeScript library's {@code VocabularySystem} applies the same rule.
 */
public final class VocabularySystem {
  /** What a reader or the validator says of a system that is not a token. */
  public static final String MESSAGE =
      "A vocabulary system is a lowercase letter followed by lowercase letters, digits or hyphens, such as bioportal.";

  private static final Pattern TOKEN = Pattern.compile("[a-z][a-z0-9-]*");
  private static final String KEY = "sourceSystem";

  private VocabularySystem() {}

  public static boolean isValid(String system) {
    return TOKEN.matcher(system).matches();
  }

  /** Checks each entry of one definition's {@code _valueConstraints}, including those of a resolved reference. */
  static void validate(JsonNode definition, String path, CedarValidationReport report) {
    JsonNode rules = definition.path("_valueConstraints");
    String rulesPath = path + "/_valueConstraints";
    for (String list : List.of("ontologies", "classes", "branches"))
      validateEntries(rules.path(list), rulesPath + "/" + list, report);
    validateOperands(rules, rulesPath, report);
  }

  private static void validateOperands(JsonNode rules, String path, CedarValidationReport report) {
    for (String list : List.of("values", "exclude"))
      validateEntries(rules.path(list), path + "/" + list, report);
  }

  private static void validateEntries(JsonNode entries, String path, CedarValidationReport report) {
    for (int i = 0; i < entries.size(); i++) {
      JsonNode entry = entries.path(i);
      String entryPath = path + "/" + i;
      JsonNode system = entry.path(KEY);
      if (system.isTextual() && !isValid(system.textValue()))
        report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, entryPath + "/" + KEY, MESSAGE));
      validateEntries(entry.path("of"), entryPath + "/of", report);
      validateOperands(entry.path("resolved"), entryPath + "/resolved", report);
    }
  }
}
