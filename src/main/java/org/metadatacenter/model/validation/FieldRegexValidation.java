package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;

/** Checks CEDAR's value constraint, which is not a JSON Schema pattern keyword. {@link PatternMatcher} judges it. */
final class FieldRegexValidation {
  private FieldRegexValidation() {}

  static void validateConfiguration(JsonNode field, String path, java.util.List<ValidationFinding> out) {
    JsonNode pattern = field.path("_valueConstraints").path("regex");
    if (pattern.isMissingNode()) return;
    if (!pattern.isTextual()) {
      out.add(new ValidationFinding("templateConstraint", ValidationFinding.Category.STRUCTURAL,
          path + "/_valueConstraints/regex", "A regular expression must be a string."));
      return;
    }
    if (TextPolicy.isBlank(pattern.textValue())) {
      out.add(new ValidationFinding("templateConstraint", ValidationFinding.Category.STRUCTURAL,
          path + "/_valueConstraints/regex", "A regular expression must not be blank."));
      return;
    }
    switch (PatternMatcher.run(pattern.textValue(), null).verdict()) {
      case INVALID -> out.add(invalidPattern(path + "/_valueConstraints/regex"));
      case LIMIT -> out.add(workLimitReached(path + "/_valueConstraints/regex"));
      default -> { }
    }
  }

  static void validateValue(String value, JsonNode field, String path, java.util.List<ValidationFinding> out) {
    String regex = field.path("_valueConstraints").path("regex").asText("");
    if (regex.isEmpty() || value.isEmpty()) return;
    switch (PatternMatcher.run(regex, value).verdict()) {
      case INVALID -> out.add(invalidPattern(path));
      case MISMATCH -> out.add(new ValidationFinding("regex", ValidationFinding.Category.CONSTRAINT, path,
          "Does not match " + regex + "."));
      case LIMIT -> out.add(workLimitReached(path));
      default -> { }
    }
  }

  private static ValidationFinding invalidPattern(String path) {
    return new ValidationFinding("templateConstraint", ValidationFinding.Category.STRUCTURAL, path,
        "The template contains an invalid regular expression.");
  }

  private static ValidationFinding workLimitReached(String path) {
    return new ValidationFinding("regexEvaluation", ValidationFinding.Category.VERIFICATION, path,
        "The regular expression exceeds the validation work limit; ask the template author to simplify it.",
        ValidationFinding.VerificationStatus.UNAVAILABLE);
  }
}
