package eu.europa.ted.efx.model.templates;

import org.antlr.v4.runtime.Token;

/**
 * The marker that a template line starts with: a number, '?', '#', or '#' followed by a tag, which
 * make the line a heading, or a bullet, '*', which makes it a bulleted line. A line without one is a
 * normal line.
 * The marker keeps its token, so that an error about the line is placed where it is written.
 */
public final class LineMarker {

  /** No marker: the line is a normal line. */
  public static final LineMarker NONE = new LineMarker(FragmentKind.NORMAL, null, "");

  private final FragmentKind kind;
  private final Token token;
  private final String tag;

  /**
   * @param kind what the marker makes the line: a heading or a bulleted line
   * @param token the token of the marker
   * @param tag the tag written after the '#', without it, or "" when the marker has none
   */
  public LineMarker(final FragmentKind kind, final Token token, final String tag) {
    this.kind = kind;
    this.token = token;
    this.tag = tag;
  }

  /**
   * @return what the line is: a heading or a bulleted line, as its marker makes it, or a normal line
   *         when it has no marker
   */
  public FragmentKind getKind() {
    return this.kind;
  }

  /**
   * @return the tag written after the '#', or "" when the marker has none
   */
  public String getTag() {
    return this.tag;
  }

  /**
   * @return the token of the marker, or {@code null} for a normal line
   */
  public Token getToken() {
    return this.token;
  }
}
