package eu.europa.ted.efx.sdk2;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;
import java.util.Set;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.antlr.v4.runtime.tree.TerminalNode;
import eu.europa.ted.eforms.sdk.component.SdkComponent;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.model.dependencies.DependencySet;
import eu.europa.ted.efx.sdk2.EfxParser.*;

/**
 * Extracts field and node identifiers referenced in an EFX single expression.
 *
 * This listener walks the parse tree and collects every field and node identifier it encounters
 * into a stack of {@link DependencySet} frames.
 *
 * Subclasses push and pop frames at the appropriate boundaries to group dependencies by scope.
 */
@SdkComponent(versions = {"2"}, componentType = SdkComponentType.EFX_COMPUTE_DEPENDENCY_EXTRACTOR)
public class EfxComputeDependencyExtractor extends EfxBaseListener
    implements eu.europa.ted.efx.interfaces.EfxComputeDependencyExtractor {

  protected final BaseErrorListener errorListener;
  protected final Deque<DependencySet> stack = new ArrayDeque<>();

  /**
   * Gives the field that {@code :dateTime} pairs a date or time field with, which an expression
   * reads without naming it.
   */
  private final SymbolResolver symbolResolver;

  /**
   * @param symbolResolver the symbols of the SDK, which give the field that {@code :dateTime}
   *        pairs a date or time field with; every other identifier is collected as written. It may
   *        be {@code null}, and then only the identifiers written are collected.
   * @param errorListener the listener told of syntax errors, or {@code null}
   */
  public EfxComputeDependencyExtractor(final SymbolResolver symbolResolver,
      final BaseErrorListener errorListener) {
    this.symbolResolver = symbolResolver;
    this.errorListener = errorListener;
  }

  @Override
  public Set<String> extractDependencies(final String expression) {
    this.stack.clear();
    this.stack.push(new DependencySet());

    final EfxLexer lexer = new EfxErrorReportingLexer(CharStreams.fromString(expression));
    final CommonTokenStream tokens = new CommonTokenStream(lexer);
    final EfxParser parser = new EfxParser(tokens);
    parser.setErrorHandler(new EfxErrorStrategy());

    if (this.errorListener != null) {
      lexer.removeErrorListeners();
      lexer.addErrorListener(this.errorListener);
      parser.removeErrorListeners();
      parser.addErrorListener(this.errorListener);
    }

    final ParseTree tree = parser.singleExpression();
    new ParseTreeWalker().walk(this, tree);

    return this.stack.pop().allIds();
  }

  // #region Listener methods --------------------------------------------------

  @Override
  public void enterSingleExpression(final SingleExpressionContext ctx) {
    final TerminalNode fieldId = ctx.FieldId();
    if (fieldId != null) {
      this.stack.peek().addField(fieldId.getText());
      return;
    }

    final TerminalNode nodeId = ctx.NodeId();
    if (nodeId != null) {
      this.stack.peek().addNode(nodeId.getText());
    }
  }

  @Override
  public void enterSimpleFieldReference(final SimpleFieldReferenceContext ctx) {
    this.stack.peek().addField(ctx.FieldId().getText());
  }

  @Override
  public void enterFieldMention(final FieldMentionContext ctx) {
    this.stack.peek().addField(ctx.FieldId().getText());
  }

  @Override
  public void enterSimpleNodeReference(final SimpleNodeReferenceContext ctx) {
    this.stack.peek().addNode(ctx.NodeId().getText());
  }

  @Override
  public void enterCodelistReference(final CodelistReferenceContext ctx) {
    this.stack.peek().addCodelist(ctx.codelistName.getText());
  }

  /**
   * {@code :dateTime} reads the date field and the time field of a pair, but names only one of
   * them: the first field of the sub-expression before it, as in {@code BT-05(b)-notice:dateTime}
   * or {@code BT-131(t)-Lot[...]:dateTime}. The other is collected too. A field that the SDK does
   * not know is left to the translation, which reports it.
   */
  @Override
  public void enterDateTimeExpression(final DateTimeExpressionContext ctx) {
    if (this.symbolResolver == null) {
      return;
    }
    firstFieldIdOf(ctx.expression()).ifPresent(fieldId -> {
      try {
        final String dateFieldId = this.symbolResolver.getDateFieldIdOfTimeField(fieldId);
        if (dateFieldId != null) {
          this.stack.peek().addField(dateFieldId);
        }
        final String timeFieldId = this.symbolResolver.getTimeFieldIdOfDateField(fieldId);
        if (timeFieldId != null) {
          this.stack.peek().addField(timeFieldId);
        }
      } catch (SymbolResolutionException unknownField) {
        // Not a field of the SDK: the translation of the expression reports it.
      }
    });
  }

  /**
   * @param tree a sub-expression
   * @return the first field identifier written in it, if any
   */
  private static Optional<String> firstFieldIdOf(final ParseTree tree) {
    if (tree instanceof TerminalNode) {
      final TerminalNode terminal = (TerminalNode) tree;
      return terminal.getSymbol().getType() == EfxParser.FieldId
          ? Optional.of(terminal.getText())
          : Optional.empty();
    }
    for (int i = 0; i < tree.getChildCount(); i++) {
      final Optional<String> fieldId = firstFieldIdOf(tree.getChild(i));
      if (fieldId.isPresent()) {
        return fieldId;
      }
    }
    return Optional.empty();
  }

  // #endregion Listener methods
}
