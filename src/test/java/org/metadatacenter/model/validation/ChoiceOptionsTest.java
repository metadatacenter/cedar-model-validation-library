package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The options each validator refuses in a choice field. The TypeScript library reads the same cases. */
class ChoiceOptionsTest {
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final Set<String> MESSAGES =
      Set.of("Option labels must be unique.", "A single-choice field can select only one option.",
          "The default of a single-choice field must be its selected option.");

  @TestFactory Stream<DynamicTest> normativeCases() throws Exception {
    try (var input = getClass().getResourceAsStream("/concordance/choice-options.json")) {
      var corpus = MAPPER.readTree(input);
      return StreamSupport.stream(corpus.get("cases").spliterator(), false).map(row ->
          DynamicTest.dynamicTest(row.get("id").asText(), () -> {
            String kind = row.get("artifact").asText();
            ObjectNode artifact = corpus.get("artifacts").get(kind).deepCopy();
            ObjectNode field = (ObjectNode) artifact.at(row.get("at").asText());
            ((ObjectNode) field.get("_ui")).set("inputType", row.get("inputType"));
            ObjectNode rules = (ObjectNode) field.get("_valueConstraints");
            rules.set("literals", row.get("literals"));
            for (String key : List.of("multipleChoice", "defaultValue")) {
              rules.remove(key);
              if (row.has(key)) rules.set(key, row.get(key));
            }
            var validator = new CedarValidator();
            var report = kind.equals("template") ? validator.validateTemplate(artifact)
                : validator.validateTemplateField(artifact);

            List<String> expected = new ArrayList<>();
            row.get("paths").forEach(path -> expected.add(path.asText()));
            assertEquals(expected, report.getFindings().stream()
                .filter(finding -> MESSAGES.contains(finding.message())).map(ValidationFinding::path).sorted().toList());
            assertEquals(row.get("valid").asBoolean(), report.canSave(), report.toString());
          }));
    }
  }
}
