package org.metadatacenter.model.validation;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.databind.JsonNode;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;
import org.mozilla.javascript.EcmaError;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;

import java.util.HashMap;
import java.util.Map;

/** Checks CEDAR's value constraint, which is not a JSON Schema pattern keyword. */
final class FieldRegexValidation {
  private FieldRegexValidation() {}

  private static final class RegexWorkLimit extends RuntimeException {}

  /** The interpreter instructions one compilation or one match may take. */
  private static final int WORK_LIMIT = 1_000_000;

  /** Builds the expression for a browser pattern. Tests substitute one to simulate costly compilation. */
  @FunctionalInterface
  interface Compiler {
    Scriptable compile(Context context, Scriptable scope, String source);
  }

  // Pass the pattern as data, never as executable JavaScript. No flags, as in CEE.
  private static final Compiler RHINO = (context, scope, source) -> context.newObject(scope, "RegExp", new Object[]{source});

  private static final class RegexContext extends Context {
    private int remaining;
    RegexContext(ContextFactory factory) { super(factory); }
  }

  private static final ContextFactory CONTEXTS = new ContextFactory() {
    @Override protected Context makeContext() { return new RegexContext(this); }
    @Override protected void observeInstructionCount(Context context, int count) {
      RegexContext regexContext = (RegexContext) context;
      regexContext.remaining -= count;
      if (regexContext.remaining <= 0) throw new RegexWorkLimit();
    }
  };

  /** Request-local state: neither untrusted expressions nor mutable JS objects are globally cached. */
  private static final class Expressions implements AutoCloseable {
    private final Compiler compiler;
    private @Nullable RegexContext context;
    private @Nullable Scriptable scope;
    private final Map<String, @Nullable Scriptable> compiled = new HashMap<>();

    Expressions(Compiler compiler) { this.compiler = compiler; }

    /**
     * The compiled expression, or null for an invalid pattern. Compilation runs under the same work limit
     * as matching, so a pattern that exhausts it throws {@link RegexWorkLimit} and is not remembered.
     */
    @Nullable Scriptable compile(String regex) {
      if (context == null) {
        context = (RegexContext) CONTEXTS.enterContext();
        context.setLanguageVersion(Context.VERSION_ES6);
        context.setOptimizationLevel(-1);
        context.setInstructionObserverThreshold(10_000);
        context.setClassShutter(name -> false);
        scope = context.initSafeStandardObjects(null, true);
      }
      if (!compiled.containsKey(regex)) {
        context.remaining = WORK_LIMIT;
        try {
          compiled.put(regex, compiler.compile(context, java.util.Objects.requireNonNull(scope),
              "^(?:" + browserPattern(regex) + ")$"));
        } catch (EcmaError invalidPattern) {
          compiled.put(regex, null);
        }
      }
      return compiled.get(regex);
    }

    boolean matches(Scriptable expression, String value) {
      // Rhino counts regex VM instructions too. Abort excessive backtracking on this
      // thread rather than timing out a worker that would continue consuming CPU.
      RegexContext active = java.util.Objects.requireNonNull(context, "compile must run before matches");
      active.remaining = WORK_LIMIT;
      return Context.toBoolean(ScriptableObject.callMethod(active, expression, "test", new Object[]{value}));
    }

    @Override public void close() {
      if (context != null) context.close();
    }
  }

  /** Rhino 1.9.1 interprets property escapes without the u flag; ECMAScript treats p/P as literals. */
  private static String browserPattern(String pattern) {
    var result = new StringBuilder(pattern.length());
    for (int i = 0; i < pattern.length(); i++) {
      char c = pattern.charAt(i);
      if (c == '\\' && i + 1 < pattern.length()) {
        char next = pattern.charAt(++i);
        if (next != 'p' && next != 'P') result.append(c);
        result.append(next);
      } else result.append(c);
    }
    return result.toString();
  }

  static void validateConfiguration(JsonNode field, String path, java.util.List<ValidationFinding> out) {
    validateConfiguration(field, path, out, RHINO);
  }

  static void validateConfiguration(JsonNode field, String path, java.util.List<ValidationFinding> out, Compiler compiler) {
    JsonNode pattern = field.path("_valueConstraints").path("regex");
    if (pattern.isMissingNode()) return;
    if (!pattern.isTextual()) {
      out.add(new ValidationFinding("templateConstraint", ValidationFinding.Category.STRUCTURAL,
          path + "/_valueConstraints/regex", "A regular expression must be a string."));
      return;
    }
    if (pattern.textValue().isEmpty()) return;
    try (Expressions expressions = new Expressions(compiler)) {
      if (expressions.compile(pattern.textValue()) == null)
        out.add(new ValidationFinding("templateConstraint", ValidationFinding.Category.STRUCTURAL,
            path + "/_valueConstraints/regex", "The template contains an invalid regular expression."));
    } catch (RegexWorkLimit exceeded) {
      out.add(workLimitReached(path + "/_valueConstraints/regex"));
    }
  }

  static void validateValue(String value, JsonNode field, String path, java.util.List<ValidationFinding> out) {
    validateValue(value, field, path, out, RHINO);
  }

  static void validateValue(String value, JsonNode field, String path, java.util.List<ValidationFinding> out,
                            Compiler compiler) {
    String regex = field.path("_valueConstraints").path("regex").asText("");
    if (regex.isEmpty() || value.isEmpty()) return;
    // Compilation and matching share the limit handling: either may exhaust the work limit.
    try (Expressions expressions = new Expressions(compiler)) {
      Scriptable expression = expressions.compile(regex);
      if (expression == null) out.add(new ValidationFinding("templateConstraint", ValidationFinding.Category.STRUCTURAL,
          path, "The template contains an invalid regular expression."));
      else if (!expressions.matches(expression, value))
        out.add(new ValidationFinding("regex", ValidationFinding.Category.CONSTRAINT, path,
            "Does not match " + regex + "."));
    } catch (RegexWorkLimit exceeded) {
      out.add(workLimitReached(path));
    }
  }

  private static ValidationFinding workLimitReached(String path) {
    return new ValidationFinding("regexEvaluation", ValidationFinding.Category.VERIFICATION, path,
        "The regular expression exceeds the validation work limit; ask the template author to simplify it.",
        ValidationFinding.VerificationStatus.UNAVAILABLE);
  }
}
