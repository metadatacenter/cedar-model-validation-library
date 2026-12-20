package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Optional;

import static org.metadatacenter.model.validation.ValidationFinding.Category.STRUCTURAL;

/** Read each migrated setting independently. Legacy definitions own only the datatype. */
final class TemporalRules {
  private TemporalRules() {}

  static JsonNode effective(JsonNode field, String key) {
    JsonNode rules = field.path("_valueConstraints");
    return rules.has(key) ? rules.path(key) : field.path("_ui").path(key);
  }

  static boolean migrated(JsonNode rules) {
    return rules.has("temporalGranularity") || rules.has("timezoneEnabled");
  }

  static Optional<String> check(String type, String precision, JsonNode zone) {
    if (!TemporalDefaultPolicy.compatible(type, precision))
      return Optional.of("An explicit compatible granularity is required for " + type + ".");
    boolean clock = type.equals("xsd:time") || type.equals("xsd:dateTime") && !precision.equals("day");
    if (clock && !zone.isBoolean()) return Optional.of("Clock precision requires a Boolean timezoneEnabled.");
    if (!clock && !zone.isMissingNode()) return Optional.of("Date precision cannot declare timezoneEnabled.");
    return Optional.empty();
  }

  static void validate(JsonNode field, String path, List<ValidationFinding> out) {
    JsonNode c = field.path("_valueConstraints");
    JsonNode ui = field.path("_ui");
    String here = path + "/_valueConstraints";
    if (!"temporal".equals(ui.path("inputType").asText())) {
      out.add(new ValidationFinding("templateConstraint", STRUCTURAL, here, "Temporal rules require a temporal field."));
      return;
    }
    if (c.has("defaultValue") && !c.path("defaultValue").isTextual())
      out.add(new ValidationFinding("templateConstraint", STRUCTURAL, here + "/defaultValue",
          "Expected a temporal string."));
    for (String key : List.of("temporalGranularity", "timezoneEnabled")) {
      if (c.has(key) && ui.has(key) && !c.path(key).equals(ui.path(key)))
        out.add(new ValidationFinding("templateConstraint", STRUCTURAL, here + "/" + key,
            here + "/" + key + " conflicts with " + path + "/_ui/" + key + "."));
    }
    check(c.path("temporalType").asText(), effective(field, "temporalGranularity").asText(),
        effective(field, "timezoneEnabled")).ifPresent(message ->
        out.add(new ValidationFinding("templateConstraint", STRUCTURAL, here, message)));
  }
}
