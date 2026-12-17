package eu.europa.ted.efx.sdk2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import eu.europa.ted.efx.EfxTranslator;
import eu.europa.ted.efx.exceptions.ThrowingErrorListener;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.mock.DependencyFactoryMock;

class EfxComputeDependencyExtractorTest {

  private static final String SDK_VERSION = "eforms-sdk-2.0";

  private static Set<String> extract(final String expression) {
    try {
      return EfxTranslator.extractComputeDependencies(DependencyFactoryMock.INSTANCE, SDK_VERSION,
          expression);
    } catch (InstantiationException e) {
      throw new RuntimeException(e);
    }
  }

  // #region: Context dependencies ---------------------------------------------

  @Test
  void testFieldContext() {
    Set<String> deps = extract("WITH BT-00-Text COMPUTE ALWAYS");
    assertTrue(deps.contains("BT-00-Text"));
  }

  @Test
  void testNodeContext() {
    Set<String> deps = extract("WITH ND-Root COMPUTE ALWAYS");
    assertTrue(deps.contains("ND-Root"));
  }

  @Test
  void testFieldContext_ComputeSyntax() {
    Set<String> deps = extract("WITH BT-00-Text COMPUTE ALWAYS");
    assertTrue(deps.contains("BT-00-Text"));
  }

  @Test
  void testNodeContext_ComputeSyntax() {
    Set<String> deps = extract("WITH ND-Root COMPUTE ALWAYS");
    assertTrue(deps.contains("ND-Root"));
  }

  // #endregion: Context dependencies

  // #region: Expression field references --------------------------------------

  @Test
  void testFieldReferenceInExpression() {
    Set<String> deps = extract("WITH ND-Root COMPUTE BT-00-Text is present");
    assertEquals(Set.of("ND-Root", "BT-00-Text"), deps);
  }

  @Test
  void testMultipleFieldReferences() {
    Set<String> deps = extract("WITH ND-Root COMPUTE BT-00-Text == BT-00-Number");
    assertEquals(Set.of("ND-Root", "BT-00-Text", "BT-00-Number"), deps);
  }

  @Test
  void testAbsoluteFieldReference() {
    Set<String> deps = extract("WITH ND-Root COMPUTE /BT-00-Text is present");
    assertEquals(Set.of("ND-Root", "BT-00-Text"), deps);
  }

  @Test
  void testFieldReferenceWithContextOverride() {
    Set<String> deps = extract("WITH ND-Root COMPUTE for context:$c in ND-Root return $c::BT-00-Text is present");
    assertTrue(deps.contains("ND-Root"));
    assertTrue(deps.contains("BT-00-Text"));
  }

  /** {@code :dateTime} also reads the field paired with the field it names. */
  @Test
  void testDateTimeOfATimeField_DependsOnItsDateField() {
    assertEquals(Set.of("ND-Root", "BT-00-StartTime", "BT-00-StartDate"),
        extract("WITH ND-Root COMPUTE BT-00-StartTime:dateTime < current-date-time()"));
  }

  @Test
  void testDateTimeOfADateFieldWithAPredicate_DependsOnItsTimeField() {
    assertEquals(Set.of("ND-Root", "BT-13-Date", "BT-13-Time"),
        extract("WITH ND-Root COMPUTE count(BT-13-Date[BT-13-Date > 2020-01-01Z]:dateTime)"));
  }

  @Test
  void testDateTimeOfAFieldWithoutPair_DependsOnTheFieldOnly() {
    assertEquals(Set.of("ND-Root", "BT-00-EndTime"),
        extract("WITH ND-Root COMPUTE BT-00-EndTime:dateTime"));
  }

  /** A linked field property reads the field linked to the privacy settings of the field. */
  @Test
  void testPublicationDate_DependsOnThePublicationDateField() {
    assertEquals(Set.of("ND-Root", "BT-00-Text-In-Repeatable-Node", "BT-198-notice"),
        extract("WITH ND-Root COMPUTE count(BT-00-Text-In-Repeatable-Node:publicationDate)"));
  }

  @Test
  void testJustificationCode_DependsOnTheJustificationCodeField() {
    assertEquals(Set.of("ND-Root", "BT-00-Text-In-Repeatable-Node", "BT-197-notice"),
        extract("WITH ND-Root COMPUTE count(BT-00-Text-In-Repeatable-Node:justificationCode)"));
  }

  @Test
  void testJustificationDescription_DependsOnTheJustificationDescriptionField() {
    assertEquals(Set.of("ND-Root", "BT-00-Text-In-Repeatable-Node", "BT-196-notice"),
        extract("WITH ND-Root COMPUTE count(BT-00-Text-In-Repeatable-Node:justificationDescription)"));
  }

  /** {@code :wasWithheld} reads the field that lists the privacy codes withheld. */
  @Test
  void testWasWithheld_DependsOnThePrivacyCodeField() {
    assertEquals(Set.of("ND-RepeatableNode", "BT-00-Text-In-Repeatable-Node", "BT-195-notice"),
        extract("WITH ND-RepeatableNode COMPUTE BT-00-Text-In-Repeatable-Node:wasWithheld"));
  }

  /** {@code :isWithheld} also reads the date from which the field can be published. */
  @Test
  void testIsWithheld_DependsOnThePrivacyCodeAndPublicationDateFields() {
    assertEquals(
        Set.of("ND-RepeatableNode", "BT-00-Text-In-Repeatable-Node", "BT-195-notice", "BT-198-notice"),
        extract("WITH ND-RepeatableNode COMPUTE BT-00-Text-In-Repeatable-Node:isWithheld"));
  }

  @Test
  void testIsDisclosed_DependsOnThePrivacyCodeAndPublicationDateFields() {
    assertEquals(
        Set.of("ND-RepeatableNode", "BT-00-Text-In-Repeatable-Node", "BT-195-notice", "BT-198-notice"),
        extract("WITH ND-RepeatableNode COMPUTE BT-00-Text-In-Repeatable-Node:isDisclosed"));
  }

  @Test
  void testIsMasked_DependsOnThePrivacyCodeField() {
    assertEquals(Set.of("ND-RepeatableNode", "BT-00-Text-In-Repeatable-Node", "BT-195-notice"),
        extract("WITH ND-RepeatableNode COMPUTE BT-00-Text-In-Repeatable-Node:isMasked"));
  }

  /** A privacy property of a field with a withholding condition also reads the fields of the condition. */
  @Test
  void testWasWithheldOfAFieldWithAWithholdingCondition_DependsOnTheFieldsOfTheCondition() {
    assertEquals(
        Set.of("ND-RepeatableNode", "BT-00-Conditional-In-Repeatable-Node", "BT-195-notice",
            "BT-00-Text-In-Repeatable-Node"),
        extract("WITH ND-RepeatableNode COMPUTE BT-00-Conditional-In-Repeatable-Node:wasWithheld"));
  }

  @Test
  void testIsMaskedOfAFieldWithAWithholdingCondition_DependsOnTheFieldsOfTheCondition() {
    assertEquals(
        Set.of("ND-RepeatableNode", "BT-00-Conditional-In-Repeatable-Node", "BT-195-notice",
            "BT-00-Text-In-Repeatable-Node"),
        extract("WITH ND-RepeatableNode COMPUTE BT-00-Conditional-In-Repeatable-Node:isMasked"));
  }

  @Test
  void testIsDisclosedOfAFieldWithAWithholdingCondition_DependsOnTheFieldsOfTheCondition() {
    assertEquals(
        Set.of("ND-RepeatableNode", "BT-00-Conditional-In-Repeatable-Node", "BT-195-notice",
            "BT-198-notice", "BT-00-Text-In-Repeatable-Node"),
        extract("WITH ND-RepeatableNode COMPUTE BT-00-Conditional-In-Repeatable-Node:isDisclosed"));
  }

  /** A field that the SDK does not know is collected as written: the translation reports it. */
  @Test
  void testPrivacyPropertyOfAnUnknownField_DependsOnTheFieldWritten() {
    assertEquals(Set.of("ND-Root", "BT-99-Unknown"),
        extract("WITH ND-Root COMPUTE BT-99-Unknown:isWithheld"));
  }

  /** Without the symbols of the SDK, only the identifiers written are collected. */
  @Test
  void testWithoutSymbols_OnlyTheIdentifiersWrittenAreCollected() {
    assertEquals(Set.of("ND-RepeatableNode", "BT-00-Conditional-In-Repeatable-Node", "BT-00-Amount-In-Repeatable-Node"),
        new EfxComputeDependencyExtractor(null, ThrowingErrorListener.INSTANCE).extractDependencies(
            "WITH ND-RepeatableNode COMPUTE BT-00-Conditional-In-Repeatable-Node:isWithheld"
                + " and BT-00-Amount-In-Repeatable-Node/@currencyID == 'EUR'"));
  }

  /**
   * A withholding condition must not use a privacy property. If the SDK does, the condition is not
   * read again while it is being read: here two conditions use properties of each other's fields.
   */
  @Test
  void testWithholdingConditionsThatUseEachOther_AreReadOnce() {
    final SymbolResolver resolver = resolverWithConditions(Map.of(
        "BT-00-Conditional-In-Repeatable-Node",
        "WITH BT-00-Conditional-In-Repeatable-Node COMPUTE BT-00-Conditional-Code-In-Repeatable-Node:wasWithheld",
        "BT-00-Conditional-Code-In-Repeatable-Node",
        "WITH BT-00-Conditional-Code-In-Repeatable-Node COMPUTE BT-00-Conditional-In-Repeatable-Node:isMasked"));
    assertEquals(
        Set.of("ND-RepeatableNode", "BT-00-Conditional-In-Repeatable-Node",
            "BT-00-Conditional-Code-In-Repeatable-Node", "BT-195-notice"),
        new EfxComputeDependencyExtractor(resolver, ThrowingErrorListener.INSTANCE).extractDependencies(
            "WITH ND-RepeatableNode COMPUTE BT-00-Conditional-In-Repeatable-Node:wasWithheld"));
  }

  /**
   * A withholding condition that cannot be parsed is an error of the SDK, which the translation
   * reports: it is not reported as a syntax error of the expression read, and nothing is collected
   * from it.
   */
  @Test
  void testWithholdingConditionThatCannotBeParsed_IsNotReportedToTheCaller() {
    final SymbolResolver resolver = resolverWithConditions(Map.of(
        "BT-00-Conditional-In-Repeatable-Node",
        "WITH BT-00-Conditional-In-Repeatable-Node COMPUTE BT-00-Number =="));
    final List<String> syntaxErrors = new ArrayList<>();
    final BaseErrorListener collecting = new BaseErrorListener() {
      @Override
      public void syntaxError(final Recognizer<?, ?> recognizer, final Object offendingSymbol,
          final int line, final int charPositionInLine, final String msg,
          final RecognitionException e) {
        syntaxErrors.add(msg);
      }
    };
    assertEquals(
        Set.of("ND-RepeatableNode", "BT-00-Conditional-In-Repeatable-Node", "BT-195-notice"),
        new EfxComputeDependencyExtractor(resolver, collecting).extractDependencies(
            "WITH ND-RepeatableNode COMPUTE BT-00-Conditional-In-Repeatable-Node:wasWithheld"));
    assertEquals(List.of(), syntaxErrors);
  }

  /** Whether a field can be withheld, and its privacy code, come from the SDK, not from the notice. */
  @Test
  void testIsWithholdableAndPrivacyCode_DependOnTheFieldOnly() {
    assertEquals(Set.of("ND-Root", "BT-00-Text-In-Repeatable-Node"),
        extract("WITH ND-Root COMPUTE BT-00-Text-In-Repeatable-Node:isWithholdable"
            + " and BT-00-Text-In-Repeatable-Node:privacyCode == 'test-priv'"));
  }

  /** An attribute step reads the field of the attribute. */
  @Test
  void testAttributeOfAField_DependsOnTheFieldOfTheAttribute() {
    assertEquals(Set.of("ND-Root", "BT-00-Amount", "BT-00-Amount-Currency"),
        extract("WITH ND-Root COMPUTE BT-00-Amount/@currencyID == 'EUR'"));
  }

  @Test
  void testAttributeOfAFieldWithAPredicate_DependsOnTheFieldOfTheAttribute() {
    assertEquals(Set.of("ND-Root", "BT-00-Duration", "BT-00-Number", "BT-00-Duration-Unit"),
        extract("WITH ND-Root COMPUTE BT-00-Duration[BT-00-Number > 0]/@unitCode == 'DAY'"));
  }

  /**
   * After a linked field property, the attribute is read from the linked field: here the publication
   * date field, which has no attribute field, and not the amount written.
   */
  @Test
  void testAttributeAfterALinkedFieldProperty_IsReadFromTheLinkedField() {
    assertEquals(Set.of("ND-Root", "BT-00-Amount-In-Repeatable-Node", "BT-198-notice"),
        extract("WITH ND-Root COMPUTE count(BT-00-Amount-In-Repeatable-Node:publicationDate/@currencyID)"));
  }

  /**
   * After a linked field property, the attribute is read from the linked field: here the listName of
   * the justification code field, whose attribute field the SDK has.
   */
  @Test
  void testAttributeOfALinkedField_DependsOnTheAttributeFieldOfTheLinkedField() {
    final SymbolResolver resolver = resolverWith(
        resolverWith(DependencyFactoryMock.INSTANCE.createSymbolResolver(SDK_VERSION, ""),
            "getAttributeFieldIdOfField", Map.of("BT-197-notice", "BT-197-notice-List")),
        "getAttributeNameFromAttributeField", Map.of("BT-197-notice-List", "listName"));
    assertEquals(
        Set.of("ND-Root", "BT-00-Code-In-Repeatable-Node", "BT-197-notice", "BT-197-notice-List"),
        new EfxComputeDependencyExtractor(resolver, ThrowingErrorListener.INSTANCE).extractDependencies(
            "WITH ND-Root COMPUTE count(BT-00-Code-In-Repeatable-Node:justificationCode/@listName)"));
  }

  /** An attribute step with a syntax error is reported, and the fields written are collected. */
  @Test
  void testAttributeStepWithASyntaxError_IsReportedWithoutFailing() {
    final List<String> syntaxErrors = new ArrayList<>();
    final BaseErrorListener collecting = new BaseErrorListener() {
      @Override
      public void syntaxError(final Recognizer<?, ?> recognizer, final Object offendingSymbol,
          final int line, final int charPositionInLine, final String msg,
          final RecognitionException e) {
        syntaxErrors.add(msg);
      }
    };
    final Set<String> deps = new EfxComputeDependencyExtractor(
        DependencyFactoryMock.INSTANCE.createSymbolResolver(SDK_VERSION, ""), collecting)
        .extractDependencies("WITH ND-Root COMPUTE count(BT-00-Amount/@");
    assertTrue(deps.contains("BT-00-Amount"), deps.toString());
    assertTrue(!syntaxErrors.isEmpty());
  }

  /** After a linked field property, :dateTime pairs the linked field, not the field written. */
  @Test
  void testDateTimeOfALinkedField_DependsOnThePairOfTheLinkedField() {
    final SymbolResolver resolver = resolverWith(
        DependencyFactoryMock.INSTANCE.createSymbolResolver(SDK_VERSION, ""),
        "getTimeFieldIdOfDateField", Map.of("BT-198-notice", "BT-198-notice-Time"));
    assertEquals(
        Set.of("ND-Root", "BT-00-Text-In-Repeatable-Node", "BT-198-notice", "BT-198-notice-Time"),
        new EfxComputeDependencyExtractor(resolver, ThrowingErrorListener.INSTANCE).extractDependencies(
            "WITH ND-Root COMPUTE count(BT-00-Text-In-Repeatable-Node:publicationDate:dateTime)"));
  }

  /** A codelist reference with a syntax error is reported, and the fields written are collected. */
  @Test
  void testCodelistReferenceWithASyntaxError_IsReportedWithoutFailing() {
    final List<String> syntaxErrors = new ArrayList<>();
    final BaseErrorListener collecting = new BaseErrorListener() {
      @Override
      public void syntaxError(final Recognizer<?, ?> recognizer, final Object offendingSymbol,
          final int line, final int charPositionInLine, final String msg,
          final RecognitionException e) {
        syntaxErrors.add(msg);
      }
    };
    final Set<String> deps = new EfxComputeDependencyExtractor(
        DependencyFactoryMock.INSTANCE.createSymbolResolver(SDK_VERSION, ""), collecting)
        .extractDependencies("WITH ND-Root COMPUTE count(BT-00-Code in [...");
    assertTrue(deps.contains("BT-00-Code"), deps.toString());
    assertTrue(!syntaxErrors.isEmpty());
  }

  /** A linked field property before :isWithholdable names a field that nothing reads. */
  @Test
  void testLinkedFieldPropertyBeforeIsWithholdable_DependsOnTheFieldWrittenOnly() {
    assertEquals(Set.of("ND-Root", "BT-00-Text-In-Repeatable-Node"),
        extract("WITH ND-Root COMPUTE BT-00-Text-In-Repeatable-Node:publicationDate:isWithholdable"));
  }

  /** An attribute that has no field of its own is read from the field only. */
  @Test
  void testAttributeWithoutAField_DependsOnTheFieldOnly() {
    assertEquals(Set.of("ND-Root", "BT-00-Text-Multilingual"),
        extract("WITH ND-Root COMPUTE count(BT-00-Text-Multilingual/@languageID)"));
  }

  /**
   * Only the attribute that the data type of the field defines has a field: the currency of an
   * amount, not a unit code.
   */
  @Test
  void testAttributeThatTheDataTypeDoesNotDefine_DependsOnTheFieldOnly() {
    assertEquals(Set.of("ND-Root", "BT-00-Amount"),
        extract("WITH ND-Root COMPUTE count(BT-00-Amount/@unitCode)"));
  }

  // #endregion: Expression field references

  // #region: Node references --------------------------------------------------

  @Test
  void testNodeReferenceInExpression() {
    Set<String> deps = extract("WITH ND-Root COMPUTE for context:$c in ND-Root return $c::BT-00-Text is present");
    assertTrue(deps.contains("ND-Root"));
    assertTrue(deps.contains("BT-00-Text"));
  }

  // #endregion: Node references

  // #region: No spurious dependencies -----------------------------------------

  @Test
  void testLiteralExpression_NoDependencies() {
    Set<String> deps = extract("WITH BT-00-Text COMPUTE 1 + 2");
    assertEquals(Set.of("BT-00-Text"), deps);
  }

  @Test
  void testBooleanLiteral_NoDependencies() {
    Set<String> deps = extract("WITH BT-00-Text COMPUTE ALWAYS and TRUE");
    assertEquals(Set.of("BT-00-Text"), deps);
  }

  // #endregion: No spurious dependencies

  // #region: COMPUTE syntax ---------------------------------------------------

  @Test
  void testComputeSyntax_WithFieldReferences() {
    Set<String> deps = extract("WITH ND-Root COMPUTE BT-00-Text == BT-00-Number");
    assertEquals(Set.of("ND-Root", "BT-00-Text", "BT-00-Number"), deps);
  }

  @Test
  void testComputeSyntax_WithAbsoluteReference() {
    Set<String> deps = extract("WITH ND-Root COMPUTE /BT-00-Text is present");
    assertEquals(Set.of("ND-Root", "BT-00-Text"), deps);
  }

  // #endregion: COMPUTE syntax

  // #region: Deduplication ----------------------------------------------------

  @Test
  void testDuplicateFieldReferences() {
    Set<String> deps = extract("WITH ND-Root COMPUTE BT-00-Text == BT-00-Text");
    assertEquals(Set.of("ND-Root", "BT-00-Text"), deps);
  }

  // #endregion: Deduplication

  // #region: Selectors -------------------------------------------------------

  /**
   * The extractor parses the same top-level rule as the translators, so it sees the selector
   * alternative added to the grammar although it has no handler of its own for it. It nevertheless
   * derives the correct dependencies, because it listens to the reference exits rather than to the
   * top-level block. These tests record that, so that the behaviour is not lost inadvertently.
   */
  @Test
  void testSelector_YieldsTheSameDependenciesAsTheEquivalentExpression() {
    assertEquals(extract("WITH ND-Root COMPUTE BT-00-Text"),
        extract("WITH ND-Root SELECT BT-00-Text"));
  }

  @Test
  void testSelector_IncludesReferencesFromThePredicate() {
    Set<String> deps = extract("WITH ND-Root SELECT /BT-00-Text[BT-00-Code == 'x']");
    assertTrue(deps.contains("BT-00-Text"));
    assertTrue(deps.contains("BT-00-Code"));
    assertTrue(deps.contains("ND-Root"));
  }

  /** A selector of an attribute selects the field of the attribute. */
  @Test
  void testSelectorOfAnAttribute_IncludesTheFieldOfTheAttribute() {
    assertEquals(Set.of("ND-Root", "BT-00-Amount", "BT-00-Amount-Currency"),
        extract("WITH ND-Root SELECT BT-00-Amount/@currencyID"));
  }

  @Test
  void testSelector_IncludesANodeReference() {
    Set<String> deps = extract("WITH ND-Root SELECT ND-SubNode");
    assertTrue(deps.contains("ND-SubNode"));
    assertTrue(deps.contains("ND-Root"));
  }

  // #endregion: Selectors ----------------------------------------------------

  /**
   * The symbol resolver of the tests, which gives other withholding conditions for some fields.
   */
  private static SymbolResolver resolverWithConditions(final Map<String, String> conditions) {
    return resolverWith(DependencyFactoryMock.INSTANCE.createSymbolResolver(SDK_VERSION, ""),
        "getWithholdingConditionOfField", conditions);
  }

  /**
   * A symbol resolver that gives other answers to a method for some fields.
   *
   * @param resolver the symbol resolver that gives every other answer
   * @param methodName the method, which takes the identifier of a field
   * @param answers the answers, by field
   */
  private static SymbolResolver resolverWith(final SymbolResolver resolver, final String methodName,
      final Map<String, String> answers) {
    return (SymbolResolver) Proxy.newProxyInstance(SymbolResolver.class.getClassLoader(),
        new Class<?>[] {SymbolResolver.class}, (proxy, method, arguments) -> {
          if (methodName.equals(method.getName()) && answers.containsKey(arguments[0])) {
            return answers.get(arguments[0]);
          }
          try {
            return method.invoke(resolver, arguments);
          } catch (final InvocationTargetException e) {
            throw e.getCause();
          }
        });
  }
}
