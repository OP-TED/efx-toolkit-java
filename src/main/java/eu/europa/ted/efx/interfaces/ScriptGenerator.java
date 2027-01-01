/*
 * Copyright 2022 European Union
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
package eu.europa.ted.efx.interfaces;

import java.util.List;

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
import eu.europa.ted.efx.model.expressions.scalar.StringExpression;
import eu.europa.ted.efx.model.expressions.scalar.TimeExpression;
import eu.europa.ted.efx.model.expressions.sequence.BooleanSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.DateSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.DateTimeSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.DurationSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.NumericSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.SequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.StringSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.TimeSequenceExpression;

/**
 * A ScriptGenerator is used by the EFX expression translator to translate specific computations to
 * the target language script.
 * 
 * Each method defined by this interface corresponds to a specific computation that needs to be
 * translated. The parameters necessary for each computation are passed to the method already
 * translated to the target language. Each method should appropriately combine the given parameters
 * to form the target language script. Intermediate operations return an {@link Expression}.
 * The two standalone EFX 2 operations return the complete script as a {@link String}.
 * 
 * As a reference implementation you can use the XPathScriptGenerator class.
 *
 * The script that a method returns keeps the grouping of the EFX expression: where the target
 * language would group an operand differently, the method puts it in parentheses. Each expression
 * gives the precedence of its script ({@link Expression#getPrecedence()}), which a method reads
 * from the expressions it is given and sets on those it returns, with
 * {@link Expression#instantiate(String, eu.europa.ted.efx.model.expressions.Precedence, Class)}.
 *
 * A script generator raises a new exception for each error. The translators write the position
 * of an error in the EFX source into the exception (see
 * {@link eu.europa.ted.efx.exceptions.EfxCompilationException}), so an exception raised again would
 * give the position of the first error.
 */
public interface ScriptGenerator {

  /**
   * Compose a standalone EFX 2 computation. Evaluate the body once in the context
   * of each selected occurrence, concatenating the results in order, including duplicates.
   * If there are no occurrences the result is empty.
   *
   * @param context the translated WITH path that selects the occurrences
   * @param body the translated COMPUTE expression to evaluate at each occurrence
   * @return the complete script to evaluate once against the notice
   * @throws UnsupportedOperationException if this generator cannot produce standalone computations
   */
  default String composeComputation(PathExpression context, TypedExpression body) {
    throw new UnsupportedOperationException("This generator does not support standalone EFX 2 computations.");
  }

  /**
   * Compose a standalone EFX 2 selector. Evaluate the path from the selected contexts
   * and return each selected node or attribute once, by identity, in document order.
   *
   * @param context the translated WITH path that selects the starting occurrences
   * @param path the translated SELECT path to follow from each occurrence
   * @return the complete script to evaluate once against the notice
   * @throws UnsupportedOperationException if this generator cannot produce standalone selectors
   */
  default String composeSelection(PathExpression context, PathExpression path) {
    throw new UnsupportedOperationException("This generator does not support standalone EFX 2 selectors.");
  }

  /**
   * Given a PathExpression and a predicate, this method should return the target language script
   * for matching the subset of nodes in the PathExpression that match the predicate.
   * 
   * Similar to {@link #composeFieldReferenceWithPredicate} but for nodes. Quick reminder: the
   * difference between fields and nodes is that fields contain values, while nodes contain other
   * nodes and/or fields.
   * 
   * @param nodeReference The PathExpression that points to the node.
   * @param predicate The predicate that should be used to match the subset of nodes.
   * @return The target language script that matches the subset of nodes.
   */
  public PathExpression composeNodeReferenceWithPredicate(
      final PathExpression nodeReference, final BooleanExpression predicate);

  /**
   * Given a PathExpression and a predicate, this method should return the target language script
   * for matching the subset of nodes in the PathExpression that match the predicate.
   * 
   * Similar to {@link #composeNodeReferenceWithPredicate} but for fields. Quick reminder: the
   * difference between fields and nodes is that fields contain values, while nodes contain other
   * nodes and/or fields.
   * 
   * @param fieldReference The PathExpression that points to the field.
   * @param predicate The predicate that should be used to match the subset of fields.
   * @return The target language script that matches the subset of fields.
   */
  public PathExpression composeFieldReferenceWithPredicate(
      final PathExpression fieldReference, final BooleanExpression predicate);

  /**
   * Applies an XPath axis to a field reference.
   *
   * @param fieldReference the path to the field
   * @param axis the XPath axis to apply
   * @return the path with the axis applied, or the original path in the default implementation
   * @deprecated Axis syntax has been removed from EFX-2. This method is only used by EFX-1
   *     and will be removed in a future version.
   */
  @Deprecated(forRemoval = true)
  default PathExpression composeFieldReferenceWithAxis(final PathExpression fieldReference,
      final String axis) {
    return fieldReference;
  }

  /**
   * Given a PathExpression, this method should return the target language script for retrieving the
   * value of the field.
   * 
   * @param fieldReference The PathExpression that points to the field.
   * @return The target language script that retrieves the value of the field.
   */
  public PathExpression composeFieldValueReference(final PathExpression fieldReference);

  /**
   * Given a PathExpression, this method should return the target language script for retrieving
   * the raw text content of the field, without any type-specific processing.
   * The returned PathExpression preserves the cardinality of the input (scalar or sequence)
   * while always having string type.
   *
   * @param fieldReference The PathExpression that points to the field.
   * @return A PathExpression that retrieves the raw text value of the field.
   */
  public PathExpression composeFieldRawValueReference(final PathExpression fieldReference);

  /**
   * Given a PathExpression and an attribute name, this method should return the target language
   * script for retrieving the value of the attribute.
   * 
   * @param <T> The type of the returned Expression.
   * @param fieldReference The PathExpression that points to the field.
   * @param attribute The name of the attribute.
   * @param type The type of the returned Expression.
   * @return The target language script that retrieves the value of the attribute.
   */
  public <T extends PathExpression> T composeFieldAttributeReference(
      final PathExpression fieldReference, String attribute, Class<T> type);

  /**
   * Given a variable name this method should return script to dereference the variable. The
   * returned Expression should be of the indicated type.
   * 
   * @param <T> The type of the returned Expression.
   * @param variableName The name of the variable.
   * @param type The type of the returned Expression.
   * @return The target language script that dereferences the variable.
   */
  public <T extends TypedExpression> T composeVariableReference(String variableName, Class<T> type);

  public <T extends TypedExpression> T composeParameterReference(String parameterName, Class<T> type);

  public <T extends TypedExpression> T composeVariableDeclaration(String variableName, Class<T> type);

  public <T extends TypedExpression> T composeParameterDeclaration(String parameterName, Class<T> type);

  public <T extends TypedExpression> T composeDictionaryLookup(String dictionaryName, StringExpression keyExpression, Class<T> type);

  /**
   * Takes a list of expressions and returns the target language script that corresponds to a
   * list of expressions.
   * 
   * @param <T> The type of the returned {@link SequenceExpression}.
   * @param list The list of {@link ScalarExpression}.
   * @param type The type of the returned {@link SequenceExpression}.
   * @return The target language script that corresponds to a list of expressions.
   */
  public <T extends SequenceExpression> T composeList(List<? extends ScalarExpression> list,
      Class<T> type);

  /**
   * Takes a Java Boolean value and returns the corresponding target language script.
   *
   * @param value The Java Boolean value.
   * @return The target language script that corresponds to the given Java Boolean value.
   */
  public BooleanExpression getBooleanEquivalent(boolean value);

  /**
   * Returns the target language script for performing a logical AND operation on the two given
   * operands.
   * 
   * @param leftOperand The left operand of the logical AND operation.
   * @param rightOperand The right operand of the logical AND operation.
   * @return The target language script for performing a logical AND operation on the two given
   */
  public BooleanExpression composeLogicalAnd(final BooleanExpression leftOperand,
      final BooleanExpression rightOperand);

  /**
   * Returns the target language script for performing a logical OR operation on the two given
   * operands.
   * 
   * @param leftOperand The left operand of the logical OR operation.
   * @param rightOperand The right operand of the logical OR operation.
   * @return The target language script for performing a logical OR operation on the two given
   */
  public BooleanExpression composeLogicalOr(final BooleanExpression leftOperand,
      final BooleanExpression rightOperand);

  /**
   * Returns the target language script for performing a logical NOT operation on the given boolean
   * expression.
   * 
   * @param condition The boolean expression to be negated.
   * @return The target language script for performing a logical NOT operation on the given boolean
   */
  public BooleanExpression composeLogicalNot(BooleanExpression condition);

  /**
   * Returns the target language script that checks whether a given list of values (haystack)
   * contains a given value (needle).
   * 
   * @param needle The value to be searched for.
   * @param haystack The list of values to be searched.
   * @return The target language script that checks whether a given list of values (haystack)
   */
  public BooleanExpression composeContainsCondition(
      final ScalarExpression needle, final SequenceExpression haystack);

  /**
   * Returns the target language script that checks whether a given string matches the given RegEx
   * pattern.
   * 
   * @param expression The string expression to be matched.
   * @param regexPattern The RegEx pattern to be used for matching.
   * @return The target language script that checks whether a given string matches the given RegEx
   */
  public BooleanExpression composePatternMatchCondition(final StringExpression expression,
      final String regexPattern);

  /**
   * Returns the given expression parenthesized in the target language.
   * 
   * @param <T> The type of the returned Expression.
   * @param expression The expression to be parenthesized.
   * @param type The type of the returned Expression.
   * @return The given expression parenthesized in the target language.
   */
  public <T extends Expression> T composeParenthesizedExpression(T expression, Class<T> type);


  public BooleanExpression composeAllSatisfy(
      IteratorListExpression iterators, BooleanExpression booleanExpression);

  public BooleanExpression composeAnySatisfies(
      IteratorListExpression iterators, BooleanExpression booleanExpression);

  public <T extends TypedExpression> T composeConditionalExpression(BooleanExpression condition,
      T whenTrue, T whenFalse, Class<T> type);

  /**
   * Composes a "for ... return" expression that maps each iteration to a scalar value,
   * collecting the results into a sequence (a map operation).
   *
   * EFX:   for text:$x in ['a', 'b', 'c'] return concat($x, '!')
   * XPath: for $x in ('a','b','c') return concat($x, '!')
   *
   * Java:
   *   List&lt;String&gt; result = new ArrayList&lt;&gt;();
   *   for (String x : List.of("a", "b", "c")) {
   *       result.add(x + "!");
   *   }
   *   // result = ["a!", "b!", "c!"]
   *
   * JavaScript:
   *   const result = ["a", "b", "c"].map(x =&gt; x + "!");
   *
   * Python:
   *   result = [x + "!" for x in ["a", "b", "c"]]
   *
   * @param <T> the type of the resulting sequence expression
   * @param iterators the iterator list (one or more typed iterators)
   * @param expression the scalar expression evaluated per iteration
   * @param targetListType the class of the resulting sequence expression
   * @return the target-language script for the for-return expression
   */
  public <T extends SequenceExpression> T composeForExpression(
      IteratorListExpression iterators, ScalarExpression expression, Class<T> targetListType);

  /**
   * Composes a "for ... return" expression where the return body is a sequence,
   * concatenating all results into a single flat sequence (a flatMap operation).
   *
   * Unlike {@link #composeForExpression} where the body is a scalar (map), here the
   * body produces a sequence per iteration. The results are concatenated without
   * removing duplicates.
   *
   * EFX:   for number:$x in [1, 2, 3] return [$x, $x * 10]
   * XPath: for $x in (1, 2, 3) return ($x, $x * 10)
   *        (XPath flattens sequences automatically)
   *
   * Java:
   *   List&lt;Integer&gt; result = new ArrayList&lt;&gt;();
   *   for (int x : List.of(1, 2, 3)) {
   *       result.addAll(List.of(x, x * 10));
   *   }
   *   // result = [1, 10, 2, 20, 3, 30]
   *
   * JavaScript:
   *   const result = [1, 2, 3].flatMap(x =&gt; [x, x * 10]);
   *
   * Python:
   *   result = [item for x in [1, 2, 3] for item in [x, x * 10]]
   *
   * The key difference from composeForExpression is add() vs addAll():
   * composeForExpression (scalar body) adds one element per iteration,
   * composeForExpression (sequence body) adds all elements of a
   * sub-sequence per iteration.
   *
   * @param <T> the type of the resulting sequence expression
   * @param iterators the iterator list (one or more typed iterators)
   * @param sequenceExpression the sequence expression evaluated per iteration
   * @param targetListType the class of the resulting sequence expression
   * @return the target-language script for the for expression
   */
  public <T extends SequenceExpression> T composeForExpression(
      IteratorListExpression iterators, SequenceExpression sequenceExpression, Class<T> targetListType);

  public IteratorExpression composeIteratorExpression(Expression variableDeclarationExpression, SequenceExpression sourceList);

  public IteratorListExpression composeIteratorList(List<IteratorExpression> iterators);

  /**
   * Builds a path to another notice.
   *
   * @param externalReference the expression identifying the other notice
   * @return the path to that notice, or {@code null} in the default implementation
   * @deprecated Cross-notice references have been removed from EFX-2.
   *     This method is only used by EFX-1 and will be removed in a future version.
   */
  @Deprecated(forRemoval = true)
  default PathExpression composeExternalReference(final StringExpression externalReference) {
    return null;
  }

  /**
   * Selects a field from another notice.
   *
   * @param externalReference the path to the other notice
   * @param fieldReference the absolute path of the field within that notice
   * @return the path to the field in that notice, or {@code null} in the default implementation
   * @deprecated Cross-notice references have been removed from EFX-2.
   *     This method is only used by EFX-1 and will be removed in a future version.
   */
  @Deprecated(forRemoval = true)
  default PathExpression composeFieldInExternalReference(final PathExpression externalReference,
      final PathExpression fieldReference) {
    return null;
  }


  /**
   * Joins two given path expressions into one by placing the second after the first and using the
   * proper delimiter.
   *
   * This is how the path of a context override is built: the second path is relative to the first,
   * which is the context the override names. What that implies for the joined path is for the
   * implementation to decide, in the terms of the language it targets.
   *
   * @param first The part of the path that goes before the delimiter.
   * @param second The part of the path that goes after the delimiter.
   * @return The joined path expression.
   */
  public PathExpression joinPaths(PathExpression first, PathExpression second);

  /**
   * Makes the given absolute path relative to the given context path.
   *
   * This is target-language-specific because different target languages (XPath, JavaScript, etc.)
   * may have different path contextualization semantics.
   *
   * @param absolutePath The absolute path to contextualize.
   * @param contextPath The context path to make the result relative to.
   * @return The path relative to the given context.
   */
  public PathExpression contextualizePath(PathExpression absolutePath, PathExpression contextPath);

  /**
   * Makes the complete path of an attribute field relative to the current context for an EFX 1
   * value or indirect label. Generators can override this to preserve their EFX 1 output.
   * EFX 2 reads the attribute on the path already selected by the expression.
   *
   * @param absolutePath The absolute path including the attribute.
   * @param contextPath The absolute path of the current context.
   * @return The path to the attribute relative to the context.
   */
  default PathExpression contextualizeAttributePath(PathExpression absolutePath, PathExpression contextPath) {
    return this.contextualizePath(absolutePath, contextPath);
  }

  /**
   * Gets a piece of text and returns it inside quotes as expected by the target language.
   *
   * @param value The text to be quoted.
   * @return The quoted text.
   */
  public StringExpression getStringLiteralFromUnquotedString(String value);

  /**
   * Returns the target language script that compares the two operands (for equality etc.).
   * 
   * @param leftOperand The left operand of the comparison.
   * @param operator The EFX operator that is used to compare the two operands. Do not forget to
   *        translate the operator to the target language equivalent.
   * @param rightOperand The right operand of the comparison.
   * @return The target language script that performs the comparison.
   */
  public BooleanExpression composeComparisonOperation(ScalarExpression leftOperand, String operator,
      ScalarExpression rightOperand);

  /**
   * Given a numeric operation, this method should return the target language script that performs
   * the operation.
   * 
   * @param leftOperand The left operand of the numeric operation.
   * @param operator The EFX intended operator. Do not forget to translate the operator to the
   *        target language equivalent.
   * @param rightOperand The right operand of the numeric operation.
   * @return The target language script that performs the numeric operation.
   */
  public NumericExpression composeNumericOperation(NumericExpression leftOperand, String operator,
      NumericExpression rightOperand);

  /**
   * Returns the numeric literal passed in target language script. The passed literal is in EFX.
   *
   * @param efxLiteral The numeric literal in EFX.
   * @return The numeric literal in the target language.
   */
  public NumericExpression getNumericLiteralEquivalent(final String efxLiteral);

  /**
   * Returns the string literal in the target language. Note that the string literal passed as a
   * parameter is already between quotes in EFX.
   *
   * @param efxLiteral The string literal in EFX.
   * @return The string literal in the target language.
   */
  public StringExpression getStringLiteralEquivalent(final String efxLiteral);

  public DateExpression getDateLiteralEquivalent(final String efxLiteral);

  public TimeExpression getTimeLiteralEquivalent(final String efxLiteral);

  /**
   * Returns the date-time literal in the target language.
   *
   * @param efxLiteral The date-time literal in EFX, such as {@code 2026-12-17T10:00:00Z}: a date
   *        without its timezone, the letter T, and a time with its timezone.
   * @return The date-time literal in the target language.
   */
  public DateTimeExpression getDateTimeLiteralEquivalent(final String efxLiteral);

  public DurationExpression getDurationLiteralEquivalent(final String efxLiteral);

  // #region Numeric Functions ------------------------------------------------

  /**
   * Returns the target language script that counts the number of elements in a sequence.
   *
   * @param list The sequence whose elements are to be counted.
   * @return A numeric expression representing the count.
   */
  public NumericExpression composeCountOperation(final SequenceExpression list);

  /**
   * Returns the target language script that converts a string to a number.
   *
   * @param text The string expression to convert.
   * @return A numeric expression representing the converted value.
   */
  public NumericExpression composeToNumberConversion(StringExpression text);

  /**
   * Returns the target language script that converts a boolean to a number.
   * Typically {@code TRUE} maps to {@code 1} and {@code FALSE} maps to {@code 0}.
   *
   * @param bool The boolean expression to convert.
   * @return A numeric expression representing the converted value.
   */
  public NumericExpression composeToNumberConversion(BooleanExpression bool);

  public NumericExpression composeSumOperation(NumericSequenceExpression list);

  /**
   * Returns the target language script that computes the minimum value in a numeric sequence.
   *
   * @param list The numeric sequence to find the minimum of.
   * @return A numeric expression representing the minimum value.
   */
  public NumericExpression composeMinFunction(NumericSequenceExpression list);

  /**
   * Returns the target language script that computes the maximum value in a numeric sequence.
   *
   * @param list The numeric sequence to find the maximum of.
   * @return A numeric expression representing the maximum value.
   */
  public NumericExpression composeMaxFunction(NumericSequenceExpression list);

  /**
   * Returns the target language script that computes the average of a numeric sequence.
   *
   * @param list The numeric sequence to average.
   * @return A numeric expression representing the average value.
   */
  public NumericExpression composeAvgFunction(NumericSequenceExpression list);

  public NumericExpression composeStringLengthCalculation(StringExpression text);

  /**
   * Returns the target language script that extracts the year component from a date.
   *
   * @param date The date expression to extract the year from.
   * @return A numeric expression representing the year.
   */
  public NumericExpression composeYearFunction(DateExpression date);

  /**
   * Returns the target language script that extracts the month component from a date.
   *
   * @param date The date expression to extract the month from.
   * @return A numeric expression representing the month (1-12).
   */
  public NumericExpression composeMonthFunction(DateExpression date);

  /**
   * Returns the target language script that extracts the day component from a date.
   *
   * @param date The date expression to extract the day from.
   * @return A numeric expression representing the day of the month (1-31).
   */
  public NumericExpression composeDayFunction(DateExpression date);

  /**
   * Returns the target language script that extracts the hours component from a time.
   *
   * @param time The time expression to extract the hours from.
   * @return A numeric expression representing the hours (0-23).
   */
  public NumericExpression composeHoursFunction(TimeExpression time);

  /**
   * Returns the target language script that extracts the minutes component from a time.
   *
   * @param time The time expression to extract the minutes from.
   * @return A numeric expression representing the minutes (0-59).
   */
  public NumericExpression composeMinutesFunction(TimeExpression time);

  /**
   * Returns the target language script that extracts the seconds component from a time.
   *
   * @param time The time expression to extract the seconds from.
   * @return A numeric expression representing the seconds (0-59).
   */
  public NumericExpression composeSecondsFunction(TimeExpression time);

  /**
   * Returns the target language script that extracts the year component from a date-time, in
   * the timezone of the date-time.
   *
   * @param dateTime The date-time expression to extract the year from.
   * @return A numeric expression representing the year.
   */
  public NumericExpression composeYearFunction(DateTimeExpression dateTime);

  /**
   * Returns the target language script that extracts the month component from a date-time, in
   * the timezone of the date-time.
   *
   * @param dateTime The date-time expression to extract the month from.
   * @return A numeric expression representing the month (1-12).
   */
  public NumericExpression composeMonthFunction(DateTimeExpression dateTime);

  /**
   * Returns the target language script that extracts the day component from a date-time, in
   * the timezone of the date-time.
   *
   * @param dateTime The date-time expression to extract the day from.
   * @return A numeric expression representing the day of the month (1-31).
   */
  public NumericExpression composeDayFunction(DateTimeExpression dateTime);

  /**
   * Returns the target language script that extracts the hours component from a date-time, in
   * the timezone of the date-time.
   *
   * @param dateTime The date-time expression to extract the hours from.
   * @return A numeric expression representing the hours (0-23).
   */
  public NumericExpression composeHoursFunction(DateTimeExpression dateTime);

  /**
   * Returns the target language script that extracts the minutes component from a date-time, in
   * the timezone of the date-time.
   *
   * @param dateTime The date-time expression to extract the minutes from.
   * @return A numeric expression representing the minutes (0-59).
   */
  public NumericExpression composeMinutesFunction(DateTimeExpression dateTime);

  /**
   * Returns the target language script that extracts the seconds component from a date-time, in
   * the timezone of the date-time.
   *
   * @param dateTime The date-time expression to extract the seconds from.
   * @return A numeric expression representing the seconds, from 0 to less than 60, with the
   *         fractions of a second if the date-time has any.
   */
  public NumericExpression composeSecondsFunction(DateTimeExpression dateTime);

  /**
   * Returns the target language script that extracts the years component from a duration.
   *
   * @param duration The duration expression to extract the years from.
   * @return A numeric expression representing the years component.
   */
  public NumericExpression composeYearsFromDurationFunction(DurationExpression duration);

  /**
   * Returns the target language script that extracts the total months from a duration.
   *
   * @param duration The duration expression to extract the total months from.
   * @return A numeric expression representing the total months (years * 12 + months).
   */
  public NumericExpression composeMonthsFromDurationFunction(DurationExpression duration);

  /**
   * Returns the target language script that extracts the total days from a duration.
   *
   * @param duration The duration expression to extract the total days from.
   * @return A numeric expression representing the total days.
   */
  public NumericExpression composeDaysFromDurationFunction(DurationExpression duration);

  /**
   * Returns the target language script that computes the absolute value of a number.
   *
   * @param number The numeric expression whose absolute value is to be computed.
   * @return A numeric expression representing the absolute value.
   */
  public NumericExpression composeAbsFunction(NumericExpression number);

  /**
   * Returns the target language script that rounds a number to the nearest integer. A number exactly
   * half-way is rounded up, towards positive infinity: 2.5 gives 3, and -2.5 gives -2.
   *
   * @param number The numeric expression to round.
   * @return A numeric expression representing the rounded value.
   */
  public NumericExpression composeRoundFunction(NumericExpression number);

  /**
   * Returns the target language script that rounds a number to the given number of decimals, such as
   * 1.04 to 1 decimal, which gives 1.0. A number exactly half-way is rounded up, towards positive
   * infinity, as by {@link #composeRoundFunction(NumericExpression)}: 1.25 gives 1.3, and -1.25 gives
   * -1.2.
   *
   * @param number The numeric expression to round.
   * @param decimals The number of decimals to keep, 0 or more.
   * @return A numeric expression representing the rounded value.
   */
  public NumericExpression composeRoundFunction(NumericExpression number, int decimals);

  /**
   * Returns the target language script that rounds a number down (towards negative infinity).
   *
   * @param number The numeric expression to round down.
   * @return A numeric expression representing the rounded-down value.
   */
  public NumericExpression composeFloorFunction(NumericExpression number);

  /**
   * Returns the target language script that rounds a number up (towards positive infinity).
   *
   * @param number The numeric expression to round up.
   * @return A numeric expression representing the rounded-up value.
   */
  public NumericExpression composeCeilingFunction(NumericExpression number);

  // #endregion Numeric Functions -------------------------------------------

  // #region String Functions -----------------------------------------------

  public StringExpression composeStringConcatenation(List<StringExpression> list);

  public StringExpression composeStringJoin(StringSequenceExpression list, StringExpression separator);

  public BooleanExpression composeEndsWithCondition(StringExpression text,
      StringExpression endsWith);

  public BooleanExpression composeStartsWithCondition(StringExpression text,
      StringExpression startsWith);

  public BooleanExpression composeContainsCondition(StringExpression haystack,
      StringExpression needle);

  public StringExpression composeSubstringExtraction(StringExpression text,
      NumericExpression start);

  public StringExpression composeSubstringExtraction(StringExpression text, NumericExpression start,
      NumericExpression length);

  /**
   * Returns the target language script that extracts the part of the text before the first
   * occurrence of the delimiter. Returns an empty string if the delimiter is not found.
   *
   * @param text The text to search in.
   * @param delimiter The delimiter to search for.
   * @return The target language script for the substring before the delimiter.
   */
  public StringExpression composeSubstringBeforeFunction(StringExpression text,
      StringExpression delimiter);

  /**
   * Returns the target language script that extracts the part of the text after the first
   * occurrence of the delimiter. Returns an empty string if the delimiter is not found.
   *
   * @param text The text to search in.
   * @param delimiter The delimiter to search for.
   * @return The target language script for the substring after the delimiter.
   */
  public StringExpression composeSubstringAfterFunction(StringExpression text,
      StringExpression delimiter);

  /**
   * Returns the target language script that converts a number to its string representation.
   *
   * @param number The numeric expression to convert.
   * @return A string expression representing the converted value.
   */
  public StringExpression composeToStringConversion(NumericExpression number);

  /**
   * Returns the target language script that converts a boolean to its string representation.
   *
   * @param bool The boolean expression to convert.
   * @return A string expression representing the converted value.
   */
  public StringExpression composeToStringConversion(BooleanExpression bool);

  /**
   * Returns the target language script that converts a date to its string representation.
   *
   * @param date The date expression to convert.
   * @return A string expression representing the converted value.
   */
  public StringExpression composeToStringConversion(DateExpression date);

  /**
   * Returns the target language script that converts a time to its string representation.
   *
   * @param time The time expression to convert.
   * @return A string expression representing the converted value.
   */
  public StringExpression composeToStringConversion(TimeExpression time);

  /**
   * Returns the target language script that converts a date-time to its string representation:
   * the date, the letter T and the time, with fractions of a second if it has any, and its timezone
   * if it has one, such as {@code 2026-12-17T10:00:00Z} or {@code 2026-12-17T10:00:00}.
   *
   * @param dateTime The date-time expression to convert.
   * @return A string expression representing the converted value.
   */
  public StringExpression composeToStringConversion(DateTimeExpression dateTime);

  /**
   * Returns the target language script that converts a duration to its string representation.
   *
   * @param duration The duration expression to convert.
   * @return A string expression representing the converted value.
   */
  public StringExpression composeToStringConversion(DurationExpression duration);

  /**
   * Returns the target language script that converts the given text to upper case.
   * 
   * @since SDK 2.0.0
   * @see #composeToLowerCaseConversion(StringExpression)
   * 
   * @param text The text to be converted to upper case.
   * @return     The target language script that converts the text to upper case.
   */
  public StringExpression composeToUpperCaseConversion(StringExpression text);

  /**
   * Returns the target language script that converts the given text to lower case.
   * 
   * @since SDK 2.0.0
   * @see #composeToUpperCaseConversion(StringExpression)
   * 
   * @param text   The text to be converted to lower case.
   * @return       The target language script that converts the text to lower case.
   */
  public StringExpression composeToLowerCaseConversion(StringExpression text);

  /**
   * Returns the target language script that strips leading/trailing whitespace and collapses
   * internal whitespace sequences to a single space.
   *
   * @param text The text to normalize.
   * @return The target language script that normalizes whitespace in the text.
   */
  public StringExpression composeNormalizeSpaceFunction(StringExpression text);

  /**
   * Returns the target language script that removes leading and trailing whitespace from the text.
   *
   * @param text The text to trim.
   * @return The target language script that trims whitespace from both ends.
   */
  public StringExpression composeTrimFunction(StringExpression text);

  /**
   * Returns the target language script that removes leading whitespace from the text.
   *
   * @param text The text to trim.
   * @return The target language script that trims leading whitespace.
   */
  public StringExpression composeTrimLeftFunction(StringExpression text);

  /**
   * Returns the target language script that removes trailing whitespace from the text.
   *
   * @param text The text to trim.
   * @return The target language script that trims trailing whitespace.
   */
  public StringExpression composeTrimRightFunction(StringExpression text);

  /**
   * Returns the target language script that pads the text on the left with the given character
   * until it reaches the specified length. If the text is already at least the specified length,
   * it is returned unchanged.
   *
   * @param text The text to pad.
   * @param length The desired minimum length.
   * @param padChar The character to pad with.
   * @return The target language script that left-pads the text.
   */
  public StringExpression composePadLeftFunction(StringExpression text, NumericExpression length,
      StringExpression padChar);

  /**
   * Returns the target language script that pads the text on the right with the given character
   * until it reaches the specified length. If the text is already at least the specified length,
   * it is returned unchanged.
   *
   * @param text The text to pad.
   * @param length The desired minimum length.
   * @param padChar The character to pad with.
   * @return The target language script that right-pads the text.
   */
  public StringExpression composePadRightFunction(StringExpression text, NumericExpression length,
      StringExpression padChar);

  /**
   * Returns the target language script that repeats the text the specified number of times.
   *
   * @param text The text to repeat.
   * @param count The number of repetitions.
   * @return The target language script that repeats the text.
   */
  public StringExpression composeRepeatFunction(StringExpression text, NumericExpression count);

  /**
   * Returns the target language script that replaces all occurrences of a literal search string
   * with the replacement string.
   *
   * @param text The text to search in.
   * @param search The literal string to search for.
   * @param replacement The replacement string.
   * @return The target language script that performs literal replacement.
   */
  public StringExpression composeReplaceFunction(StringExpression text, StringExpression search,
      StringExpression replacement);

  /**
   * Returns the target language script that replaces all matches of a regular expression pattern
   * with the replacement string. The pattern uses the EFX regex profile.
   *
   * @param text The text to search in.
   * @param pattern The regex pattern to match.
   * @param replacement The replacement string (may use capture group references).
   * @return The target language script that performs regex replacement.
   */
  public StringExpression composeReplaceRegexFunction(StringExpression text,
      StringExpression pattern, StringExpression replacement);

  /**
   * Composes a URL-encoding function call in the target language.
   *
   * @param text The string to URL-encode.
   * @return The target language script that URL-encodes the string.
   */
  public StringExpression composeUrlEncodeFunction(StringExpression text);

  /**
   * Composes a capitalize-first function call in the target language.
   * Converts the first character of the string to upper case.
   *
   * @param text The string whose first character to capitalize.
   * @return The target language script that capitalizes the first character.
   */
  public StringExpression composeCapitalizeFirstFunction(StringExpression text);

  /**
   * Gets the target language script that retrieves the preferred language ID
   * out of the languages available in the given field.
   * 
   * The function is intended to be used in a predicate to select the text in the preferred
   * language. The function's implementation will typically have to depend on a runtime call 
   * to a runtime library function that retrieves the language identifiers that are preferred
   * for the current visualisation.
   * 
   * @since SDK 2.0.0 
   * @see #getTextInPreferredLanguage(PathExpression)
   * 
   * @param fieldReference  The multilingual text field.
   * @return The target language script that retrieves the preferred language ID.
   */
  public StringExpression getPreferredLanguage(final PathExpression fieldReference);

  /**
   * Given a reference to a multilingual field, this function should generate the target language script
   * that returns the text value of the field in the preferred language.
   * 
   * In EFX-2 the template author calls this explicitly, through the
   * {@code preferred-language-text} function. EFX-1 has no such function, so template
   * translation applies it implicitly to every multilingual field it renders.
   * 
   * @since SDK 2.0.0
   * @see #getPreferredLanguage(PathExpression)
   * 
   * @param fieldReference  The multilingual text field.
   * @return The target language script that retrieves the field's text in the preferred language.
   */
  public StringExpression getTextInPreferredLanguage(final PathExpression fieldReference);

  // #endregion String Functions ----------------------------------------------

  // #region Boolean Functions ------------------------------------------------

  public BooleanExpression composeExistsCondition(PathExpression reference);

  /**
   * Returns the target language script that converts a number to a boolean.
   * Typically {@code 0} maps to {@code FALSE} and any non-zero value maps to {@code TRUE}.
   *
   * @param number The numeric expression to convert.
   * @return A boolean expression representing the converted value.
   */
  public BooleanExpression composeToBooleanConversion(NumericExpression number);

  /**
   * Uniqueness check for EFX 1 syntax.
   *
   * This method supports the limited uniqueness syntax available in EFX 1.
   * It is used exclusively by the EFX 1 translator and is kept for backward
   * compatibility with EFX 1.
   *
   * EFX 2 does not use this method. EFX 2's stricter type checking enables
   * more powerful uniqueness syntax, supported by the typed overloads below.
   *
   * @param needle The value to check for uniqueness
   * @param haystack The collection to search within
   * @return A boolean expression evaluating to true if needle appears exactly once in haystack
   */
  public BooleanExpression composeUniqueValueCondition(PathExpression needle,
      PathExpression haystack);

  // Typed uniqueness conditions (EFX 2)
  public BooleanExpression composeUniqueValueCondition(StringExpression needle,
      StringSequenceExpression haystack);

  public BooleanExpression composeUniqueValueCondition(NumericExpression needle,
      NumericSequenceExpression haystack);

  public BooleanExpression composeUniqueValueCondition(BooleanExpression needle,
      BooleanSequenceExpression haystack);

  public BooleanExpression composeUniqueValueCondition(DateExpression needle,
      DateSequenceExpression haystack);

  public BooleanExpression composeUniqueValueCondition(TimeExpression needle,
      TimeSequenceExpression haystack);

  public BooleanExpression composeUniqueValueCondition(DateTimeExpression needle,
      DateTimeSequenceExpression haystack);

  public BooleanExpression composeUniqueValueCondition(DurationExpression needle,
      DurationSequenceExpression haystack);

  /**
   * Returns the target language script that checks whether two sequences contain the same
   * elements, regardless of order.
   *
   * @param one The first sequence.
   * @param two The second sequence.
   * @return A boolean expression that is true when the two sequences are equal.
   */
  public BooleanExpression composeSequenceEqualFunction(SequenceExpression one,
      SequenceExpression two);

  /**
   * Returns the target language script that checks whether a sequence is empty
   * (contains no elements).
   *
   * @param sequence The sequence to check.
   * @return A boolean expression that is true when the sequence is empty.
   */
  public BooleanExpression composeEmptySequenceCondition(SequenceExpression sequence);

  /**
   * Returns the target language script that checks whether all values in a sequence are
   * distinct (i.e. the sequence has no duplicate values).
   *
   * @param sequence The sequence to check.
   * @return A boolean expression that is true when all values are distinct.
   */
  public BooleanExpression composeIsDistinctCondition(SequenceExpression sequence);

  // #endregion Boolean Functions --------------------------------------------

  // #region Date Functions ---------------------------------------------------

  /**
   * Returns the target language script that converts a string to a date.
   *
   * @param pop The string expression to convert.
   * @return A date expression representing the converted value.
   */
  public DateExpression composeToDateConversion(StringExpression pop);

  public DateExpression composeAddition(final DateExpression date,
      final DurationExpression duration);

  public DateExpression composeSubtraction(final DateExpression date,
      final DurationExpression duration);

  /**
   * Returns the current date as a date expression in the target language.
   *
   * @return A date expression representing today's date.
   */
  public DateExpression getCurrentDate();

  //#endregion Date Functions -------------------------------------------------

  // #region Time Functions ---------------------------------------------------

  /**
   * Returns the target language script that converts a string to a time.
   *
   * @param pop The string expression to convert.
   * @return A time expression representing the converted value.
   */
  public TimeExpression composeToTimeConversion(StringExpression pop);

  /**
   * Returns the current time as a time expression in the target language.
   *
   * @return A time expression representing the current time.
   */
  public TimeExpression getCurrentTime();

  // #endregion Time Functions ------------------------------------------------

  // #region Date-time Functions ----------------------------------------------

  /**
   * Returns the target language script that joins a date and a time into a date-time. The
   * date-time has the timezone of the time: the timezone of the date is always ignored, also when
   * the two differ. When the date or the time is missing, there is no date-time.
   *
   * @param date The date.
   * @param time The time of that date.
   * @return A date-time expression representing the moment.
   */
  public DateTimeExpression composeDateTime(DateExpression date, TimeExpression time);

  /**
   * Returns the current moment as a date-time expression in the target language.
   *
   * @return A date-time expression representing the current date and time.
   */
  public DateTimeExpression getCurrentDateTime();

  /**
   * Returns the target language script that converts a string to a date-time. The string has the
   * date, the letter T and the time, optionally with fractions of a second and a timezone, such as
   * {@code 2026-12-17T10:00:00Z} or {@code 2026-12-17T10:00:00.5}.
   *
   * @param text The string expression to convert.
   * @return A date-time expression representing the converted value.
   */
  public DateTimeExpression composeToDateTimeConversion(StringExpression text);

  /**
   * Returns the target language script that moves a date-time forward by a duration. A duration in
   * years and months moves it by that number of months, and keeps the day of the month, or gives
   * the last day of the month when that day does not exist: 31 January plus one month is the last
   * day of February. Any other duration moves it by that period of time, hours, minutes and seconds
   * included. The result keeps the timezone of the date-time.
   *
   * @param dateTime The date-time to move.
   * @param duration The duration to add. A negative duration moves the date-time back.
   * @return A date-time expression representing the moved moment.
   */
  public DateTimeExpression composeAddition(DateTimeExpression dateTime,
      DurationExpression duration);

  /**
   * Returns the target language script that moves a date-time back by a duration, as
   * {@link #composeAddition(DateTimeExpression, DurationExpression)} moves it forward.
   *
   * @param dateTime The date-time to move.
   * @param duration The duration to subtract. A negative duration moves the date-time forward.
   * @return A date-time expression representing the moved moment.
   */
  public DateTimeExpression composeSubtraction(DateTimeExpression dateTime,
      DurationExpression duration);

  // #endregion Date-time Functions -------------------------------------------

  // #region Duration Functions -----------------------------------------------

  /**
   * Returns the target language script that converts a string to a day-time duration
   * (e.g. {@code "P3DT4H"} for 3 days and 4 hours).
   *
   * @param text The string expression to convert.
   * @return A duration expression representing the converted value.
   */
  public DurationExpression composeToDayTimeDurationConversion(StringExpression text);

  /**
   * Returns the target language script that converts a duration to a day-time duration. A day-time
   * duration keeps its days, hours, minutes and seconds. A year-month duration has none of these, so
   * it gives a duration of zero.
   *
   * @param duration The duration expression to convert.
   * @return A duration expression representing the converted value.
   */
  public DurationExpression composeToDayTimeDurationConversion(DurationExpression duration);

  /**
   * Returns the target language script that converts a string to a year-month duration
   * (e.g. {@code "P2Y3M"} for 2 years and 3 months).
   *
   * @param text The string expression to convert.
   * @return A duration expression representing the converted value.
   */
  public DurationExpression composeToYearMonthDurationConversion(StringExpression text);

  public DurationExpression composeSubtraction(DateExpression startDate, DateExpression endDate);

  /**
   * Returns the target language script that gives the time between two date-times, as a
   * day-time duration.
   *
   * @param start The earlier date-time.
   * @param end The later date-time.
   * @return A duration expression, negative when the start is after the end.
   */
  public DurationExpression composeSubtraction(DateTimeExpression start, DateTimeExpression end);

  public StringExpression composeNumberFormatting(NumericExpression number,
      StringExpression format);

  /**
   * Formats a date using a short locale-aware format (e.g. 15/02/2026).
   *
   * @param date The date expression to format.
   * @return A string expression representing the formatted date.
   */
  public StringExpression composeFormatDateShort(DateExpression date);

  /**
   * Formats a date using a medium locale-aware format with abbreviated month name
   * (e.g. 15 Feb 2026).
   *
   * @param date The date expression to format.
   * @return A string expression representing the formatted date.
   */
  public StringExpression composeFormatDateMedium(DateExpression date);

  /**
   * Formats a date using a long locale-aware format with full month name
   * (e.g. 15 February 2026).
   *
   * @param date The date expression to format.
   * @return A string expression representing the formatted date.
   */
  public StringExpression composeFormatDateLong(DateExpression date);

  /**
   * Formats a time using a short locale-aware format (e.g. 14:30 CET).
   *
   * @param time The time expression to format.
   * @return A string expression representing the formatted time.
   */
  public StringExpression composeFormatTimeShort(TimeExpression time);

  /**
   * Formats a time using a medium locale-aware format with seconds (e.g. 14:30:00).
   *
   * @param time The time expression to format.
   * @return A string expression representing the formatted time.
   */
  public StringExpression composeFormatTimeMedium(TimeExpression time);

  /**
   * Formats a time using a long locale-aware format with seconds and timezone
   * (e.g. 14:30:00 CET).
   *
   * @param time The time expression to format.
   * @return A string expression representing the formatted time.
   */
  public StringExpression composeFormatTimeLong(TimeExpression time);

  /**
   * Formats a date-time as the short format of its date followed by the short format of its time
   * (e.g. 15/02/2026 14:30 +01:00).
   *
   * @param dateTime The date-time expression to format.
   * @return A string expression representing the formatted date-time.
   */
  public StringExpression composeFormatDateTimeShort(DateTimeExpression dateTime);

  /**
   * Formats a date-time as the medium format of its date followed by the medium format of its time
   * (e.g. 15 Feb 2026 14:30:00).
   *
   * @param dateTime The date-time expression to format.
   * @return A string expression representing the formatted date-time.
   */
  public StringExpression composeFormatDateTimeMedium(DateTimeExpression dateTime);

  /**
   * Formats a date-time as the long format of its date followed by the long format of its time
   * (e.g. 15 February 2026 14:30:00 +01:00).
   *
   * @param dateTime The date-time expression to format.
   * @return A string expression representing the formatted date-time.
   */
  public StringExpression composeFormatDateTimeLong(DateTimeExpression dateTime);

  public DurationExpression composeMultiplication(final NumericExpression number,
      final DurationExpression duration);

  /**
   * Returns the target language script that divides a duration by another, such as a duration by
   * one day to give its number of days, with decimals.
   *
   * @param dividend The duration to divide.
   * @param divisor The duration to divide it by, of the same kind (days and times, or years and
   *        months).
   * @return A numeric expression representing how many times the divisor fits in the dividend.
   */
  public NumericExpression composeDivision(final DurationExpression dividend,
      final DurationExpression divisor);

  public DurationExpression composeAddition(final DurationExpression left,
      final DurationExpression right);

  public DurationExpression composeSubtraction(final DurationExpression left,
      final DurationExpression right);

  // #endregion Duration Functions --------------------------------------------

  // #region Sequence Functions --------------------------------------------

  /**
   * Returns the target language script that removes duplicate values from a sequence,
   * preserving only distinct values.
   *
   * @param <T>      The type of the sequence expression.
   * @param list     The sequence to remove duplicates from.
   * @param listType The class of the sequence expression type.
   * @return A sequence containing only the distinct values.
   */
  public <T extends SequenceExpression> T composeDistinctValuesFunction(
      T list, Class<T> listType);

  /**
   * Returns the target language script that counts the number of duplicate values in a sequence.
   *
   * @param sequence The sequence to count duplicates in.
   * @return A numeric expression representing the number of duplicate values.
   */
  public NumericExpression composeCountDuplicatesFunction(SequenceExpression sequence);

  /**
   * Returns the target language script that extracts the duplicate values from a sequence.
   *
   * @param <T>      The type of the sequence expression.
   * @param list     The sequence to extract duplicates from.
   * @param listType The class of the sequence expression type.
   * @return A sequence containing only the values that appear more than once.
   */
  public <T extends SequenceExpression> T composeGetDuplicatesFunction(
      T list, Class<T> listType);

  /**
   * Returns the target language script that computes the union of two sequences
   * (all values from both, with duplicates removed).
   *
   * @param <T>      The type of the sequence expression.
   * @param listOne  The first sequence.
   * @param listTwo  The second sequence.
   * @param listType The class of the sequence expression type.
   * @return A sequence containing the union of both sequences.
   */
  public <T extends SequenceExpression> T composeUnionFunction(T listOne,
      T listTwo, Class<T> listType);

  /**
   * Returns the target language script that computes the intersection of two sequences
   * (only values present in both).
   *
   * @param <T>      The type of the sequence expression.
   * @param listOne  The first sequence.
   * @param listTwo  The second sequence.
   * @param listType The class of the sequence expression type.
   * @return A sequence containing only the values present in both sequences.
   */
  public <T extends SequenceExpression> T composeIntersectFunction(T listOne,
      T listTwo, Class<T> listType);

  /**
   * Returns the target language script that computes the difference of two sequences
   * (values in the first sequence that are not in the second).
   *
   * @param <T>      The type of the sequence expression.
   * @param listOne  The first sequence.
   * @param listTwo  The second sequence.
   * @param listType The class of the sequence expression type.
   * @return A sequence containing values from the first sequence not present in the second.
   */
  public <T extends SequenceExpression> T composeExceptFunction(T listOne,
      T listTwo, Class<T> listType);

  /**
   * Returns the target language script that sorts a sequence in ascending order.
   *
   * @param <T>      The type of the sequence expression.
   * @param list     The sequence to sort.
   * @param listType The class of the sequence expression type.
   * @return A sorted sequence.
   */
  public <T extends SequenceExpression> T composeSortFunction(T list, Class<T> listType);

  /**
   * Returns the target language script that reverses the order of elements in a sequence.
   *
   * @param <T>      The type of the sequence expression.
   * @param list     The sequence to reverse.
   * @param listType The class of the sequence expression type.
   * @return A reversed sequence.
   */
  public <T extends SequenceExpression> T composeReverseFunction(T list, Class<T> listType);

  /**
   * Returns the target language script that extracts a contiguous subsequence starting
   * at the given position, through the end of the sequence.
   *
   * @param <T>      The type of the sequence expression.
   * @param list     The source sequence.
   * @param start    The 1-based starting position.
   * @param listType The class of the sequence expression type.
   * @return A subsequence from the starting position to the end.
   */
  public <T extends SequenceExpression> T composeSubsequenceFunction(T list,
      NumericExpression start, Class<T> listType);

  /**
   * Returns the target language script that extracts a contiguous subsequence of the
   * given length, starting at the given position.
   *
   * @param <T>      The type of the sequence expression.
   * @param list     The source sequence.
   * @param start    The 1-based starting position.
   * @param length   The maximum number of elements to extract.
   * @param listType The class of the sequence expression type.
   * @return A subsequence of the given length starting at the given position.
   */
  public <T extends SequenceExpression> T composeSubsequenceFunction(T list,
      NumericExpression start, NumericExpression length, Class<T> listType);

  /**
   * Returns the target language script that finds the 1-based position of the first occurrence of a
   * value within a sequence. Returns 0 if the value is not found.
   *
   * @param list  The sequence to search in.
   * @param value The value to search for.
   * @return A numeric expression with the 1-based position of the first occurrence, or 0 if not
   *         found.
   */
  public NumericExpression composeIndexOfFunction(SequenceExpression list,
      ScalarExpression value);

  /**
   * Returns the target language script that splits a string into a sequence of substrings
   * using the given literal delimiter.
   *
   * @param text The text to split.
   * @param delimiter The literal delimiter to split on.
   * @return A string sequence expression with the split parts.
   */
  public StringSequenceExpression composeSplitFunction(StringExpression text,
      StringExpression delimiter);

  /**
   * Returns the target language script that finds the 1-based position of the first occurrence
   * of a substring within a string. Returns 0 if the substring is not found.
   *
   * @param text The text to search in.
   * @param substring The substring to search for.
   * @return A numeric expression with the 1-based position, or 0 if not found.
   */
  public NumericExpression composeIndexOfSubstringFunction(StringExpression text,
      StringExpression substring);

  /**
   * Returns the target language script that retrieves the element at a given position
   * in a sequence.
   *
   * @param <T>   The scalar type of the elements in the sequence.
   * @param list  The sequence to index into.
   * @param index The 1-based position of the element to retrieve.
   * @param type  The class of the scalar expression type.
   * @return The element at the given position.
   */
  public <T extends ScalarExpression> T composeIndexer(SequenceExpression list,
      NumericExpression index, Class<T> type);

  // #endregion Sequence Functions -----------------------------------------

  // #region Function Invocation ------------------------------------------

  /**
   * Composes a function invocation expression with the specified function name, parameters, 
   * and return type.
   *
   * @param <T> The type of the resulting expression, which must extend {@link TypedExpression}.
   * @param functionName The name of the function to be invoked.
   * @param parameters A list of parameters to be passed to the function, each of which must 
   *                   extend {@link TypedExpression}.
   * @param type The class object representing the expected return type of the function invocation.
   * @return An expression that will invoke the function at runtime.
   */
  public <T extends TypedExpression> T composeFunctionInvocation(String functionName,
          List<? extends TypedExpression> parameters, Class<T> type);

  /**
   * Composes the raw dynamic function call expression. Dynamic functions are external
   * functions that delegate to a REST API at validation runtime.
   * The function returns a tri-state integer (1 = true, 0 = false, -1 = error).
   * The returned expression is used as the value of a Schematron &lt;let&gt; variable.
   *
   * @param endpointName The name of the API endpoint to call.
   * @param apiName The name of the dynamic function.
   * @param arguments The evaluated arguments to pass to the function.
   * @return A numeric expression representing the raw dynamic function call (without error handling).
   */
  default NumericExpression composeDynamicFunction(String endpointName, String apiName,
      List<? extends TypedExpression> arguments) {
    throw new UnsupportedOperationException(
        "This translator does not support dynamic rules. "
        + "Override composeDynamicFunction() in " + this.getClass().getSimpleName()
        + " to enable dynamic function calling.");
  }

  // #endregion Function Invocation -----------------------------------------
}
