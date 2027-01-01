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
package eu.europa.ted.efx.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Maps positions in the combined EFX text back to the files the author wrote.
 *
 * Each {@code #include} directive is replaced by the contents of the file it names.
 * Each inserted file has its own line map, so a position inside a nested include
 * maps to the innermost file. Without includes, positions stay unchanged.
 */
public final class LineMap {

  /** The inserts, in the order of their lines. */
  private final List<Insert> inserts = new ArrayList<>();

  /**
   * Adds an insert after those added before it.
   *
   * @param line the line of the combined text where the inserted text starts, counted from 1
   * @param file the file inserted, as its {@code #include} directive names it
   * @param lineCount how many lines of the combined text the inserted text takes
   * @param lineMap the line map of the file inserted
   * @param endLine the line of the file this line map is of where the directive ends, counted
   *        from 1
   * @param endColumn the column where the directive ends on that line, counted from 0
   */
  public void addInsert(final int line, final String file, final int lineCount,
      final LineMap lineMap, final int endLine, final int endColumn) {
    this.inserts.add(new Insert(line, file, lineCount, lineMap, endLine, endColumn));
  }

  /**
   * Formats the original source position for an error message.
   * Use {@link #originalPositionOf(int, int)} to read the file, line and column separately.
   *
   * @param line the line of the combined text, counted from 1
   * @param column the column, counted from 0
   * @return the position as "line X:Y", followed by " in 'file'" when it was written in an included
   *         file
   */
  public String positionOf(final int line, final int column) {
    var position = this.originalPositionOf(line, column);
    return write(position.line(), position.column(), position.file());
  }

  /**
   * A position in the original EFX source.
   *
   * @param file the included file name, or {@code null} for the main file
   * @param line the line number, starting at 1
   * @param column the number of Unicode code points before this position on the line
   */
  public record SourcePosition(String file, int line, int column) {}

  /**
   * Finds where a position in the combined text came from before expanding includes.
   *
   * @param line the line in the combined text, starting at 1
   * @param column the column in Unicode code points, starting at 0
   * @return the file, line and column in the original source
   */
  public SourcePosition originalPositionOf(final int line, final int column) {
    return this.originalPositionOf(line, column, null);
  }

  /**
   * @param line the line of the combined text, counted from 1
   * @param column the column, counted from 0
   * @param file the included file name, or {@code null} for the main file
   * @return the original source file and coordinates
   */
  private SourcePosition originalPositionOf(final int line, final int column, final String file) {
    Insert last = null;
    for (final Insert insert : this.inserts) {
      if (line < insert.line) {
        break;
      }
      last = insert;
    }
    if (last == null) {
      return new SourcePosition(file, line, column);
    }
    if (line < last.line + last.lineCount) {
      return last.lineMap.originalPositionOf(line - last.line + 1, column, last.file);
    }
    // 0 on the rest of the line the directive ends on, which starts at its end
    final int linesAfter = line - (last.line + last.lineCount);
    return new SourcePosition(file, last.endLine + linesAfter, linesAfter == 0 ? last.endColumn + column : column);
  }

  /**
   * @param line the line of the file, counted from 1
   * @param column the column, counted from 0
   * @param file the included file name, or {@code null} for the main file
   * @return the position as {@link #positionOf(int, int)} writes it, in ASCII digits whatever the
   *         default locale
   */
  private static String write(final int line, final int column, final String file) {
    final String position = String.format(Locale.ROOT, "line %d:%d", line, column);
    return file == null ? position : String.format(Locale.ROOT, "%s in '%s'", position, file);
  }

  /**
   * The combined text of an included file, in the place of the {@code #include} directive that
   * names it: where it is in the combined text, and where the directive ends in the file.
   */
  private static final class Insert {

    private final int line;
    private final String file;
    private final int lineCount;
    private final LineMap lineMap;
    private final int endLine;
    private final int endColumn;

    private Insert(final int line, final String file, final int lineCount,
        final LineMap lineMap, final int endLine, final int endColumn) {
      this.line = line;
      this.file = file;
      this.lineCount = lineCount;
      this.lineMap = lineMap;
      this.endLine = endLine;
      this.endColumn = endColumn;
    }
  }
}
