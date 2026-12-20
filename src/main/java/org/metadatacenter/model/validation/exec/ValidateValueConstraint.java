package org.metadatacenter.model.validation.exec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.metadatacenter.model.validation.CedarValidator;
import org.metadatacenter.model.validation.ModelValidator;
import org.metadatacenter.model.validation.report.ErrorItem;
import org.metadatacenter.model.validation.report.ValidationReport;

import java.io.File;

public class ValidateValueConstraint {
  private static final ObjectMapper MAPPER = new ObjectMapper();

  public static void main(String[] args) throws Exception {
    if (args.length != 1) {
      usage();
    }
    File valueConstraintFile = new File(args[0]);
    JsonNode valueConstraintNode = MAPPER.readTree(valueConstraintFile);

    ModelValidator cedarModelValidator = new CedarValidator();
    ValidationReport validationReport = cedarModelValidator.validateValueConstraint(valueConstraintNode);

    if (validationReport.getValidationStatus().equals("true")) {
      System.out.println("Value constraint is valid");
    } else {
      System.out.println("Value constraint is invalid. Found " + validationReport.getErrors().size() + " error(s)");
      for (ErrorItem errorItem : validationReport.getErrors()) {
        System.out.println("[ERROR]: " + errorItem.getMessage() + ", location: " + errorItem.getLocation());
      }
    }
  }

  private static void usage() {
    System.err.println("Usage: " + ValidateValueConstraint.class.getName() + " <valueConstraintFilePath>");
    System.exit(1);
  }
}
