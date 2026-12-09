package org.metadatacenter.model.validation.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The schema copy is read as the 1.x validator read the original schema. Each row gives a schema, an
 * instance, and whether the 1.x validator accepted the instance.
 */
class Jackson3TreesTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "{'properties':{'a':null},'required':['a']}|{'a':5}|true",
      "{'properties':{'a':null},'required':['a']}|{}|false",
      "{'properties':{'a':'s'}}|{'a':{'b':1}}|true",
      "{'properties':{'a':5}}|{'a':null}|true",
      "{'properties':{'a':false}}|{'a':'x'}|true",
      "{'properties':{'a':[]}}|{'a':'x'}|true",
      "{'items':null}|[5,'x']|true",
      "{'items':[null,'s']}|[5,'x']|true",
      "{'allOf':[null]}|5|true",
      "{'anyOf':[null]}|5|true",
      "{'oneOf':[null]}|5|true",
      "{'not':null}|5|false",
      "{'patternProperties':{'^a':null}}|{'ab':5}|true",
      "{'additionalProperties':null}|{'z':5}|false",
      "{'additionalProperties':'s'}|{'z':5}|false",
      "{'additionalProperties':true}|{'z':5}|true",
      "{'properties':{'a':{'$ref':'#/definitions/d'}},'definitions':{'d':null}}|{'a':5}|true",
      "{'additionalItems':null,'items':[{}]}|[1,2]|true",
      "{'additionalItems':false,'items':[{}]}|[1,2]|false",
      "{'dependencies':{'a':null}}|{'a':1}|true",
      "{'dependencies':{'a':['b']}}|{'a':1}|false",
      "{'properties':{'a':{'properties':{'b':null},'required':['b']}}}|{'a':{}}|false"})
  void readsANonObjectSubschemaAsTheFormerValidatorDid(String schema, String instance, boolean accepted) throws Exception {
    var compiled = FgeCompatFormats.REGISTRY.getSchema(Jackson3Trees.copySchema(MAPPER.readTree(json(schema))));
    assertEquals(accepted, compiled.validate(Jackson3Trees.copy(MAPPER.readTree(json(instance)))).isEmpty());
  }

  private static String json(String singleQuoted) {
    return singleQuoted.replace('\'', '"');
  }
}
