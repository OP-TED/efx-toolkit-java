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
package eu.europa.ted.efx.translation;

import static eu.europa.ted.efx.model.constructs.Parameter.Impl.parameter;
import static eu.europa.ted.efx.model.constructs.ParameterType.INDICATOR;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.misc.Interval;
import org.antlr.v4.runtime.misc.ParseCancellationException;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.Trees;

import eu.europa.ted.efx.exceptions.Diagnosis;
import eu.europa.ted.efx.exceptions.EfxCompilationException;
import eu.europa.ted.efx.exceptions.InvalidArgumentException;
import eu.europa.ted.efx.exceptions.InvalidIdentifierException;
import eu.europa.ted.efx.exceptions.InvalidUsageException;
import eu.europa.ted.efx.exceptions.SdkInconsistencyException;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.exceptions.TranslatorConfigurationException;
import eu.europa.ted.efx.exceptions.TypeMismatchException;
import eu.europa.ted.efx.interfaces.ScriptGenerator;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement.Kind;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement;
import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.model.PrivacySetting;
import eu.europa.ted.efx.model.Reads;
import eu.europa.ted.efx.model.builtins.BuiltIn;
import eu.europa.ted.efx.model.builtins.BuiltIns;
import eu.europa.ted.efx.model.builtins.ConditionOperators;
import eu.europa.ted.efx.model.builtins.ConversionFunctions;
import eu.europa.ted.efx.model.builtins.LogicalOperators;
import eu.europa.ted.efx.model.builtins.NumericFunctions;
import eu.europa.ted.efx.model.builtins.PatternMatch;
import eu.europa.ted.efx.model.builtins.SequenceFunctions;
import eu.europa.ted.efx.model.builtins.StringFunctions;
import eu.europa.ted.efx.model.builtins.TemplateFunctions;
import eu.europa.ted.efx.model.builtins.TemporalFunctions;
import eu.europa.ted.efx.model.constructs.Arguments;
import eu.europa.ted.efx.model.constructs.Clause;
import eu.europa.ted.efx.model.constructs.Construct;
import eu.europa.ted.efx.model.constructs.ExpressionConstruct;
import eu.europa.ted.efx.model.constructs.Mismatch;
import eu.europa.ted.efx.model.constructs.ParameterType;
import eu.europa.ted.efx.model.constructs.Rejection;
import eu.europa.ted.efx.model.constructs.Resolution;
import eu.europa.ted.efx.model.constructs.Spelling;
import eu.europa.ted.efx.references.BusinessEntityResolver.OwnerSelection;
import eu.europa.ted.efx.references.BusinessEntityResolver;
import eu.europa.ted.efx.model.expressions.Expression;
import eu.europa.ted.efx.model.expressions.PathExpression;
import eu.europa.ted.efx.model.expressions.TypedExpression;
import eu.europa.ted.efx.model.expressions.iteration.IteratorExpression;
import eu.europa.ted.efx.model.expressions.iteration.IteratorListExpression;
import eu.europa.ted.efx.model.expressions.scalar.BooleanExpression;
import eu.europa.ted.efx.model.expressions.scalar.DateExpression;
import eu.europa.ted.efx.model.expressions.scalar.DateTimeExpression;
import eu.europa.ted.efx.model.expressions.scalar.DurationExpression;
import eu.europa.ted.efx.model.expressions.scalar.NumericExpression;
import eu.europa.ted.efx.model.expressions.scalar.ScalarExpression;
import eu.europa.ted.efx.model.expressions.scalar.ScalarPath;
import eu.europa.ted.efx.model.expressions.scalar.StringExpression;
import eu.europa.ted.efx.model.expressions.scalar.StringPath;
import eu.europa.ted.efx.model.expressions.scalar.TimeExpression;
import eu.europa.ted.efx.model.expressions.sequence.BooleanSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.DateSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.DateTimeSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.DurationSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.NodeSequencePath;
import eu.europa.ted.efx.model.expressions.sequence.NumericSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.SequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.StringSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.TimeSequenceExpression;
import eu.europa.ted.efx.model.identifiers.Dictionary;
import eu.europa.ted.efx.model.identifiers.Function;
import eu.europa.ted.efx.model.identifiers.Invocable;
import eu.europa.ted.efx.model.identifiers.ParsedParameter;
import eu.europa.ted.efx.model.identifiers.Variable;
import eu.europa.ted.efx.model.references.Notation;
import eu.europa.ted.efx.model.templates.FieldPrivacy;
import eu.europa.ted.efx.model.types.EfxDataType;
import eu.europa.ted.efx.model.types.EfxTypeTokenLookup;
import eu.europa.ted.efx.model.types.FieldTypes;
import eu.europa.ted.efx.references.EfxReferenceResolver;
import eu.europa.ted.efx.references.EfxReferenceResolver.Binding;
import eu.europa.ted.efx.rewriter.EntityTypePredicate;
import eu.europa.ted.efx.rewriter.ScopedReferenceRewriter;
import eu.europa.ted.efx.rewriter.SourceEdits;
import eu.europa.ted.efx.sdk2.EfxBaseVisitor;
import eu.europa.ted.efx.sdk2.EfxLexer;
import eu.europa.ted.efx.sdk2.EfxParser.*;
import eu.europa.ted.efx.translation.Origin.DictionaryNameOrigin;
import eu.europa.ted.efx.translation.Origin.DictionaryOrigin;
import eu.europa.ted.efx.translation.Origin.FieldOrigin;
import eu.europa.ted.efx.translation.Origin.IdentifierOrigin;
import eu.europa.ted.efx.translation.Origin.NodeOrigin;
import eu.europa.ted.efx.translation.Origin.NodeVariableOrigin;
import eu.europa.ted.efx.translation.Origin.PathOrigin;
import eu.europa.ted.efx.translation.Origin.PreferredLanguageTextOrigin;
import eu.europa.ted.efx.translation.Origin.RawValueOrigin;
import eu.europa.ted.efx.translation.Origin.ValueOrigin;
import eu.europa.ted.efx.translation.Origin.VariableOrigin;
import eu.europa.ted.efx.util.EfxRegexValidator;

/**
 * Translates the expressions of EFX-2 to the target language of a {@link ScriptGenerator}.
 *
 * The grammar recognises the expression. The visitor checks its types against the parameter
 * lists of each {@link Construct}. Built-in functions translate their own calls. The visitor
 * handles expressions such as lists, conditionals, iterations, predicates and indexes.
 *
 * {@code readInFieldNotation} and {@code readInEntityNotation} resolve the two ways of
 * writing a reference. Both use {@code readPath} to follow the same SDK fields and nodes.
 * The resulting {@link Subexpression} retains the origin of the selection. Its caller decides
 * whether to read a value, select the nodes themselves or use them as a new context.
 *
 * The template visitor also supports template functions and enclosing template lines.
 * The rules visitor handles API calls and tracks dependencies on dynamic variables.
 */
public class EfxExpressionVisitor extends EfxBaseVisitor<Subexpression<?>> {

  /**
   * The context an absolute reference is resolved from: none, so that its path starts at the root.
   */
  private static final String NO_CONTEXT = null;

  /**
   * The variable that an index binds its position to, where the position is read once before the
   * element is selected. Like every name the translator generates, it starts with a prefix that no
   * declaration may give.
   */
  private static final String INDEX_VARIABLE = Translation.RESERVED_PREFIX + "index";

  /**
   * The withholding condition of a field, as a type error names it.
   */
  private static final Clause WITHHOLDING_CONDITION =
      Clause.of("The withholding condition", parameter("condition", INDICATOR));

  private final Translation translation;
  private final EfxReferenceResolver references;
  private Token matchStart;
  ScopedReferenceRewriter referenceRewriter;
  private final Map<Context, Token> contextDeclarations = new IdentityHashMap<>();
  // Contexts are recreated for predicates and variables. The declaration token remains the same.
  private final Map<Token, Binding> selections = new IdentityHashMap<>();
  private final Map<Token, String> predicateOwners = new IdentityHashMap<>();


  /**
   * The withholding conditions translated so far in this translation, by the field they are the
   * condition of. Each is translated once, the first time a field that has one is displayed or its
   * privacy is asked.
   */
  private final Map<String, BooleanExpression> withholdingConditions = new HashMap<>();
  private final Origin<TypedExpression> none;
  private final IteratorDeclarations iteratorDeclarations = new IteratorDeclarations();

  public EfxExpressionVisitor(final Translation translation) {
    this.translation = translation;
    this.references = new EfxReferenceResolver(translation.symbols(), this::enclosing);
    this.none = new Origin.None(this);
  }

  /**
   * @return the state of the translation whose expressions the visitor translates
   */
  protected Translation translation() {
    return this.translation;
  }

  /**
   * Evaluate the lookup key before changing the context to each candidate. For example,
   * when a lot result refers to a lot, the stored ID belongs to the result. Reading it
   * inside the predicate would look for it on the lot instead.
   *
   * @param key the identifier read in the caller's context
   * @param targets the candidate occurrences to search
   * @param targetKeys the identifiers read relative to each candidate
   * @return the path to the candidates whose identifiers include the lookup key
   */
  private PathExpression selectByKey(StringExpression key, PathExpression targets, SequenceExpression targetKeys) {
    var script = this.translation.script();
    return (PathExpression) ExpressionConstruct.forEach(script, Translation.RESERVED_PREFIX + "key",
        key, StringExpression.class, value -> ExpressionConstruct.predicateOn(script, targets,
            script.composeContainsCondition(value, targetKeys)));
  }

  /**
   * Compare a key that is independent of the current occurrence, such as a literal,
   * directly inside the predicate. A candidate with several keys matches any one of them.
   *
   * @param key the value to look up
   * @param targets the candidate occurrences to search
   * @param targetKeys the identifier or identifiers of each candidate
   * @return the filtered path
   */
  private PathExpression matchingKey(StringExpression key, PathExpression targets, PathExpression targetKeys) {
    var script = this.translation.script();
    var comparison = targetKeys instanceof SequenceExpression
        ? script.composeContainsCondition(key, targetKeys.asSequence())
        : script.composeComparisonOperation(targetKeys.asScalar(), "==", key);
    return ExpressionConstruct.predicateOn(script, targets, comparison);
  }

  /**
   * Follow a stored identifier to the occurrences it names. For {@code Buyer.name},
   * this step finds the organisation whose ID the buyer stores. The caller then reads
   * the name on that organisation.
   *
   * The search starts at the parent of the target node. This includes sibling lots
   * while keeping a lookup for a tenderer within its own tendering party.
   *
   * @param reference the target node and its identifying field or fixed section identifier
   * @param sourceFieldId the field that stores the reference
   * @param sourceFields the path to the selected occurrences of that field
   * @param matchPattern whether the result must be usable as a rule or index match pattern
   * @return the path to the matching nodes, with the cardinality of the lookup
   */
  private PathExpression referencedNodes(BusinessEntityResolver.ReferenceTarget reference,
      String sourceFieldId, PathExpression sourceFields, boolean matchPattern) {
    var symbols = this.translation.symbols();
    var script = this.translation.script();
    var nodeId = reference.node().id();
    var parentId = symbols.getParentNodeOfNode(nodeId);
    var parent = symbols.getRelativePathOfNode(parentId, sourceFieldId);
    var targets = this.continuePath(parent, symbols.getRelativePathOfNode(nodeId, parentId));

    var storedId = Expression.from(this.keyValue(sourceFieldId, sourceFieldId), StringExpression.class);
    var fixedId = reference.changeIdentifier();
    var keys = fixedId == null
        ? this.keyValue(reference.identifierField(), nodeId).asSequence()
        : script.composeList(List.of(script.getStringLiteralFromUnquotedString(fixedId)), StringSequenceExpression.class);
    var selected = this.continuePath(sourceFields, this.selectByKey(storedId, targets, keys));

    if (fixedId != null) {
      // Repeated references still select the section once, including all its members.
      selected = Expression.from(selected, targets.getClass());
    } else if (sourceFields instanceof ScalarPath
        && FieldTypes.ID.getName().equals(symbols.getTypeOfField(reference.identifierField()))) {
      // One stored value matches at most one unique ID. An id-ref has no such guarantee.
      selected = selected.asScalar();
    }
    return matchPattern ? this.selectedNodes(nodeId, selected) : selected;
  }

  private SourceEdits typeFilterEdits;

  public ScopedReferenceRewriter referenceRewriter() {
    return this.referenceRewriter;
  }

  /**
   * A template variable can stand for a candidate's identifier only if both came
   * from the same iteration. The template visitor checks that relationship. Without
   * that evidence the rewriter keeps the original condition.
   *
   * @param use the condition being considered for a type filter
   * @param candidate the node being tested
   * @param key the variable used as its identifier
   * @return whether the variable holds this occurrence's identifier
   */
  protected boolean sameKeyOccurrence(ExpressionContext use, Context candidate, VariableReferenceContext key) {
    return false;
  }

  /**
   * Collect edits while visiting a rule or template. At this point the visitor still
   * knows what each variable and relative reference means in the original source.
   *
   * @param edits replacements in the source file
   * @param typeFilterEdits proposed type filters to check separately, or {@code null}
   *        when no such changes are requested
   * @param notation the requested field or entity notation
   * @param simplifyPredicates whether the rewriter may also change predicate structure
   */
  void rewriteReferences(SourceEdits edits, SourceEdits typeFilterEdits, Notation notation,
      boolean simplifyPredicates) {
    this.typeFilterEdits = typeFilterEdits;
    this.referenceRewriter = new ScopedReferenceRewriter(this.translation.symbols(), this.references,
        edits, notation, simplifyPredicates, this::rewriteFromEnclosing);
  }

  public EfxReferenceResolver references() {
    return this.references;
  }

  /**
   * Find where a relative reference starts. A named context variable takes precedence
   * over the current occurrence, even inside a predicate.
   *
   * @param use the reference for which the resolver requests a starting point
   * @param variable the context variable name, or {@code null} for the current context
   * @return the context and its declaration, falling back to the notice if no context is bound
   */
  private Binding enclosing(ParserRuleContext use, String variable) {
    var contexts = this.translation.efxContext();
    var context = variable == null ? (contexts.empty() ? null : contexts.peek())
        : this.translation.stack().getVariable(variable).map(contexts::getContextFromVariable).orElse(null);
    return context == null ? this.references.notice() : new Binding(context, this.declarationOf(context));
  }

  /**
   * Associate a context with its declaration so a later lookup can recover the same
   * occurrence even if another context has the same SDK node ID.
   *
   * @param context the newly established context
   * @param declaration the token that introduced the selection, if known
   * @return the same context
   */
  Context declaredAt(Context context, Token declaration) {
    if (declaration != null) {
      this.contextDeclarations.put(context, declaration);
    }
    return context;
  }

  /**
   * Find the source of a selection when a predicate or variable changes the context.
   *
   * @param context the selection in use
   * @return the token that introduced the selection, or {@code null} if none was recorded
   */
  public Token declarationOf(Context context) {
    return this.contextDeclarations.get(context);
  }

  /**
   * Identify the field or node to name in a rule diagnostic. A semantic assertion
   * already selected its subject in {@link #visitMention}. Reusing its endpoint keeps
   * the diagnostic consistent with the test.
   *
   * @param subject the mention in the FOR clause
   * @param selection the subject already read by the test, or {@code null} for a diagnostic alone
   * @return the SDK field or node to report
   */
  public DataElement ruleSubject(MentionContext subject, Context selection) {
    var symbol = selection == null ? this.references.resolveMention(subject) : selection.element();
    // Semantic subjects are rewritten when read, while their selection is still known.
    if (this.referenceRewriter != null && selection == null) {
      this.referenceRewriter.rewriteRuleSubject(subject, symbol);
    }
    return symbol;
  }

  /**
   * Resolve a symbolic label ID parsed separately from the template. The inner tokens
   * belong to that separate parse, so any rewrite must replace the original label token.
   *
   * @param mention the parsed field or node reference
   * @param assetId the corresponding token in the template
   * @return the SDK field or node whose label is requested
   */
  public DataElement labelAsset(MentionContext mention, Token assetId) {
    var symbol = this.translate(mention, () -> this.references.resolveMention(mention));
    if (this.referenceRewriter != null) {
      this.referenceRewriter.rewriteLabelAsset(assetId, symbol);
    }
    return symbol;
  }

  @Override
  public Subexpression<?> visit(final ParseTree tree) {
    final ParserRuleContext node = (ParserRuleContext) tree;
    return this.translate(node, () -> {
      if (this.referenceRewriter != null && !(node instanceof ReferenceInEntityNotationContext) && !this.rewriteOwnerVariable(node)) {
        this.referenceRewriter.rewrite(node);
      }
      return super.visit(tree);
    });
  }

  /**
   * Translates a node: keeps it on the call stack while it is translated, which names it in the
   * errors it gives. An error raised under the node with no position of its own, such as the
   * symbol resolver's, is placed at the node.
   *
   * A node that is translated as part of another, not visited on its own, such as the right
   * side of a context override or an iterator, is translated here so that its errors are placed
   * at it rather than at the node it is part of.
   *
   * A parent reads a sub-expression, as a value, a path or a context, after the sub-expression
   * is translated, so an error that the symbol resolver or the script generator raises with no
   * position during that reading is placed at the parent.
   *
   * @param <T> the type of the translation result
   * @param node the node
   * @param translation its translation
   * @return what the translation gives
   */
  private <T> T translate(final ParserRuleContext node, final Supplier<T> translation) {
    this.translation.stack().pushParserContext(node);
    try {
      return translation.get();
    } catch (final EfxCompilationException e) {
      throw e.at(node);
    } finally {
      this.translation.stack().popParserContext();
    }
  }

  // #region Readings of an expression ----------------------------------------

  /**
   * Translates the expression of a clause: the condition of a rule or of a template block, the
   * value of a declaration, the expression of a template block. A single value where a sequence is
   * required is promoted to one; a clause that takes a value of any type rejects only a node,
   * which has no value.
   *
   * @param expression the expression
   * @param clause the clause
   * @return the value, converted to the parameter of the clause, to be read with the accessor of
   *         that parameter's type, such as {@link Arguments#booleanAt}
   * @throws TypeMismatchException if the value does not fit: a sequence where a single value is
   *         required, or a node, is reported by the reference the expression is written as where
   *         it explains the mistake, and any other value cannot be converted
   */
  public Arguments<?> valueOf(final ExpressionContext expression, final Clause clause) {
    return this.valueOf(this.visit(expression), clause, expression);
  }

  /**
   * Checks the value of an expression already translated, which a clause takes as a whole, as
   * {@link #valueOf(ExpressionContext, Clause)} does, so that the sub-expression can still be
   * asked what it is.
   *
   * @param subexpression the translated expression
   * @param clause the clause
   * @param expression the expression, where an error is reported
   * @return the value, converted to the parameter of the clause
   * @throws TypeMismatchException if the value does not fit
   */
  public Arguments<?> valueOf(final Subexpression<?> subexpression, final Clause clause,
      final ParserRuleContext expression) {
    return this.checked(clause, List.of(subexpression), position -> expression);
  }

  /**
   * Checks a value that a clause is given as it is, written as nothing the clause could name in
   * its error, such as a part of a label block.
   *
   * @param value the value
   * @param clause the clause
   * @param where where the error is reported
   * @return the value, converted to the parameter of the clause
   * @throws TypeMismatchException if the value does not convert to what the clause takes
   */
  public Arguments<?> valueOf(final TypedExpression value, final Clause clause,
      final ParserRuleContext where) {
    return this.checked(clause, List.of(this.subexpression(value)), position -> where);
  }

  /**
   * Translates the value a variable is initialized with, which must be of its declared type.
   *
   * @param initializer the initializer of the variable
   * @return the value, converted to the declared type
   * @throws TypeMismatchException if the value does not fit the declared type
   */
  public TypedExpression initialValueOf(final TypedVariableInitializerContext initializer) {
    return this.valueOf(initializer.expression(),
        Clause.of("Variable '" + initializer.typeDeclaration().getText() + ":$"
            + initializer.variableName.getText() + "'",
            parameter("value", ParameterType.of(typeOf(initializer.typeDeclaration())))))
        .at(0, TypedExpression.class);
  }

  /**
   * Translate a rule context or dictionary index as a match pattern. Only the outer
   * reference identifies the nodes to match. A reference inside a predicate still reads
   * from the occurrence that the predicate is testing.
   *
   * @param selection the reference that defines the rule context or index
   * @return the translated selection for the match pattern
   */
  public Subexpression<?> matchPattern(QualifiedReferenceContext selection) {
    var previous = this.matchStart;
    this.matchStart = selection.start;
    try {
      return this.visit(selection);
    } finally {
      this.matchStart = previous;
    }
  }

  /**
   * @param dataElementContext a field or a node, with its predicates, where a context is declared
   * @return the context it declares
   */
  public Context contextOf(final ParserRuleContext dataElementContext) {
    return this.visit(dataElementContext).context().orElseThrow(() -> SymbolResolutionException
        .unresolvedBusinessEntityPath(dataElementContext.getText()).at(dataElementContext));
  }

  /**
   * @param initializer the initializer of a context variable
   * @return the context it gives the variable: a field or a node, with its predicates
   */
  public Context contextAssignedBy(final ContextVariableInitializerContext initializer) {
    return this.contextOf(initializer.qualifiedReference());
  }

  /**
   * @param expression a translated expression
   * @return the sub-expression of a translated expression written as anything but a reference
   */
  public Subexpression<TypedExpression> subexpression(final TypedExpression expression) {
    return new Subexpression<>(expression, this.none);
  }

  private Subexpression<?> visitOnlyChild(final ParserRuleContext wrapper) {
    return this.visit(wrapper.getRuleContext(ParserRuleContext.class, 0));
  }

  // #endregion Readings of an expression -------------------------------------

  // #region Literals ---------------------------------------------------------

  @Override
  public Subexpression<?> visitLiteralExpression(final LiteralExpressionContext ctx) {
    return this.visit(ctx.literal());
  }

  @Override
  public Subexpression<?> visitLiteral(final LiteralContext ctx) {
    return this.visitOnlyChild(ctx);
  }

  @Override
  public Subexpression<?> visitStringLiteral(final StringLiteralContext ctx) {
    return this.subexpression(this.translation.script().getStringLiteralEquivalent(ctx.getText()));
  }

  @Override
  public Subexpression<?> visitNumericLiteral(final NumericLiteralContext ctx) {
    return this.subexpression(this.translation.script().getNumericLiteralEquivalent(ctx.getText()));
  }

  @Override
  public Subexpression<?> visitBooleanLiteral(final BooleanLiteralContext ctx) {
    return this.visitOnlyChild(ctx);
  }

  @Override
  public Subexpression<?> visitTrueBooleanLiteral(final TrueBooleanLiteralContext ctx) {
    return this.subexpression(this.translation.script().getBooleanEquivalent(true));
  }

  @Override
  public Subexpression<?> visitFalseBooleanLiteral(final FalseBooleanLiteralContext ctx) {
    return this.subexpression(this.translation.script().getBooleanEquivalent(false));
  }

  @Override
  public Subexpression<?> visitDateLiteral(final DateLiteralContext ctx) {
    return this.subexpression(
        this.translation.script().getDateLiteralEquivalent(ctx.DateLiteral().getText()));
  }

  @Override
  public Subexpression<?> visitTimeLiteral(final TimeLiteralContext ctx) {
    return this.subexpression(
        this.translation.script().getTimeLiteralEquivalent(ctx.TimeLiteral().getText()));
  }

  @Override
  public Subexpression<?> visitDateTimeLiteral(final DateTimeLiteralContext ctx) {
    return this.subexpression(
        this.translation.script().getDateTimeLiteralEquivalent(ctx.DateTimeLiteral().getText()));
  }

  @Override
  public Subexpression<?> visitDurationLiteral(final DurationLiteralContext ctx) {
    return this.subexpression(
        this.translation.script().getDurationLiteralEquivalent(ctx.getText()));
  }

  // Parameter values: the arguments of a single expression

  @Override
  public Subexpression<?> visitParameterValue(final ParameterValueContext ctx) {
    return this.visitOnlyChild(ctx);
  }

  @Override
  public Subexpression<?> visitScalarParameterValue(final ScalarParameterValueContext ctx) {
    return this.visitOnlyChild(ctx);
  }

  @Override
  public Subexpression<?> visitSequenceParameterValue(final SequenceParameterValueContext ctx) {
    return this.visitOnlyChild(ctx);
  }

  @Override
  public Subexpression<?> visitStringSequenceLiteral(final StringSequenceLiteralContext ctx) {
    return this.literalList(ctx.stringLiteral(), StringExpression.class,
        StringSequenceExpression.class);
  }

  @Override
  public Subexpression<?> visitBooleanSequenceLiteral(final BooleanSequenceLiteralContext ctx) {
    return this.literalList(ctx.booleanLiteral(), BooleanExpression.class,
        BooleanSequenceExpression.class);
  }

  @Override
  public Subexpression<?> visitNumericSequenceLiteral(final NumericSequenceLiteralContext ctx) {
    return this.literalList(ctx.numericLiteral(), NumericExpression.class,
        NumericSequenceExpression.class);
  }

  @Override
  public Subexpression<?> visitDateSequenceLiteral(final DateSequenceLiteralContext ctx) {
    return this.literalList(ctx.dateLiteral(), DateExpression.class,
        DateSequenceExpression.class);
  }

  @Override
  public Subexpression<?> visitTimeSequenceLiteral(final TimeSequenceLiteralContext ctx) {
    return this.literalList(ctx.timeLiteral(), TimeExpression.class,
        TimeSequenceExpression.class);
  }

  @Override
  public Subexpression<?> visitDateTimeSequenceLiteral(final DateTimeSequenceLiteralContext ctx) {
    return this.literalList(ctx.dateTimeLiteral(), DateTimeExpression.class,
        DateTimeSequenceExpression.class);
  }

  @Override
  public Subexpression<?> visitDurationSequenceLiteral(final DurationSequenceLiteralContext ctx) {
    return this.literalList(ctx.durationLiteral(), DurationExpression.class,
        DurationSequenceExpression.class);
  }

  private <T extends ScalarExpression> Subexpression<?> literalList(
      final List<? extends ParserRuleContext> literals, final Class<T> itemType,
      final Class<? extends SequenceExpression> listType) {
    final List<T> items = new ArrayList<>(literals.size());
    for (final ParserRuleContext literal : literals) {
      items.add(itemType.cast(this.visit(literal).value()));
    }
    return this.subexpression(this.translation.script().composeList(items, listType));
  }

  // #endregion Literals ------------------------------------------------------

  // #region References -------------------------------------------------------

  @Override
  public Subexpression<?> visitReferenceExpression(final ReferenceExpressionContext ctx) {
    return this.visit(ctx.reference());
  }

  @Override
  public Subexpression<?> visitReference(final ReferenceContext ctx) {
    return this.visitOnlyChild(ctx);
  }

  @Override
  public Subexpression<?> visitBaseReference(final BaseReferenceContext ctx) {
    return this.visitOnlyChild(ctx);
  }

  /**
   * Keep the selected field or node available while applying the brackets after it.
   * A predicate needs that occurrence as its context before a caller reads its value.
   *
   * @param ctx the reference and its trailing qualifiers
   * @return the selection after all qualifiers have been applied
   */
  @Override
  public Subexpression<?> visitQualifiedReference(final QualifiedReferenceContext ctx) {
    return this.withQualifiers(this.visit(ctx.reference()), ctx.qualifier());
  }

  /**
   * Enter the entity reader with the whole reference. It needs to see each filter
   * before it can resolve the properties that follow it.
   *
   * @param ctx the reference in entity notation
   * @return the final field or node selected by the reference
   */
  @Override
  public Subexpression<?> visitReferenceInEntityNotation(final ReferenceInEntityNotationContext ctx) {
    return this.readInEntityNotation(ctx);
  }

  /**
   * Resolve a field or node ID and any arrows that follow it. A qualifier before an
   * arrow selects the stored references to follow. For example, in
   * {@code BT-13713-LotResult[at 1] -> BT-137-Lot}, take the first stored reference
   * before looking up its lot. Applying the index to the destination could select
   * a different lot.
   *
   * @param reference the field or node reference, including its navigation steps
   * @param owner the starting field or node context, or {@code null} for an absolute path
   * @param start the path supplied by a context variable, or {@code null} to start in place
   * @return the final field or node selection, with its SDK identity
   */
  private Subexpression<?> readInFieldNotation(ReferenceInFieldNotationContext reference,
      Context owner, PathExpression start) {
    DataElement scope = owner == null ? null : owner.element();
    boolean matchPattern = reference.start == this.matchStart;
    var navigation = reference.navigation();
    if (navigation == null) {
      var target = Context.of(List.of(this.references.identifier(reference.id)), null);
      return this.readPath(reference, target, scope, start, matchPattern);
    }
    var source = owner == null ? null : this.bindingOf(owner, reference.variableReference());
    var binding = this.references.navigationBinding(reference, source);
    var path = binding.selection();
    var fields = path.fieldNotation();
    int first = 0;
    var operands = navigation.navigationOperand();
    for (int i = 0; i < operands.size(); i++) {
      var operand = operands.get(i);
      if (operand.qualifier().isEmpty()) {
        continue;
      }
      var prefix = Context.of(fields.subList(first, i + 1), null);
      var selected = this.withQualifiers(this.readPath(reference, prefix, scope, start, matchPattern), operand.qualifier());
      scope = selected.context().orElseThrow().element();
      if (!scope.equals(fields.get(i))) {
        throw SymbolResolutionException.unresolvedBusinessEntityPath(navigation.getText()).at(operand);
      }
      start = (PathExpression) selected.path();
      first = i;
    }
    // Only the destination has the complete route. An operand's own predicates
    // run before its arrow and must still see the stored reference field.
    if (binding.source() != null) {
      this.selections.put(reference.start, binding);
    }
    var remaining = first == 0 ? path : Context.of(fields.subList(first, fields.size()), null);
    return this.readPath(reference, remaining, scope, start, matchPattern);
  }

  /**
   * Let the template visitor try a reference relative to an enclosing line.
   * An ordinary expression has no enclosing template iteration to consult.
   *
   * @param use the reference being rewritten
   * @param target the SDK fields and nodes that the replacement must still select
   */
  protected void rewriteFromEnclosing(ParserRuleContext use, List<DataElement> target) {
    // Only templates have enclosing line iterations.
  }

  /**
   * Let a template replace an explicit variable reference with a relative reference
   * when both identify the same enclosing occurrence.
   *
   * @param use the part of the expression being visited
   * @return whether the template handled this reference and the ordinary rewrite can be skipped
   */
  protected boolean rewriteOwnerVariable(ParserRuleContext use) {
    return false;
  }

  /**
   * Recover how a selection was reached. A predicate or variable can give the same
   * occurrence a new context object, so the declaration token connects it to the
   * earlier selection.
   *
   * @param context the selection at the point of use
   * @param variable the variable naming that selection, or {@code null} for an implicit context
   * @return the selection with its declaration and any known enclosing selection
   */
  private Binding bindingOf(Context context, VariableReferenceContext variable) {
    var declaration = this.declarationOf(context);
    var binding = this.selections.get(declaration);
    if (binding == null) {
      binding = new Binding(context, declaration);
    } else if (context.entityNotation() != null || !context.element().equals(binding.selection().element())) {
      binding = binding.withSelection(context);
    }
    return variable == null ? binding : binding.asVariable(variable.variableName.getText());
  }

  /**
   * Keep the exact occurrence that supplied an inherited property. Two buyers may
   * refer to the same organisation. From its address, {@code .Buyer.buyerLegalType}
   * must read the buyer that led to that address. The address alone cannot identify it.
   *
   * Reuse an iterator variable or the current occurrence when possible. Inside a
   * predicate, remember which outer occurrence to bind before the context changes.
   * The template visitor can also bind an enclosing line.
   *
   * @param source the binding of the required enclosing occurrence
   * @param selection the resolved owner and member requested by the reference
   * @param use the reference to report if the owner is unavailable
   * @return a path to the enclosing occurrence
   * @throws SymbolResolutionException if the enclosing occurrence cannot be recovered
   */
  protected PathExpression captureOwner(Binding source, OwnerSelection selection, ReferenceInEntityNotationContext use) {
    if (source.variable() != null) {
      var variable = this.translation.stack().getVariable(source.variable()).orElseThrow();
      return (PathExpression) variable.referenceExpression;
    }
    var contexts = this.translation.efxContext();
    for (int i = contexts.size() - 1; i >= 0; i--) {
      if (source.declaration() == null || this.declarationOf(contexts.get(i)) != source.declaration()) {
        continue;
      }
      var symbol = source.selection().symbol();
      var self = this.translation.symbols().getRelativePathOfNode(symbol, symbol).asScalar();
      if (i == contexts.size() - 1) {
        return self;
      }
      var name = Translation.RESERVED_PREFIX + "owner" + i;
      this.predicateOwners.put(source.declaration(), name);
      return this.translation.script().composeVariableReference(name, self.getClass());
    }
    throw EfxReferenceResolver.missingOwnerOccurrence(EfxReferenceResolver.firstEntityReference(use));
  }

  /**
   * Use the owner's variable to preserve the starting occurrence in field notation.
   * A template can also introduce a variable on the enclosing line.
   *
   * @param owner the occurrence retained for this reference
   * @param use the entity reference in the source
   * @param target the initial selection before any qualifiers
   * @param continuations the selections from which the reference continues after each filter
   */
  protected void rewriteCapturedOwner(Binding owner, ReferenceInEntityNotationContext use,
      Context target, List<Binding> continuations) {
    if (owner.variable() != null) {
      this.referenceRewriter.rewriteCaptured(use, owner.variable(), target, continuations);
    }
  }

  /**
   * Resolve a property path one selection at a time. For example, in
   * {@code Organisation[is BuyerOrganisation].isGroupLead}, the filter establishes
   * the entity type needed to resolve the next property. Resolving the whole path
   * against the starting type would miss that property.
   *
   * Each segment goes through the same path builder as field notation. When rewriting,
   * keep the contexts established by the original reference so a proposed spelling
   * cannot change the meaning of a later segment.
   *
   * @param ctx the complete entity reference, including any intermediate qualifiers
   * @return the selection reached by the last segment, with its SDK identity
   */
  private Subexpression<?> readInEntityNotation(ReferenceInEntityNotationContext ctx) {
    var initial = EfxReferenceResolver.firstEntityReference(ctx);
    if (initial.currentNotice() != null && initial.memberPath() == null
        && ctx.qualifiedReferenceInEntityNotation() == null) {
      var notice = this.references.notice().selection();
      if (this.referenceRewriter != null) {
        this.referenceRewriter.rewriteReference(ctx, notice, List.of());
      }
      return new Subexpression<>(this.absolutePathOfNode(notice.symbol()), new NodeOrigin(this, notice, ctx.start));
    }
    var resolver = this.references.resolver();
    var variable = initial.variableReference();
    var contexts = this.translation.efxContext();
    Context owner = variable != null ? this.contextBefore(variable) : contexts.empty() ? null : contexts.peek();
    Context current = owner == null ? this.references.notice().selection() : owner;
    DataElement scope = current.element();
    PathExpression start = variable != null ? owner.relativePath() : null;
    Binding captured = null;
    Context target;
    if (!EfxReferenceResolver.namesOwner(initial)) {
      target = EfxReferenceResolver.initial(initial, current, resolver);
      if (owner != null && EfxReferenceResolver.hasRelativeSource(initial)) {
        this.selections.put(ctx.start, new Binding(target, ctx.start, this.bindingOf(owner, variable), null));
      }
    } else {
      var binding = this.bindingOf(current, variable).forOwner(initial, resolver);
      var resolved = EfxReferenceResolver.namedOwner(initial, binding.selection(), resolver);
      target = resolved.target();
      if (resolved.requiredContext() != null) {
        var source = binding.requireOwner(initial, resolved, resolver);
        // This is the occurrence that supplied an inherited member. Its path is already bound.
        captured = source;
        start = this.captureOwner(source, resolved, ctx);
        scope = source.selection().element();
      }
    }
    boolean rooted = owner == null || EfxReferenceResolver.absolute(ctx.start, resolver);
    if (rooted) {
      contexts.readsInCurrentContext().countReadOfRoot();
    } else if (variable == null) {
      this.countReadOfCurrentContext();
    }
    // Give the rewriter the contexts selected by this visit, including the context
    // after each bracket. It must not infer the original type from a proposed spelling.
    var first = target;
    List<Binding> continuations = this.referenceRewriter != null && ctx.qualifiedReferenceInEntityNotation() != null
        ? new ArrayList<>() : List.of();
    var typeFilter = EfxReferenceResolver.implicitTypeFilter(initial, resolver);
    var result = this.readSelection(ctx, target, rooted ? null : scope, rooted ? null : start,
        typeFilter, initial.memberPath() != null);
    for (var entityReference : EfxReferenceResolver.qualifiedEntityReferences(ctx)) {
      var selected = this.withQualifiers(result, entityReference.qualifier());
      var selectedContext = selected.context().orElseThrow();
      scope = selectedContext.element();
      var tail = EfxReferenceResolver.followingMembers(entityReference);
      target = EfxReferenceResolver.continueFrom(selectedContext, tail, resolver);
      if (this.referenceRewriter != null) {
        continuations.add(new Binding(target, tail.start,
            new Binding(selectedContext, this.declarationOf(selectedContext)), null));
      }
      if (this.selections.containsKey(ctx.start)) {
        this.selections.put(tail.start, new Binding(target, tail.start, this.selections.get(ctx.start).source(), null));
      }
      result = this.readPath(tail, target, scope, (PathExpression) selected.path(), ctx.start == this.matchStart);
    }
    if (this.referenceRewriter != null) {
      if (captured != null) {
        this.rewriteCapturedOwner(captured, ctx, first, continuations);
      } else {
        this.referenceRewriter.rewriteReference(ctx, first, continuations);
      }
    }
    return result;
  }

  /**
   * An entity name can imply a filter. For {@code BuyerOrganisation.name}, first
   * select the organisations that are buyers, then read the name on each of them.
   *
   * @param use the source reference being translated
   * @param target the field or node at the end of the resolved path
   * @param scope the starting SDK element, or {@code null} for an absolute reference
   * @param start the path to a previously selected occurrence, if any
   * @param typeFilter the filter implied by the entity name, or {@code null} if none is needed
   * @param hasMember whether a property follows the entity name
   * @return the filtered entity selection or the member read from it
   */
  private Subexpression<?> readSelection(ParserRuleContext use, Context target, DataElement scope,
      PathExpression start, BusinessEntityResolver.EntityTypeSelection typeFilter, boolean hasMember) {
    boolean matchPattern = use.start == this.matchStart;
    if (typeFilter == null) {
      return this.readPath(use, target, scope, start, matchPattern);
    }
    var anchor = Context.of(List.of(typeFilter.node()), null);
    var subject = this.readPath(use, anchor, scope, start, matchPattern);
    var selected = this.selectByEntityType(subject.context().orElseThrow(), typeFilter);
    return hasMember ? this.readPath(use, target, typeFilter.node(), (PathExpression) selected.path(), matchPattern)
        : selected;
  }

  /**
   * Build the path shared by field and entity notation. For example, {@code Buyer.name}
   * and {@code OPT-300-Procedure-Buyer -> BT-500-Organization-Company} both follow the
   * buyer's organisation reference before selecting the name field.
   *
   * An intermediate node follows XML containment. An intermediate field stores an
   * identifier, so {@link #referencedNodes} finds the matching target occurrences.
   * Leave the final step to {@link #read} so the caller can still choose between the
   * field itself, its value and a related field.
   *
   * @param ctx the source of this part of the reference
   * @param target the resolved sequence of SDK fields and nodes to follow
   * @param context the SDK element at the start of this segment, or {@code null} for the root
   * @param owner the path already built to the starting occurrences, if any
   * @param matchPattern whether a lookup must produce a rule or index match pattern
   * @return the selected field or node and the information needed to read it
   */
  private Subexpression<?> readPath(ParserRuleContext ctx, Context target,
      DataElement context, PathExpression owner, boolean matchPattern) {
    var symbols = this.translation.symbols();
    DataElement scope = context;
    PathExpression selected = owner;
    var fields = target.fieldNotation();
    for (int i = 0; i + 1 < fields.size(); i++) {
      var from = fields.get(i);
      String contextId = scope == null ? NO_CONTEXT : scope.id();
      if (from.kind() == Kind.NODE) {
        if (!from.equals(scope)) {
          selected = this.continuePath(selected, symbols.getRelativePathOfNode(from.id(), contextId));
          scope = from;
        }
      } else {
        var resolver = this.references.resolver();
        var reference = resolver.referenceFrom(target, i);
        var source = symbols.getRelativePathOfField(from.id(), contextId);
        var sourceFields = this.continuePath(selected, source);
        scope = reference.node();
        selected = this.referencedNodes(reference, from.id(), sourceFields, matchPattern);
      }
    }
    PathExpression owners = selected;
    return this.read(ctx, target, context, scope, owners, path -> this.continuePath(owners, path));
  }

  /**
   * Select the last field or node. A field keeps a way to reach the same owners again.
   * For example, the translator can then read the currency belonging to a selected
   * amount without repeating the search that located its tender.
   *
   * @param use the reference to name in an error
   * @param reference the resolved selection, including its final field or node
   * @param context the original starting element, used in diagnostics
   * @param owner the SDK element from which to resolve the final step, or {@code null} for the root
   * @param selected the path to the owners, if already built
   * @param fromOwners how to combine a relative step with the path to those owners
   * @return the path and its field or node origin, before any value conversion
   */
  private Subexpression<?> read(ParserRuleContext use, Context reference, DataElement context,
      DataElement owner, PathExpression selected, UnaryOperator<PathExpression> fromOwners) {
    var symbols = this.translation.symbols();
    var scope = owner == null ? NO_CONTEXT : owner.id();
    if (reference.isNodeContext()) {
      var path = selected != null && reference.element().equals(owner) ? selected
          : fromOwners.apply(symbols.getRelativePathOfNode(reference.symbol(), scope));
      return new Subexpression<>(path, new NodeOrigin(this, reference, use.start));
    }
    var path = fromOwners.apply(symbols.getRelativePathOfField(reference.symbol(), scope));
    return new Subexpression<>(path, new FieldOrigin(this, use, reference,
        context == null ? NO_CONTEXT : context.id(), owner, fromOwners));
  }

  /**
   * Read from the current occurrence and record that the expression depends on it.
   *
   * @param use the source location of the read
   * @param element the SDK field or node to select
   * @return the selection relative to the current context
   */
  private Subexpression<?> readHere(ParserRuleContext use, DataElement element) {
    this.countReadOfCurrentContext();
    var owner = this.translation.efxContext().element();
    return this.read(use, Context.of(List.of(element), null), owner, owner, null, UnaryOperator.identity());
  }

  /**
   * Join two steps while preserving the number of possible results. A single name
   * per organisation can still produce several names when several organisations match.
   *
   * @param owners the preceding selection, or {@code null} at the first step
   * @param path the next step relative to one owner
   * @return the combined path, or the next step alone when there is no preceding selection
   */
  private PathExpression continuePath(PathExpression owners, PathExpression path) {
    return owners == null ? path : continuing(owners, this.translation.script().joinPaths(owners, path));
  }

  /**
   * Read an identifier for comparison. An attribute path already gives the identifier.
   * For an element the generator must supply the step that reads its value.
   *
   * @param field the SDK identifier field
   * @param context the element from which to read the field, or {@code null} for the root
   * @return the path to the identifier value
   */
  private PathExpression keyValue(String field, String context) {
    var path = this.translation.symbols().getRelativePathOfField(field, context);
    return this.translation.symbols().isAttributeField(field) ? path
        : this.translation.script().composeFieldValueReference(path);
  }

  /**
   * Choose where a field path starts. A context variable supplies a particular
   * occurrence, a leading slash starts at the notice root, and a bare ID uses the
   * current context.
   *
   * @param ctx the field reference as written, including its prefix
   * @return the selection relative to that starting point
   */
  @Override
  public Subexpression<?> visitReferenceInFieldNotation(final ReferenceInFieldNotationContext ctx) {
    if (ctx.variableReference() != null) {
      var context = this.contextBefore(ctx.variableReference());
      return this.readInFieldNotation(ctx, context, context.relativePath());
    }
    if (ctx.Slash() != null) {
      this.translation.efxContext().readsInCurrentContext().countReadOfRoot();
      return this.readInFieldNotation(ctx, null, null);
    }
    this.countReadOfCurrentContext();
    var contexts = this.translation.efxContext();
    return this.readInFieldNotation(ctx, contexts.empty() ? null : contexts.peek(), null);
  }

  /**
   * Resolve a linked field such as {@code :publicationDate} on the occurrences
   * selected by the preceding steps. An attribute can itself be the field with the link.
   *
   * @param ctx the reference, its qualifiers and the requested link
   * @return the linked field on the selected occurrences
   */
  @Override
  public Subexpression<?> visitLinkedFieldReference(final LinkedFieldReferenceContext ctx) {
    var field = ctx.baseReference() == null ? this.currentOccurrence(ctx) : this.visit(ctx.baseReference());
    if (ctx.attribute() != null) {
      field = this.attributeOf(this.withQualifiers(field, ctx.beforeAttribute), ctx.attribute());
    }
    return this.linkedField(ctx, this.withQualifiers(field, ctx.beforeLink), ctx.linkedFieldProperty());
  }

  /**
   * Use the SDK to find the linked field and the original selection to locate its values.
   * This keeps a link on a filtered field associated with the occurrences that passed the filter.
   *
   * @param ctx the source location of the link
   * @param selected the field after applying any qualifiers
   * @param link the linked property to follow
   * @return the selection of the corresponding linked field
   */
  private Subexpression<?> linkedField(ParserRuleContext ctx, Subexpression<?> selected,
      LinkedFieldPropertyContext link) {
    return selected.readFromField(ctx, Spelling.operator(link.getText()), (path, origin) -> {
      var id = EfxReferenceResolver.linkedFieldId(this.translation.symbols(), ctx, origin.fieldId(), link);
      return origin.linkedField(ctx, path, id);
    });
  }

  /**
   * Supply the field implied by template shortcuts such as {@code $value}.
   *
   * @param use the template block containing the shortcut
   * @param fieldId the SDK identifier of the context field
   * @return the field selection in the current occurrence
   */
  public Subexpression<?> fieldReference(final ParserRuleContext use, final String fieldId) {
    return this.readHere(use, DataElement.field(fieldId));
  }

  /**
   * Read the subject of a semantic assertion. In a rule running once per lot,
   * {@code FOR notice.lots} still tests all lots. The path determines what the test
   * reads, while the final field or node identifies the subject of the diagnostic.
   *
   * @param ctx the field or node named in the FOR clause
   * @return the selection to test, including any linked field
   */
  @Override
  public Subexpression<?> visitMention(final MentionContext ctx) {
    var subject = this.references.ruleSubject(ctx);
    var context = this.translation.efxContext();
    if (subject.absolute()) {
      context.readsInCurrentContext().countReadOfRoot();
    } else {
      this.countReadOfCurrentContext();
    }
    var entity = ctx.mentionInEntityNotation();
    var selected = this.readSelection(ctx, subject.path(), subject.absolute() ? null : context.element(),
        null, subject.typeFilter(), entity != null && entity.memberPath() != null);
    if (this.referenceRewriter != null) {
      this.referenceRewriter.rewriteSemanticSubject(ctx, subject);
    }
    var link = EfxReferenceResolver.linkedFieldProperty(ctx);
    return link == null ? selected : this.linkedField(ctx, selected, link);
  }

  /**
   * Apply brackets in source order. Selecting the first buyer among all organisations
   * differs from taking the first organisation and checking whether it is a buyer.
   *
   * @param reference the selection before the first bracket
   * @param qualifiers the brackets in the order the author wrote them
   * @return the result after each bracket has operated on the preceding result
   */
  public Subexpression<?> withQualifiers(final Subexpression<?> reference,
      final List<QualifierContext> qualifiers) {
    var selected = reference;
    for (var qualifier : qualifiers) {
      selected = this.qualify(selected, qualifier);
    }
    return selected;
  }

  /**
   * Choose the operation for a single bracket. An index selects by position, a key
   * selects by identifier, and a type filter can expose properties of a subtype.
   *
   * @param subject the result of the preceding step
   * @param qualifier the index, key lookup, type filter or predicate to apply
   * @return the selection that the next step will see
   */
  private Subexpression<?> qualify(Subexpression<?> subject, QualifierContext qualifier) {
    if (qualifier.indexer() != null) {
      return subject.indexedBy(qualifier.indexer().position);
    }
    if (qualifier.keyLookup() != null) {
      return subject.selectedByKey(qualifier.keyLookup().key);
    }
    return switch (qualifier.filter()) {
      case TypeFilterContext filter -> this.selectByEntityType(subject, filter);
      case PredicateFilterContext filter -> subject.filteredBy(filter.predicate);
      default -> throw TranslatorConfigurationException.unhandledOperator(qualifier.getText(), "qualify");
    };
  }

  /**
   * Resolve a variable, parameter or context variable. A remaining name can be
   * a dictionary, which is read only when a key follows it.
   */
  @Override
  public Subexpression<?> visitVariableReference(final VariableReferenceContext ctx) {
    final String name = ctx.variableName.getText();
    final Optional<TypedExpression> parameter = this.translation.stack().getParameter(name);
    if (parameter.isPresent()) {
      return new Subexpression<>(parameter.get(),
          new VariableOrigin(this, ctx, ParsedParameter.describe(name)));
    }
    final Optional<Variable> variable = this.translation.stack().getVariable(name);
    if (variable.isPresent()) {
      return this.variableReference(ctx, variable.get());
    }
    return new Subexpression<>(Expression.empty(StringExpression.class),
        new DictionaryNameOrigin(this, ctx, name));
  }

  /**
   * A context variable holds one occurrence. Keep its origin so the next step can
   * read a property of that very occurrence, even if the surrounding context has changed.
   *
   * @param ctx the variable as used in the expression
   * @param variable its declaration in the current scope
   * @return the variable expression with its field, node or ordinary variable origin
   */
  private Subexpression<?> variableReference(final VariableReferenceContext ctx,
      final Variable variable) {
    final Context context = this.translation.efxContext().getContextFromVariable(variable);
    if (context == null) {
      return new Subexpression<>(variable.referenceExpression,
          new VariableOrigin(this, ctx, variable.describe()));
    }
    // A context variable already selects one occurrence. All further steps start there.
    // A field origin is identified by the use of the variable. Keep its original source.
    var binding = this.selections.get(this.declarationOf(context));
    if (context.isFieldContext() && binding != null) {
      this.selections.put(ctx.start, binding);
    }
    PathOrigin origin = context.isFieldContext()
        ? new FieldOrigin(this, ctx, context, context.symbol(), context.element(), null)
        : new NodeVariableOrigin(this, ctx, variable.describe(), context);
    return new Subexpression<>((PathExpression) variable.referenceExpression, origin);
  }

  /**
   * Declares a context variable: a variable that holds one element of its context, and names the
   * context where it is read.
   *
   * @param variable the variable, whose reference is a path
   * @param context the context
   */
  void declareContextVariable(final Variable variable, final Context context) {
    this.translation.stack().declareIdentifier(variable);
    this.translation.efxContext().declareContextVariable(variable, context);
  }

  @Override
  public Subexpression<?> visitCodelistExpression(final CodelistExpressionContext ctx) {
    return this.visit(ctx.codelistReference());
  }

  @Override
  public Subexpression<?> visitCodelistReference(final CodelistReferenceContext ctx) {
    return this.subexpression(this.translation.script().composeList(
        this.translation.symbols().expandCodelist(ctx.codelistName.getText()).stream()
            .map(this.translation.script()::getStringLiteralFromUnquotedString)
            .collect(Collectors.toList()),
        StringSequenceExpression.class));
  }

  private <T> T readPrivacy(QualifiedReferenceContext operand, Spelling spelling,
      BiFunction<String, PathExpression, T> read) {
    return this.visit(operand).readFromField(operand, spelling, (path, origin) -> {
      this.requireWithholdable(operand, origin.fieldId());
      return read.apply(origin.fieldId(), path);
    });
  }

  private String mentionedFieldId(final MentionContext mention) {
    var target = this.translate(mention, () -> this.references.resolveMention(mention));
    if (target.kind() != Kind.FIELD) {
      throw TypeMismatchException.fieldMentionRequired(mention);
    }
    if (this.referenceRewriter != null) {
      this.referenceRewriter.rewriteFieldMention(mention);
    }
    return target.id();
  }

  public FieldPrivacy selectedPrivacy(final QualifiedReferenceContext operand) {
    return this.translate(operand, () -> this.readPrivacy(operand, Spelling.clause("MASKED"), this::privacyOf));
  }

  /**
   * Returns the reference to the value of a field, given the path of the field. The value of an
   * attribute field is its attribute, on the element of the field. The value has the cardinality
   * of the path.
   *
   * @param fieldId the field
   * @param path the path of the field
   * @return the value of the field on that path
   */
  PathExpression fieldValueOf(final String fieldId, final PathExpression path) {
    return this.translation.symbols().isAttributeField(fieldId) ? path
        : this.translation.script().composeFieldValueReference(path);
  }

  /**
   * Types a path that continues from the nodes another path selects: it may select several nodes if
   * the other may, and otherwise as many as it selects from a single node.
   *
   * @param start the path whose nodes the continuation starts from
   * @param continuation the continuing path, typed as it is from a single node
   * @return the continuation, as a sequence if the start is one
   */
  static PathExpression continuing(final PathExpression start,
      final PathExpression continuation) {
    return start instanceof SequenceExpression ? continuation.asSequence() : continuation;
  }

  // #endregion References ----------------------------------------------------

  // #region Steps after a reference ------------------------------------------

  /**
   * Read an attribute after applying any filters to its owner. For example, the currency
   * must come from the amount selected by the expression, even when other amounts exist.
   *
   * @param ctx the attribute, with an explicit field or node if supplied
   * @return the attribute selected on each matching occurrence
   */
  @Override
  public Subexpression<?> visitAttributeReference(final AttributeReferenceContext ctx) {
    var subject = ctx.linkedFieldReference() == null ? ctx.baseReference() : ctx.linkedFieldReference();
    var field = subject == null ? this.currentOccurrence(ctx) : this.withQualifiers(this.visit(subject), ctx.qualifier());
    return this.attributeOf(field, ctx.attribute());
  }

  /**
   * An unqualified attribute or linked property reads from the current occurrence.
   * Without an enclosing context the notice supplies the starting node.
   *
   * @param use the step that omitted its subject
   * @return the current field or node as a selection
   */
  private Subexpression<?> currentOccurrence(ParserRuleContext use) {
    var contexts = this.translation.efxContext();
    var selected = contexts.empty() ? this.references.notice().selection() : contexts.peek();
    this.countReadOfCurrentContext();
    return this.read(use, selected, selected.element(), selected.element(), null, UnaryOperator.identity());
  }

  /**
   * Preserve the SDK identity of an attribute that has its own field definition.
   * This lets the template translator look up its type and codelist. Other XML
   * attributes can still be read as text.
   *
   * @param subject the selected occurrences that own the attribute
   * @param attribute the attribute step, such as {@code @currencyID}
   * @return the attribute path with its SDK field origin when one exists
   * @throws TypeMismatchException if the subject is a computed value without a field or node
   */
  private Subexpression<?> attributeOf(Subexpression<?> subject, AttributeContext attribute) {
    var step = attribute.getParent();
    var name = attribute.name.getText();
    var path = subject.path();
    if (!(subject.origin() instanceof PathOrigin origin)) {
      var spelling = Spelling.operator("@" + name);
      throw TypeMismatchException.cannotConvert(step, new Diagnosis(spelling.describe(), spelling.roleOf(0, 1),
          List.of(subject.expression()), List.of("a field or node reference")));
    }
    var selected = (PathExpression) path;
    if (origin instanceof FieldOrigin field) {
      var symbols = this.translation.symbols();
      String id = this.references.attributeFieldId(field.fieldId(), attribute);
      if (id != null) {
        var bound = field.fieldFromOwners(id).orElseGet(() -> continuing(selected,
            this.translation.script().composeFieldAttributeReference(selected, name,
                ScalarPath.fromFieldType.get(FieldTypes.fromString(symbols.getTypeOfField(id))))));
        return new Subexpression<>(bound, field.attribute(step, id, name));
      }
    }
    // An XML attribute without its own SDK field still has a readable text value.
    var unbound = this.translation.script().composeFieldAttributeReference(selected, name, StringPath.class);
    return new Subexpression<>(continuing(selected, unbound), origin.asValue());
  }

  /**
   * Reads the raw value of a field, as {@code :rawValue} does: its value as it is written, on
   * each element the field's path selects.
   *
   * @param reference the reference to the field
   * @param step where the raw value is read, at which an error is reported
   * @return the raw value
   */
  public Subexpression<?> rawValueOf(final Subexpression<?> reference, final ParserRuleContext step) {
    return reference.readFromField(step, Spelling.operator(":rawValue"),
        (field, origin) -> new Subexpression<>(
            origin.rawValueOf(field),
            new RawValueOrigin(this, origin, field)));
  }

  /**
   * Reads the date-time of a date field or a time field, as {@code :dateTime} does: on each
   * occurrence of the field, the date joined with its time. One of the two is the field itself;
   * the other is the field the SDK pairs it with, read from the same occurrence.
   *
   * @param path the path to the occurrences of the field
   * @param field the date field or the time field
   * @param step the field followed by the property, at which an error is reported
   * @return a date-time, or a date-time for each occurrence where the field may occur several times
   * @throws InvalidUsageException if the field is neither a date field nor a time field, or has no
   *         field paired with it
   * @throws SdkInconsistencyException if the SDK pairs the field inconsistently: see
   *         {@link #pairedFieldOf}
   */
  private Subexpression<?> dateTimeOf(final PathExpression path, final FieldOrigin field,
      final ParserRuleContext step) {
    final String fieldId = field.fieldId();
    final String type = this.translation.symbols().getTypeOfField(fieldId);
    final java.util.function.Function<PathExpression, DateTimeExpression> dateTimeAt;
    if (isDate(type)) {
      final String timeFieldId = this.translation.symbols().getTimeFieldIdOfDateField(fieldId);
      if (timeFieldId == null) {
        throw InvalidUsageException.dateOrTimeFieldNotPaired(step, fieldId, FieldTypes.TIME);
      }
      final PathExpression time = this.pairedFieldOf(fieldId, timeFieldId, FieldTypes.TIME);
      dateTimeAt = occurrence -> this.dateTime(occurrence,
          this.translation.script().joinPaths(occurrence, time));
    } else if (isTime(type)) {
      final String dateFieldId = this.translation.symbols().getDateFieldIdOfTimeField(fieldId);
      if (dateFieldId == null) {
        throw InvalidUsageException.dateOrTimeFieldNotPaired(step, fieldId, FieldTypes.DATE);
      }
      final PathExpression date = this.pairedFieldOf(fieldId, dateFieldId, FieldTypes.DATE);
      dateTimeAt = occurrence -> this.dateTime(
          this.translation.script().joinPaths(occurrence, date), occurrence);
    } else {
      throw InvalidUsageException.dateTimeNeedsDateOrTimeField(step, fieldId, type);
    }
    if (!(path instanceof SequenceExpression)) {
      return new Subexpression<>(dateTimeAt.apply(path), new ValueOrigin(this, field));
    }
    final ScriptGenerator script = this.translation.script();
    final String name = Translation.RESERVED_PREFIX + "occurrence";
    final Class<? extends ScalarPath> occurrenceType =
        ScalarPath.fromFieldType.get(FieldTypes.fromString(type));
    return new Subexpression<>(
        script.composeForExpression(
            script.composeIteratorList(List.of(script.composeIteratorExpression(
                script.composeVariableDeclaration(name, occurrenceType), (SequenceExpression) path))),
            dateTimeAt.apply(script.composeVariableReference(name, occurrenceType)),
            DateTimeSequenceExpression.class),
        new ValueOrigin(this, field));
  }

  /**
   * @param date the path of a date field
   * @param time the path of the time field paired with it
   * @return the date-time of the two values
   */
  private DateTimeExpression dateTime(final PathExpression date, final PathExpression time) {
    final ScriptGenerator script = this.translation.script();
    return script.composeDateTime(
        Expression.from(script.composeFieldValueReference(date), DateExpression.class),
        Expression.from(script.composeFieldValueReference(time), TimeExpression.class));
  }

  /**
   * Gives the path of the field that the SDK pairs a date or time field with, from an occurrence of
   * that field: a single date for a time field, or a single time for a date field.
   *
   * @param fieldId the date or time field
   * @param partnerId the field it is paired with
   * @param partnerType the type the paired field must have: date or time
   * @return the path of the paired field from an occurrence of the field
   * @throws SdkInconsistencyException if the paired field does not exist, has another type, can
   *         occur several times for one occurrence of the field, or is not paired with it in return
   */
  private PathExpression pairedFieldOf(final String fieldId, final String partnerId,
      final FieldTypes partnerType) {
    final SymbolResolver symbols = this.translation.symbols();
    final String type;
    try {
      type = symbols.getTypeOfField(partnerId);
    } catch (SymbolResolutionException unknownField) {
      throw SdkInconsistencyException.invalidDateTimePair(fieldId, partnerId,
          String.format("'%s' does not exist", partnerId));
    }
    if (partnerType == FieldTypes.DATE ? !isDate(type) : !isTime(type)) {
      throw SdkInconsistencyException.invalidDateTimePair(fieldId, partnerId,
          String.format("'%s' is not a %s field", partnerId, partnerType.getName()));
    }
    final PathExpression partner = symbols.getRelativePathOfField(partnerId, fieldId);
    if (partner instanceof SequenceExpression) {
      throw SdkInconsistencyException.invalidDateTimePair(fieldId, partnerId,
          String.format("'%s' can occur several times for one occurrence of '%s'", partnerId,
              fieldId));
    }
    final String pairedInReturn = partnerType == FieldTypes.DATE
        ? symbols.getTimeFieldIdOfDateField(partnerId)
        : symbols.getDateFieldIdOfTimeField(partnerId);
    if (!fieldId.equals(pairedInReturn)) {
      throw SdkInconsistencyException.invalidDateTimePair(fieldId, partnerId,
          String.format("'%s' is not paired with '%s' in return", partnerId, fieldId));
    }
    return partner;
  }

  private static boolean isDate(final String fieldType) {
    final FieldTypes type = FieldTypes.fromString(fieldType);
    return type == FieldTypes.DATE || type == FieldTypes.ZONED_DATE;
  }

  private static boolean isTime(final String fieldType) {
    final FieldTypes type = FieldTypes.fromString(fieldType);
    return type == FieldTypes.TIME || type == FieldTypes.ZONED_TIME;
  }

  /**
   * Translates the preferred language of a multilingual field, or its text in that language, as the
   * postfix form and the function form both write it: the sub-expression must be a field, and the
   * built-in takes it as a path.
   *
   * @param call the postfix form or the call of the function
   * @param field the sub-expression, which must be a field
   * @param builtIn the built-in
   * @param spelling the built-in as the form spells it
   * @return the result of the built-in
   */
  private Subexpression<?> preferredLanguage(final ParserRuleContext call,
      final ParserRuleContext field, final BuiltIn builtIn, final Spelling spelling) {
    return this.visit(field).readFromField(call, spelling, (path, origin) -> this.pathCall(call,
        builtIn, spelling, List.of(new Subexpression<>(path, origin))));
  }

  /**
   * Translates the text of a multilingual field in the preferred language, as {@link
   * #preferredLanguage} does. The text is still the value of the field, so its origin gives the
   * privacy of the field.
   *
   * @param call the postfix form or the call of the function
   * @param field the sub-expression, which must be a field
   * @param spelling the built-in as the form spells it
   * @return the text of the field in the preferred language
   */
  private Subexpression<?> preferredLanguageText(final ParserRuleContext call,
      final ParserRuleContext field, final Spelling spelling) {
    return this.visit(field).readFromField(call, spelling,
        (path, origin) -> new Subexpression<>(
            this.pathCall(call, TemplateFunctions.PREFERRED_LANGUAGE_TEXT, spelling,
                List.of(new Subexpression<>(path, origin))).expression(),
            new PreferredLanguageTextOrigin(this, origin, path)));
  }

  /**
   * @param variable the variable before {@code ::}
   * @return the context it holds; a variable that holds no context is an error
   */
  private Context contextBefore(final VariableReferenceContext variable) {
    final Subexpression<?> operand = this.visit(variable);
    return operand.context().orElseThrow(() -> this.unreadable(
        ExpressionConstruct.CONTEXT_OVERRIDE, List.of(operand), List.of(operand.expression()), 0,
        variable));
  }

  /**
   * Joins the path to the context of a context override with the path of the reference from that
   * context, which the override composes. The context is a context variable, which holds one
   * element, so the joined reference gives as many values as the reference gives from there.
   *
   * @param context the path to the context, from the context the override is written in
   * @param reference the path of the reference, from the context of the override
   * @return the path of the reference from the context the override is written in
   */
  private PathExpression joinReference(final PathExpression context,
      final PathExpression reference) {
    return PathExpression.class.cast(ExpressionConstruct.CONTEXT_OVERRIDE
        .resolve(List.of(context, reference)).orElseThrow()
        .compose(this.translation.script()));
  }

  // #endregion Steps after a reference ---------------------------------------

  // #region Qualifiers ---------------------------------------------------------

  /**
   * Look through parentheses before applying a qualifier or formatting a field.
   * Converting a grouped field to its value here would lose the field's identity.
   *
   * @param selection the expression whose selection is needed
   * @return the translated inner expression with its origin intact
   */
  public Subexpression<?> visitSelection(ExpressionContext selection) {
    while (selection instanceof ParenthesizedExpressionContext group) {
      selection = group.expression();
    }
    return this.visit(selection);
  }

  @Override
  public Subexpression<?> visitQualifiedExpression(final QualifiedExpressionContext ctx) {
    return this.qualify(this.visitSelection(ctx.expression()), ctx.qualifier());
  }

  private Subexpression<?> selectByEntityType(Subexpression<?> subject, TypeFilterContext filter) {
    var context = subject.context().orElseThrow(() ->
        SymbolResolutionException.invalidRoleFilter(filter.getParent().getText(), filter.type.getText()).at(filter.type));
    var resolver = this.references.resolver();
    return this.selectByEntityType(context, EfxReferenceResolver.resolveTypeFilter(context, filter, resolver));
  }

  private Subexpression<?> selectByEntityType(Context context, BusinessEntityResolver.EntityTypeSelection selection) {
    var path = this.applyTypeFilter(context, context.relativePath(), selection, this.references.resolver());
    return new Subexpression<>(path, new NodeOrigin(this, context.withEntityType(selection.narrowedEntityType()), this.declarationOf(context)));
  }

  /**
   * Keep an occurrence when its identifier appears in any of the SDK reference fields
   * that establish the requested entity type. For example, compare each organisation's
   * ID with buyer references across the notice. If the node already establishes its
   * type, no additional predicate is needed.
   *
   * @param context the context in which to read each candidate's identifier
   * @param path the candidate nodes selected so far
   * @param selection the requested entity type and the properties that identify its instances
   * @param resolver the SDK lookup used to find each identifier field
   * @return the path restricted to instances of the requested type
   */
  private PathExpression applyTypeFilter(Context context, PathExpression path,
      BusinessEntityResolver.EntityTypeSelection selection, BusinessEntityResolver resolver) {
    var script = this.translation.script();
    BooleanExpression predicate = null;
    for (var identity : selection.identities()) {
      var key = this.keyValue(resolver.instanceKey(identity), context.symbol());
      var field = this.translation.symbols().getDataElementOfEntityProperty(identity.asString());
      var sources = this.keyValue(field.id(), NO_CONTEXT);
      var matches = script.composeContainsCondition(key.asScalar(), sources.asSequence());
      predicate = predicate == null ? matches : script.composeLogicalOr(predicate, matches);
    }
    if (predicate != null) {
      this.translation.efxContext().readsInCurrentContext().countReadOfRoot();
      path = script.composeNodeReferenceWithPredicate(path, predicate);
    }
    return path;
  }

  /**
   * Translate a lookup such as {@code Lot[of 'LOT-0002']}. A literal can be compared
   * inside the predicate. A key that reads from the caller must be evaluated before
   * the lookup changes the context to a candidate lot.
   *
   * @param subject the field or node selection to search
   * @param key the expression after {@code of}
   * @return the matching selection with the origin of the subject
   * @throws SymbolResolutionException if the subject has no instance identifier
   */
  Subexpression<?> selectByIdentity(Subexpression<?> subject, ExpressionContext key) {
    var context = subject.context().orElse(null);
    if (context == null || !(subject.origin() instanceof PathOrigin origin)) {
      throw SymbolResolutionException.noInstanceIdentifier(key.getParent().getText());
    }
    var field = EfxReferenceResolver.keyField(context, key, this.references.resolver());
    var reads = this.translation.efxContext().readsInCurrentContext();
    int before = reads.ofContext();
    var value = this.valueOf(key, Clause.of("Selection by identity", parameter("key", ParameterType.TEXT)));
    var path = context.relativePath();
    var keys = this.keyValue(field, context.symbol());
    var matched = reads.ofContext() > before ? this.selectByKey(value.stringAt(0), path, keys.asSequence())
        : this.matchingKey(value.stringAt(0), path, keys);
    return new Subexpression<>(matched, origin.afterSelection());
  }

  /**
   * Turn a lookup into a match pattern by testing node identity. Two occurrences can
   * share an identifier, so comparing their text could match the wrong occurrence.
   *
   * @param nodeId the SDK node that the pattern must match
   * @param selected the occurrences reached by the lookup
   * @return a rooted path matching only those occurrences
   */
  private PathExpression selectedNodes(String nodeId, PathExpression selected) {
    var script = this.translation.script();
    var self = this.translation.symbols().getRelativePathOfNode(nodeId, nodeId);
    var common = script.composeIntersectFunction(Expression.from(self, NodeSequencePath.class),
        Expression.from(selected, NodeSequencePath.class), NodeSequencePath.class);
    var nodes = script.composeNodeReferenceWithPredicate(this.absolutePathOfNode(nodeId), script.composeExistsCondition(common));
    return Expression.from(nodes, selected.getClass());
  }

  /**
   * A predicate after a field or a node. Its condition is read in the context of the field or
   * node, as each element the path selects, and keeps the elements for which it holds.
   *
   * @param path the path of the field or the node
   * @param origin the field or the node
   * @param condition the condition of the predicate
   * @return the elements the predicate keeps, with the origin of the field or node
   * @throws TypeMismatchException if the condition is not an indicator
   */
  Subexpression<?> filtered(final PathExpression path, final PathOrigin origin,
      final ExpressionContext condition) {
    var contexts = this.translation.efxContext();
    var enclosing = contexts.empty() ? null : contexts.peek();
    origin.pushElementContext(path);
    this.rewritePredicate(condition, origin);
    final Subexpression<?> test = this.visit(condition);
    final PathExpression selected = PathExpression.class.cast(this.resolved(
        ExpressionConstruct.PREDICATE, List.of(new Subexpression<>(path, origin), test),
        List.of(path, test.value()), position -> condition, TypeMismatchException::cannotConvert)
        .compose(this.translation.script()));
    contexts.pop();
    // A predicate changes focus. Bind an unnamed caller once, outside that predicate,
    // only when the condition actually read a member of its inherited owner.
    var name = this.predicateOwners.remove(this.declarationOf(enclosing));
    if (name != null) {
      var self = this.translation.symbols().getRelativePathOfNode(enclosing.symbol(), enclosing.symbol()).asScalar();
      var bound = ExpressionConstruct.forEach(this.translation.script(), name, self, self.getClass(), ignored -> selected);
      return new Subexpression<>((PathExpression) bound, origin);
    }
    return new Subexpression<>(selected, origin);
  }

  /**
   * Consider a membership test for simplification only while its candidate node is
   * the active context. This is where a relative identifier can be tied to that node.
   *
   * @param condition the original predicate expression
   * @param origin the field or node that the predicate filters
   */
  private void rewritePredicate(ExpressionContext condition, PathOrigin origin) {
    if (this.typeFilterEdits != null && origin instanceof NodeOrigin) {
      var candidate = this.translation.efxContext().peek();
      EntityTypePredicate.rewriteMembership(condition, () -> candidate,
          this.references, this.typeFilterEdits, variable -> this.sameKeyOccurrence(condition, candidate, variable));
    }
  }

  /**
   * A predicate after a value, which is rejected: a value has no elements that the condition could
   * be read from. The condition is translated only so that the error names its type.
   *
   * @param sequence the value
   * @param condition the condition of the predicate
   * @return the error
   */
  TypeMismatchException predicateOnValue(final Subexpression<?> sequence,
      final ExpressionContext condition) {
    final Subexpression<?> test = this.visit(condition);
    return this.unreadable(ExpressionConstruct.PREDICATE, List.of(sequence, test),
        List.of(sequence.expression(), test.value()), 0,
        this.translation.stack().peekParserContext());
  }

  /**
   * An index after a field or a node: the element at a position in the whole sequence the path
   * selects, rather than at that position among the children of each parent, which a predicate on
   * the last step of the path would select: see {@link #wholeSequence}. The position is read once,
   * where the expression stands: see {@link #elementAt}.
   *
   * @param path the path of the field or the node
   * @param origin the field or the node
   * @param position the position the index selects
   * @return the element at that position, with the origin of the field or node
   * @throws TypeMismatchException if the position is not a number
   */
  Subexpression<?> positionInPath(final PathExpression path, final PathOrigin origin,
      final ExpressionContext position) {
    final Reads reads = this.translation.efxContext().readsInCurrentContext();
    final int readsBefore = reads.ofContext();
    final Subexpression<?> index = this.visit(position);
    final Resolution indexing = this.resolved(ExpressionConstruct.INDEX_IN_PATH,
        List.of(new Subexpression<>(path, origin), index),
        List.of(this.wholeSequence(path), index.value()), at -> position,
        TypeMismatchException::cannotConvert);
    return new Subexpression<>(
        PathExpression.class.cast(this.elementAt(ExpressionConstruct.INDEX_IN_PATH, indexing,
            ExpressionConstruct.sequenceClassOf(path), reads.ofContext() > readsBefore)),
        origin);
  }

  /**
   * An index after a value: the value at a position in the sequence of its values. A single value
   * is a sequence of one, and a value that is still a path, as an attribute or a field context
   * variable is, selects from its whole sequence: see {@link #wholeSequence}. The position is read
   * once, where the expression stands: see
   * {@link #elementAt}. Here the target language would read it for each value if it reads the
   * context or the root, by a path or by a lookup in a dictionary, since a value has no element
   * that a path or a lookup could start from.
   *
   * @param sequence the value
   * @param position the position the index selects
   * @return the value at that position
   * @throws TypeMismatchException if the sequence has no value or the position is not a number
   */
  Subexpression<?> positionInValue(final Subexpression<?> sequence,
      final ExpressionContext position) {
    final TypedExpression given = sequence.value();
    final Reads reads = this.translation.efxContext().readsInCurrentContext();
    final int readsBefore = reads.all();
    final Subexpression<?> index = this.visit(position);
    final ParserRuleContext indexed = this.translation.stack().peekParserContext();
    final Resolution indexing = this.resolved(ExpressionConstruct.INDEX_IN_VALUE,
        List.of(sequence, index), List.of(this.wholeSequence(given), index.value()),
        at -> at == 0 ? indexed : position, TypeMismatchException::cannotConvert);
    return this.subexpression(this.elementAt(ExpressionConstruct.INDEX_IN_VALUE, indexing,
        indexing.getArguments().sequenceTypeAt(0), reads.all() > readsBefore));
  }

  /**
   * The element an index selects. The position is read once, where the expression stands. If the
   * target language would read it again for each element, it is bound first, and the element is
   * selected at the bound position, in parentheses, so that a step, a predicate or an operator
   * after it applies to the element: {@code (for $__index in position return sequence[$__index])}.
   *
   * @param index the index
   * @param indexing the resolution of the index, with the sequence and the position
   * @param sequenceType the class of the sequence
   * @param readForEachElement whether the target language would read the position for each element
   * @return the element at that position
   */
  private TypedExpression elementAt(final ExpressionConstruct index, final Resolution indexing,
      final Class<? extends SequenceExpression> sequenceType, final boolean readForEachElement) {
    final ScriptGenerator script = this.translation.script();
    if (!readForEachElement) {
      return indexing.compose(script);
    }
    final IteratorListExpression binding = script.composeIteratorList(
        List.of(script.composeIteratorExpression(
            script.composeVariableDeclaration(INDEX_VARIABLE, NumericExpression.class),
            TypedExpression.from(indexing.getArguments().numericAt(1),
                NumericSequenceExpression.class))));
    final ScalarExpression element = ScalarExpression.class.cast(index
        .resolve(List.of(indexing.getArguments().at(0, TypedExpression.class),
            script.composeVariableReference(INDEX_VARIABLE, NumericExpression.class)))
        .orElseThrow().compose(script));
    return ExpressionConstruct.inParentheses(script,
        script.composeForExpression(binding, element, sequenceType), element.getClass());
  }

  /**
   * A key filter after the name of a dictionary returns the values the key indexes. A dictionary
   * indexes the fields of the whole notice, so a lookup reads the root.
   *
   * @param name the name of the dictionary
   * @param reference the name of the dictionary, as written
   * @param key the key
   * @return the values the dictionary indexes by the key
   * @throws InvalidIdentifierException if no dictionary has the name
   */
  Subexpression<?> lookUp(final String name, final ParserRuleContext reference,
      final ExpressionContext key) {
    final Dictionary dictionary = this.translation.stack().getDictionary(name)
        .orElseThrow(() -> InvalidIdentifierException.undeclaredIdentifier(
            this.translation.stack().peekParserContext(), Dictionary.describe(name)));
    this.translation.efxContext().readsInCurrentContext().countReadOfRoot();
    return new Subexpression<>(
        this.resolved(ExpressionConstruct.lookup(reference.getText(), dictionary),
            List.of(this.visit(key)), position -> key).compose(this.translation.script()),
        new DictionaryOrigin(this, reference, dictionary.name));
  }

  /**
   * @param fieldId a field
   * @return the path of the field from the current context, whose read is counted
   */
  private PathExpression relativePathOfField(final String fieldId) {
    this.countReadOfCurrentContext();
    var scope = this.translation.efxContext().symbol();
    return this.translation.symbols().getRelativePathOfField(fieldId, scope);
  }

  /**
   * @param nodeId a node
   * @return the path of the node from the root, whose read is counted
   */
  private PathExpression absolutePathOfNode(final String nodeId) {
    this.translation.efxContext().readsInCurrentContext().countReadOfRoot();
    return this.translation.symbols().getRelativePathOfNode(nodeId, NO_CONTEXT);
  }

  /**
   * Counts a read of the current context: a reference is resolved from it. Where no context is
   * declared, the reference is resolved from the root, and its read is a read of the root.
   *
   */
  private void countReadOfCurrentContext() {
    final Reads reads = this.translation.efxContext().readsInCurrentContext();
    if (this.translation.efxContext().symbol() == NO_CONTEXT) {
      reads.countReadOfRoot();
      return;
    }
    reads.countReadOfContext();
  }

  /**
   * Gives the sequence an index selects from. A path is put in parentheses, so that the index
   * selects from the whole sequence it selects, rather than among the children of each parent,
   * which a predicate on its last step would select from. The path keeps its type, which a type
   * error names: {@code BT-00-Text[at TRUE]} names {@code 'text'}. It takes the toolkit's own class
   * for that type, as the element the index selects does: see
   * {@link ExpressionConstruct#pathClassOf}.
   *
   * @param sequence the field, the node or the value the index is written after
   * @return the path in parentheses, or the value as it is
   */
  private TypedExpression wholeSequence(final TypedExpression sequence) {
    return sequence instanceof PathExpression
        ? ExpressionConstruct.inParentheses(this.translation.script(), sequence,
            ExpressionConstruct.pathClassOf((PathExpression) sequence))
        : sequence;
  }

  // #endregion Qualifiers ------------------------------------------------------

  // #region Operators --------------------------------------------------------

  @Override
  public Subexpression<?> visitMultiplicativeExpression(final MultiplicativeExpressionContext ctx) {
    return this.operation(ctx, this.operatorNamed(ctx.operator));
  }

  /** In older EFX, field/@name read an attribute. It can also be valid division
   * by an attribute of the current context, so suggest the new syntax only on a mismatch. */
  private Diagnosis suggestAttributeAccess(MultiplicativeExpressionContext operation,
      Subexpression<?> left, Diagnosis diagnosis) {
    if (operation.operator.getType() != EfxLexer.Slash
        || !(operation.expression(1) instanceof ReferenceExpressionContext right)
        || right.reference().attributeReference() == null || right.start.getType() != EfxLexer.AtPrefix) {
      return diagnosis;
    }
    var subject = operation.expression(0);
    var base = subject;
    while (base instanceof QualifiedExpressionContext qualified) {
      base = qualified.expression();
    }
    if (!(base instanceof ReferenceExpressionContext) || !(left.origin() instanceof PathOrigin)
        || left.origin() instanceof FieldOrigin field && this.translation.symbols().isAttributeField(field.fieldId())) {
      return diagnosis;
    }
    // Preserve spaces in qualifiers such as [at 1].
    String reference = subject.start.getInputStream().getText(
        Interval.of(subject.start.getStartIndex(), subject.stop.getStopIndex()));
    return diagnosis.withSuggestion("To read the attribute, write '" + reference + right.getText() + "'.");
  }

  @Override
  public Subexpression<?> visitAdditiveExpression(final AdditiveExpressionContext ctx) {
    return this.operation(ctx, this.operatorNamed(ctx.operator));
  }

  @Override
  public Subexpression<?> visitComparisonExpression(final ComparisonExpressionContext ctx) {
    return this.operation(ctx, this.operatorNamed(ctx.operator));
  }

  @Override
  public Subexpression<?> visitMembershipCondition(final MembershipConditionContext ctx) {
    return this.operation(ctx,
        ctx.modifier == null ? ConditionOperators.IN : ConditionOperators.NOT_IN);
  }

  @Override
  public Subexpression<?> visitUniqueValueCondition(final UniqueValueConditionContext ctx) {
    return this.operation(ctx, ctx.modifier == null ? ConditionOperators.IS_UNIQUE_IN
        : ConditionOperators.IS_NOT_UNIQUE_IN);
  }

  @Override
  public Subexpression<?> visitEmptinessCondition(final EmptinessConditionContext ctx) {
    return this.condition(ctx,
        ctx.modifier == null ? ConditionOperators.IS_EMPTY : ConditionOperators.IS_NOT_EMPTY);
  }

  @Override
  public Subexpression<?> visitDuplicatesCondition(final DuplicatesConditionContext ctx) {
    return this.condition(ctx, ctx.modifier == null ? ConditionOperators.HAS_DUPLICATES
        : ConditionOperators.HAS_NO_DUPLICATES);
  }

  @Override
  public Subexpression<?> visitLikePatternCondition(final LikePatternConditionContext ctx) {
    final String pattern = ctx.pattern.getText();
    return this.condition(ctx,
        ctx.modifier == null ? PatternMatch.like(pattern) : PatternMatch.notLike(pattern));
  }

  /**
   * {@code is present} takes its operand as a path.
   */
  @Override
  public Subexpression<?> visitPresenceCondition(final PresenceConditionContext ctx) {
    final BuiltIn operator =
        ctx.modifier == null ? ConditionOperators.IS_PRESENT : ConditionOperators.IS_NOT_PRESENT;
    return this.pathCall(ctx, operator, operator.getSpelling(), this.subexpressionsOf(ctx));
  }

  @Override
  public Subexpression<?> visitLogicalAndCondition(final LogicalAndConditionContext ctx) {
    return this.operation(ctx, LogicalOperators.AND);
  }

  @Override
  public Subexpression<?> visitLogicalOrCondition(final LogicalOrConditionContext ctx) {
    return this.operation(ctx, LogicalOperators.OR);
  }

  /**
   * Finds the operator written as a token.
   *
   * @param operator the token of a comparison or arithmetic operator
   * @return the operator of the catalogue that has the token's symbol as its name
   */
  public BuiltIn operatorNamed(final Token operator) {
    return BuiltIns.INSTANCE.find(operator.getText()).orElseThrow(
        () -> TranslatorConfigurationException.unhandledOperator(operator.getText(),
            "operatorNamed"));
  }

  // #endregion Operators -----------------------------------------------------

  // #region Composites -------------------------------------------------------

  /** Parentheses in a calculation group the value of the inner expression. */
  @Override
  public Subexpression<?> visitParenthesizedExpression(final ParenthesizedExpressionContext ctx) {
    final Subexpression<?> inner = this.visit(ctx.expression());
    return new Subexpression<>(
        this.resolved(ExpressionConstruct.PARENTHESES, List.of(inner), position -> ctx)
            .compose(this.translation.script()),
        inner.origin().asValue());
  }

  /**
   * A conditional: the condition is a boolean, and the two branches have one primitive. Two single
   * values give a single value; a sequence on either side gives a sequence, the other branch
   * promoted to a sequence of one by the overload that takes them.
   */
  @Override
  public Subexpression<?> visitConditionalExpression(final ConditionalExpressionContext ctx) {
    return this.subexpression(this.resolved(ExpressionConstruct.CONDITIONAL,
        this.subexpressionsOf(ctx), position -> position == 1 ? ctx : ctx.expression(position))
        .compose(this.translation.script()));
  }

  /**
   * A list: its items are single values of the primitive of the first. The first item is reported
   * at the list when it gives {@code T} no primitive, and where it stands when it gives one but is
   * not a single value, as any other item is.
   */
  @Override
  public Subexpression<?> visitListExpression(final ListExpressionContext ctx) {
    final List<ExpressionContext> items = ctx.expression();
    final List<Subexpression<?>> parts = this.subexpressionsOf(ctx);
    final boolean bindsT = ParameterType.T.boundBy(parts.get(0).value()).isPresent();
    return this.subexpression(this.resolved(ExpressionConstruct.LIST, parts,
        position -> position == 0 && !bindsT ? ctx : items.get(position))
        .compose(this.translation.script()));
  }

  /**
   * {@code every} or {@code some}: the condition is read for each iteration, in the scope of the
   * variables of the iterators.
   */
  @Override
  public Subexpression<?> visitQuantifiedExpression(final QuantifiedExpressionContext ctx) {
    this.translation.stack().pushStackFrame();
    final IteratorListExpression iterators = this.iteratorsOf(ctx.iteratorList());
    final ExpressionConstruct quantifier = ctx.Every() != null
        ? ExpressionConstruct.every(ctx.Every().getText(), iterators)
        : ExpressionConstruct.some(ctx.Some().getText(), iterators);
    final TypedExpression quantified = this.resolved(quantifier,
        List.of(this.visit(ctx.expression())), position -> ctx.expression())
        .compose(this.translation.script());
    this.translation.stack().popStackFrame();
    return this.subexpression(quantified);
  }

  /**
   * An iteration: the body is read for each iteration, in the scope of the variables of the
   * iterators. It gives a sequence for each iteration, a single value being a sequence of one, and
   * the iteration gives their concatenation; with {@code distinct}, the distinct values of it, as
   * the built-in {@code distinct-values} gives them.
   */
  @Override
  public Subexpression<?> visitIterationExpression(final IterationExpressionContext ctx) {
    this.translation.stack().pushStackFrame();
    final IteratorListExpression iterators = this.iteratorsOf(ctx.iteratorList());
    final Subexpression<?> iteration = this.subexpression(
        this.resolved(ExpressionConstruct.iteration(iterators),
            List.of(this.visit(ctx.expression())), position -> ctx.expression())
            .compose(this.translation.script()));
    this.translation.stack().popStackFrame();
    return ctx.Distinct() == null ? iteration
        : this.builtIn(ctx, SequenceFunctions.DISTINCT_VALUES,
            SequenceFunctions.DISTINCT_VALUES.getSpelling(), List.of(iteration), ReadAs.VALUES);
  }

  /**
   * Declares the variables of the iterators in the current stack frame, each before the source of
   * the next is translated. Each iterator is kept on the call stack while it is declared, which
   * names it in the errors its declaration gives.
   */
  private IteratorListExpression iteratorsOf(final IteratorListContext ctx) {
    final List<IteratorExpression> iterators = new ArrayList<>(ctx.iteratorExpression().size());
    for (final IteratorExpressionContext iterator : ctx.iteratorExpression()) {
      iterators.add(this.translate(iterator, () -> iterator.accept(this.iteratorDeclarations)));
    }
    return this.translation.script().composeIteratorList(iterators);
  }

  /**
   * Translates an iterator and declares its variable.
   */
  private final class IteratorDeclarations extends EfxBaseVisitor<IteratorExpression> {

    /**
     * An iterator over values: they are of the primitive declared for the variable.
     */
    @Override
    public IteratorExpression visitValueIterator(final ValueIteratorContext ctx) {
      final Class<? extends EfxDataType.Primitive> primitive = primitiveOf(ctx.primitiveType());
      final String name = ctx.variableName.getText();
      return this.iterator(name, ScalarExpression.fromEfxDataType.get(primitive),
          EfxExpressionVisitor.this.valueOf(ctx.expression(),
              Clause.of("Iterator '" + ctx.primitiveType().getText() + ":$" + name + "'",
                  parameter("sequence",
                      ParameterType.of(SequenceExpression.fromEfxDataType.get(primitive)))))
              .sequenceAt(0));
    }

    private <T extends ScalarExpression> IteratorExpression iterator(final String name,
        final Class<T> variableType, final SequenceExpression source) {
      final ScriptGenerator script = EfxExpressionVisitor.this.translation.script();
      final Variable variable = new Variable(name,
          script.composeVariableDeclaration(name, variableType), source,
          script.composeVariableReference(name, variableType));
      EfxExpressionVisitor.this.translation.stack().declareIdentifier(variable);
      return script.composeIteratorExpression(variable.declarationExpression, source);
    }

    /**
     * An iterator over the elements of a field or a node: its variable names the element as a
     * context.
     */
    @Override
    public IteratorExpression visitContextIterator(final ContextIteratorContext ctx) {
      final ScriptGenerator script = EfxExpressionVisitor.this.translation.script();
      final Context context = EfxExpressionVisitor.this
          .contextOf(ctx.qualifiedReference());
      final PathExpression path = context.relativePath();
      final String name = ctx.variableName.getText();
      final Class<? extends TypedExpression> variableType = path.asScalar().getClass();
      final Variable variable = new Variable(name,
          script.composeVariableDeclaration(name, variableType), Expression.empty(variableType),
          script.composeVariableReference(name, variableType));
      EfxExpressionVisitor.this.declareContextVariable(variable, context);
      return script.composeIteratorExpression(variable.declarationExpression, path.asSequence());
    }
  }

  // #endregion Composites ----------------------------------------------------

  // #region Field properties -------------------------------------------------

  @Override
  public Subexpression<?> visitStaticFieldPropertyExpression(final StaticFieldPropertyExpressionContext ctx) {
    var id = this.mentionedFieldId(ctx.mention());
    if (ctx.staticFieldProperty().IsWithholdable() != null) {
      return this.subexpression(this.translation.script().getBooleanEquivalent(this.isWithholdable(id)));
    }
    this.requireWithholdable(ctx, id);
    return this.subexpression(this.composePrivacyCode(id));
  }

  @Override
  public Subexpression<?> visitInstanceFieldPropertyExpression(final InstanceFieldPropertyExpressionContext ctx) {
    var operand = ctx.qualifiedReference();
    var property = ctx.instanceFieldProperty();
    var spelling = Spelling.operator(property.getText());
    return switch (property.name.getType()) {
      case EfxLexer.RawValue -> this.rawValueOf(this.visit(operand), ctx);
      case EfxLexer.DateTimeProperty -> this.visit(operand).readFromField(ctx, spelling,
          (field, origin) -> this.dateTimeOf(field, origin, ctx));
      case EfxLexer.PreferredLanguage -> this.preferredLanguage(ctx, operand, TemplateFunctions.PREFERRED_LANGUAGE, spelling);
      case EfxLexer.PreferredLanguageText -> this.preferredLanguageText(ctx, operand, spelling);
      case EfxLexer.WasWithheld -> this.subexpression(this.readPrivacy(operand, spelling, this::composeWasWithheldCondition));
      case EfxLexer.IsWithheld -> this.subexpression(this.readPrivacy(operand, spelling, this::composeIsWithheldCondition));
      case EfxLexer.IsDisclosed -> this.subexpression(this.readPrivacy(operand, spelling, this::composeIsDisclosedCondition));
      case EfxLexer.IsMasked -> this.subexpression(this.readPrivacy(operand, spelling, this::composeIsMaskedCondition));
      default -> throw TranslatorConfigurationException.unhandledOperator(property.getText(), "field property");
    };
  }

  /**
   * Gives the privacy of a field that can be withheld where the template displays the occurrences of
   * the field that a path selects, such as {@code BT-1[BT-2 == $x]}: for a field with a withholding
   * condition, the field was withheld only if one of these occurrences satisfies the condition.
   *
   * @param fieldId a field that can be withheld
   * @param displayed the path to the occurrences displayed, or {@code null} for the field read from the
   *        current context
   * @return what each privacy property of the field gives there
   */
  FieldPrivacy privacyOf(final String fieldId, final PathExpression displayed) {
    return new FieldPrivacy(this.composeWasWithheldCondition(fieldId, displayed),
        this.composeIsWithheldCondition(fieldId, displayed),
        this.composeIsMaskedCondition(fieldId, displayed),
        this.composeIsDisclosedCondition(fieldId, displayed), this.composePrivacyCode(fieldId),
        this.composePublicationDate(fieldId), this.composeJustificationCode(fieldId),
        this.composeJustificationDescription(fieldId));
  }

  /**
   * Rejects a field that cannot be withheld where only such a field has what is asked of it: its
   * privacy code, or a field linked to its privacy settings.
   *
   * @param reference where the error is reported
   * @param fieldId the field
   * @throws InvalidUsageException if the field cannot be withheld
   */
  private void requireWithholdable(final ParserRuleContext reference, final String fieldId) {
    if (!this.isWithholdable(fieldId)) {
      throw InvalidUsageException.fieldNotWithholdable(reference, fieldId);
    }
  }

  /**
   * @param fieldId a field
   * @return whether the field can be withheld from publication: whether it has a privacy code
   */
  boolean isWithholdable(final String fieldId) {
    final String privacyCode = this.translation.symbols().getPrivacyCodeOfField(fieldId);
    return privacyCode != null && !privacyCode.isEmpty();
  }

  /**
   * A field was withheld if the notice gives its privacy code and, for a field with a withholding
   * condition, if one of the occurrences displayed satisfies the condition: {@code :wasWithheld}.
   *
   * @param displayed the path to the occurrences displayed, or {@code null} for the field read from
   *        the current context
   */
  private BooleanExpression composeWasWithheldCondition(final String fieldId,
      final PathExpression displayed) {
    final String privacyCodeFieldId =
        this.translation.symbols().getPrivacySettingOfField(fieldId,
            PrivacySetting.PRIVACY_CODE_FIELD);
    if (privacyCodeFieldId == null) {
      throw SdkInconsistencyException.missingPrivacyCodeField(fieldId);
    }
    final BooleanExpression listed = this.translation.script().composeComparisonOperation(
        Expression.from(this.translation.script().composeFieldValueReference(
            this.relativePathOfField(privacyCodeFieldId)), StringExpression.class),
        "==", this.composePrivacyCode(fieldId));
    if (this.translation.symbols().getWithholdingConditionOfField(fieldId) == null) {
      return listed;
    }
    return this.translation.script().composeLogicalAnd(listed,
        this.translation.script().composeExistsCondition(
            this.withholdableOccurrencesOf(fieldId, displayed)));
  }

  /**
   * The occurrences of a field that its privacy concerns where it is displayed: the occurrences
   * displayed, and, for a field with a withholding condition, of those, the ones that satisfy it.
   *
   * @param fieldId a field that can be withheld
   * @param displayed the path to the occurrences displayed, or {@code null} for the field read from
   *        the current context
   * @return the path to these occurrences
   */
  private PathExpression withholdableOccurrencesOf(final String fieldId,
      final PathExpression displayed) {
    final PathExpression occurrences =
        displayed != null ? displayed : this.relativePathOfField(fieldId);
    if (this.translation.symbols().getWithholdingConditionOfField(fieldId) == null) {
      return occurrences;
    }
    return this.translation.script().composeFieldReferenceWithPredicate(occurrences,
        this.translateWithholdingCondition(fieldId));
  }

  /**
   * Translates the withholding condition of a field that has one. The SDK writes it for one occurrence
   * of the field, as {@code WITH BT-1 COMPUTE condition}, which uses no variable, function or
   * parameter: it cannot see those of the template it is needed in. The
   * translator parses it, and a visitor of its own translates it, in a translation of its own, in the
   * context of the field, as the expression of a {@code WITH} line is: the condition is SDK data, so
   * nothing of the template being translated reaches it. Each condition is translated once, and
   * then reused.
   *
   * @param fieldId a field that has a withholding condition
   * @return the condition, relative to an occurrence of the field
   * @throws SdkInconsistencyException if the condition cannot be parsed or translated, is not
   *         written for the field, uses a parameter, a variable, a function or a privacy property
   *         that needs a withholding condition, or does not give an indicator
   */
  private BooleanExpression translateWithholdingCondition(final String fieldId) {
    final BooleanExpression known = this.withholdingConditions.get(fieldId);
    if (known != null) {
      return known;
    }
    final String text = this.translation.symbols().getWithholdingConditionOfField(fieldId);
    final BooleanExpression condition;
    try {
      final SingleExpressionContext tree = this.translation.parse(text);
      var base = tree.context.reference().baseReference();
      var reference = base == null ? null : base.referenceInFieldNotation();
      if (reference == null || reference.id == null || tree.context.start != tree.context.stop
          || !DataElement.field(fieldId).equals(this.references.identifier(reference.id))
          || tree.parameterList() != null || tree.expression() == null) {
        throw SdkInconsistencyException.invalidWithholdingCondition(fieldId, text,
            "it is not written as WITH " + fieldId + " COMPUTE followed by the condition");
      }
      if (usesIdentifiers(tree)) {
        throw SdkInconsistencyException.invalidWithholdingCondition(fieldId, text,
            "it uses a variable or a function, which a withholding condition cannot use");
      }
      final Optional<String> property = privacyPropertyIn(tree);
      if (property.isPresent()) {
        throw SdkInconsistencyException.invalidWithholdingCondition(fieldId, text,
            "it uses a privacy property ('" + property.get()
                + "'), which a withholding condition cannot use");
      }
      final EfxExpressionVisitor sdkExpressions = new EfxExpressionVisitor(this.translation.next());
      sdkExpressions.translation.efxContext().pushFieldContext(fieldId);
      condition = sdkExpressions.valueOf(tree.expression(), WITHHOLDING_CONDITION).booleanAt(0);
    } catch (final ParseCancellationException | IllegalArgumentException e) {
      throw SdkInconsistencyException.invalidWithholdingCondition(fieldId, text, e.getMessage());
    }
    this.withholdingConditions.put(fieldId, condition);
    return condition;
  }

  /**
   * @param tree a single expression
   * @return whether it names a variable or a function, which a withholding condition of the SDK
   *         cannot see: those of the template it is needed in
   */
  private static boolean usesIdentifiers(final ParseTree tree) {
    return Stream.of(EfxLexer.VariablePrefix, EfxLexer.FunctionPrefix)
        .anyMatch(type -> !Trees.findAllTokenNodes(tree, type).isEmpty());
  }

  /**
   * Finds a privacy property that needs the withholding condition of its field:
   * {@code :wasWithheld}, {@code :isWithheld}, {@code :isMasked} or {@code :isDisclosed}. A
   * withholding condition cannot use them, because they are translated with withholding conditions.
   *
   * @param tree a single expression
   * @return the first such property in it, as it is written after the field, such as
   *         {@code :wasWithheld}
   */
  private static Optional<String> privacyPropertyIn(final ParseTree tree) {
    return Trees.getDescendants(tree).stream()
        .filter(node -> node instanceof InstanceFieldPropertyContext property
            && (property.WasWithheld() != null || property.IsWithheld() != null
                || property.IsMasked() != null || property.IsDisclosed() != null))
        .map(ParseTree::getText)
        .findFirst();
  }

  /**
   * A field is withheld if it was withheld and is still withheld: {@code :isWithheld}.
   */
  private BooleanExpression composeIsWithheldCondition(final String fieldId,
      final PathExpression displayed) {
    return this.translation.script().composeLogicalAnd(
        this.composeWasWithheldCondition(fieldId, displayed),
        this.composeStillWithheldCondition(fieldId));
  }

  /**
   * A field is disclosed if it was withheld, is no longer withheld, and is not masked:
   * {@code :isDisclosed}.
   */
  private BooleanExpression composeIsDisclosedCondition(final String fieldId,
      final PathExpression displayed) {
    return this.translation.script().composeLogicalAnd(
        this.translation.script().composeLogicalAnd(
            this.composeWasWithheldCondition(fieldId, displayed),
            this.translation.script().composeLogicalNot(
                this.composeStillWithheldCondition(fieldId))),
        this.translation.script().composeLogicalNot(this.composeValueIsPrivacyMaskCondition(fieldId, displayed)));
  }

  /**
   * A field is masked if it was withheld and its value is the privacy mask: {@code :isMasked}.
   */
  private BooleanExpression composeIsMaskedCondition(final String fieldId,
      final PathExpression displayed) {
    return this.translation.script().composeLogicalAnd(
        this.composeWasWithheldCondition(fieldId, displayed),
        this.composeValueIsPrivacyMaskCondition(fieldId, displayed));
  }

  /**
   * The privacy code of a field: {@code :privacyCode}.
   */
  private StringExpression composePrivacyCode(final String fieldId) {
    return this.translation.script().getStringLiteralFromUnquotedString(
        this.translation.symbols().getPrivacyCodeOfField(fieldId));
  }

  /**
   * The date from which a field can be published: {@code :publicationDate}.
   */
  private PathExpression composePublicationDate(final String fieldId) {
    final String publicationDateFieldId =
        this.translation.symbols().getPrivacySettingOfField(fieldId,
            PrivacySetting.PUBLICATION_DATE_FIELD);
    if (publicationDateFieldId == null) {
      throw SdkInconsistencyException.missingPublicationDateField(fieldId);
    }
    return this.fieldValueOf(publicationDateFieldId,
        this.relativePathOfField(publicationDateFieldId));
  }

  /**
   * The code of the reason why a field is withheld: {@code :justificationCode}.
   */
  private PathExpression composeJustificationCode(final String fieldId) {
    final String justificationCodeFieldId =
        this.translation.symbols().getPrivacySettingOfField(fieldId,
            PrivacySetting.JUSTIFICATION_CODE_FIELD);
    if (justificationCodeFieldId == null) {
      throw SdkInconsistencyException.missingJustificationCodeField(fieldId);
    }
    return this.fieldValueOf(justificationCodeFieldId,
        this.relativePathOfField(justificationCodeFieldId));
  }

  /**
   * The description of the reason why a field is withheld: {@code :justificationDescription}.
   */
  private PathExpression composeJustificationDescription(final String fieldId) {
    final String justificationDescriptionFieldId =
        this.translation.symbols().getPrivacySettingOfField(fieldId,
            PrivacySetting.JUSTIFICATION_DESCRIPTION_FIELD);
    if (justificationDescriptionFieldId == null) {
      throw SdkInconsistencyException.missingJustificationDescriptionField(fieldId);
    }
    return this.fieldValueOf(justificationDescriptionFieldId,
        this.relativePathOfField(justificationDescriptionFieldId));
  }

  private BooleanExpression composeStillWithheldCondition(final String fieldId) {
    final String publicationDateFieldId =
        this.translation.symbols().getPrivacySettingOfField(fieldId,
            PrivacySetting.PUBLICATION_DATE_FIELD);
    if (publicationDateFieldId == null) {
      throw SdkInconsistencyException.missingPublicationDateField(fieldId);
    }
    final PathExpression publicationDate = this.relativePathOfField(publicationDateFieldId);
    return this.translation.script().composeParenthesizedExpression(
        this.translation.script().composeLogicalOr(
            this.translation.script().composeLogicalNot(
                this.translation.script().composeExistsCondition(publicationDate)),
            this.translation.script().composeComparisonOperation(
                Expression.from(this.translation.script()
                    .composeFieldValueReference(publicationDate), DateExpression.class),
                ">", this.translation.script().getCurrentDate())),
        BooleanExpression.class);
  }

  /**
   * The value of an occurrence of the field that its privacy concerns is the privacy mask of its
   * type.
   *
   * @param displayed the path to the occurrences displayed, or {@code null} for the field read from
   *        the current context
   */
  private BooleanExpression composeValueIsPrivacyMaskCondition(final String fieldId,
      final PathExpression displayed) {
    final PathExpression fieldValue = this.translation.script().composeFieldValueReference(
        this.withholdableOccurrencesOf(fieldId, displayed));
    return this.translation.script().composeComparisonOperation(
        TypedExpression.from(fieldValue, ScalarExpression.class), "==",
        this.literalOf(this.translation.symbols().getPrivacyMask(fieldId),
            fieldValue.getDataType()));
  }

  private ScalarExpression literalOf(final String value,
      final Class<? extends EfxDataType> type) {
    if (EfxDataType.Number.class.isAssignableFrom(type)) {
      return this.translation.script().getNumericLiteralEquivalent(value);
    }
    if (EfxDataType.Date.class.isAssignableFrom(type)) {
      return this.translation.script().getDateLiteralEquivalent(value);
    }
    if (EfxDataType.Time.class.isAssignableFrom(type)) {
      return this.translation.script().getTimeLiteralEquivalent(value);
    }
    if (EfxDataType.Duration.class.isAssignableFrom(type)) {
      return this.translation.script().getDurationLiteralEquivalent(value);
    }
    if (EfxDataType.Boolean.class.isAssignableFrom(type)) {
      return this.translation.script().getBooleanEquivalent(Boolean.parseBoolean(value));
    }
    return this.translation.script().getStringLiteralFromUnquotedString(value);
  }

  // #endregion Field properties ----------------------------------------------

  // #region Declared function invocations -----------------------------------

  @Override
  public Subexpression<?> visitDeclaredFunctionInvocationExpression(
      final DeclaredFunctionInvocationExpressionContext ctx) {
    return this.visit(ctx.declaredFunctionInvocation());
  }

  /**
   * An invocation of a declared function, typed by the declaration: a value of the type it
   * declares.
   */
  @Override
  public Subexpression<?> visitDeclaredFunctionInvocation(final DeclaredFunctionInvocationContext ctx) {
    final Function function = this.translation.stack().getFunction(ctx.functionName.getText());
    return new Subexpression<>(
        this.invocationOf(ctx, function).compose(this.translation.script()),
        new IdentifierOrigin<>(this, ctx, function.describe()));
  }

  /**
   * Resolves an invocation of a declared function: its arguments against the parameters it
   * declares, as the arguments of a call of a built-in are resolved against its overloads.
   *
   * @param invocation the invocation
   * @param function the function invoked
   * @return the resolution, which composes the invocation
   * @throws InvalidArgumentException if the number of arguments or the type of one does not match
   * @throws TypeMismatchException if an argument is a context variable that holds a node
   */
  public Resolution invocationOf(final DeclaredFunctionInvocationContext invocation,
      final Function function) {
    final List<Subexpression<?>> subexpressions = this.argumentsOf(invocation.argumentList());
    final List<TypedExpression> arguments =
        subexpressions.stream().map(Subexpression::value).collect(Collectors.toList());
    return function.resolve(arguments).orElseThrow(
        () -> this.invocationError(invocation, function, subexpressions, arguments));
  }

  /**
   * Translates the arguments of an invocation of a declared template, checked against the
   * parameters it declares. The check pairs them with the template's parameters as parameters of
   * any kind; they are paired again here with the declared parameters themselves, which the
   * template model reads, rather than cast.
   *
   * @param invocation the invocation
   * @param template the template invoked
   * @param list the arguments, or {@code null} if there are none
   * @return the arguments, each converted to the class of its parameter
   * @throws InvalidArgumentException if the number of arguments or the type of one does not match
   * @throws TypeMismatchException if an argument is a context variable that holds a node
   */
  public Arguments<ParsedParameter> argumentsOf(final ParserRuleContext invocation,
      final Invocable template, final ArgumentListContext list) {
    final List<Subexpression<?>> subexpressions = this.argumentsOf(list);
    final List<TypedExpression> arguments =
        subexpressions.stream().map(Subexpression::value).collect(Collectors.toList());
    return new Arguments<>(template.parameters, template.match(arguments)
        .orElseThrow(() -> this.invocationError(invocation, template, subexpressions, arguments))
        .getArgumentValues());
  }

  /**
   * @param list the arguments of an invocation, or {@code null} if there are none
   * @return the arguments, translated in order
   */
  private List<Subexpression<?>> argumentsOf(final ArgumentListContext list) {
    return list == null ? List.of() : this.subexpressionsOf(list);
  }

  /**
   * Gives the error of an invocation of a declared function or template whose arguments the
   * declared parameters do not take. The parameters reject an argument that does not fit them, a
   * node included.
   *
   * An argument that does not fit is reported as such, even a sequence where a single value is
   * required. Only a context variable that holds a node is reported by itself, as it is wherever a
   * value is read from it.
   *
   * @param call the invocation
   * @param declaration the function or template invoked
   * @param subexpressions the arguments as written, in order
   * @param arguments their values, in the same order
   * @return the error: the number of arguments, a context variable that holds a node, or the type
   *         of an argument
   */
  private EfxCompilationException invocationError(final ParserRuleContext call,
      final Invocable declaration, final List<Subexpression<?>> subexpressions,
      final List<TypedExpression> arguments) {
    if (!declaration.takes(arguments.size())) {
      return InvalidArgumentException.argumentNumberMismatch(call, declaration,
          arguments.size());
    }
    final Mismatch mismatch = declaration.mismatchOf(arguments);
    final Diagnosis diagnosis = mismatch.diagnose();
    final Optional<TypeMismatchException> noValue = subexpressions
        .get(mismatch.getRejection().getPosition()).errorOf(Rejection.Kind.PATH, diagnosis);
    if (noValue.isPresent()) {
      return noValue.get();
    }
    return TypeMismatchException.cannotConvert(call, diagnosis);
  }

  // #endregion Declared function invocations --------------------------------

  // #region Built-in functions -----------------------------------------------

  @Override
  public Subexpression<?> visitBuiltInFunctionInvocationExpression(
      final BuiltInFunctionInvocationExpressionContext ctx) {
    return this.visit(ctx.builtInFunctionInvocation());
  }

  @Override
  public Subexpression<?> visitBuiltInFunctionInvocation(final BuiltInFunctionInvocationContext ctx) {
    return this.visitOnlyChild(ctx);
  }

  // Boolean functions

  @Override
  public Subexpression<?> visitNotFunction(final NotFunctionContext ctx) {
    return this.call(ctx, LogicalOperators.NOT);
  }

  @Override
  public Subexpression<?> visitContainsFunction(final ContainsFunctionContext ctx) {
    return this.call(ctx, StringFunctions.CONTAINS);
  }

  @Override
  public Subexpression<?> visitStartsWithFunction(final StartsWithFunctionContext ctx) {
    return this.call(ctx, StringFunctions.STARTS_WITH);
  }

  @Override
  public Subexpression<?> visitEndsWithFunction(final EndsWithFunctionContext ctx) {
    return this.call(ctx, StringFunctions.ENDS_WITH);
  }

  @Override
  public Subexpression<?> visitSequenceEqualFunction(final SequenceEqualFunctionContext ctx) {
    return this.call(ctx, SequenceFunctions.SEQUENCE_EQUAL);
  }

  @Override
  public Subexpression<?> visitIndicatorConversionFunction(
      final IndicatorConversionFunctionContext ctx) {
    return this.call(ctx, ConversionFunctions.TO_INDICATOR);
  }

  @Override
  public Subexpression<?> visitEmptyFunction(final EmptyFunctionContext ctx) {
    return this.call(ctx, StringFunctions.EMPTY);
  }

  // Numeric functions

  @Override
  public Subexpression<?> visitCountFunction(final CountFunctionContext ctx) {
    return this.call(ctx, NumericFunctions.COUNT);
  }

  @Override
  public Subexpression<?> visitCountDuplicatesFunction(final CountDuplicatesFunctionContext ctx) {
    return this.call(ctx, SequenceFunctions.COUNT_DUPLICATES);
  }

  @Override
  public Subexpression<?> visitNumberConversionFunction(final NumberConversionFunctionContext ctx) {
    return this.call(ctx, ConversionFunctions.TO_NUMBER);
  }

  @Override
  public Subexpression<?> visitSumFunction(final SumFunctionContext ctx) {
    return this.call(ctx, NumericFunctions.SUM);
  }

  @Override
  public Subexpression<?> visitMinFunction(final MinFunctionContext ctx) {
    return this.call(ctx, NumericFunctions.MIN);
  }

  @Override
  public Subexpression<?> visitMaxFunction(final MaxFunctionContext ctx) {
    return this.call(ctx, NumericFunctions.MAX);
  }

  @Override
  public Subexpression<?> visitAverageFunction(final AverageFunctionContext ctx) {
    return this.call(ctx, NumericFunctions.AVERAGE);
  }

  @Override
  public Subexpression<?> visitStringLengthFunction(final StringLengthFunctionContext ctx) {
    return this.call(ctx, StringFunctions.STRING_LENGTH);
  }

  @Override
  public Subexpression<?> visitIndexOfFunction(final IndexOfFunctionContext ctx) {
    return this.call(ctx, SequenceFunctions.INDEX_OF);
  }

  @Override
  public Subexpression<?> visitIndexOfSubstringFunction(final IndexOfSubstringFunctionContext ctx) {
    return this.call(ctx, StringFunctions.INDEX_OF_SUBSTRING);
  }

  @Override
  public Subexpression<?> visitAbsoluteFunction(final AbsoluteFunctionContext ctx) {
    return this.call(ctx, NumericFunctions.ABSOLUTE);
  }

  @Override
  public Subexpression<?> visitRoundFunction(final RoundFunctionContext ctx) {
    return this.call(ctx, NumericFunctions.ROUND);
  }

  @Override
  public Subexpression<?> visitRoundDownFunction(final RoundDownFunctionContext ctx) {
    return this.call(ctx, NumericFunctions.ROUND_DOWN);
  }

  @Override
  public Subexpression<?> visitRoundUpFunction(final RoundUpFunctionContext ctx) {
    return this.call(ctx, NumericFunctions.ROUND_UP);
  }

  @Override
  public Subexpression<?> visitYearFunction(final YearFunctionContext ctx) {
    return this.call(ctx, TemporalFunctions.YEAR);
  }

  @Override
  public Subexpression<?> visitMonthFunction(final MonthFunctionContext ctx) {
    return this.call(ctx, TemporalFunctions.MONTH);
  }

  @Override
  public Subexpression<?> visitDayFunction(final DayFunctionContext ctx) {
    return this.call(ctx, TemporalFunctions.DAY);
  }

  @Override
  public Subexpression<?> visitHoursFunction(final HoursFunctionContext ctx) {
    return this.call(ctx, TemporalFunctions.HOURS);
  }

  @Override
  public Subexpression<?> visitMinutesFunction(final MinutesFunctionContext ctx) {
    return this.call(ctx, TemporalFunctions.MINUTES);
  }

  @Override
  public Subexpression<?> visitSecondsFunction(final SecondsFunctionContext ctx) {
    return this.call(ctx, TemporalFunctions.SECONDS);
  }

  @Override
  public Subexpression<?> visitYearsFunction(final YearsFunctionContext ctx) {
    return this.call(ctx, TemporalFunctions.YEARS);
  }

  @Override
  public Subexpression<?> visitMonthsFunction(final MonthsFunctionContext ctx) {
    return this.call(ctx, TemporalFunctions.MONTHS);
  }

  @Override
  public Subexpression<?> visitDaysFunction(final DaysFunctionContext ctx) {
    return this.call(ctx, TemporalFunctions.DAYS);
  }

  // String functions

  @Override
  public Subexpression<?> visitSubstringFunction(final SubstringFunctionContext ctx) {
    return this.call(ctx, StringFunctions.SUBSTRING);
  }

  @Override
  public Subexpression<?> visitSubstringBeforeFunction(final SubstringBeforeFunctionContext ctx) {
    return this.call(ctx, StringFunctions.SUBSTRING_BEFORE);
  }

  @Override
  public Subexpression<?> visitSubstringAfterFunction(final SubstringAfterFunctionContext ctx) {
    return this.call(ctx, StringFunctions.SUBSTRING_AFTER);
  }

  @Override
  public Subexpression<?> visitTextConversionFunction(final TextConversionFunctionContext ctx) {
    return this.call(ctx, ConversionFunctions.TO_TEXT);
  }

  @Override
  public Subexpression<?> visitConcatFunction(final ConcatFunctionContext ctx) {
    return this.call(ctx, StringFunctions.CONCAT);
  }

  @Override
  public Subexpression<?> visitStringJoinFunction(final StringJoinFunctionContext ctx) {
    return this.call(ctx, StringFunctions.STRING_JOIN);
  }

  @Override
  public Subexpression<?> visitFormatNumberFunction(final FormatNumberFunctionContext ctx) {
    return this.call(ctx, TemplateFunctions.FORMAT_NUMBER);
  }

  @Override
  public Subexpression<?> visitFormatShortFunction(final FormatShortFunctionContext ctx) {
    return this.call(ctx, TemplateFunctions.FORMAT_SHORT);
  }

  @Override
  public Subexpression<?> visitFormatMediumFunction(final FormatMediumFunctionContext ctx) {
    return this.call(ctx, TemplateFunctions.FORMAT_MEDIUM);
  }

  @Override
  public Subexpression<?> visitFormatLongFunction(final FormatLongFunctionContext ctx) {
    return this.call(ctx, TemplateFunctions.FORMAT_LONG);
  }

  @Override
  public Subexpression<?> visitUpperCaseFunction(final UpperCaseFunctionContext ctx) {
    return this.call(ctx, StringFunctions.UPPER_CASE);
  }

  @Override
  public Subexpression<?> visitLowerCaseFunction(final LowerCaseFunctionContext ctx) {
    return this.call(ctx, StringFunctions.LOWER_CASE);
  }

  @Override
  public Subexpression<?> visitNormalizeSpaceFunction(final NormalizeSpaceFunctionContext ctx) {
    return this.call(ctx, StringFunctions.NORMALIZE_SPACE);
  }

  @Override
  public Subexpression<?> visitTrimFunction(final TrimFunctionContext ctx) {
    return this.call(ctx, StringFunctions.TRIM);
  }

  @Override
  public Subexpression<?> visitTrimLeftFunction(final TrimLeftFunctionContext ctx) {
    return this.call(ctx, StringFunctions.TRIM_LEFT);
  }

  @Override
  public Subexpression<?> visitTrimRightFunction(final TrimRightFunctionContext ctx) {
    return this.call(ctx, StringFunctions.TRIM_RIGHT);
  }

  @Override
  public Subexpression<?> visitPadLeftFunction(final PadLeftFunctionContext ctx) {
    return this.call(ctx, StringFunctions.PAD_LEFT);
  }

  @Override
  public Subexpression<?> visitPadRightFunction(final PadRightFunctionContext ctx) {
    return this.call(ctx, StringFunctions.PAD_RIGHT);
  }

  @Override
  public Subexpression<?> visitReplaceFunction(final ReplaceFunctionContext ctx) {
    return this.call(ctx, StringFunctions.REPLACE);
  }

  /**
   * A pattern written as a literal is checked to be a regular expression that every target
   * supports.
   */
  @Override
  public Subexpression<?> visitReplaceRegexFunction(final ReplaceRegexFunctionContext ctx) {
    if (ctx.pattern instanceof LiteralExpressionContext
        && ((LiteralExpressionContext) ctx.pattern).literal().stringLiteral() != null) {
      EfxRegexValidator.validate(ctx.pattern.getText());
    }
    return this.call(ctx, StringFunctions.REPLACE_REGEX);
  }

  @Override
  public Subexpression<?> visitRepeatFunction(final RepeatFunctionContext ctx) {
    return this.call(ctx, StringFunctions.REPEAT);
  }

  @Override
  public Subexpression<?> visitUrlEncodeFunction(final UrlEncodeFunctionContext ctx) {
    return this.call(ctx, StringFunctions.URL_ENCODE);
  }

  @Override
  public Subexpression<?> visitCapitalizeFirstFunction(final CapitalizeFirstFunctionContext ctx) {
    return this.call(ctx, StringFunctions.CAPITALIZE_FIRST);
  }

  @Override
  public Subexpression<?> visitPreferredLanguageFunction(
      final PreferredLanguageFunctionContext ctx) {
    return this.preferredLanguage(ctx, ctx.expression(), TemplateFunctions.PREFERRED_LANGUAGE,
        Spelling.function(ctx.PreferredLanguageFunction().getText()));
  }

  @Override
  public Subexpression<?> visitPreferredLanguageTextFunction(
      final PreferredLanguageTextFunctionContext ctx) {
    return this.preferredLanguageText(ctx, ctx.expression(),
        Spelling.function(ctx.PreferredLanguageTextFunction().getText()));
  }

  // Date, time, date-time and duration functions

  @Override
  public Subexpression<?> visitDateConversionFunction(final DateConversionFunctionContext ctx) {
    return this.call(ctx, ConversionFunctions.TO_DATE);
  }

  @Override
  public Subexpression<?> visitAddDurationFunction(final AddDurationFunctionContext ctx) {
    return this.call(ctx, TemporalFunctions.ADD_DURATION);
  }

  @Override
  public Subexpression<?> visitSubtractDurationFunction(final SubtractDurationFunctionContext ctx) {
    return this.call(ctx, TemporalFunctions.SUBTRACT_DURATION);
  }

  @Override
  public Subexpression<?> visitCurrentDateFunction(final CurrentDateFunctionContext ctx) {
    return this.call(ctx, TemporalFunctions.CURRENT_DATE);
  }

  @Override
  public Subexpression<?> visitTimeConversionFunction(final TimeConversionFunctionContext ctx) {
    return this.call(ctx, ConversionFunctions.TO_TIME);
  }

  @Override
  public Subexpression<?> visitCurrentTimeFunction(final CurrentTimeFunctionContext ctx) {
    return this.call(ctx, TemporalFunctions.CURRENT_TIME);
  }

  @Override
  public Subexpression<?> visitDateTimeConversionFunction(
      final DateTimeConversionFunctionContext ctx) {
    return this.call(ctx, ConversionFunctions.TO_DATE_TIME);
  }

  @Override
  public Subexpression<?> visitCurrentDateTimeFunction(final CurrentDateTimeFunctionContext ctx) {
    return this.call(ctx, TemporalFunctions.CURRENT_DATE_TIME);
  }

  @Override
  public Subexpression<?> visitDayTimeDurationConversionFunction(
      final DayTimeDurationConversionFunctionContext ctx) {
    return this.call(ctx, ConversionFunctions.TO_DAY_TIME_DURATION);
  }

  @Override
  public Subexpression<?> visitYearMonthDurationConversionFunction(
      final YearMonthDurationConversionFunctionContext ctx) {
    return this.call(ctx, ConversionFunctions.TO_YEAR_MONTH_DURATION);
  }

  // Sequence functions

  @Override
  public Subexpression<?> visitDistinctValuesFunction(final DistinctValuesFunctionContext ctx) {
    return this.call(ctx, SequenceFunctions.DISTINCT_VALUES);
  }

  @Override
  public Subexpression<?> visitGetDuplicatesFunction(final GetDuplicatesFunctionContext ctx) {
    return this.call(ctx, SequenceFunctions.GET_DUPLICATES);
  }

  @Override
  public Subexpression<?> visitValueUnionFunction(final ValueUnionFunctionContext ctx) {
    return this.call(ctx, SequenceFunctions.VALUE_UNION);
  }

  @Override
  public Subexpression<?> visitValueIntersectFunction(final ValueIntersectFunctionContext ctx) {
    return this.call(ctx, SequenceFunctions.VALUE_INTERSECT);
  }

  @Override
  public Subexpression<?> visitValueExceptFunction(final ValueExceptFunctionContext ctx) {
    return this.call(ctx, SequenceFunctions.VALUE_EXCEPT);
  }

  @Override
  public Subexpression<?> visitSortFunction(final SortFunctionContext ctx) {
    return this.call(ctx, SequenceFunctions.SORT);
  }

  @Override
  public Subexpression<?> visitReverseFunction(final ReverseFunctionContext ctx) {
    return this.call(ctx, SequenceFunctions.REVERSE);
  }

  @Override
  public Subexpression<?> visitSubsequenceFunction(final SubsequenceFunctionContext ctx) {
    return this.call(ctx, SequenceFunctions.SUBSEQUENCE);
  }

  @Override
  public Subexpression<?> visitSplitFunction(final SplitFunctionContext ctx) {
    return this.call(ctx, StringFunctions.SPLIT);
  }

  // #endregion Built-in functions --------------------------------------------

  // #region Built-ins and sub-expressions ------------------------------------

  /**
   * Translates a call of a built-in function with {@link #builtIn}: its sub-expressions are the
   * expressions of its grammar label, in order, read as values, and an argument of the wrong
   * primitive cannot be converted. A type error names the function as the call spells it, which
   * may be another name of the built-in, as {@code string} is of {@code text}.
   *
   * @param call the call, which starts with the name of the function
   * @param function the built-in called
   * @return the result of the call
   */
  private Subexpression<?> call(final ParserRuleContext call, final BuiltIn function) {
    return this.builtIn(call, function, Spelling.function(call.getStart().getText()),
        this.subexpressionsOf(call), ReadAs.VALUES);
  }

  /**
   * Translates a condition written as an operator after its one operand, such as {@code like} or
   * {@code is empty}, with {@link #builtIn}: its operand is read as a value, and an operand of the
   * wrong primitive cannot be converted.
   *
   * @param condition the condition
   * @param operator the operator
   * @return the result of the condition
   */
  private Subexpression<?> condition(final ParserRuleContext condition, final BuiltIn operator) {
    return this.builtIn(condition, operator, operator.getSpelling(),
        this.subexpressionsOf(condition), ReadAs.VALUES);
  }

  /**
   * Translates a call of a built-in that reads its sub-expressions as paths, with {@link #builtIn}:
   * an argument of the wrong primitive cannot be converted.
   *
   * @param call the call
   * @param builtIn the built-in called
   * @param spelling the built-in as the call spells it
   * @param subexpressions the sub-expressions of the call
   * @return the result of the call
   */
  private Subexpression<?> pathCall(final ParserRuleContext call, final BuiltIn builtIn,
      final Spelling spelling, final List<Subexpression<?>> subexpressions) {
    return this.builtIn(call, builtIn, spelling, subexpressions, ReadAs.PATHS);
  }

  /**
   * Translates an infix operator with {@link #builtIn}: operands of the wrong primitive are
   * incompatible operands of the operator.
   *
   * @param operation the operation, whose two expressions are its operands
   * @param operator the operator
   * @return the result of the operation
   */
  private Subexpression<?> operation(final ParserRuleContext operation, final BuiltIn operator) {
    return this.builtIn(operation, operator, operator.getSpelling(),
        this.subexpressionsOf(operation), ReadAs.OPERANDS);
  }

  private List<Subexpression<?>> subexpressionsOf(final ParserRuleContext call) {
    final List<ExpressionContext> expressions = call.getRuleContexts(ExpressionContext.class);
    final List<Subexpression<?>> subexpressions = new ArrayList<>(expressions.size());
    for (final ExpressionContext expression : expressions) {
      subexpressions.add(this.visit(expression));
    }
    return subexpressions;
  }

  /**
   * Checks the arguments its sub-expressions give a built-in, and translates the call with the
   * built-in. An error is reported at the call, and names the built-in as the call spells it.
   *
   * @param call the call
   * @param builtIn the built-in called
   * @param spelling the built-in as the call spells it
   * @param subexpressions the sub-expressions of the call
   * @param readAs how the call reads its sub-expressions, and the error of a mismatch that the
   *        origin of a sub-expression does not report
   * @return the result of the call
   */
  public Subexpression<?> builtIn(final ParserRuleContext call, final BuiltIn builtIn,
      final Spelling spelling, final List<Subexpression<?>> subexpressions,
      final ReadAs readAs) {
    final List<TypedExpression> arguments =
        subexpressions.stream().map(readAs::of).collect(Collectors.toList());
    if (builtIn.isTemplateOnly() && !this.translatesTemplateOnlyBuiltIns()) {
      throw InvalidUsageException.templateOnlyFunction(call, spelling.describe());
    }
    final Optional<Resolution> resolution = builtIn.resolve(arguments);
    if (resolution.isEmpty()) {
      final Mismatch mismatch = builtIn.mismatchOf(arguments);
      var diagnosis = mismatch.diagnose(spelling);
      if (call instanceof MultiplicativeExpressionContext operation) {
        diagnosis = this.suggestAttributeAccess(operation, subexpressions.getFirst(), diagnosis);
      }
      throw this.errorOf(mismatch, diagnosis, subexpressions, position -> call, readAs::errorAt);
    }
    return this.subexpression(resolution.get().compose(this.translation.script()));
  }

  /**
   * How a call of a built-in reads its sub-expressions, and the error of a mismatch that the origin
   * of a sub-expression does not report.
   */
  public enum ReadAs {

    /** As values: an argument of the wrong primitive cannot be converted. */
    VALUES,

    /** As paths: an argument of the wrong primitive cannot be converted. */
    PATHS {
      @Override
      TypedExpression of(final Subexpression<?> subexpression) {
        return subexpression.path();
      }
    },

    /**
     * As the operands of an infix operator, which are values: operands of the wrong primitive are
     * incompatible operands of the operator.
     */
    OPERANDS {
      @Override
      TypeMismatchException errorAt(final ParserRuleContext call, final Diagnosis diagnosis) {
        return TypeMismatchException.incompatibleOperands(call, diagnosis);
      }
    };

    /**
     * @param subexpression a sub-expression of the call
     * @return what the call reads from it
     */
    TypedExpression of(final Subexpression<?> subexpression) {
      return subexpression.value();
    }

    /**
     * @param call the call
     * @param diagnosis what the built-in was given, and what the argument at fault must be
     * @return the error of the mismatch
     */
    TypeMismatchException errorAt(final ParserRuleContext call, final Diagnosis diagnosis) {
      return TypeMismatchException.cannotConvert(call, diagnosis);
    }
  }

  /**
   * Checks the expression of a clause, read as a value: a value that does not fit cannot be
   * converted, and is reported where the clause places the error.
   *
   * @param clause the clause
   * @param parts its expression, the one part
   * @param where where the error of the part is reported
   * @return the value of the part, converted to the parameter of the clause
   * @throws TypeMismatchException if the part does not fit
   */
  private Arguments<?> checked(final Clause clause, final List<Subexpression<?>> parts,
      final IntFunction<ParserRuleContext> where) {
    final List<TypedExpression> arguments =
        parts.stream().map(Subexpression::value).collect(Collectors.toList());
    return clause.match(arguments).orElseThrow(() -> this.errorOf(clause.mismatchOf(arguments),
        parts, where, TypeMismatchException::cannotConvert));
  }

  /**
   * Resolves the parts of an expression construct, read as values, with {@link #resolved}: a part
   * that does not fit cannot be converted, and is reported where the construct places the error
   * of its position. The part that binds {@code T}, such as the then branch of a conditional or
   * the first item of a list, is reported at the construct when it gives {@code T} no primitive,
   * as the argument that binds it is reported at the call of a built-in; any other part where it
   * stands.
   *
   * @param construct the construct
   * @param parts its parts, in order
   * @param where where the error of the part at a position is reported
   * @return the resolution, which composes the construct
   * @throws TypeMismatchException if a part does not fit
   */
  private Resolution resolved(final ExpressionConstruct construct,
      final List<Subexpression<?>> parts, final IntFunction<ParserRuleContext> where) {
    return this.resolved(construct, parts,
        parts.stream().map(Subexpression::value).collect(Collectors.toList()), where,
        TypeMismatchException::cannotConvert);
  }

  /**
   * Resolves the arguments of an expression construct: the overload that takes them, chosen as
   * the overload of a built-in is.
   *
   * @param construct the construct
   * @param subexpressions its sub-expressions, in order
   * @param arguments what it reads from each sub-expression, in the same order
   * @param where where the error of the argument at a position is reported
   * @param typeError the error of a mismatch that the origin of the sub-expression does not report
   * @return the resolution, which composes the construct
   * @throws TypeMismatchException if no overload takes the arguments
   */
  private Resolution resolved(final ExpressionConstruct construct,
      final List<Subexpression<?>> subexpressions, final List<TypedExpression> arguments,
      final IntFunction<ParserRuleContext> where,
      final BiFunction<ParserRuleContext, Diagnosis, TypeMismatchException> typeError) {
    return construct.resolve(arguments).orElseThrow(() -> this
        .errorOf(construct.mismatchOf(arguments), subexpressions, where, typeError));
  }

  /**
   * Gives the error of a mismatch, as the construct names itself and its arguments: see
   * {@link #errorOf(Mismatch, Diagnosis, List, IntFunction, BiFunction)}.
   */
  private TypeMismatchException errorOf(final Mismatch mismatch,
      final List<Subexpression<?>> subexpressions, final IntFunction<ParserRuleContext> where,
      final BiFunction<ParserRuleContext, Diagnosis, TypeMismatchException> typeError) {
    return this.errorOf(mismatch, mismatch.diagnose(), subexpressions, where, typeError);
  }

  /**
   * Gives the error of a mismatch. An argument is reported by the reference its sub-expression is
   * written as, where the reference explains the mistake, such as a field that may repeat where a
   * single value is required; any other mismatch gets the error the kind of construct gives, where
   * the construct places it.
   *
   * @param mismatch the mismatch
   * @param diagnosis what the error says
   * @param subexpressions the sub-expressions of the construct, in order
   * @param where where the error of the argument at a position is reported
   * @param typeError the error of a mismatch that the origin of the sub-expression does not report
   * @return the error
   */
  private TypeMismatchException errorOf(final Mismatch mismatch, final Diagnosis diagnosis,
      final List<Subexpression<?>> subexpressions, final IntFunction<ParserRuleContext> where,
      final BiFunction<ParserRuleContext, Diagnosis, TypeMismatchException> typeError) {
    final Rejection rejection = mismatch.getRejection();
    return subexpressions.get(rejection.getPosition()).errorOf(rejection.getKind(), diagnosis)
        .orElseGet(() -> typeError.apply(where.apply(rejection.getPosition()), diagnosis));
  }

  /**
   * Gives the error of an argument that a construct reads rather than resolves, where what the
   * argument is written as cannot be read so: the left side of {@code ::} that names no context,
   * or a value that a predicate follows, which has no elements. The error is the reference's
   * where it explains the mistake, and otherwise says that the argument does not convert to what
   * its parameter takes.
   *
   * @param construct the construct, which has one parameter list
   * @param subexpressions its sub-expressions, in order
   * @param arguments what it reads from each sub-expression, in the same order
   * @param position the position of the argument that cannot be read
   * @param where where the error is reported
   * @return the error
   */
  private TypeMismatchException unreadable(final Construct construct,
      final List<Subexpression<?>> subexpressions, final List<TypedExpression> arguments,
      final int position, final ParserRuleContext where) {
    return this.errorOf(Mismatch.unreadable(construct, arguments, position), subexpressions,
        at -> where, TypeMismatchException::cannotConvert);
  }

  /**
   * Tells whether the visitor translates the built-ins that only templates may call, such as the
   * formatting functions. An expression alone has no template, so it does not.
   *
   * @return {@code false}
   */
  protected boolean translatesTemplateOnlyBuiltIns() {
    return false;
  }

  /**
   * @param type the declared type of a variable, a parameter or a function
   * @return the class of its values
   */
  public static Class<? extends TypedExpression> typeOf(final TypeDeclarationContext type) {
    final Class<? extends EfxDataType.Primitive> primitive = primitiveOf(type.primitiveType());
    return type.Star() == null
        ? ScalarExpression.fromEfxDataType.get(primitive)
        : SequenceExpression.fromEfxDataType.get(primitive);
  }

  private static Class<? extends EfxDataType.Primitive> primitiveOf(
      final PrimitiveTypeContext primitive) {
    return EfxTypeTokenLookup.toJavaType(primitive.getText());
  }

  // #endregion Built-ins and sub-expressions ---------------------------------
}
