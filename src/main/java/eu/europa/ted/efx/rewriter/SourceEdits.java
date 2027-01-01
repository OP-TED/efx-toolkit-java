/*
 * Copyright 2026 European Union
 *
 * Licensed under the EUPL, Version 1.2 or – as soon they will be approved by the European
 * Commission – subsequent versions of the EUPL (the "Licence"); You may not use this work except in
 * compliance with the Licence. You may obtain a copy of the Licence at:
 * https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the Licence
 * is distributed on an "AS IS" basis, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the Licence for the specific language governing permissions and limitations under
 * the Licence.
 */
package eu.europa.ted.efx.rewriter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;

import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStream;

import eu.europa.ted.efx.model.CombinedText;
import eu.europa.ted.efx.sdk2.EfxLexer;

/** Edits the original file at lexer positions. Includes and skipped tokens (such as
 * template line continuations) retain their original source, including line endings. */
public final class SourceEdits {
  record Replacement(Token first, Token last, String text, boolean afterFirst) {
    Replacement(Token first, Token last, String text) {
      this(first, last, text, false);
    }
  }

  private static final BooleanSupplier ALWAYS = () -> true;

  private record Edit(int start, int end, String text, BooleanSupplier applicable) {}

  private final String source;
  private final CombinedText input;
  private final TokenStream tokens;
  // Token indices belong to the combined input, including each expansion of an include.
  private final TreeSet<Integer> retainedDeclarations = new TreeSet<>();
  private final List<Integer> lines = new ArrayList<>();
  private final TreeMap<Integer, String> prefixes = new TreeMap<>();
  private final TreeMap<Integer, Edit> edits = new TreeMap<>();

  public SourceEdits(String source, CombinedText input, TokenStream tokens) {
    this.source = source;
    this.input = input;
    this.tokens = tokens;
    this.lines.add(0);
    for (int i = 0; i < source.length(); i++) {
      if (source.charAt(i) == '\n') {
        this.lines.add(i + 1);
      }
    }
  }

  boolean inInput(Token token) {
    return token.getInputStream() == this.input;
  }

  public boolean owns(Token token) {
    return this.inInput(token)
        && this.input.getLineMap().originalPositionOf(
            token.getLine(), token.getCharPositionInLine()).file() == null;
  }

  private int offset(Token token) {
    var position = this.input.getLineMap().originalPositionOf(
        token.getLine(), token.getCharPositionInLine());
    return this.source.offsetByCodePoints(this.lines.get(position.line() - 1), position.column());
  }

  boolean replace(Replacement replacement) {
    return this.replace(List.of(replacement));
  }

  boolean replace(List<Replacement> parts) {
    return this.replace(parts, ALWAYS);
  }

  void retain(Token declaration) {
    if (declaration != null && this.inInput(declaration)) {
      this.retainedDeclarations.add(declaration.getTokenIndex());
    }
  }

  /** A later operand can require the original role of a declaration within this edit. */
  boolean replaceReference(List<Replacement> parts) {
    return this.replace(parts, () -> parts.stream().noneMatch(part -> {
      int first = part.first().getTokenIndex() + (part.afterFirst() ? 1 : 0);
      var retained = this.retainedDeclarations.ceiling(first);
      return retained != null && retained <= part.last().getTokenIndex();
    }));
  }

  /** A later use may have required the original reference to be retained. */
  boolean rewrites(Token first) {
    var edit = this.edits.get(this.offset(first));
    return edit != null && edit.applicable().getAsBoolean();
  }

  /** A member consumed by an unconditional edit no longer reads its original role. */
  boolean replaces(Token first, Token last) {
    var preceding = this.edits.floorEntry(this.offset(first));
    return preceding != null && preceding.getValue().applicable() == ALWAYS && this.owns(last)
        && preceding.getValue().end() >= this.offset(last) + last.getText().length();
  }

  private static boolean protectedText(String text) {
    return text.contains("//") || text.contains("\\") || text.contains("#include");
  }

  // Inside a delimited ID, backslashes, // and #include are part of the name.
  private boolean containsProtectedText(Token first, Token last, int start, int end) {
    String original = this.source.substring(start, end);
    if (!original.contains("`")) {
      return protectedText(original);
    }
    for (int i = first.getTokenIndex(); i <= last.getTokenIndex(); i++) {
      var token = this.tokens.get(i);
      if (token.getType() == EfxLexer.DataElementId && token.getText().startsWith("`")) {
        if (!this.owns(token)) {
          return true;
        }
        int id = this.offset(token);
        if (id < start || id >= end) {
          continue;
        }
        if (protectedText(this.source.substring(start, id))) {
          return true;
        }
        start = id + token.getText().length();
      }
    }
    return protectedText(this.source.substring(start, end));
  }

  /** Apply all parts of one reference together. A comment within a part, or a previous
   * conflicting edit, keeps the entire reference in its original spelling. The caller
   * can retain a binding if a later use still depends on its original spelling. */
  private boolean replace(List<Replacement> parts, BooleanSupplier applicable) {
    var pending = new ArrayList<Edit>();
    for (var part : parts) {
      if (!this.owns(part.first()) || !this.owns(part.last())) {
        return false;
      }
      int start = this.offset(part.first()) + (part.afterFirst() ? part.first().getText().length() : 0);
      int end = this.offset(part.last()) + part.last().getText().length();
      if (this.containsProtectedText(part.first(), part.last(), start, end)) {
        return false;
      }
      // A field identifier can absorb a following minus and its operand (e.g. BT-1-Lot-1).
      String text = part.text();
      if (!text.isEmpty() && this.source.startsWith("-", end) && !this.source.startsWith("->", end)
          && (text.endsWith("_") || Character.isLetterOrDigit(text.charAt(text.length() - 1)))) {
        text += " ";
      }
      var preceding = this.edits.lowerEntry(end);
      if (preceding != null && preceding.getValue().end() > start) {
        // A template or rule may have already rewritten the member inside a
        // predicate. Include the same edit in the enclosing reference's group.
        var existing = preceding.getValue();
        if (existing.start() != start || existing.end() != end || !existing.text().equals(text)) {
          return false;
        }
      }
      pending.add(new Edit(start, end, text, applicable));
    }
    for (var edit : pending) {
      this.edits.put(edit.start(), edit);
    }
    return true;
  }

  void removeBinding(Token first, Token selection) {
    if (this.owns(first) && this.owns(selection)) {
      int start = this.offset(first);
      int end = this.offset(selection);
      if (!this.containsProtectedText(first, selection, start, end)) {
        this.edits.put(start, new Edit(start, end, "", ALWAYS));
      }
    }
  }

  void prefix(Token token, String text) {
    if (this.owns(token)) {
      this.prefixes.put(this.offset(token), text);
    }
  }

  boolean hasEdits() {
    return !this.edits.isEmpty();
  }

  String apply() {
    var result = new StringBuilder(this.source.length());
    int cursor = 0;
    var ordered = new ArrayList<>(this.edits.values());
    this.prefixes.forEach((start, text) -> ordered.add(new Edit(start, start, text, ALWAYS)));
    ordered.sort(Comparator.comparingInt(Edit::start).thenComparingInt(Edit::end));
    for (var edit : ordered) {
      if (edit.applicable().getAsBoolean()) {
        result.append(this.source, cursor, edit.start()).append(edit.text());
        cursor = edit.end();
      }
    }
    return result.append(this.source, cursor, this.source.length()).toString();
  }
}
