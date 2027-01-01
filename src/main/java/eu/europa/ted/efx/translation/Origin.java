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

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;

import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement;
import eu.europa.ted.efx.exceptions.Diagnosis;
import eu.europa.ted.efx.exceptions.InvalidIdentifierException;
import eu.europa.ted.efx.exceptions.TypeMismatchException;
import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.model.constructs.Rejection;
import eu.europa.ted.efx.model.constructs.Spelling;
import eu.europa.ted.efx.model.expressions.PathExpression;
import eu.europa.ted.efx.model.expressions.TypedExpression;
import eu.europa.ted.efx.model.expressions.scalar.StringPath;
import eu.europa.ted.efx.model.expressions.sequence.SequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.StringSequencePath;
import eu.europa.ted.efx.model.identifiers.Variable;
import eu.europa.ted.efx.model.references.EntityReference;
import eu.europa.ted.efx.model.templates.FieldPrivacy;
import eu.europa.ted.efx.model.types.FieldTypes;
import eu.europa.ted.efx.sdk2.EfxParser.ExpressionContext;

/**
 * Keeps the information a caller still needs after the visitor has translated an EFX
 * expression. For example, an amount field and a calculated number can have the same
 * numeric type. Only the field tells a template where to find its currency and whether
 * the selected amount may be withheld.
 *
 * A {@link Subexpression} pairs a translated expression with its origin. The enclosing
 * construct decides whether it needs a value, a path or a context. The origin supplies
 * that reading without walking the parse tree again. It can also explain a type error
 * in terms of the field, variable or dictionary the author used.
 *
 * @param <E> the translated expression type, such as {@link PathExpression} for a field or node
 */
public abstract class Origin<E extends TypedExpression> {

  /**
   * An operation that needs both the selected occurrences and the SDK field definition.
   * For example, a template uses the path to read an amount and the field ID to look up
   * its currency field.
   *
   * @param <T> the result of the operation
   */
  public interface FieldReader<T> {

    /**
     * Apply the operation to the occurrences that remain after any filters or indexes.
     *
     * @param field the path to the selected occurrences
     * @param origin the SDK field and the information needed to reach related fields
     * @return the result for this selection
     */
    T read(PathExpression field, FieldOrigin origin);
  }

  /**
   * What a step that only a field has takes, as a type error says it.
   */
  private static final String FIELD_REFERENCE = "a field reference";

  /**
   * The visitor for the current translation. It builds paths and values in the active context.
   */
  protected final EfxExpressionVisitor translator;

  /**
   * Keep subsequent reads in the translation that produced this expression.
   *
   * @param translator the visitor that owns the current scope and script generator
   */
  protected Origin(final EfxExpressionVisitor translator) {
    this.translator = translator;
  }

  /**
   * Supply the operand of a calculation. A field adds the step that reads its value.
   * A node keeps its path so the calling construct can report that it requires a value.
   *
   * @param expression the translated expression
   * @return the operand to pass to the calling construct
   */
  TypedExpression valueOf(final E expression) {
    return expression;
  }

  /**
   * Preserve the selection for operations such as {@code is present}. An element
   * can exist even if its text is empty.
   *
   * @param expression the translated expression
   * @return the expression before any step that reads a field's value
   */
  TypedExpression pathOf(final E expression) {
    return expression;
  }

  /**
   * Find the starting point for a relative reference, for example after {@code ::}.
   *
   * @param expression the expression supplying the starting point
   * @return the selected field or node context, or an empty result for an ordinary value
   */
  Optional<Context> contextOf(final E expression) {
    return Optional.empty();
  }

  /**
   * Provide the withholding information that applies when a template displays this
   * value. A direct field read, its raw value and its preferred-language text retain
   * the field's privacy settings for the selected occurrences.
   *
   * @param expression the expression being displayed
   * @return the applicable privacy information, or an empty result if none applies
   */
  Optional<FieldPrivacy> privacy(final E expression) {
    return Optional.empty();
  }

  /**
   * A predicate evaluates its condition once per selected occurrence. Only a field
   * or node can supply that context.
   *
   * @param expression the expression before the brackets
   * @param condition the test inside the brackets
   * @return the selection restricted to occurrences that pass the test
   * @throws TypeMismatchException if the expression cannot supply a predicate context
   */
  Subexpression<?> filteredBy(final E expression, final ExpressionContext condition) {
    throw this.translator.predicateOnValue(new Subexpression<>(expression, this), condition);
  }

  /**
   * Interpret {@code [of key]} according to its subject. A node uses the identifier
   * defined in the SDK. A reference field uses its stored identifier. A dictionary
   * overrides this operation to use its declared key.
   *
   * @param expression the subject of the lookup
   * @param key the expression that supplies the key
   * @return the matching occurrences or dictionary values
   */
  Subexpression<?> selectedByKey(final E expression, final ExpressionContext key) {
    return this.translator.selectByIdentity(new Subexpression<>(expression, this), key);
  }

  /**
   * An index on a value selects an item in the value sequence. An index on a path
   * selects an occurrence, so later steps can still read its attributes.
   *
   * @param expression the expression before the index
   * @param position the expression after {@code at}
   * @return the item or occurrence at that position
   */
  Subexpression<?> indexedBy(final E expression, final ExpressionContext position) {
    return this.translator.positionInValue(new Subexpression<>(expression, this), position);
  }

  /**
   * Require a field before performing an operation such as {@code :rawValue}.
   * A calculated value alone cannot identify the SDK field the operation needs.
   *
   * @param <T> the result type of the field operation
   * @param expression the translated operand
   * @param step the source location of the operation
   * @param spelling the name to use in a diagnostic
   * @param reader the operation to run when the operand identifies a field
   * @return the result of the operation on the selected field
   * @throws TypeMismatchException if the operand does not identify a field
   */
  <T> T readFromField(final E expression, final ParserRuleContext step,
      final Spelling spelling, final FieldReader<T> reader) {
    throw TypeMismatchException.cannotConvert(step,
        new Diagnosis(spelling.describe(), spelling.roleOf(0, 1), List.of(expression),
            List.of(FIELD_REFERENCE)));
  }

  /**
   * Keep the source of a potential type error when a caller takes a value.
   * Once converted, the value no longer supports field-specific steps.
   *
   * @return an origin that delegates diagnostics to the original reference
   */
  Origin<TypedExpression> asValue() {
    return new ValueOrigin(this.translator, this);
  }

  /**
   * Give a more specific explanation when the origin accounts for a type mismatch.
   * For example, a field may repeat in the caller's context even if each of its
   * parent nodes contains it only once.
   *
   * @param kind the reason the construct rejected the operand
   * @param diagnosis the types supplied and the type the construct requires
   * @return an error naming the source of the mismatch, or an empty result to use the
   *         construct's own diagnostic
   */
  final Optional<TypeMismatchException> errorOf(final Rejection.Kind kind,
      final Diagnosis diagnosis) {
    switch (kind) {
      case CARDINALITY:
        return this.sequenceError(diagnosis);
      case PATH:
        return this.noValueError(diagnosis);
      default:
        return Optional.empty();
    }
  }

  /**
   * Explain why a reference may supply several values where only one is allowed.
   *
   * @param diagnosis the rejected argument and the required type
   * @return an origin-specific error when the reference explains the cardinality
   */
  Optional<TypeMismatchException> sequenceError(final Diagnosis diagnosis) {
    return Optional.empty();
  }

  /**
   * Explain why an operand such as a node variable cannot supply a value.
   *
   * @param diagnosis the rejected argument and the required type
   * @return an origin-specific error when the reference explains the mismatch
   */
  Optional<TypeMismatchException> noValueError(final Diagnosis diagnosis) {
    return Optional.empty();
  }

  // #region Values -----------------------------------------------------------

  /**
   * A literal, list or computed result needs only the default operations.
   */
  static final class None extends Origin<TypedExpression> {

    None(final EfxExpressionVisitor translator) {
      super(translator);
    }
  }

  /**
   * A value derived from a reference keeps the reference for diagnostics. For
   * example, a date-time calculated from a repeated field can still name that field
   * when a single value is required.
   */
  static class ValueOrigin extends Origin<TypedExpression> {

    private final Origin<?> reference;

    ValueOrigin(final EfxExpressionVisitor translator, final Origin<?> reference) {
      super(translator);
      this.reference = reference;
    }

    @Override
    Optional<TypeMismatchException> sequenceError(final Diagnosis diagnosis) {
      return this.reference.sequenceError(diagnosis);
    }

    @Override
    Optional<TypeMismatchException> noValueError(final Diagnosis diagnosis) {
      return this.reference.noValueError(diagnosis);
    }
  }

  /**
   * Displaying a field as entered bypasses type conversion. Its original path
   * still determines which occurrences can be withheld.
   */
  static final class RawValueOrigin extends ValueOrigin {

    private final FieldOrigin field;
    private final PathExpression path;

    /**
     * @param translator the visitor
     * @param field the field the raw value is read from
     * @param path the path to the occurrences of the field whose raw value is read
     */
    RawValueOrigin(final EfxExpressionVisitor translator, final FieldOrigin field,
        final PathExpression path) {
      super(translator, field);
      this.field = field;
      this.path = path;
    }

    @Override
    Optional<FieldPrivacy> privacy(final TypedExpression expression) {
      return this.field.privacy(this.path);
    }
  }

  /**
   * Selecting a language changes the displayed text. The field that supplied the
   * translation still determines whether the text can be withheld.
   */
  static final class PreferredLanguageTextOrigin extends Origin<TypedExpression> {

    private final FieldOrigin field;
    private final PathExpression path;

    /**
     * @param translator the visitor
     * @param field the multilingual field the text is read from
     * @param path the path to the occurrences of the field whose text is displayed
     */
    PreferredLanguageTextOrigin(final EfxExpressionVisitor translator, final FieldOrigin field,
        final PathExpression path) {
      super(translator);
      this.field = field;
      this.path = path;
    }

    @Override
    Optional<FieldPrivacy> privacy(final TypedExpression expression) {
      return this.field.privacy(this.path);
    }
  }

  // #endregion Values --------------------------------------------------------

  // #region Fields and nodes -------------------------------------------------

  /**
   * A field or node selection can become a context for another reference.
   * Keep its SDK definition and the token that established the selection together.
   * The same field or node can occur in several enclosing iterations.
   */
  public abstract static class PathOrigin extends Origin<PathExpression> {
    /**
     * The SDK route and entity type that identify the selection.
     */
    protected final Context context;
    /**
     * The source token that connects a derived context to its original declaration.
     */
    private final Token declaration;

    /**
     * Keep the identity of the selection separate from the path used to reach it.
     *
     * @param translator the visitor resolving the reference
     * @param context the selected field or node and its SDK route
     * @param declaration the token that introduced the selection, if known
     */
    protected PathOrigin(EfxExpressionVisitor translator, Context context, Token declaration) {
      super(translator);
      this.context = context;
      this.declaration = declaration;
    }

    /**
     * Combine the absolute SDK path with the path that selects these occurrences.
     * Recording the declaration lets nested references recover the same enclosing
     * iteration even when a predicate introduces a new context.
     *
     * @param path the path as evaluated from the caller
     * @return the context for the selected field or node
     */
    @Override
    Optional<Context> contextOf(final PathExpression path) {
      var symbols = this.translator.translation().symbols();
      var absolute = this.context.isFieldContext() ? symbols.getAbsolutePathOfField(this.context.symbol())
          : symbols.getAbsolutePathOfNode(this.context.symbol());
      return Optional.of(this.translator.declaredAt(this.context.withPaths(absolute, path, null), this.declaration));
    }

    /**
     * A predicate, index or identifier lookup can restrict the occurrences that a
     * later step may read. Nodes keep their origin. Fields also have to reconsider
     * whether reading from the original owners would preserve that restriction.
     *
     * @return the origin to use with the restricted path
     */
    PathOrigin afterSelection() {
      return this;
    }

    @Override
    Subexpression<?> filteredBy(final PathExpression path, final ExpressionContext condition) {
      return this.translator.filtered(path, this.afterSelection(), condition);
    }

    @Override
    Subexpression<?> indexedBy(final PathExpression path, final ExpressionContext position) {
      return this.translator.positionInPath(path, this.afterSelection(), position);
    }

    /**
     * Evaluate a predicate against one occurrence at a time. Even if the path selects
     * many elements, each evaluation sees just the element being tested.
     *
     * @param path the selection to filter
     */
    public void pushElementContext(PathExpression path) {
      this.translator.translation().efxContext().push(this.contextOf(path.asScalar()).orElseThrow());
    }
  }

  /**
   * A field has both an SDK identity and a path to the occurrences in use.
   * The identity gives the field type and the IDs of related fields. The path
   * determines which values, attributes and privacy settings belong together.
   *
   * For example, two tenders can have amounts in different currencies. Once a template
   * selects the second currency, its label must use the amount on that same element
   * to choose the plural form. See {@link #fieldOfAttribute}.
   */
  public static final class FieldOrigin extends PathOrigin {

    private final ParserRuleContext reference;
    private final String contextSymbol;
    private final DataElement owner;
    // Attributes and linked fields can reuse the path to the owners until a predicate
    // or index selects individual occurrences of the field.
    private final UnaryOperator<PathExpression> fromOwners;

    /**
     * Retain the route to the owners for related reads while it is safe to reuse it.
     *
     * @param translator the visitor that translated the reference
     * @param reference the source of the field reference for diagnostics
     * @param field the selected field and its SDK route
     * @param contextSymbol the starting field or node ID used in cardinality errors, if any
     * @param owner the SDK element from which the final field step starts, or {@code null}
     *        for a path from the root
     * @param fromOwners how to apply a relative step to the selected owners, or {@code null}
     *        when a later read must start at the selected field itself
     */
    FieldOrigin(EfxExpressionVisitor translator, ParserRuleContext reference, Context field,
        String contextSymbol, DataElement owner, UnaryOperator<PathExpression> fromOwners) {
      super(translator, field, reference.start);
      this.reference = reference;
      this.contextSymbol = contextSymbol;
      this.owner = owner;
      this.fromOwners = fromOwners;
    }

    /**
     * Identify the field independently of the notation the author used.
     *
     * @return the field ID used to look up SDK metadata
     */
    public String fieldId() {
      return this.context.symbol();
    }

    /**
     * An attribute with an SDK field of its own can have its own type and codelist.
     * Keep the selection and switch the field identity to the attribute.
     *
     * @param step the source of the attribute access
     * @param id the SDK field ID of the attribute
     * @param name the XML attribute name without the {@code @} prefix
     * @return the origin of the attribute on the same selected occurrences
     */
    FieldOrigin attribute(ParserRuleContext step, String id, String name) {
      var names = this.context.entityNotation();
      var field = this.context.withField(id, names == null ? null : EntityReference.withAttribute(names, name));
      return new FieldOrigin(this.translator, step, field, this.fieldId(), this.owner, this.fromOwners);
    }

    /**
     * Supply the starting point for a relative path to a related field.
     *
     * @return the owner's SDK ID, or {@code null} to start at the root
     */
    private String ownerId() {
      return this.owner == null ? null : this.owner.id();
    }

    /**
     * Reuse the route to the owners when it still describes the full selection.
     * An empty result tells the caller to continue from the selected field path,
     * which may contain an index or predicate that the owner path lacks.
     *
     * @param id the SDK ID of the related field
     * @return the path from the same owners, or an empty result if that route is unavailable
     */
    Optional<PathExpression> fieldFromOwners(String id) {
      var symbols = this.translator.translation().symbols();
      return Optional.ofNullable(this.fromOwners).map(from -> from.apply(symbols.getRelativePathOfField(id, this.ownerId())));
    }

    /**
     * Follow an SDK link such as {@code :publicationDate}. If a filter picked a
     * particular field occurrence, read the linked field relative to that occurrence
     * so the result cannot include dates belonging to other occurrences.
     *
     * @param step the source location of the linked property
     * @param selected the path to the source field after any selection
     * @param id the SDK ID of the linked field
     * @return the linked field's path and origin
     */
    Subexpression<?> linkedField(ParserRuleContext step, PathExpression selected, String id) {
      var path = this.fieldFromOwners(id).orElseGet(() -> {
        var translation = this.translator.translation();
        var relative = translation.symbols().getRelativePathOfField(id, this.fieldId());
        return EfxExpressionVisitor.continuing(selected, translation.script().joinPaths(selected, relative));
      });
      return new Subexpression<>(path, new FieldOrigin(this.translator, step, this.context.withField(id, null),
          this.contextSymbol, this.owner, this.fromOwners));
    }

    /**
     * Find the quantity that determines the plural form of a unit label. For example,
     * after {@code value@currencyID[at 2]}, start at the second currency attribute and
     * return to its own amount. Reading all amounts from the original context would
     * lose the pairing.
     *
     * @param id the SDK field ID of the amount, measure or duration
     * @param attribute the path to the selected currency or unit attribute
     * @return the path to the field carrying that attribute
     */
    public PathExpression fieldOfAttribute(String id, PathExpression attribute) {
      var translation = this.translator.translation();
      return this.fieldFromOwners(id).orElseGet(() -> translation.script().joinPaths(attribute,
          translation.symbols().getRelativePathOfField(id, this.fieldId())));
    }

    /**
     * Drop the shortcut through the owners once a filter, index or key lookup selects
     * specific occurrences of this field. The shortcut would bypass that selection.
     * Passing {@code null} for {@code fromOwners} forces subsequent reads to continue
     * from the restricted path while preserving the field's SDK identity.
     *
     * @return this origin if the shortcut is already absent, otherwise a copy without it
     */
    @Override
    FieldOrigin afterSelection() {
      return this.fromOwners != null
          ? new FieldOrigin(this.translator, this.reference, this.context, this.contextSymbol, this.owner, null)
          : this;
    }

    /**
     * Read the typed field value. An attribute path already selects its value,
     * whereas an element may need a conversion defined by the script generator.
     *
     * @param path the selected field occurrences
     * @return the path that reads their values
     */
    @Override
    public PathExpression valueOf(final PathExpression path) {
      return this.translator.fieldValueOf(this.fieldId(), path);
    }

    /**
     * Read the field as text before conversion to its SDK type. Keep a sequence of
     * attribute values as a sequence even when all entries contain the same text.
     *
     * @param path the selected field occurrences
     * @return the text of each selected occurrence
     */
    public PathExpression rawValueOf(final PathExpression path) {
      var translation = this.translator.translation();
      if (translation.symbols().isAttributeField(this.fieldId())) {
        // An attribute path already selects its value.
        return path instanceof SequenceExpression ? PathExpression.from(path, StringSequencePath.class)
            : PathExpression.from(path, StringPath.class);
      }
      return translation.script().composeFieldRawValueReference(path);
    }

    /**
     * Use the selected path when checking whether the value may be displayed.
     * Two occurrences of the same field can have different withholding settings.
     *
     * @param path the field occurrences being displayed
     * @return the privacy information for this selection if the field can be withheld
     */
    @Override
    Optional<FieldPrivacy> privacy(final PathExpression path) {
      return this.translator.isWithholdable(this.fieldId())
          ? Optional.of(this.translator.privacyOf(this.fieldId(), path))
          : Optional.empty();
    }

    @Override
    <T> T readFromField(final PathExpression path, final ParserRuleContext step,
        final Spelling spelling, final FieldReader<T> reader) {
      return reader.read(path, this);
    }

    /**
     * Distinguish a multilingual field from a field that can repeat in the current
     * context. The author needs to choose a language in the first case and an
     * occurrence or an aggregate in the second.
     *
     * @param diagnosis the operation that requires a single value
     * @return the diagnostic identifying the field and the reason it can give several values
     */
    @Override
    Optional<TypeMismatchException> sequenceError(final Diagnosis diagnosis) {
      if (FieldTypes.TEXT_MULTILINGUAL.getName()
          .equals(this.translator.translation().symbols().getTypeOfField(this.fieldId()))) {
        return Optional.of(
            TypeMismatchException.fieldIsMultilingual(this.reference, diagnosis, this.fieldId()));
      }
      return Optional.of(TypeMismatchException.fieldMayRepeat(this.reference, diagnosis,
          this.fieldId(), this.contextSymbol));
    }
  }

  /**
   * A node can supply a context or be tested for presence. It has no field value,
   * so a construct that requires one must reject the node path.
   */
  static class NodeOrigin extends PathOrigin {
    NodeOrigin(EfxExpressionVisitor translator, Context node, Token declaration) {
      super(translator, node, declaration);
    }
  }

  /** A node held in a variable keeps the variable's name for diagnostics. */
  static final class NodeVariableOrigin extends NodeOrigin {
    private final ParserRuleContext reference;
    private final String identifier;

    NodeVariableOrigin(EfxExpressionVisitor translator, ParserRuleContext reference, String identifier, Context context) {
      super(translator, context, translator.declarationOf(context));
      this.reference = reference;
      this.identifier = identifier;
    }

    @Override
    Optional<TypeMismatchException> noValueError(final Diagnosis diagnosis) {
      return Optional.of(TypeMismatchException.nodeContextUsedAsValue(this.reference, diagnosis,
          this.identifier, this.context.symbol()));
    }
  }

  // #endregion Fields and nodes ----------------------------------------------

  // #region Identifiers ------------------------------------------------------

  /**
   * A declared identifier that gives a value: a function invocation, a variable or a parameter.
   *
   * @param <E> the class of the reference to the identifier
   */
  static class IdentifierOrigin<E extends TypedExpression> extends Origin<E> {

    protected final ParserRuleContext reference;

    /**
     * The identifier as an error names it, such as "Variable '$x'", "Parameter '$x'" or
     * "Function '?f'".
     */
    protected final String identifier;

    IdentifierOrigin(final EfxExpressionVisitor translator, final ParserRuleContext reference,
        final String identifier) {
      super(translator);
      this.reference = reference;
      this.identifier = identifier;
    }

    @Override
    Optional<TypeMismatchException> sequenceError(final Diagnosis diagnosis) {
      return Optional.of(
          TypeMismatchException.identifierIsSequence(this.reference, diagnosis, this.identifier));
    }
  }

  /**
   * A variable or a parameter that holds a value. It names no context.
   */
  static final class VariableOrigin extends IdentifierOrigin<TypedExpression> {

    VariableOrigin(final EfxExpressionVisitor translator, final ParserRuleContext reference,
        final String identifier) {
      super(translator, reference, identifier);
    }

    @Override
    Optional<Context> contextOf(final TypedExpression expression) {
      throw InvalidIdentifierException.notAContextVariable(this.reference, this.identifier);
    }
  }

  /**
   * A name left after checking variables and parameters may refer to a dictionary.
   * Defer the decision until the next operation is known. In {@code $entries[of $key][at 1]},
   * the key selects the entries and the index selects the first result.
   */
  static final class DictionaryNameOrigin extends Origin<TypedExpression> {

    private final ParserRuleContext reference;
    private final String name;

    DictionaryNameOrigin(final EfxExpressionVisitor translator, final ParserRuleContext reference,
        final String name) {
      super(translator);
      this.reference = reference;
      this.name = name;
    }

    @Override
    TypedExpression valueOf(final TypedExpression expression) {
      throw this.noValue();
    }

    @Override
    TypedExpression pathOf(final TypedExpression expression) {
      throw this.noValue();
    }

    @Override
    Optional<Context> contextOf(final TypedExpression expression) {
      throw this.namesADictionary()
          ? InvalidIdentifierException.dictionaryWithoutKey(this.reference, this.name)
          : InvalidIdentifierException.notAContextVariable(this.reference,
              Variable.describe(this.name));
    }

    @Override
    Subexpression<?> filteredBy(final TypedExpression expression, final ExpressionContext condition) {
      throw this.noValue();
    }

    @Override
    Subexpression<?> selectedByKey(final TypedExpression expression, final ExpressionContext key) {
      return this.translator.lookUp(this.name, this.reference, key);
    }

    @Override
    <T> T readFromField(final TypedExpression expression, final ParserRuleContext step,
        final Spelling spelling, final FieldReader<T> reader) {
      throw this.noValue();
    }

    /**
     * Distinguish a dictionary used without a key from a name that was never declared.
     *
     * @return the error at the original use of the name
     */
    private InvalidIdentifierException noValue() {
      return this.namesADictionary()
          ? InvalidIdentifierException.dictionaryWithoutKey(this.reference, this.name)
          : InvalidIdentifierException.undeclaredIdentifier(this.reference,
              Variable.describe(this.name));
    }

    /**
     * Check which diagnostic applies when a name could not be read as a value.
     *
     * @return whether the current translation declares a dictionary with this name
     */
    private boolean namesADictionary() {
      return this.translator.translation().stack().getDictionary(this.name).isPresent();
    }
  }

  /**
   * One key can identify several entries. Keep the dictionary name so an error
   * can explain why the lookup yields a sequence.
   */
  static final class DictionaryOrigin extends Origin<TypedExpression> {

    private final ParserRuleContext reference;
    private final String name;

    DictionaryOrigin(final EfxExpressionVisitor translator, final ParserRuleContext reference,
        final String name) {
      super(translator);
      this.reference = reference;
      this.name = name;
    }

    @Override
    Optional<TypeMismatchException> sequenceError(final Diagnosis diagnosis) {
      return Optional.of(
          TypeMismatchException.dictionaryIsSequence(this.reference, diagnosis, this.name));
    }
  }

  // #endregion Identifiers ---------------------------------------------------
}
