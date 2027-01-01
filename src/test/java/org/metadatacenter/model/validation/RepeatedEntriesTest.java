package org.metadatacenter.model.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The entries each validator refuses as repeats. The TypeScript library reads the same cases. */
class RepeatedEntriesTest {
  private static final ObjectMapper MAPPER = new ObjectMapper();

  @TestFactory Stream<DynamicTest> normativeCases() throws Exception {
    try (var input = getClass().getResourceAsStream("/concordance/repeated-entries.json")) {
      var corpus = MAPPER.readTree(input);
      return StreamSupport.stream(corpus.get("cases").spliterator(), false).map(row ->
          DynamicTest.dynamicTest(row.get("id").asText(), () -> {
            String kind = row.get("artifact").asText();
            ObjectNode artifact = corpus.get("artifacts").get(kind).deepCopy();
            artifact.withObject("/_valueConstraints").setAll((ObjectNode) row.get("rules"));
            var validator = new CedarValidator();
            var report = kind.equals("definition") ? validator.validateValueConstraint(artifact)
                : validator.validateTemplateField(artifact);

            List<String> expected = new ArrayList<>();
            row.get("repeats").forEach(path -> expected.add("/_valueConstraints/" + path.asText()));
            assertEquals(expected, report.getFindings().stream()
                .filter(finding -> finding.message().equals("This entry repeats an earlier one."))
                .map(ValidationFinding::path).sorted().toList());
            assertEquals(row.get("valid").asBoolean(), report.canSave(), report.toString());
          }));
    }
  }
}
