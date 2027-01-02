package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.JsonNode;
import org.metadatacenter.model.validation.report.CedarValidationReport;

import java.util.HashSet;
import java.util.Set;

import static org.metadatacenter.model.validation.ValidationFinding.Category.STRUCTURAL;

/**
 * The options of a choice field. Each label identifies one option, so no two are the same. A radio field and a
 * single-choice list hold one answer, so at most one option is a default, and a {@code defaultValue} beside it is the
 * same option. A list that does not state {@code multipleChoice} is multiple-choice when its parent declares it as an
 * array, as the JSON reader takes it. The meta-schemas refuse two identical options with {@code uniqueItems}, which
 * cannot compare labels alone or count defaults.
 */
final class ChoiceOptions {
  private ChoiceOptions() {}

  static final String CONFLICT = "The default of a single-choice field must be its selected option.";
  private static final Set<String> INPUT_TYPES = Set.of("radio", "checkbox", "list");

  static void validate(JsonNode field, boolean repeats, String path, CedarValidationReport report) {
    String input = field.path("_ui").path("inputType").asText();
    JsonNode options = field.path("_valueConstraints").path("literals");
    if (!INPUT_TYPES.contains(input) || !options.isArray()) return;
    JsonNode multipleChoice = field.path("_valueConstraints").path("multipleChoice");
    boolean single = input.equals("radio")
        || input.equals("list") && !(multipleChoice.isMissingNode() ? repeats : multipleChoice.booleanValue());
    JsonNode defaultValue = field.path("_valueConstraints").path("defaultValue");
    String fallback = single && defaultValue.isTextual() ? defaultValue.textValue() : "";
    Set<String> labels = new HashSet<>();
    boolean selected = false;
    for (int i = 0; i < options.size(); i++) {
      String optionPath = path + "/_valueConstraints/literals/" + i;
      JsonNode label = options.get(i).path("label");
      if (label.isTextual() && !labels.add(label.textValue()))
        report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, optionPath + "/label",
            "Option labels must be unique."));
      if (!single || !options.get(i).path("selectedByDefault").booleanValue()) continue;
      if (selected)
        report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL, optionPath + "/selectedByDefault",
            "A single-choice field can select only one option."));
      else if (!fallback.isEmpty() && !fallback.equals(label.textValue()))
        report.addFinding(new ValidationFinding("templateConstraint", STRUCTURAL,
            path + "/_valueConstraints/defaultValue", CONFLICT));
      selected = true;
    }
  }
}
