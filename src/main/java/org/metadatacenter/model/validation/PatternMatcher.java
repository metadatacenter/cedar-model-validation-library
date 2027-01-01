package org.metadatacenter.model.validation;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Answers a field's pattern as ECMAScript does, in a counted number of steps.
 * <p>
 * A pattern is wrapped as {@code ^(?:pattern)$} and read without flags. The TypeScript library runs this same
 * matcher, instruction for instruction, so both libraries give one answer to every pattern on every machine,
 * including the answer that a pattern takes too much work. {@code java.util.regex} reads a different language
 * and counts no steps.
 * <p>
 * It departs from a browser in three ways. A group's name uses ASCII letters, digits, {@code $} and {@code _} alone,
 * and is used once. The inline flags of recent browsers, such as {@code (?i:a)}, are not read. The escapes of Unicode
 * mode, a backslash before <code>p{</code>, <code>P{</code> or <code>u{</code>, are invalid, where a browser without
 * that mode reads them as their own characters.
 */
final class PatternMatcher {
  /** The answer to a pattern, or to a pattern and a value. LIMIT means it needed more work than is allowed. */
  enum Verdict { VALID, MATCH, MISMATCH, INVALID, LIMIT }

  /** A verdict with the steps it took, which the shared cases hold both libraries to. */
  record Result(Verdict verdict, int steps) {}

  /** The steps one answer may take. Reading a run of characters counts one step for every 16 of them. */
  static final int MAX_STEPS = 1_000_000;
  static final int MAX_PATTERN = 10_000;
  static final int MAX_DEPTH = 250;

  /** The largest repeat count told apart from no limit at all. */
  private static final int MAX_COUNT = Integer.MAX_VALUE;

  @SuppressWarnings("serial")
  private static final class Invalid extends RuntimeException {
    Invalid() { super(null, null, false, false); }
  }

  @SuppressWarnings("serial")
  private static final class TooMuchWork extends RuntimeException {
    TooMuchWork() { super(null, null, false, false); }
  }

  /** A set of UTF-16 code units, as the first and last of each range in ascending order. */
  private record CharacterSet(int[] ranges) {
    static final CharacterSet DIGIT = new CharacterSet(new int[]{48, 57});
    static final CharacterSet WORD = new CharacterSet(new int[]{48, 57, 65, 90, 95, 95, 97, 122});
    static final CharacterSet SPACE = new CharacterSet(new int[]{9, 13, 32, 32, 160, 160, 0x1680, 0x1680,
        0x2000, 0x200a, 0x2028, 0x2029, 0x202f, 0x202f, 0x205f, 0x205f, 0x3000, 0x3000, 0xfeff, 0xfeff});
    static final CharacterSet NOT_LINE_END =
        new CharacterSet(new int[]{10, 10, 13, 13, 0x2028, 0x2029}).complement();

    static CharacterSet of(int character) { return new CharacterSet(new int[]{character, character}); }

    /** The ranges in ascending order with none overlapping. */
    static CharacterSet normalized(List<int[]> ranges) {
      var pairs = new ArrayList<int[]>();
      for (int[] range : ranges)
        for (int i = 0; i < range.length; i += 2) pairs.add(new int[]{range[i], range[i + 1]});
      pairs.sort((a, b) -> Integer.compare(a[0], b[0]));
      int[] set = new int[2 * pairs.size()];
      int size = 0;
      for (int[] pair : pairs)
        if (size > 0 && pair[0] <= set[size - 1] + 1) set[size - 1] = Math.max(set[size - 1], pair[1]);
        else {
          set[size++] = pair[0];
          set[size++] = pair[1];
        }
      return new CharacterSet(Arrays.copyOf(set, size));
    }

    /** Every code unit outside this set. */
    CharacterSet complement() {
      int[] outside = new int[ranges.length + 2];
      int size = 0;
      int next = 0;
      for (int i = 0; i < ranges.length; i += 2) {
        if (ranges[i] > next) {
          outside[size++] = next;
          outside[size++] = ranges[i] - 1;
        }
        next = ranges[i + 1] + 1;
      }
      if (next <= Character.MAX_VALUE) {
        outside[size++] = next;
        outside[size++] = Character.MAX_VALUE;
      }
      return new CharacterSet(Arrays.copyOf(outside, size));
    }

    boolean contains(int character) {
      int low = 0;
      int high = ranges.length >> 1;
      while (low < high) {
        int middle = (low + high) >> 1;
        if (character > ranges[2 * middle + 1]) low = middle + 1;
        else high = middle;
      }
      return 2 * low < ranges.length && character >= ranges[2 * low];
    }

    boolean isSingle() { return ranges.length == 2 && ranges[0] == ranges[1]; }
  }

  private sealed interface Node {
    record Characters(CharacterSet set) implements Node {}
    record Assertion(int op) implements Node {}
    record Group(int index, Node body) implements Node {}
    record Look(boolean behind, boolean negated, Node body) implements Node {}
    record Reference(int group) implements Node {}
    record NamedReference(String name) implements Node {}
    record Sequence(List<Node> items) implements Node {}
    record Alternatives(List<Node> items) implements Node {}
    record Repeat(Node body, Counts counts, int firstGroup, int endGroup) implements Node {}
  }

  private record Counts(int min, int max, boolean greedy) {}

  /** Reads a pattern by the ECMAScript grammar without flags, including the legacy forms browsers accept. */
  private static final class Parser {
    private final String source;
    private int at;
    private int depth;
    private int groups;
    private final Map<String, Integer> names = new HashMap<>();
    private final List<String> references = new ArrayList<>();
    /** How many groups the whole pattern captures, which decides what {@code \2} means before the second one. */
    private int total;
    private boolean named;

    Parser(String source) {
      this.source = source;
      boolean inSet = false;
      for (int i = 0; i < source.length(); i++) {
        char character = source.charAt(i);
        if (character == '\\') i++;
        else if (character == '[') inSet = true;
        else if (character == ']') inSet = false;
        else if (character == '(' && !inSet) {
          boolean name = source.startsWith("?<", i + 1) && charAt(i + 3) != '=' && charAt(i + 3) != '!';
          if (name || charAt(i + 1) != '?') total++;
          named |= name;
        }
      }
    }

    /** The code unit at an index, or -1 past the end. */
    private int charAt(int index) { return index < source.length() ? source.charAt(index) : -1; }

    private static boolean isDigit(int character) { return character >= '0' && character <= '9'; }

    private static boolean isLetter(int character) {
      return (character >= 'A' && character <= 'Z') || (character >= 'a' && character <= 'z');
    }

    Node parse() {
      Node root = alternatives();
      if (at < source.length()) throw new Invalid();
      for (String reference : references) if (!names.containsKey(reference)) throw new Invalid();
      return root;
    }

    private Node alternatives() {
      if (++depth > MAX_DEPTH) throw new TooMuchWork();
      var items = new ArrayList<Node>();
      items.add(sequence());
      while (take("|")) items.add(sequence());
      depth--;
      return items.size() == 1 ? items.get(0) : new Node.Alternatives(items);
    }

    private Node sequence() {
      var items = new ArrayList<Node>();
      while (at < source.length() && charAt(at) != '|' && charAt(at) != ')') items.add(term());
      return new Node.Sequence(items);
    }

    private boolean take(String text) {
      if (!source.startsWith(text, at)) return false;
      at += text.length();
      return true;
    }

    private Node term() {
      if (take("^")) return new Node.Assertion(START);
      if (take("$")) return new Node.Assertion(END);
      if (take("\\b")) return new Node.Assertion(IS_WORD_EDGE);
      if (take("\\B")) return new Node.Assertion(NOT_WORD_EDGE);
      int firstGroup = groups + 1;
      if (take("(?<=")) return new Node.Look(true, false, closed());
      if (take("(?<!")) return new Node.Look(true, true, closed());
      Node body = atom();
      Counts counts = quantifier();
      return counts == null ? body : new Node.Repeat(body, counts, firstGroup, groups + 1);
    }

    /** The rest of a group, up to and past its closing parenthesis. */
    private Node closed() {
      Node body = alternatives();
      if (!take(")")) throw new Invalid();
      return body;
    }

    private Node atom() {
      if (take("(?=")) return new Node.Look(false, false, closed());
      if (take("(?!")) return new Node.Look(false, true, closed());
      if (take("(?:")) return closed();
      if (take("(")) {
        int index = ++groups;
        if (take("?")) {
          String name = name();
          if (name == null || names.containsKey(name)) throw new Invalid();
          names.put(name, index);
        }
        return new Node.Group(index, closed());
      }
      if (take("[")) return new Node.Characters(characterClass());
      if (take(".")) return new Node.Characters(CharacterSet.NOT_LINE_END);
      if (take("\\")) return escape();
      if ("*+?".indexOf(charAt(at)) >= 0 || braces() != null) throw new Invalid();
      return new Node.Characters(CharacterSet.of(charAt(at++)));
    }

    /** A group's name in angle brackets, or null where there is none. */
    private @Nullable String name() {
      int end = at + 1;
      while (isLetter(charAt(end)) || charAt(end) == '$' || charAt(end) == '_' || (end > at + 1 && isDigit(charAt(end)))) end++;
      if (charAt(at) != '<' || end == at + 1 || charAt(end) != '>') return null;
      String name = source.substring(at + 1, end);
      at = end + 1;
      return name;
    }

    private record Braces(int end, int min, int max) {}

    /** The counts of a quantifier in braces, which leaves the position where it was. */
    private @Nullable Braces braces() {
      if (charAt(at) != '{') return null;
      int i = at + 1;
      int start = i;
      while (isDigit(charAt(i))) i++;
      if (i == start) return null;
      int min = count(start, i);
      int max = min;
      if (charAt(i) == ',') {
        start = ++i;
        while (isDigit(charAt(i))) i++;
        max = i == start ? MAX_COUNT : count(start, i);
      }
      return charAt(i) == '}' ? new Braces(i + 1, min, max) : null;
    }

    /** The number its digits write, or the largest count where it is larger. */
    private int count(int start, int end) {
      long value = 0;
      for (int i = start; i < end; i++) value = Math.min(MAX_COUNT, value * 10 + (charAt(i) - '0'));
      return (int) value;
    }

    private @Nullable Counts quantifier() {
      int min;
      int max = MAX_COUNT;
      if (take("*")) min = 0;
      else if (take("+")) min = 1;
      else if (take("?")) {
        min = 0;
        max = 1;
      } else {
        Braces braces = braces();
        if (braces == null) return null;
        if (braces.min > braces.max) throw new Invalid();
        at = braces.end;
        min = braces.min;
        max = braces.max;
      }
      return new Counts(min, max, !take("?"));
    }

    /** What follows a backslash outside a character class. */
    private Node escape() {
      int character = charAt(at);
      if (character >= '1' && character <= '9') {
        int end = at;
        while (isDigit(charAt(end))) end++;
        int group = count(at, end);
        if (group <= total) {
          at = end;
          return new Node.Reference(group);
        }
      }
      if (character == 'k' && named) {
        at++;
        String name = name();
        if (name == null) throw new Invalid();
        references.add(name);
        return new Node.NamedReference(name);
      }
      return new Node.Characters(escapedSet(false));
    }

    /** The set an escape stands for, read from the character after the backslash. */
    private CharacterSet escapedSet(boolean inClass) {
      int character = charAt(at++);
      if (character < 0 || (character == 'k' && named)) throw new Invalid();
      // Only Unicode mode reads an escape such as \p{L}. Without it the escape would match its own letters and braces.
      if ((character == 'p' || character == 'P' || character == 'u') && charAt(at) == '{') throw new Invalid();
      return switch (character) {
        case 'd' -> CharacterSet.DIGIT;
        case 'D' -> CharacterSet.DIGIT.complement();
        case 'w' -> CharacterSet.WORD;
        case 'W' -> CharacterSet.WORD.complement();
        case 's' -> CharacterSet.SPACE;
        case 'S' -> CharacterSet.SPACE.complement();
        default -> CharacterSet.of(escapedUnit(character, inClass));
      };
    }

    private int escapedUnit(int character, boolean inClass) {
      switch (character) {
        case 'f': return 12;
        case 'n': return 10;
        case 'r': return 13;
        case 't': return 9;
        case 'v': return 11;
        case 'b': return 8;
        case 'c': {
          int next = charAt(at);
          if (isLetter(next) || (inClass && (isDigit(next) || next == '_'))) return charAt(at++) % 32;
          // The backslash stands for itself, and the letter after it is read next.
          at--;
          return '\\';
        }
        case 'x':
        case 'u': {
          int end = at + (character == 'x' ? 2 : 4);
          int value = 0;
          for (int i = at; i < end; i++) {
            int digit = charAt(i) < 128 ? Character.digit(charAt(i), 16) : -1;
            // An escape without its digits stands for the letter alone.
            if (digit < 0) return character;
            value = value * 16 + digit;
          }
          at = end;
          return value;
        }
        case '0': case '1': case '2': case '3': case '4': case '5': case '6': case '7': {
          int value = character - '0';
          for (int i = 0; i < 2 && charAt(at) >= '0' && charAt(at) <= '7' && value * 8 <= 0xff; i++)
            value = value * 8 + (charAt(at++) - '0');
          return value;
        }
        default: return character;
      }
    }

    private CharacterSet characterClass() {
      boolean negated = take("^");
      var ranges = new ArrayList<int[]>();
      while (!take("]")) {
        CharacterSet first = classAtom();
        if (charAt(at) != '-' || charAt(at + 1) == ']') {
          ranges.add(first.ranges);
          continue;
        }
        at++;
        CharacterSet last = classAtom();
        // A hyphen beside a set such as \d stands for itself.
        if (!first.isSingle() || !last.isSingle()) {
          ranges.add(first.ranges);
          ranges.add(new int[]{'-', '-'});
          ranges.add(last.ranges);
        } else if (first.ranges[0] > last.ranges[0]) throw new Invalid();
        else ranges.add(new int[]{first.ranges[0], last.ranges[0]});
      }
      CharacterSet set = CharacterSet.normalized(ranges);
      return negated ? set.complement() : set;
    }

    private CharacterSet classAtom() {
      if (at >= source.length()) throw new Invalid();
      return take("\\") ? escapedSet(true) : CharacterSet.of(charAt(at++));
    }
  }

  private static final int MATCH = 0;
  private static final int START = 1;
  private static final int END = 2;
  private static final int IS_WORD_EDGE = 3;
  private static final int NOT_WORD_EDGE = 4;
  /** set, direction */
  private static final int SET = 5;
  /** set, direction, least, most: a greedy repetition of one set */
  private static final int RUN = 6;
  /** register: the position */
  private static final int SAVE = 7;
  /** register: zero */
  private static final int ZERO = 8;
  /** group, direction */
  private static final int REFERENCE = 9;
  private static final int JUMP = 10;
  /** target tried after the next instruction */
  private static final int SPLIT = 11;
  /** counter, least, most, greedy, exit */
  private static final int LOOP = 12;
  /** position register, first capture register, end capture register */
  private static final int ENTER = 13;
  /** counter, position register, least, loop */
  private static final int REPEAT = 14;
  /** look, negated, exit */
  private static final int LOOK = 15;
  /** look, negated */
  private static final int LOOK_END = 16;

  /** A growing list of numbers. */
  private static final class Numbers {
    int[] values = new int[64];
    int size;

    void add(int... added) {
      if (size + added.length > values.length) values = Arrays.copyOf(values, 2 * values.length);
      System.arraycopy(added, 0, values, size, added.length);
      size += added.length;
    }

    void addEntry(int first, int second, int third) {
      if (size + 3 > values.length) values = Arrays.copyOf(values, 2 * values.length);
      values[size++] = first;
      values[size++] = second;
      values[size++] = third;
    }
  }

  /** A pattern's instructions, with the sets they name and the registers they write. */
  private static final class Program {
    final Numbers code = new Numbers();
    final List<CharacterSet> sets = new ArrayList<>();
    private final Map<String, Integer> names;
    /** Captures come first, a start and an end each, then the counter and the start of every loop. */
    int registers;
    int looks;
    final boolean anchored;

    Program(Node root, Parser parser) {
      names = parser.names;
      registers = 2 * parser.groups + 2;
      // A pattern such as a)|(?:b closes the wrapping group itself, and can then match from any position.
      anchored = root instanceof Node.Sequence;
      emit(root, 1);
      code.add(MATCH);
    }

    private int setIndex(CharacterSet set) {
      sets.add(set);
      return sets.size() - 1;
    }

    /** Append the instructions of a node that reads forwards, or backwards inside a lookbehind. */
    private void emit(Node node, int direction) {
      switch (node) {
        case Node.Characters characters -> code.add(SET, setIndex(characters.set), direction);
        case Node.Assertion assertion -> code.add(assertion.op);
        case Node.Reference reference -> code.add(REFERENCE, reference.group, direction);
        case Node.NamedReference reference ->
            code.add(REFERENCE, Objects.requireNonNull(names.get(reference.name)), direction);
        case Node.Group group -> {
          int register = 2 * group.index;
          code.add(SAVE, direction > 0 ? register : register + 1);
          emit(group.body, direction);
          code.add(SAVE, direction > 0 ? register + 1 : register);
        }
        case Node.Sequence sequence -> {
          int size = sequence.items.size();
          for (int i = 0; i < size; i++) emit(sequence.items.get(direction > 0 ? i : size - 1 - i), direction);
        }
        case Node.Alternatives alternatives -> {
          var jumps = new ArrayList<Integer>();
          int last = alternatives.items.size() - 1;
          for (int i = 0; i < last; i++) {
            int split = code.size;
            code.add(SPLIT, 0);
            emit(alternatives.items.get(i), direction);
            jumps.add(code.size + 1);
            code.add(JUMP, 0);
            code.values[split + 1] = code.size;
          }
          emit(alternatives.items.get(last), direction);
          for (int jump : jumps) code.values[jump] = code.size;
        }
        case Node.Look look -> {
          int index = looks++;
          int start = code.size;
          code.add(LOOK, index, look.negated ? 1 : 0, 0);
          emit(look.body, look.behind ? -1 : 1);
          code.add(LOOK_END, index, look.negated ? 1 : 0);
          code.values[start + 3] = code.size;
        }
        case Node.Repeat repeat -> {
          Counts counts = repeat.counts;
          if (repeat.body instanceof Node.Characters characters && counts.greedy) {
            code.add(RUN, setIndex(characters.set), direction, counts.min, counts.max);
            return;
          }
          int counter = registers++;
          int start = registers++;
          code.add(ZERO, counter);
          int loop = code.size;
          code.add(LOOP, counter, counts.min, counts.max, counts.greedy ? 1 : 0, 0);
          code.add(ENTER, start, 2 * repeat.firstGroup, 2 * repeat.endGroup);
          emit(repeat.body, direction);
          code.add(REPEAT, counter, start, counts.min, loop);
          code.values[loop + 5] = code.size;
        }
      }
    }
  }

  private final Program program;
  private final String text;
  private int steps;
  /** Unset registers hold -1. An attempt that fails puts back every value it changed. */
  private final int[] registers;
  /**
   * What to go back to, three numbers each. A choice is an instruction, the position to resume it from, and
   * the last position to resume it from. A register's earlier value is the complement of its number, then the value.
   */
  private final Numbers stack = new Numbers();
  /** The height of the stack and the position where each assertion began. */
  private final int[] heights;
  private final int[] positions;

  private PatternMatcher(Program program, String text) {
    this.program = program;
    this.text = text;
    registers = new int[program.registers];
    Arrays.fill(registers, -1);
    heights = new int[program.looks];
    positions = new int[program.looks];
  }

  /** The verdict on a value, or on the pattern alone where the value is null. */
  static Result run(String pattern, @Nullable String value) {
    if (pattern.length() > MAX_PATTERN) return new Result(Verdict.LIMIT, 0);
    PatternMatcher matcher = null;
    try {
      Parser parser = new Parser("^(?:" + pattern + ")$");
      Node root = parser.parse();
      if (value == null) return new Result(Verdict.VALID, 0);
      matcher = new PatternMatcher(new Program(root, parser), value);
      Verdict verdict = matcher.matches() ? Verdict.MATCH : Verdict.MISMATCH;
      return new Result(verdict, matcher.steps);
    } catch (Invalid invalid) {
      return new Result(Verdict.INVALID, 0);
    } catch (TooMuchWork exceeded) {
      return new Result(Verdict.LIMIT, matcher == null ? 0 : matcher.steps);
    }
  }

  private boolean matches() {
    int last = program.anchored ? 0 : text.length();
    for (int start = 0; start <= last; start++) if (matchesFrom(start)) return true;
    return false;
  }

  private void spend(int count) {
    steps += count;
    if (steps > MAX_STEPS) throw new TooMuchWork();
  }

  private boolean isWord(int position) {
    return position >= 0 && position < text.length() && CharacterSet.WORD.contains(text.charAt(position));
  }

  private void write(int register, int value) {
    stack.addEntry(~register, registers[register], 0);
    registers[register] = value;
  }

  /** Take the last entry off the stack, putting back the register value it holds, if it holds one. */
  private void undo() {
    int top = stack.size - 3;
    if (stack.values[top] < 0) registers[~stack.values[top]] = stack.values[top + 1];
    stack.size = top;
  }

  private boolean matchesFrom(int origin) {
    int[] code = program.code.values;
    int pc = 0;
    int position = origin;
    for (;;) {
      spend(1);
      boolean failed = false;
      switch (code[pc]) {
        case MATCH:
          return true;
        case START:
          failed = position != 0;
          pc++;
          break;
        case END:
          failed = position != text.length();
          pc++;
          break;
        case IS_WORD_EDGE:
        case NOT_WORD_EDGE:
          failed = (isWord(position - 1) != isWord(position)) != (code[pc] == IS_WORD_EDGE);
          pc++;
          break;
        case SET: {
          int direction = code[pc + 2];
          int index = direction > 0 ? position : position - 1;
          failed = index < 0 || index >= text.length() || !program.sets.get(code[pc + 1]).contains(text.charAt(index));
          position += direction;
          pc += 3;
          break;
        }
        case RUN: {
          CharacterSet set = program.sets.get(code[pc + 1]);
          int direction = code[pc + 2];
          int min = code[pc + 3];
          int most = Math.min(code[pc + 4], direction > 0 ? text.length() - position : position);
          int first = direction > 0 ? position : position - 1;
          int count = 0;
          while (count < most && set.contains(text.charAt(first + direction * count))) count++;
          spend(count >> 4);
          failed = count < min;
          pc += 5;
          if (count > min) stack.addEntry(pc, position + direction * (count - 1), position + direction * min);
          position += direction * count;
          break;
        }
        case SAVE:
          write(code[pc + 1], position);
          pc += 2;
          break;
        case ZERO:
          write(code[pc + 1], 0);
          pc += 2;
          break;
        case REFERENCE: {
          int start = registers[2 * code[pc + 1]];
          int end = registers[2 * code[pc + 1] + 1];
          int direction = code[pc + 2];
          // A group that has not matched stands for no text.
          int length = start < 0 || end < 0 ? 0 : end - start;
          int from = direction > 0 ? position : position - length;
          spend(length >> 4);
          failed = from < 0 || from + length > text.length() || (length > 0 && !text.regionMatches(from, text, start, length));
          position += direction * length;
          pc += 3;
          break;
        }
        case JUMP:
          pc = code[pc + 1];
          break;
        case SPLIT:
          stack.addEntry(code[pc + 1], position, position);
          pc += 2;
          break;
        case LOOP: {
          int count = registers[code[pc + 1]];
          int exit = code[pc + 5];
          int body = pc + 6;
          if (count < code[pc + 2]) pc = body;
          else if (count >= code[pc + 3]) pc = exit;
          else {
            boolean greedy = code[pc + 4] == 1;
            stack.addEntry(greedy ? exit : body, position, position);
            pc = greedy ? body : exit;
          }
          break;
        }
        case ENTER: {
          write(code[pc + 1], position);
          int end = code[pc + 3];
          spend((end - code[pc + 2]) >> 4);
          for (int register = code[pc + 2]; register < end; register++)
            if (registers[register] != -1) write(register, -1);
          pc += 4;
          break;
        }
        case REPEAT: {
          int count = registers[code[pc + 1]];
          // Past the least count, a turn that read nothing ends the loop rather than repeating for ever.
          failed = count >= code[pc + 3] && position == registers[code[pc + 2]];
          if (!failed) write(code[pc + 1], count + 1);
          pc = code[pc + 4];
          break;
        }
        case LOOK:
          heights[code[pc + 1]] = stack.size;
          positions[code[pc + 1]] = position;
          if (code[pc + 2] == 1) stack.addEntry(code[pc + 3], position, position);
          pc += 4;
          break;
        case LOOK_END: {
          int height = heights[code[pc + 1]];
          if (code[pc + 2] == 1) {
            while (stack.size > height) undo();
            failed = true;
            break;
          }
          // An assertion that holds is not searched again, but what it captured can still be undone.
          int kept = height;
          for (int i = height; i < stack.size; i += 3)
            if (stack.values[i] < 0) {
              stack.values[kept] = stack.values[i];
              stack.values[kept + 1] = stack.values[i + 1];
              stack.values[kept + 2] = 0;
              kept += 3;
            }
          stack.size = kept;
          position = positions[code[pc + 1]];
          pc += 3;
          break;
        }
        default:
          throw new IllegalStateException("Unknown instruction " + code[pc]);
      }
      if (!failed) continue;
      for (;;) {
        if (stack.size == 0) return false;
        int top = stack.size - 3;
        if (stack.values[top] < 0) {
          undo();
          continue;
        }
        pc = stack.values[top];
        position = stack.values[top + 1];
        int last = stack.values[top + 2];
        if (position == last) stack.size = top;
        else stack.values[top + 1] = position + (last > position ? 1 : -1);
        break;
      }
    }
  }
}
