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
package eu.europa.ted.efx.sdk2;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.misc.ParseCancellationException;
import org.xml.sax.InputSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import eu.europa.ted.efx.EfxTestsBase;
import eu.europa.ted.efx.EfxTranslatorOptions;
import eu.europa.ted.efx.exceptions.InvalidArgumentException;
import eu.europa.ted.efx.exceptions.InvalidIdentifierException;
import eu.europa.ted.efx.exceptions.InvalidUsageException;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.exceptions.ThrowingErrorListener;
import eu.europa.ted.efx.exceptions.TypeMismatchException;
import eu.europa.ted.efx.interfaces.IncludedFileResolver;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.mock.DependencyFactoryMock;
import eu.europa.ted.efx.model.DecimalFormat;
import eu.europa.ted.efx.model.rules.Behaviour;
import eu.europa.ted.efx.model.rules.RuleSet;
import eu.europa.ted.efx.model.rules.ValidationRule;
import eu.europa.ted.efx.model.rules.ValidationStage;
import eu.europa.ted.eforms.sdk.schematron.SchematronGenerator;

/**
 * Unit tests for EfxRulesTranslatorV2.
 * Tests the transpilation of EFX Rules files to Schematron XML.
 */
class EfxRulesTranslatorV2Test extends EfxTestsBase {

  private static final String SDK_VERSION = "eforms-sdk-2.0";
  private EfxRulesTranslatorV2 translator;

  @Override
  protected String getSdkVersion() {
    return SDK_VERSION;
  }

  @BeforeEach
  void setUp() throws InstantiationException {
    translator = translatorWith(ThrowingErrorListener.INSTANCE);
  }

  private static EfxRulesTranslatorV2 translatorWith(final BaseErrorListener errorListener)
      throws InstantiationException {
    return translatorWith(new SchematronGenerator(), errorListener);
  }

  private static EfxRulesTranslatorV2 translatorWith(final SchematronGenerator generator,
      final BaseErrorListener errorListener) throws InstantiationException {
    return new EfxRulesTranslatorV2(
        generator,
        DependencyFactoryMock.INSTANCE.createSymbolResolver(SDK_VERSION, ""),
        DependencyFactoryMock.INSTANCE.createScriptGenerator(SDK_VERSION, "",
            new EfxTranslatorOptions("udf", DecimalFormat.EFX_DEFAULT)),
        errorListener);
  }

  //#region Private helper methods

  private String readExpected(String testMethodName, String filename) throws IOException {
    String resourcePath = "/eu/europa/ted/efx/sdk2/EfxRulesTranslatorV2Test/"
        + testMethodName + "/" + filename;
    try (InputStream stream = getClass().getResourceAsStream(resourcePath)) {
      if (stream == null) {
        throw new IOException("Resource not found: " + resourcePath);
      }
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private String readInput(String testMethodName) throws IOException {
    return readExpected(testMethodName, "input.efx");
  }

  private void assertValidXml(String xmlContent, String description) {
    try {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setNamespaceAware(true);
      DocumentBuilder builder = factory.newDocumentBuilder();
      builder.parse(new InputSource(new StringReader(xmlContent)));
    } catch (Exception e) {
      throw new AssertionError(description + " is not valid XML: " + e.getMessage(), e);
    }
  }

  /**
   * Verifies all generated output files match expected content.
   * Reads expected files from test resources folder structure that mirrors actual output.
   */
  private void assertAllOutputs(String testName, Map<String, String> outputFiles) throws IOException {
    for (Map.Entry<String, String> entry : outputFiles.entrySet()) {
      String filename = entry.getKey();
      String actualContent = entry.getValue();

      String expectedContent = readExpected(testName, filename);

      if (filename.endsWith(".sch")) {
        assertValidXml(actualContent, filename);
      }
      assertEquals(expectedContent.stripTrailing(), actualContent.stripTrailing(),
          "Content mismatch in " + filename);
    }
  }

  //#endregion Private helper methods

  //#region STAGE tests

  @Test
  void testStage_Multiple_GeneratesSeparatePatterns() throws IOException {
    String testName = "testStage_Multiple_GeneratesSeparatePatterns";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(11, outputFiles.size(), "Should generate exactly 11 files");
    assertAllOutputs(testName, outputFiles);
  }

  // The grammar reads a file without a stage, as a file that is only included may be, and the
  // translator rejects it.

  @Test
  void testEmptyRulesFile_IsRejected() {
    assertEmptyRulesFile("");
  }

  @Test
  void testRulesFileWithoutAStage_IsRejected() {
    assertEmptyRulesFile("LET text : $testVar = \"test-value\";");
  }

  private void assertEmptyRulesFile(final String rules) {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translator.translateRules(rules));
    assertEquals(InvalidUsageException.ErrorCode.EMPTY_RULES_FILE, exception.getErrorCode());
    assertEquals("Rules file must contain at least one validation stage.",
        exception.getMessage());
  }

  // The last line of a file may be a comment or blanks with no line end after it.

  @Test
  void testLastLine_CommentWithoutLineEnd_IsIgnored() throws InstantiationException {
    assertLastLineIsIgnored("// The last line has no line end.");
  }

  @Test
  void testLastLine_BlanksWithoutLineEnd_AreIgnored() throws InstantiationException {
    assertLastLineIsIgnored("  \t");
  }

  private void assertLastLineIsIgnored(final String lastLine) throws InstantiationException {
    final String rules = lines(
        "---- STAGE 1a ----",
        "WITH ND-SubNode",
        "    ASSERT BT-00-Text is present AS ERROR R-K7P-M2Q FOR BT-00-Text IN 1;");
    assertEquals(translator.translateRules(rules + "\n"),
        translatorWith(ThrowingErrorListener.INSTANCE).translateRules(lines(rules, lastLine)));
  }

  @Test
  void testContextOverride_InAnAssertion_SuggestsAContextVariable() {
    final ParseCancellationException error = assertThrows(ParseCancellationException.class,
        () -> translator.translateRules(lines("---- STAGE 1a ----", "WITH ND-Root",
            "    ASSERT ND-Root::BT-00-Text is present AS ERROR R-K7P-M2Q FOR BT-00-Text IN 1;",
            "")));
    assertTrue(error.getMessage().endsWith(" write 'BT-2[BT-1 is present]'."),
        error::getMessage);
  }

  //#endregion STAGE tests

  //#region WITH clause tests

  @Test
  void testWithClause_Every() throws IOException {
    String testName = "testWithClause_Every";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testWithClause_EveryVariations() throws IOException {
    String testName = "testWithClause_EveryVariations";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertAllOutputs(testName, outputFiles);
  }

  /**
   * An index selects from the whole sequence, which it puts in parentheses. WITH EVERY removes the
   * declared predicate inside them, so that the index counts every element of the kind.
   */
  @Test
  void testWithClause_EveryInLowerCase_IsRejected() {
    String rules = "---- STAGE 1a ----\n\nWITH every ND-PrivacyInRepeatableNode\n"
        + "    ASSERT TRUE\n    AS ERROR R-EVR-009\n    FOR BT-00-Text IN 1;\n";
    assertThrows(ParseCancellationException.class, () -> translator.translateRules(rules));
  }

  @Test
  void testWithClause_EveryWithIndex() throws IOException {
    final Map<String, String> ruleContexts = Map.of(
        "ND-PrivacyInRepeatableNode[at 1]", "(/*/RepeatableNode/FieldsPrivacy)[1]",
        "context : $priv = ND-PrivacyInRepeatableNode[at 1]", "(/*/RepeatableNode/FieldsPrivacy)[1]",
        "BT-01-SubSubNode-Text[at 1]", "(/*/SubNode/SubSubNode/SubTextField)[1]",
        "context : $text = BT-01-SubSubNode-Text[at 1]", "(/*/SubNode/SubSubNode/SubTextField)[1]");
    for (Map.Entry<String, String> ruleContext : ruleContexts.entrySet()) {
      String rules = "---- STAGE 1a ----\n\nWITH EVERY " + ruleContext.getKey() + "\n"
          + "    ASSERT TRUE\n    AS ERROR R-EVR-009\n    FOR BT-00-Text IN 1;\n";
      String pattern = translator.translateRules(rules).get("static/validation-stage-1a-1.sch");
      assertTrue(pattern.contains("<rule context=\"" + ruleContext.getValue() + "\">"),
          "WITH EVERY " + ruleContext.getKey() + ":\n" + pattern);
    }
  }

  @Test
  void testWithClause_IndexReadingAField() throws IOException {
    // No context is declared above a rule context, so a field that its index reads is read from
    // the root, which is the same for each element. The index stays a predicate, and the rule
    // context is an XSLT 3 pattern that matches the element at that position.
    final String notice = lines(
        "<Notice>",
        "  <PathNode><NumberField>2</NumberField><TextField>x</TextField></PathNode>",
        "  <SubNode><SubSubNode><SubTextField>a</SubTextField></SubSubNode></SubNode>",
        "  <SubNode><SubSubNode><SubTextField>b</SubTextField></SubSubNode></SubNode>",
        "</Notice>");
    final Map<String, List<String>> ruleContexts = Map.of(
        "ND-SubNode[at BT-00-Number]",
        List.of("(/*/SubNode)[/*/PathNode/NumberField/number()]", "b"),
        "ND-SubNode[at count(BT-00-Text)]",
        List.of("(/*/SubNode)[count(/*/PathNode/TextField/normalize-space(text()))]", "a"),
        "BT-01-SubSubNode-Text[at BT-00-Number]",
        List.of("(/*/SubNode/SubSubNode/SubTextField[0 = 0])[/*/PathNode/NumberField/number()]",
            "b"),
        "EVERY BT-01-SubSubNode-Text[at BT-00-Number]",
        List.of("(/*/SubNode/SubSubNode/SubTextField)[/*/PathNode/NumberField/number()]", "b"));
    for (Map.Entry<String, List<String>> ruleContext : ruleContexts.entrySet()) {
      final String expected = ruleContext.getValue().get(0);
      String rules = "---- STAGE 1a ----\n\nWITH " + ruleContext.getKey() + "\n"
          + "    ASSERT TRUE\n    AS ERROR R-EVR-009\n    FOR BT-00-Text IN 1;\n";
      String pattern = translator.translateRules(rules).get("static/validation-stage-1a-1.sch");
      assertTrue(pattern.contains("<rule context=\"" + expected + "\">"),
          "WITH " + ruleContext.getKey() + ":\n" + pattern);
      assertEquals(ruleContext.getValue().get(1), elementsMatching(expected, notice),
          "WITH " + ruleContext.getKey());
    }
  }

  @Test
  void testWithClause_ContextVariable() throws IOException {
    String testName = "testWithClause_ContextVariable";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testWithClause_VariablePositioning() throws IOException {
    String testName = "testWithClause_VariablePositioning";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(11, outputFiles.size(), "Should generate 11 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testWithClause_ContextVariableOverride() throws IOException {
    String testName = "testWithClause_ContextVariableOverride";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testWithClause_Shortcuts_AreSyntaxErrors() {
    for (String context : new String[] {".", "..", "/", "context:$x = /"}) {
      String rules = lines(
          "---- STAGE 1a ----",
          "",
          "WITH " + context,
          "    ASSERT TRUE",
          "    AS ERROR R-K7P-M2Q",
          "    FOR BT-00-Text IN *;");
      assertThrows(ParseCancellationException.class, () -> translator.translateRules(rules),
          context);
    }
  }


  //#endregion WITH clause tests

  //#region ASSERT and REPORT tests

  @Test
  void testAssertAndReport_Simple() throws IOException {
    String testName = "testAssertAndReport_Simple";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(5, outputFiles.size(), "Should generate exactly 5 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testAssert_RepeatableCondition_NamesTheField() {
    String rules = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        "    ASSERT (BT-00-Repeatable-Indicator)",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;");
    TypeMismatchException exception = assertThrows(TypeMismatchException.class,
        () -> translator.translateRules(rules));
    assertEquals(TypeMismatchException.ErrorCode.FIELD_MAY_REPEAT, exception.getErrorCode());
    assertEquals("line 4:12 Type mismatch. Clause 'ASSERT' cannot take 'indicator*'."
        + " Its condition must be 'indicator'. Field 'BT-00-Repeatable-Indicator' may return"
        + " multiple values from context 'ND-Root': use a sequence expression or change the"
        + " context.",
        exception.getMessage());
  }

  @Test
  void testAssert_TextCondition_Throws() {
    String rules = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        "    ASSERT 'a'",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;");
    assertThrows(TypeMismatchException.class, () -> translator.translateRules(rules));
  }

  //#endregion ASSERT and REPORT tests

  //#region WHEN/OTHERWISE tests

  @Test
  void testWhen_SimpleCondition() throws IOException {
    String testName = "testWhen_SimpleCondition";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testWhen_WithOtherwise() throws IOException {
    String testName = "testWhen_WithOtherwise";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  //#endregion WHEN/OTHERWISE tests

  //#region FOR clause tests

  @Test
  void testForClause_NodeReference() throws IOException {
    String testName = "testForClause_NodeReference";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  //#endregion FOR clause tests

  //#region IN clause tests

  @Test
  void testInClause_SpecificNoticeTypes() throws IOException {
    String testName = "testInClause_SpecificNoticeTypes";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(9, outputFiles.size(), "Should generate exactly 9 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testInClause_RangesUseSubtypeOrderWithUnsortedResolverIds() throws InstantiationException {
    var delegate = DependencyFactoryMock.INSTANCE.createSymbolResolver(SDK_VERSION, "");
    var symbols = (SymbolResolver) Proxy.newProxyInstance(SymbolResolver.class.getClassLoader(),
        new Class<?>[] {SymbolResolver.class}, (proxy, method, args) ->
            method.getName().equals("getNoticeSubtypeIds")
                ? List.of("E10", "9", "E3", "11", "E2", "10", "E11")
                : method.invoke(delegate, args));
    var rules = new EfxRulesTranslatorV2(new SchematronGenerator(), symbols,
        DependencyFactoryMock.INSTANCE.createScriptGenerator(SDK_VERSION, "",
            new EfxTranslatorOptions("udf", DecimalFormat.EFX_DEFAULT)), ThrowingErrorListener.INSTANCE);
    assertEquals(rules.translateRules(this.ruleIn("9, 10, 11, E2, E3, E10")),
        rules.translateRules(this.ruleIn("9-11, E2-E10")));
  }

  @Test
  void testInClause_NoticeTypeRange() throws IOException {
    String testName = "testInClause_NoticeTypeRange";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(15, outputFiles.size(), "Should generate exactly 15 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testInClause_AllNoticeTypes() throws IOException {
    String testName = "testInClause_AllNoticeTypes";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(5, outputFiles.size(), "Should generate 5 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testInClause_MixedAllAndSpecific() throws IOException {
    String testName = "testInClause_MixedAllAndSpecific";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(9, outputFiles.size(), "Should generate 9 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testInClause_ReversedRange_ThrowsInvalidRangeOrder() {
    String rules = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-SubNode",
        "    ASSERT BT-00-Text is present",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 11-9;"
    );
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translator.translateRules(rules));
    assertEquals(InvalidUsageException.ErrorCode.INVALID_NOTICE_SUBTYPE_RANGE_ORDER,
        exception.getErrorCode());
    assertEquals("line 6:22 Notice subtype range '11-9' is not in ascending order.",
        exception.getMessage());
  }

  @Test
  void testInClause_UnknownSubtype_Throws() {
    assertUnknownNoticeSubtype("line 6:22 Unknown notice subtype '99'.", "99");
  }

  @Test
  void testInClause_UnknownSubtypeInList_Throws() {
    assertUnknownNoticeSubtype("line 6:25 Unknown notice subtype '99'.", "1, 99");
  }

  @Test
  void testInClause_UnknownStartOfRange_Throws() {
    assertUnknownNoticeSubtype("line 6:22 Unknown notice subtype '99' in range '99-3'.", "99-3");
  }

  @Test
  void testInClause_UnknownEndOfRange_Throws() {
    assertUnknownNoticeSubtype("line 6:22 Unknown notice subtype '99' in range '1-99'.", "1-99");
  }

  @Test
  void testInClause_UnknownEndOfRangeInList_Throws() {
    assertUnknownNoticeSubtype("line 6:25 Unknown notice subtype '99' in range '2-99'.", "1, 2-99");
  }

  @Test
  void testUnknownFieldInAssert_IsPlacedAtTheField() {
    String rules = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        "    ASSERT BT-99-Nonexistent == 'a'",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;");
    SymbolResolutionException exception = assertThrows(SymbolResolutionException.class,
        () -> translator.translateRules(rules));
    assertEquals("line 4:11 Unknown symbol 'BT-99-Nonexistent'.", exception.getMessage());
  }

  @Test
  void testUnknownFieldAsContext_IsPlacedAtTheField() {
    String rules = lines(
        "---- STAGE 1a ----",
        "",
        "WITH BT-99-Nonexistent",
        "    ASSERT TRUE",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;");
    SymbolResolutionException exception = assertThrows(SymbolResolutionException.class,
        () -> translator.translateRules(rules));
    assertEquals("line 3:5 Unknown symbol 'BT-99-Nonexistent'.", exception.getMessage());
  }

  @Test
  void testUnknownFieldInFor_OnTheNextLine_IsPlacedAtTheField() {
    String rules = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        "    ASSERT TRUE",
        "    AS ERROR R-K7P-M2Q",
        "    FOR",
        "        BT-999-Unknown IN 1;");
    SymbolResolutionException exception = assertThrows(SymbolResolutionException.class,
        () -> translator.translateRules(rules));
    assertEquals("line 7:8 Unknown symbol 'BT-999-Unknown'.", exception.getMessage());
  }

  @Test
  void testUnknownNodeInFor_OnTheNextLine_IsPlacedAtTheNode() {
    String rules = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        "    ASSERT TRUE",
        "    AS ERROR R-K7P-M2Q",
        "    FOR",
        "        ND-NONEXISTENT IN 1;");
    SymbolResolutionException exception = assertThrows(SymbolResolutionException.class,
        () -> translator.translateRules(rules));
    assertEquals("line 7:8 Unknown symbol 'ND-NONEXISTENT'.", exception.getMessage());
  }

  @Test
  void testInClause_Any_IsAnUnknownSubtype() {
    // Only *, ANY and any name every notice subtype
    assertUnknownNoticeSubtype("line 6:22 Unknown notice subtype 'Any'.", "Any");
  }

  @Test
  void testInClause_AnyInList_IsAnUnknownSubtype() {
    assertUnknownNoticeSubtype("line 6:25 Unknown notice subtype 'Any'.", "1, Any");
  }

  @Test
  void testInClause_Any_NamesEveryNoticeSubtype() {
    assertEquals(translateIn("*"), translateIn("ANY"));
  }

  @Test
  void testInClause_AnyInSmallLetters_IsAnUnknownNoticeSubtype() {
    assertUnknownNoticeSubtype("line 6:22 Unknown notice subtype 'any'.", "any");
  }

  @Test
  void testInClause_CommentsInTheList_AreIgnored() {
    assertEquals(translateIn("1, 2"), translateIn("1, // the first\n    2 // the second\n"));
  }

  @Test
  void testInClause_RangeWrittenWithoutSpaces_IsARange() {
    // The lexer reads each notice subtype as one token, so a dash always separates two of them
    assertEquals(translateIn("E1, E2"), translateIn("E1-E2"));
    assertEquals(translateIn("E1, E2"), translateIn("E1 - E2"));
  }

  @Test
  void testInClause_RangeOfThree_IsSyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateIn("1, E1-E2-X01"));
    assertEquals("line 6:30 Syntax error: unexpected '-' in rule; expected ';' or 'SCOPE'.",
        exception.getMessage());
  }

  // Behind a listener that does not throw, the parser recovers from a syntax error in an IN list.
  // The translator reads only the names that the parser matched, and a range that lacks one of its
  // names adds no notice subtype.

  @Test
  void testInClause_TokenSkippedBeforeTheList_IsNotRead() throws InstantiationException {
    assertEquals(translateIn("1"), translateInAfterOneSyntaxError(") 1"));
  }

  @Test
  void testInClause_TokenSkippedInARange_IsNotRead() throws InstantiationException {
    assertEquals(translateIn("1, 2"), translateInAfterOneSyntaxError("1, ) 2"));
  }

  @Test
  void testInClause_UnknownSubtypeAfterASkippedToken_IsPlacedAtTheSubtype() {
    SymbolResolutionException exception = assertThrows(SymbolResolutionException.class,
        () -> translateInAfterOneSyntaxError("1, ) 99"));
    assertEquals("line 6:27 Unknown notice subtype '99'.", exception.getMessage());
  }

  @Test
  void testInClause_RangeWithoutItsEnd_AddsNoSubtype() throws InstantiationException {
    assertEquals(translateIn("1"), translateInAfterOneSyntaxError("1, 2-"));
  }

  @Test
  void testInClause_ListThatIsNotRead_AddsNoSubtype() throws InstantiationException {
    assertEquals(translateInAfterOneSyntaxError("1-"), translateInAfterOneSyntaxError(","));
    assertEquals(translateInAfterOneSyntaxError("2-*"), translateInAfterOneSyntaxError(","));
  }

  // Behind a listener that does not throw, a missing semicolon before OTHERWISE leaves a rule set
  // that the parser could not read; the translator reports the error and does not fail.

  @Test
  void testInClause_MissingSemicolonBeforeAFallbackRule_IsReported() throws InstantiationException {
    assertOneSyntaxError(lines("WITH BT-00-Text", "    WHEN TRUE ASSERT TRUE",
        "    AS ERROR R-X3F-N8W", "    FOR BT-00-Text IN 1", "    OTHERWISE ASSERT FALSE",
        "    AS ERROR R-X3F-N8X", "    FOR BT-00-Text IN 1;", "WITH ND-Root", "    ASSERT TRUE",
        "    AS ERROR R-X3F-N8Y", "    FOR BT-00-Text IN 1;"));
  }

  /**
   * Translates the given rule sets, in which one rule lacks its semicolon, behind a listener that
   * does not throw, and checks that only one syntax error is reported.
   */
  private void assertOneSyntaxError(final String ruleSets) throws InstantiationException {
    final List<String> syntaxErrors = new ArrayList<>();
    final EfxRulesTranslatorV2 lenient = translatorWith(new BaseErrorListener() {
      @Override
      public void syntaxError(final Recognizer<?, ?> recognizer, final Object offendingSymbol,
          final int line, final int column, final String message,
          final RecognitionException exception) {
        syntaxErrors.add(message);
      }
    });
    lenient.translateRules(lines("---- STAGE 1a ----", "", ruleSets));
    assertEquals(1, syntaxErrors.size(), syntaxErrors.toString());
  }

  private String ruleIn(final String list) {
    return lines(
        "---- STAGE 1a ----",
        "",
        "WITH BT-00-Text",
        "    ASSERT BT-00-Text is present",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN " + list + ";");
  }

  private Map<String, String> translateIn(final String list) {
    return translator.translateRules(ruleIn(list));
  }

  private Map<String, String> translateInAfterOneSyntaxError(final String list)
      throws InstantiationException {
    final List<String> syntaxErrors = new ArrayList<>();
    final EfxRulesTranslatorV2 lenient = translatorWith(new BaseErrorListener() {
      @Override
      public void syntaxError(final Recognizer<?, ?> recognizer, final Object offendingSymbol,
          final int line, final int column, final String message,
          final RecognitionException exception) {
        syntaxErrors.add(message);
      }
    });
    try {
      return lenient.translateRules(ruleIn(list));
    } finally {
      assertEquals(1, syntaxErrors.size(), syntaxErrors.toString());
    }
  }

  private void assertUnknownNoticeSubtype(final String message, final String range) {
    SymbolResolutionException exception = assertThrows(SymbolResolutionException.class,
        () -> translateIn(range));
    assertEquals(SymbolResolutionException.ErrorCode.UNKNOWN_NOTICE_SUBTYPE,
        exception.getErrorCode());
    assertEquals(message, exception.getMessage());
  }

  //#endregion IN clause tests

  //#region SCOPE clause tests

  @Test
  void testScope_Flag() throws IOException {
    String testName = "testScope_Flag";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(5, outputFiles.size(), "Should generate exactly 5 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testScope_PreExcluded() throws IOException {
    String testName = "testScope_PreExcluded";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(5, outputFiles.size(), "Should generate exactly 5 files");
    assertAllOutputs(testName, outputFiles);
  }

  //#endregion SCOPE clause tests

  //#region Variable tests (output verification)

  @Test
  void testVariable_Global_AppearsBeforeIncludes() throws IOException {
    String testName = "testVariable_Global_AppearsBeforeIncludes";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testVariable_StageLevel() throws IOException {
    String testName = "testVariable_StageLevel";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testVariable_Numeric_GlobalLevel() throws IOException {
    String testName = "testVariable_Numeric_GlobalLevel";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testVariable_Date_GlobalLevel() throws IOException {
    String testName = "testVariable_Date_GlobalLevel";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testVariable_Time_GlobalLevel() throws IOException {
    String testName = "testVariable_Time_GlobalLevel";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testVariable_Duration_GlobalLevel() throws IOException {
    String testName = "testVariable_Duration_GlobalLevel";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  /**
   * A date-time variable holds the current moment, and a rule compares the time since a date and
   * time field with durations: the moment must be within the last day.
   */
  @Test
  void testVariable_DateTime_GlobalLevel() throws IOException {
    String testName = "testVariable_DateTime_GlobalLevel";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  /** A variable can hold a list of date-times, one for each occurrence of a field. */
  @Test
  void testVariable_DateTimeSequence_GlobalLevel() throws IOException {
    String rules = "LET date-time* : $deadlines = BT-13-Time:dateTime;\n"
        + "---- STAGE 1a ----\n"
        + "WITH ND-Root\n"
        + "ASSERT every date-time:$d in $deadlines satisfies $d > current-date-time()\n"
        + "AS ERROR R-VAR-DT2\n"
        + "FOR BT-13-Time IN *;\n";
    Map<String, String> outputFiles = translator.translateRules(rules);
    String complete = outputFiles.get("static/complete-validation.sch");
    assertTrue(complete.contains("<let name=\"deadlines\" value=\"for $__occurrence in "
        + "/*/SubNode/RepeatableInSubNode/Time return dateTime(adjust-date-to-timezone("
        + "$__occurrence/../Date/xs:date(text()), ()), $__occurrence/xs:time(text()))\"/>"),
        complete);
    assertTrue(outputFiles.values().stream().anyMatch(file -> file.contains(
        "test=\"every $d in $deadlines satisfies $d &gt; current-dateTime()\"")),
        "the rule compares each date-time of the variable");
  }

  /** A rule can compare a date-time with a date-time literal. */
  @Test
  void testDateTimeLiteral_InARule() throws IOException {
    String rules = "---- STAGE 1a ----\n"
        + "WITH ND-Root\n"
        + "ASSERT BT-00-StartTime:dateTime >= 2026-01-01T00:00:00Z\n"
        + "AS ERROR R-LIT-DT1\n"
        + "FOR BT-00-StartTime IN *;\n";
    Map<String, String> outputFiles = translator.translateRules(rules);
    assertTrue(outputFiles.values().stream().anyMatch(file -> file.contains(
        "&gt;= xs:dateTime('2026-01-01T00:00:00Z')")),
        "the rule compares the date-time with the literal");
  }

  //#endregion Variable tests (output verification)

  //#region Sequence variable tests

  @Test
  void testVariable_TextSequence_GlobalLevel() throws IOException {
    String testName = "testVariable_TextSequence_GlobalLevel";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testVariable_NumericSequence_GlobalLevel() throws IOException {
    String testName = "testVariable_NumericSequence_GlobalLevel";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testVariable_BooleanSequence_GlobalLevel() throws IOException {
    String testName = "testVariable_BooleanSequence_GlobalLevel";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testVariable_DateSequence_GlobalLevel() throws IOException {
    String testName = "testVariable_DateSequence_GlobalLevel";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testVariable_TimeSequence_GlobalLevel() throws IOException {
    String testName = "testVariable_TimeSequence_GlobalLevel";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testVariable_DurationSequence_GlobalLevel() throws IOException {
    String testName = "testVariable_DurationSequence_GlobalLevel";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  //#endregion Sequence variable tests

  //#region Variable tests (error verification)

  @Test
  void testVariable_GlobalOnly_FailsWithoutStage() {
    String simpleRules = "LET text : $testVar = \"test-value\";";
    assertThrows(Exception.class, () -> translator.translateRules(simpleRules));
  }

  @Test
  void testVariable_StageScopeIsolation() {
    String rulesWithStageScoping = lines(
        "---- STAGE 1a ----",
        "LET text : $stageVar = \"stage1\";",
        "",
        "WITH BT-00-Text",
        "ASSERT $stageVar is not empty",
        "AS ERROR BR-BT-00001-0001",
        "FOR BT-00-Text IN 1, 2;",
        "",
        "---- STAGE 1b ----",
        "WITH BT-01-Text",
        "ASSERT $stageVar is not empty",
        "AS ERROR BR-BT-00001-0002",
        "FOR BT-01-Text IN 1, 2;"
    );

    assertThrows(Exception.class, () -> translator.translateRules(rulesWithStageScoping),
        "Pattern-level variables should not be visible across stages");
  }

  @Test
  void testVariable_RuleScopeIsolation() {
    String rulesWithRuleScoping = lines(
        "---- STAGE 1a ----",
        "WITH text : $ruleVar = \"rule1\", BT-00-Text",
        "ASSERT $ruleVar is not empty",
        "AS ERROR BR-BT-00001-0001",
        "FOR BT-00-Text IN 1, 2;",
        "",
        "WITH BT-01-Text",
        "ASSERT $ruleVar is not empty",
        "AS ERROR BR-BT-00001-0002",
        "FOR BT-01-Text IN 1, 2;"
    );

    assertThrows(Exception.class, () -> translator.translateRules(rulesWithRuleScoping),
        "WITH clause variables should not be visible across rules");
  }

  //#endregion Variable tests (error verification)

  //#region Diagnostics tests

  @Test
  void testDiagnostics_MultipleFields() throws IOException {
    String testName = "testDiagnostics_MultipleFields";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testDiagnostics_NoDuplicateEntries() throws IOException {
    String testName = "testDiagnostics_NoDuplicateEntries";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testDiagnostics_SanitizesParentheses() throws IOException {
    String testName = "testDiagnostics_SanitizesParentheses";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  //#endregion Diagnostics tests

  @Test
  void testInClause_PhaseGeneration() throws IOException {
    String testName = "testInClause_PhaseGeneration";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(19, outputFiles.size(), "Should generate exactly 19 files");
    assertAllOutputs(testName, outputFiles);
  }

  //#region Comprehensive/Integration tests

  @Test
  void testOutput_FromSampleRulesFile() throws IOException {
    String testName = "testOutput_FromSampleRulesFile";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(15, outputFiles.size(), "Should generate exactly 15 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testOutput_ComprehensiveMixedRules() throws IOException {
    String testName = "testOutput_ComprehensiveMixedRules";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(11, outputFiles.size(), "Should generate 11 files");
    assertAllOutputs(testName, outputFiles);
  }

  //#endregion Comprehensive/Integration tests

  //#region Context variable type tests

  /**
   * Context variables should always be scalar, even when pointing to a repeatable field.
   * This is because the context iterates, so the variable holds the current iteration value.
   * Using $ctx in scalar arithmetic ($ctx + 1) should work.
   */
  @Test
  void testContextVariable_RepeatableField_UsedAsScalar() throws IOException {
    String testName = "testContextVariable_RepeatableField_UsedAsScalar";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  //#endregion Context variable type tests

  //#region Custom template tests

  private static final String ONE_RULE =
      "---- STAGE 1a ----\n\n"
      + "WITH BT-00-Text\n"
      + "    ASSERT BT-00-Text is present\n"
      + "    AS ERROR R-X3F-N8W\n"
      + "    FOR BT-00-Text IN 1;\n";

  /**
   * @return the pattern of {@link #ONE_RULE}, written with the templates of the given folder,
   *         under the given default locale
   */
  private static String patternOfOneRule(final Path templatesRoot, final Locale defaultLocale)
      throws InstantiationException {
    // The template engine reads the default locale, not the one for formatting
    Locale savedDefault = Locale.getDefault();
    Locale savedFormat = Locale.getDefault(Locale.Category.FORMAT);
    Locale savedDisplay = Locale.getDefault(Locale.Category.DISPLAY);
    try {
      Locale.setDefault(defaultLocale);
      return patternOfOneRule(generatorWith(templatesRoot));
    } finally {
      Locale.setDefault(savedDefault);
      Locale.setDefault(Locale.Category.FORMAT, savedFormat);
      Locale.setDefault(Locale.Category.DISPLAY, savedDisplay);
    }
  }

  /**
   * @return a Schematron generator that reads the templates of the given folder first
   */
  private static SchematronGenerator generatorWith(final Path templatesRoot) {
    return new SchematronGenerator(new EfxTranslatorOptions("udf", DecimalFormat.EFX_DEFAULT) {
      @Override
      public Path getTemplatesRoot() {
        return templatesRoot;
      }
    });
  }

  /**
   * @return the pattern of {@link #ONE_RULE}, written by the given generator
   */
  private static String patternOfOneRule(final SchematronGenerator generator)
      throws InstantiationException {
    return translatorWith(generator, ThrowingErrorListener.INSTANCE).translateRules(ONE_RULE)
        .get("static/validation-stage-1a-1.sch");
  }

  @Test
  @ResourceLock(Resources.LOCALE)
  void testCustomTemplate_WritesNumbersInAsciiDigitsWhateverTheDefaultLocale(
      @TempDir Path templatesRoot) throws IOException, InstantiationException {
    Files.writeString(templatesRoot.resolve("pattern.ftl"), "<pattern id=\"rules-${rules?size}\"/>");
    assertEquals("<pattern id=\"rules-1\"/>", patternOfOneRule(templatesRoot, Locale.of("ar", "EG")));
  }

  @Test
  @ResourceLock(Resources.LOCALE)
  void testCustomTemplate_ReadByItsNameOnly(@TempDir Path templatesRoot)
      throws IOException, InstantiationException {
    Files.writeString(templatesRoot.resolve("pattern.ftl"), "<#include \"rule.ftl\">");
    Files.writeString(templatesRoot.resolve("pattern_en.ftl"), "<pattern id=\"pattern_en\"/>");
    Files.writeString(templatesRoot.resolve("rule.ftl"), "<pattern id=\"rule\"/>");
    Files.writeString(templatesRoot.resolve("rule_en.ftl"), "<pattern id=\"rule_en\"/>");
    assertEquals("<pattern id=\"rule\"/>", patternOfOneRule(templatesRoot, Locale.US));
  }

  @Test
  void testCustomTemplate_AddedToTheFolderLater_IsRead(@TempDir Path templatesRoot)
      throws IOException, InstantiationException {
    SchematronGenerator generator = generatorWith(templatesRoot);
    assertTrue(patternOfOneRule(generator).contains("<rule context="));
    Files.writeString(templatesRoot.resolve("pattern.ftl"), "<pattern id=\"folder\"/>");
    assertEquals("<pattern id=\"folder\"/>", patternOfOneRule(generator));
  }

  //#endregion Custom template tests

  //#region Include directive tests

  /**
   * Verifies that a rules file with #include produces the same output
   * as the equivalent rules file with all content inlined.
   */
  @Test
  void testInclude_SingleFile_SameOutputAsInlined() throws IOException {
    String testName = "testInclude_SingleFile_SameOutputAsInlined";

    IncludedFileResolver resolver = path -> readExpected(testName, path);
    EfxTranslatorOptions options = new EfxTranslatorOptions(
        false, null, EfxTranslatorOptions.DEFAULT_UDF_NAMESPACE,
        DecimalFormat.XSL_DEFAULT, resolver, java.util.Locale.ENGLISH);

    Map<String, String> outputFiles = translator.translateRules(readInput(testName), options);

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testInclude_WithASemicolon_TranslatesAsWithout() {
    String extra = lines(
        "---- STAGE 1b ----",
        "",
        "WITH ND-Root",
        "    ASSERT TRUE",
        "    AS ERROR R-X3F-N8W",
        "    FOR BT-00-Text IN 1;");
    assertEquals(
        translator.translateRules("#include \"extra.efx\"\n", including(Map.of("extra.efx", extra))),
        translator.translateRules("#include \"extra.efx\"; // a comment\n",
            including(Map.of("extra.efx", extra))));
  }

  @Test
  void testLastRule_CommentWithoutLineEnd_IsIgnored() {
    final String rules = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        "    ASSERT TRUE",
        "    AS ERROR R-X3F-N8W",
        "    FOR BT-00-Text IN 1;");
    assertEquals(translator.translateRules(rules + "\n", EfxTranslatorOptions.DEFAULT),
        translator.translateRules(rules + "// a comment", EfxTranslatorOptions.DEFAULT));
  }

  /**
   * Verifies that rule sets after the first one of a stage translate as the first one, whatever
   * their number: each rule ends with a semicolon, so that no lexer mode is left behind.
   */
  @Test
  void testManyRuleSets_EachTranslatesAsTheFirst() {
    final String ruleSet = lines(
        "WITH ND-Root",
        "    ASSERT TRUE",
        "    AS ERROR R-X3F-N8W",
        "    FOR BT-00-Text IN 1;",
        "    WHEN FALSE ASSERT TRUE",
        "    AS ERROR R-X3F-N8X",
        "    FOR BT-00-Text IN 1;");
    final StringBuilder rules = new StringBuilder("---- STAGE 1a ----\n\n");
    for (int i = 0; i < 50; i++) {
      rules.append(ruleSet.replace("R-X3F-N8W", String.format("R-A%02d-AAA", i))
          .replace("R-X3F-N8X", String.format("R-B%02d-BBB", i))).append("\n\n");
    }
    rules.append("---- STAGE 1b ----\n\n").append(ruleSet).append("\n");
    assertDoesNotThrow(() -> translator.translateRules(rules.toString(), EfxTranslatorOptions.DEFAULT));
  }

  /**
   * Verifies that translateRules(Path) auto-wires a filesystem resolver
   * when no resolver is provided in options.
   */
  @Test
  void testInclude_FromPath_DefaultResolverWorks(@TempDir Path tempDir) throws IOException {
    String mainContent =
        "---- STAGE 1a ----\n\n"
        + "WITH BT-00-Text\n"
        + "    REPORT empty(BT-00-Text)\n"
        + "    AS WARNING R-K7P-M2Q\n"
        + "    FOR BT-00-Text IN 1;\n\n"
        + "#include \"extra.efx\"\n";

    String extraContent =
        "---- STAGE 1b ----\n\n"
        + "WITH BT-00-Text\n"
        + "    ASSERT BT-00-Text is present\n"
        + "    AS ERROR R-X3F-N8W\n"
        + "    FOR BT-00-Text IN 1;\n";

    Files.writeString(tempDir.resolve("rules.efx"), mainContent);
    Files.writeString(tempDir.resolve("extra.efx"), extraContent);

    Map<String, String> outputFiles =
        translator.translateRules(tempDir.resolve("rules.efx"), EfxTranslatorOptions.DEFAULT);

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    for (Map.Entry<String, String> entry : outputFiles.entrySet()) {
      if (entry.getKey().endsWith(".sch")) {
        assertValidXml(entry.getValue(), entry.getKey());
      }
    }
  }

  /**
   * Verifies that translateRules(String, options) propagates include IO failures
   * as UncheckedIOException with meaningful context.
   */
  @Test
  void testInclude_FromString_IOFailurePropagates() {
    String input = "#include \"missing.efx\"\n---- STAGE 1a ----\n";

    IncludedFileResolver resolver = path -> {
      throw new IOException("File not found: " + path);
    };

    EfxTranslatorOptions options = new EfxTranslatorOptions(
        false, null, EfxTranslatorOptions.DEFAULT_UDF_NAMESPACE,
        DecimalFormat.XSL_DEFAULT, resolver, java.util.Locale.ENGLISH);

    UncheckedIOException thrown = assertThrows(UncheckedIOException.class,
        () -> translator.translateRules(input, options));
    assertTrue(thrown.getMessage().contains("Include resolution failed"));
  }

  @Test
  void testUnknownFieldInIncludedFile_IsPlacedInThatFile() {
    String rules = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        "    ASSERT TRUE",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;",
        "#include \"extra.efx\"");
    String extra = lines(
        "---- STAGE 1b ----",
        "",
        "WITH ND-Root",
        "    ASSERT BT-999-Unknown == 'a'",
        "    AS ERROR R-X3F-N8W",
        "    FOR BT-00-Text IN 1;");
    SymbolResolutionException exception = assertThrows(SymbolResolutionException.class,
        () -> translator.translateRules(rules, including(Map.of("extra.efx", extra))));
    assertEquals("line 4:11 in 'extra.efx' Unknown symbol 'BT-999-Unknown'.",
        exception.getMessage());
  }

  @Test
  void testUnknownFieldAfterInclude_IsPlacedOnItsOwnLine() {
    String rules = lines(
        "#include \"extra.efx\"",
        "---- STAGE 1b ----",
        "",
        "WITH ND-Root",
        "    ASSERT BT-999-Unknown == 'a'",
        "    AS ERROR R-X3F-N8W",
        "    FOR BT-00-Text IN 1;");
    String extra = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        "    ASSERT TRUE",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;");
    SymbolResolutionException exception = assertThrows(SymbolResolutionException.class,
        () -> translator.translateRules(rules, including(Map.of("extra.efx", extra))));
    assertEquals("line 5:11 Unknown symbol 'BT-999-Unknown'.", exception.getMessage());
  }

  @Test
  void testEndOfInputAfterLastInclude_IsPlacedAtTheEndOfTheDirective() {
    String rules = "#include \"extra.efx\"";
    String extra = lines(
        "---- STAGE 1b ----",
        "",
        "WITH ND-Root",
        "    ASSERT TRUE",
        "    AS ERROR R-X3F-N8W",
        "    FOR BT-00-Text IN");
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translator.translateRules(rules, including(Map.of("extra.efx", extra))));
    assertTrue(exception.getMessage().startsWith("line 1:20 "), exception::getMessage);
  }

  @Test
  void testUnknownFieldInNestedInclude_IsPlacedInTheInnermostFile() {
    String rules = lines(
        "#include \"outer.efx\"");
    String outer = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        "    ASSERT TRUE",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;",
        "#include \"inner.efx\"");
    String inner = lines(
        "---- STAGE 1b ----",
        "",
        "WITH ND-Root",
        "    ASSERT BT-999-Unknown == 'a'",
        "    AS ERROR R-X3F-N8W",
        "    FOR BT-00-Text IN 1;");
    SymbolResolutionException exception = assertThrows(SymbolResolutionException.class,
        () -> translator.translateRules(rules,
            including(Map.of("outer.efx", outer, "inner.efx", inner))));
    assertEquals("line 4:11 in 'inner.efx' Unknown symbol 'BT-999-Unknown'.",
        exception.getMessage());
  }

  @Test
  void testSyntaxErrorInIncludedFile_IsPlacedInThatFile() {
    String rules = lines(
        "#include \"extra.efx\"");
    String extra = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        "    ASSERT == 'a'",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;");
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translator.translateRules(rules, including(Map.of("extra.efx", extra))));
    assertTrue(exception.getMessage().startsWith("line 4:11 in 'extra.efx' "),
        exception::getMessage);
  }

  @Test
  void testLexerErrorInIncludedFile_IsPlacedInThatFile() {
    String rules = lines(
        "#include \"extra.efx\"");
    String extra = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        "    ASSERT TRUE ¤",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;");
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translator.translateRules(rules, including(Map.of("extra.efx", extra))));
    assertEquals("line 4:16 in 'extra.efx' Syntax error: unexpected character '¤'.",
        exception.getMessage());
  }

  /**
   * @param files the text of each file that a rules file may include, by its path
   * @return the options of a translation that reads the included files from the map
   */
  private static TranslatorOptions including(final Map<String, String> files) {
    IncludedFileResolver resolver = path -> {
      String content = files.get(path);
      if (content == null) {
        throw new IOException("File not found: " + path);
      }
      return content;
    };
    return new EfxTranslatorOptions(false, null, EfxTranslatorOptions.DEFAULT_UDF_NAMESPACE,
        DecimalFormat.XSL_DEFAULT, resolver, java.util.Locale.ENGLISH);
  }

  //#endregion Include directive tests

  //#region API call tests

  @Test
  void testApiCall_SimpleEndpointAndFunction() throws IOException {
    String testName = "testApiCall_SimpleEndpointAndFunction";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testApiCall_DefaultEndpointName() throws IOException {
    String testName = "testApiCall_DefaultEndpointName";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(5, outputFiles.size(), "Should generate exactly 5 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testApiCall_NamedEndpoint() throws IOException {
    String testName = "testApiCall_NamedEndpoint";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(5, outputFiles.size(), "Should generate exactly 5 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testApiCall_EndpointWithoutUrl() throws IOException {
    String testName = "testApiCall_EndpointWithoutUrl";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(5, outputFiles.size(), "Should generate exactly 5 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testApiCall_MultipleArguments() throws IOException {
    String testName = "testApiCall_MultipleArguments";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(5, outputFiles.size(), "Should generate exactly 5 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testApiCall_UndeclaredFunction_ThrowsError() throws IOException {
    String rules = readInput("testApiCall_UndeclaredFunction_ThrowsError");
    InvalidIdentifierException exception = assertThrows(InvalidIdentifierException.class,
        () -> translator.translateRules(rules));
    assertEquals(InvalidIdentifierException.ErrorCode.UNDECLARED_IDENTIFIER, exception.getErrorCode());
  }

  @Test
  void testApiCall_UndeclaredFunctionInInitializer_IsReportedAtTheCall() {
    String rules = this.lines(
        "LET dynamic : $ok =",
        "    ?missing('id');",
        "---- STAGE 1a ----",
        "WITH BT-00-Text ASSERT $ok AS ERROR R-K7P-M2Q FOR BT-00-Text IN 1;");
    var error = assertThrows(InvalidIdentifierException.class, () -> this.translator.translateRules(rules));
    assertEquals(InvalidIdentifierException.ErrorCode.UNDECLARED_IDENTIFIER, error.getErrorCode());
    assertEquals("line 2:4 Function '?missing' is not declared.", error.getMessage());
  }

  @Test
  void testApiCall_UndeclaredEndpoint_ThrowsError() throws IOException {
    String rules = readInput("testApiCall_UndeclaredEndpoint_ThrowsError");
    InvalidIdentifierException exception = assertThrows(InvalidIdentifierException.class,
        () -> translator.translateRules(rules));
    assertEquals(InvalidIdentifierException.ErrorCode.UNDECLARED_ENDPOINT, exception.getErrorCode());
  }

  @Test
  void testApiCall_EndpointAtInLowerCase_IsRejected() {
    String rules = lines(
        "ENDPOINT 'ted' at 'https://api.ted.europa.eu/v1';",
        "",
        "---- STAGE 1a ----",
        "",
        "WITH BT-00-Text",
        "    ASSERT BT-00-Text is present",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;");
    assertThrows(ParseCancellationException.class, () -> translator.translateRules(rules));
  }

  @Test
  void testApiCall_InvalidEndpointName_ThrowsError() {
    String rules = lines(
        "ENDPOINT '1bad' AT 'https://api.ted.europa.eu/v1';",
        "",
        "---- STAGE 1a ----",
        "",
        "WITH BT-00-Text",
        "    ASSERT BT-00-Text is present",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;");
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translator.translateRules(rules));
    assertEquals(InvalidUsageException.ErrorCode.INVALID_ENDPOINT_NAME, exception.getErrorCode());
    assertEquals("line 1:0 Endpoint name '1bad' is not valid. Endpoint names must start with a"
        + " letter and contain only letters, digits, hyphens, and underscores.",
        exception.getMessage());
  }

  @Test
  void testDynamicFunction_CannotTakeTheNameOfItsParameter() {
    String rules = lines(
        "ENDPOINT 'default' AT 'https://api.ted.europa.eu/v1';",
        "LET dynamic : ?check(text : $check) CALL API;",
        "",
        "---- STAGE 1a ----",
        "",
        "WITH BT-00-Text",
        "    ASSERT ?check(BT-00-Text)",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;");
    InvalidIdentifierException exception = assertThrows(InvalidIdentifierException.class,
        () -> translator.translateRules(rules));
    assertEquals(InvalidIdentifierException.ErrorCode.IDENTIFIER_ALREADY_DECLARED,
        exception.getErrorCode());
    assertEquals("line 2:0 Function '?check' has the same name as Parameter '$check', already"
        + " declared in this scope.", exception.getMessage());
  }

  @Test
  void testApiCall_OutsideRule_ThrowsError() {
    String rules = lines(
        "ENDPOINT 'default' AT 'https://api.ted.europa.eu/v1';",
        "LET dynamic : ?check(text : $id) CALL API;",
        "LET indicator : $ok = ?check(BT-00-Text);",
        "",
        "---- STAGE 1a ----",
        "",
        "WITH BT-00-Text",
        "    ASSERT BT-00-Text is present",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;");
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translator.translateRules(rules));
    assertEquals(InvalidUsageException.ErrorCode.DYNAMIC_FUNCTION_OUTSIDE_RULE,
        exception.getErrorCode());
    assertEquals("line 3:22 Function '?check' can only be called inline within a rule"
        + " expression (ASSERT/REPORT). Use 'LET dynamic : $var = ?check(...)' to declare a"
        + " dynamic variable at this scope.", exception.getMessage());
  }

  @Test
  void testApiCall_CompositeVariableInitializer_ThrowsError() throws IOException {
    // The grammar enforces that dynamicVariableInitializer only accepts a single function
    // invocation, so a compound expression is rejected at parse time.
    String rules = readInput("testApiCall_CompositeVariableInitializer_ThrowsError");
    var error = assertThrows(ParseCancellationException.class, () -> this.translator.translateRules(rules));
    assertTrue(error.getMessage().contains("Syntax error"), error.getMessage());
  }

  @Test
  void testApiCall_WrongArgumentCount_ThrowsError() throws IOException {
    String rules = readInput("testApiCall_WrongArgumentCount_ThrowsError");
    InvalidArgumentException exception = assertThrows(InvalidArgumentException.class,
        () -> translator.translateRules(rules));
    assertEquals(InvalidArgumentException.ErrorCode.ARGUMENT_NUMBER_MISMATCH, exception.getErrorCode());
  }

  @Test
  void testApiCall_WrongArgumentType_ThrowsError() throws IOException {
    String rules = readInput("testApiCall_WrongArgumentType_ThrowsError");
    TypeMismatchException exception = assertThrows(TypeMismatchException.class,
        () -> translator.translateRules(rules));
    assertEquals(TypeMismatchException.ErrorCode.CANNOT_CONVERT, exception.getErrorCode());
  }

  @Test
  void testApiCall_TranslatorReuse() throws IOException {
    // Verify that calling translateRules twice on the same translator instance works.
    String rules = readInput("testApiCall_Comprehensive");
    translator.translateRules(rules);
    // Second call should not fail with "already declared" errors.
    Map<String, String> outputFiles = translator.translateRules(rules);
    assertEquals(11, outputFiles.size());
  }

  @Test
  void testApiCall_ViaInclude() throws IOException {
    String testName = "testApiCall_ViaInclude";
    IncludedFileResolver resolver = path -> readExpected(testName, path);
    TranslatorOptions options = TranslatorOptions.withResolver(EfxTranslatorOptions.DEFAULT, resolver);

    Map<String, String> outputFiles = translator.translateRules(readInput(testName), options);

    assertEquals(4, outputFiles.size(), "Should generate exactly 4 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testApiCall_InBooleanExpression() throws IOException {
    String testName = "testApiCall_InBooleanExpression";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(5, outputFiles.size(), "Should generate exactly 5 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testApiCall_InlineAfterOtherAssert() throws IOException {
    String testName = "testApiCall_InlineAfterOtherAssert";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(5, outputFiles.size(), "Should generate exactly 5 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testApiCall_InlineCallGuardedByWhen() throws IOException {
    String testName = "testApiCall_InlineCallGuardedByWhen";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(4, outputFiles.size(), "Should generate exactly 4 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testApiCall_ArgumentTypes() throws IOException {
    String testName = "testApiCall_ArgumentTypes";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertAllOutputs(testName, outputFiles);
  }

  /** The dynamic rules API takes no date-time, so a dynamic function cannot declare one. */
  @Test
  void testApiCall_DateTimeParameter_IsRejected() {
    String rules = "ENDPOINT 'default' AT 'https://api.ted.europa.eu/v1';\n"
        + "LET dynamic : ?after(date-time : $moment) CALL API;\n"
        + "---- STAGE 1a ----\n"
        + "WITH ND-Root\n"
        + "ASSERT ?after(BT-00-StartTime:dateTime)\n"
        + "AS ERROR R-API-DT1\n"
        + "FOR BT-00-StartTime IN *;\n";
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translator.translateRules(rules));
    assertEquals(InvalidUsageException.ErrorCode.DATE_TIME_API_PARAMETER, exception.getErrorCode());
    assertEquals("line 2:21 Parameter '$moment' cannot be a date-time: the API that a dynamic "
        + "function calls takes no date-time values.", exception.getMessage());
  }

  @Test
  void testApiCall_TypeMismatch_InArithmeticExpression() throws IOException {
    String rules = readInput("testApiCall_TypeMismatch_InArithmeticExpression");
    TypeMismatchException exception = assertThrows(TypeMismatchException.class,
        () -> translator.translateRules(rules));
    assertEquals(TypeMismatchException.ErrorCode.INCOMPATIBLE_OPERANDS, exception.getErrorCode());
  }

  @Test
  void testApiCall_TwoApiCallsInExpression() throws IOException {
    String testName = "testApiCall_TwoApiCallsInExpression";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testApiCall_OnErrorReject() throws IOException {
    String testName = "testApiCall_OnErrorReject";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testApiCall_CustomErrorLabels() throws IOException {
    String testName = "testApiCall_CustomErrorLabels";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testApiCall_ReportRule() throws IOException {
    String testName = "testApiCall_ReportRule";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(7, outputFiles.size(), "Should generate exactly 7 files");
    assertAllOutputs(testName, outputFiles);
  }

  /**
   * Comprehensive test exercising all API call features together:
   * - 3 endpoints (with URL, with URL, without URL)
   * - 4 API functions across multiple endpoints
   * - 2 stages with multiple rules per stage
   * - Mix of static and dynamic rules
   * - Mix of ASSERT and REPORT
   * - Mix of ON ERROR WARN / REJECT
   * - Mix of default and custom error labels
   * - Single and multiple API calls per rule
   * - Multiple function arguments
   */
  @Test
  void testApiCall_Comprehensive() throws IOException {
    String testName = "testApiCall_Comprehensive";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(11, outputFiles.size(), "Should generate exactly 11 files");
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testApiCall_ResultInVariable() throws IOException {
    String testName = "testApiCall_ResultInVariable";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(9, outputFiles.size());
    assertAllOutputs(testName, outputFiles);
  }

  @Test
  void testApiCall_IndirectDynamicDependency() throws IOException {
    String testName = "testApiCall_IndirectDynamicDependency";
    Map<String, String> outputFiles = translator.translateRules(readInput(testName));

    assertEquals(5, outputFiles.size());
    assertAllOutputs(testName, outputFiles);
  }

  //#endregion API call tests

  //#region Behaviour tests

  // A behaviour is written after ASSERT or OTHERWISE ASSERT, in the place of an expression. It is
  // translated to the test of the expression that it stands for. So each of the two tests below
  // translates the same rules twice: written with behaviours (input.efx), and written with these
  // expressions (expressions.efx). Both must give the expected output.

  @Test
  void testBehaviours_GiveTheTestOfTheirExpressions() throws IOException {
    assertSameOutputAsExpressions("testBehaviours_GiveTheTestOfTheirExpressions");
  }

  @Test
  void testBehaviours_Changeability() throws IOException {
    assertSameOutputAsExpressions("testBehaviours_Changeability");
  }

  private void assertSameOutputAsExpressions(String testName) throws IOException {
    Map<String, String> withBehaviours = translator.translateRules(readInput(testName));
    Map<String, String> withExpressions =
        translator.translateRules(readExpected(testName, "expressions.efx"));

    assertEquals(5, withBehaviours.size(), "Should generate exactly 5 files");
    assertAllOutputs(testName, withBehaviours);
    assertEquals(withExpressions, withBehaviours,
        "The rules written with behaviours and with expressions should give the same output");
  }

  @Test
  void testBehaviours_AreKeptOnTheRules() throws InstantiationException {
    String rules = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        "    ASSERT IS NOT EMPTY AS ERROR R-KND-001 FOR BT-00-Text IN 1;",
        "    ASSERT IS NOT PRESENT AS ERROR R-KND-002 FOR BT-00-Text IN 1;",
        "    ASSERT NOT REPEATED AS ERROR R-KND-003 FOR BT-00-Repeatable-Text IN 1;",
        "    ASSERT NOT MODIFIED VIA BT-00-Text == 'a' AS ERROR R-KND-004 FOR BT-00-Text IN 1;",
        "    ASSERT NOT ADDED VIA count(BT-00-Repeatable-Text) < 3",
        "        AS ERROR R-KND-005 FOR BT-00-Repeatable-Text IN 1;",
        "    ASSERT NOT REMOVED VIA count(BT-00-Repeatable-Text) > 0",
        "        AS ERROR R-KND-006 FOR BT-00-Repeatable-Text IN 1;",
        "    ASSERT OCCURS >= 2 AS ERROR R-KND-007 FOR BT-00-Repeatable-Text IN 1;",
        "    ASSERT OCCURS BETWEEN 2 AND 5 AS ERROR R-KND-008 FOR BT-00-Repeatable-Text IN 1;",
        "    ASSERT LENGTH <= 100 AS ERROR R-KND-009 FOR BT-00-Text IN 1;",
        "    ASSERT LENGTH BETWEEN 2 AND 100 AS ERROR R-KND-010 FOR BT-00-Text IN 1;",
        "    ASSERT VALUE >= -1.5 AS ERROR R-KND-011 FOR BT-00-Number IN 1;",
        "    ASSERT VALUE BETWEEN 0 AND 9999 AS ERROR R-KND-012 FOR BT-00-Number IN 1;",
        "    ASSERT IN [...accessibility] AS ERROR R-KND-013 FOR BT-00-Code IN 1;",
        "    ASSERT LIKE '^[0-9]+$' AS ERROR R-KND-014 FOR BT-00-Text IN 1;",
        "    ASSERT BT-00-Text is present AS ERROR R-KND-015 FOR BT-00-Text IN 1;",
        // A quote written with a backslash is kept as the quote. The other escapes stay.
        "    ASSERT LIKE '^O\\'Neil \\\"x\\\" \\\\ [0-9]{2}\\.$'",
        "        AS ERROR R-KND-016 FOR BT-00-Text IN 1;",
        "    ASSERT LIKE \"^a\\\"b'c$\" AS ERROR R-KND-017 FOR BT-00-Text IN 1;",
        "    ASSERT VALUE <= 12.5 AS ERROR R-KND-018 FOR BT-00-Number IN 1;",
        "    ASSERT VALUE BETWEEN -100.25 AND 9999.99 AS ERROR R-KND-019 FOR BT-00-Number IN 1;",
        "",
        "WITH ND-SubNode",
        "    WHEN BT-00-Indicator == TRUE",
        "        ASSERT BT-01-SubNode-Text is present",
        "        AS ERROR R-KND-020 FOR BT-01-SubNode-Text IN 1;",
        "    OTHERWISE ASSERT IS NOT PRESENT",
        "        AS ERROR R-KND-021 FOR BT-01-SubNode-Text IN 1;");

    Map<String, String> behaviours = new LinkedHashMap<>();
    EfxRulesTranslatorV2 translatorOfRules = new EfxRulesTranslatorV2(
        plan -> {
          for (ValidationStage stage : plan.getStages()) {
            for (RuleSet ruleSet : stage.getRuleSets()) {
              ruleSet.forEach(rule -> behaviours.put(rule.getId(), describe(rule.getBehaviour())));
              ValidationRule fallback = ruleSet.getFallbackRule();
              if (fallback != null) {
                behaviours.put(fallback.getId(), describe(fallback.getBehaviour()));
              }
            }
          }
          return Map.of();
        },
        DependencyFactoryMock.INSTANCE.createSymbolResolver(SDK_VERSION, ""),
        DependencyFactoryMock.INSTANCE.createScriptGenerator(SDK_VERSION, "",
            new EfxTranslatorOptions("udf", DecimalFormat.EFX_DEFAULT)),
        ThrowingErrorListener.INSTANCE);
    translatorOfRules.translateRules(rules);

    Map<String, String> expected = new LinkedHashMap<>();
    expected.put("R-KND-001", "MANDATORY");
    expected.put("R-KND-002", "FORBIDDEN");
    expected.put("R-KND-003", "NOT_REPEATED");
    expected.put("R-KND-004", "NOT_MODIFIED");
    expected.put("R-KND-005", "NOT_ADDED");
    expected.put("R-KND-006", "NOT_REMOVED");
    expected.put("R-KND-007", "LIMIT_COUNT >= 2");
    expected.put("R-KND-008", "LIMIT_COUNT from 2 to 5");
    expected.put("R-KND-009", "LIMIT_SIZE <= 100");
    expected.put("R-KND-010", "LIMIT_SIZE from 2 to 100");
    expected.put("R-KND-011", "LIMIT_RANGE >= -1.5");
    expected.put("R-KND-012", "LIMIT_RANGE from 0 to 9999");
    expected.put("R-KND-013", "LIMIT_VALUES accessibility");
    expected.put("R-KND-014", "MATCH_PATTERN ^[0-9]+$");
    expected.put("R-KND-015", "no behaviour");
    expected.put("R-KND-016", "MATCH_PATTERN ^O'Neil \"x\" \\\\ [0-9]{2}\\.$");
    expected.put("R-KND-017", "MATCH_PATTERN ^a\"b'c$");
    expected.put("R-KND-018", "LIMIT_RANGE <= 12.5");
    expected.put("R-KND-019", "LIMIT_RANGE from -100.25 to 9999.99");
    expected.put("R-KND-020", "no behaviour");
    expected.put("R-KND-021", "FORBIDDEN");
    assertEquals(expected, behaviours);
  }

  /**
   * Describes the behaviour that a rule keeps: its kind and the arguments that the author wrote.
   */
  private static String describe(Behaviour behaviour) {
    if (behaviour == null) {
      return "no behaviour";
    }
    String kind = behaviour.getKind().name();
    if (behaviour.getComparison() != null) {
      return kind + " " + behaviour.getComparison() + " " + behaviour.getNumber();
    }
    if (behaviour.getLowerBound() != null) {
      return kind + " from " + behaviour.getLowerBound() + " to " + behaviour.getUpperBound();
    }
    if (behaviour.getCodelist() != null) {
      return kind + " " + behaviour.getCodelist();
    }
    if (behaviour.getPattern() != null) {
      return kind + " " + behaviour.getPattern();
    }
    return kind;
  }

  @Test
  void testBehaviour_AfterReport_IsSyntaxError() {
    assertBehaviourSyntaxError("    REPORT IS NOT EMPTY",
        "line 4:11 Syntax error: unexpected 'IS' in expression.");
  }

  @Test
  void testBehaviour_ChangeabilityWithoutVia_IsSyntaxError() {
    assertBehaviourSyntaxError("    ASSERT NOT MODIFIED",
        "line 5:4 Syntax error: unexpected 'AS' in assert clause; expected 'VIA'.");
  }

  @Test
  void testBehaviour_CombinedWithAnExpression_IsSyntaxError() {
    assertBehaviourSyntaxError("    ASSERT IS NOT EMPTY and BT-00-Number > 0",
        "line 4:24 Syntax error: unexpected 'and' in as clause; expected 'AS'.");
  }

  private void assertBehaviourSyntaxError(String clause, String expectedMessage) {
    String rules = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        clause,
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;");
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translator.translateRules(rules));
    assertEquals(expectedMessage, exception.getMessage());
  }

  @Test
  void testBehaviour_ViaThatIsNotACondition_Throws() {
    String rules = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        "    ASSERT NOT MODIFIED VIA BT-00-Number",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-Text IN 1;");
    TypeMismatchException exception = assertThrows(TypeMismatchException.class,
        () -> translator.translateRules(rules));
    assertEquals("line 4:28 Type mismatch. Clause 'ASSERT' cannot take 'number'."
        + " Its condition must be 'indicator'.", exception.getMessage());
  }

  // No check of the target is made for a behaviour: it is valid where the expression that it
  // stands for is valid, and the error of that expression is reported at the behaviour.

  @Test
  void testBehaviour_ThatItsTargetDoesNotFit_GivesTheErrorOfItsExpression() {
    String rules = lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        "    ASSERT LENGTH <= 100",
        "    AS ERROR R-K7P-M2Q",
        "    FOR BT-00-StartDate IN 1;");
    TypeMismatchException exception = assertThrows(TypeMismatchException.class,
        () -> translator.translateRules(rules));
    assertEquals("line 4:11 Type mismatch. Function 'string-length' cannot take 'date'."
        + " Its argument must be 'text'.", exception.getMessage());
  }

  // The one check of its own: the lower bound of BETWEEN is written first (TEDEFO-5394).

  @Test
  void testBehaviour_OccursBetweenWithReversedBounds_Throws() {
    assertBoundsNotInOrder("    ASSERT OCCURS BETWEEN 5 AND 1", "BT-00-Repeatable-Text",
        "line 4:18 The lower bound 5 of BETWEEN is greater than its upper bound 1, so this"
            + " semantic assertion can never be satisfied. Write the lower bound first.");
  }

  @Test
  void testBehaviour_LengthBetweenWithReversedBounds_Throws() {
    assertBoundsNotInOrder("    ASSERT LENGTH BETWEEN 9 AND 2", "BT-00-Text",
        "line 4:18 The lower bound 9 of BETWEEN is greater than its upper bound 2, so this"
            + " semantic assertion can never be satisfied. Write the lower bound first.");
  }

  @Test
  void testBehaviour_ValueBetweenWithReversedBounds_Throws() {
    assertBoundsNotInOrder("    ASSERT VALUE BETWEEN 9999 AND 0", "BT-00-Number",
        "line 4:17 The lower bound 9999 of BETWEEN is greater than its upper bound 0, so this"
            + " semantic assertion can never be satisfied. Write the lower bound first.");
  }

  @Test
  void testBehaviour_ValueBetweenWithReversedDecimalAndNegativeBounds_Throws() {
    assertBoundsNotInOrder("    ASSERT VALUE BETWEEN 0.5 AND -5", "BT-00-Number",
        "line 4:17 The lower bound 0.5 of BETWEEN is greater than its upper bound -5, so this"
            + " semantic assertion can never be satisfied. Write the lower bound first.");
    assertBoundsNotInOrder("    ASSERT VALUE BETWEEN -1 AND -2.5", "BT-00-Number",
        "line 4:17 The lower bound -1 of BETWEEN is greater than its upper bound -2.5, so this"
            + " semantic assertion can never be satisfied. Write the lower bound first.");
  }

  /**
   * The bounds are compared as numbers, however they are written: without a digit before the
   * decimal point, with a space after the minus sign, or with leading zeros.
   */
  @Test
  void testBehaviour_BetweenBoundsAreComparedAsNumbers() {
    assertBoundsNotInOrder("    ASSERT VALUE BETWEEN .5 AND - 5", "BT-00-Number",
        "line 4:17 The lower bound .5 of BETWEEN is greater than its upper bound -5, so this"
            + " semantic assertion can never be satisfied. Write the lower bound first.");
    assertBoundsNotInOrder("    ASSERT OCCURS BETWEEN 010 AND 9", "BT-00-Repeatable-Text",
        "line 4:18 The lower bound 010 of BETWEEN is greater than its upper bound 9, so this"
            + " semantic assertion can never be satisfied. Write the lower bound first.");
    assertTestOf("    ASSERT OCCURS BETWEEN 002 AND 2", "BT-00-Repeatable-Text",
        "count(PathNode/RepeatableTextField/normalize-space(text())) &gt;= 002"
            + " and count(PathNode/RepeatableTextField/normalize-space(text())) &lt;= 2");
  }

  /** The error of the bounds is reported also when the target does not fit the behaviour. */
  @Test
  void testBehaviour_BetweenWithReversedBounds_IsReportedBeforeTheErrorOfTheTarget() {
    assertBoundsNotInOrder("    ASSERT LENGTH BETWEEN 9 AND 2", "BT-00-Number",
        "line 4:18 The lower bound 9 of BETWEEN is greater than its upper bound 2, so this"
            + " semantic assertion can never be satisfied. Write the lower bound first.");
  }

  private void assertBoundsNotInOrder(String clause, String target, String expectedMessage) {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translator.translateRules(ruleWith(clause, target)));
    assertEquals(expectedMessage, exception.getMessage());
    assertEquals(InvalidUsageException.ErrorCode.BETWEEN_BOUNDS_NOT_IN_ORDER,
        exception.getErrorCode());
  }

  @Test
  void testBehaviour_BetweenWithEqualBounds_IsAllowed() {
    assertTestOf("    ASSERT OCCURS BETWEEN 2 AND 2", "BT-00-Repeatable-Text",
        "count(PathNode/RepeatableTextField/normalize-space(text())) &gt;= 2"
            + " and count(PathNode/RepeatableTextField/normalize-space(text())) &lt;= 2");
    assertTestOf("    ASSERT LENGTH BETWEEN 3 AND 3", "BT-00-Text",
        "string-length(PathNode/TextField/normalize-space(text())) &gt;= 3"
            + " and string-length(PathNode/TextField/normalize-space(text())) &lt;= 3");
    assertTestOf("    ASSERT VALUE BETWEEN -1.5 AND -1.5", "BT-00-Number",
        "PathNode/NumberField/number() &gt;= -1.5 and PathNode/NumberField/number() &lt;= -1.5");
    // The same number written in two ways
    assertTestOf("    ASSERT VALUE BETWEEN 1.0 AND 1", "BT-00-Number",
        "PathNode/NumberField/number() &gt;= 1.0 and PathNode/NumberField/number() &lt;= 1");
  }

  @Test
  void testBehaviour_BetweenWithOrderedBounds_TranslatesAsBefore() {
    assertTestOf("    ASSERT OCCURS BETWEEN 1 AND 5", "BT-00-Repeatable-Text",
        "count(PathNode/RepeatableTextField/normalize-space(text())) &gt;= 1"
            + " and count(PathNode/RepeatableTextField/normalize-space(text())) &lt;= 5");
    assertTestOf("    ASSERT LENGTH BETWEEN 2 AND 9", "BT-00-Text",
        "string-length(PathNode/TextField/normalize-space(text())) &gt;= 2"
            + " and string-length(PathNode/TextField/normalize-space(text())) &lt;= 9");
    assertTestOf("    ASSERT VALUE BETWEEN -5 AND 0.5", "BT-00-Number",
        "PathNode/NumberField/number() &gt;= -5 and PathNode/NumberField/number() &lt;= 0.5");
  }

  // A number after VALUE can have any number of digits before its decimal point (TEDEFO-5395).

  @Test
  void testBehaviour_ValueWithSeveralDigitsBeforeTheDecimalPoint() {
    assertTestOf("    ASSERT VALUE >= 12.5", "BT-00-Number",
        "PathNode/NumberField/number() &gt;= 12.5");
    assertTestOf("    ASSERT VALUE BETWEEN 0 AND 9999.99", "BT-00-Number",
        "PathNode/NumberField/number() &gt;= 0 and PathNode/NumberField/number() &lt;= 9999.99");
    assertTestOf("    ASSERT VALUE BETWEEN -100.25 AND -12.5", "BT-00-Number",
        "PathNode/NumberField/number() &gt;= -100.25"
            + " and PathNode/NumberField/number() &lt;= -12.5");
  }

  /** As numbers, 100.5 is greater than 12.25; as texts it would come first. */
  @Test
  void testBehaviour_ValueBetweenWithSeveralDigitsBeforeTheDecimalPoint_ChecksTheOrder() {
    assertBoundsNotInOrder("    ASSERT VALUE BETWEEN 100.5 AND 12.25", "BT-00-Number",
        "line 4:17 The lower bound 100.5 of BETWEEN is greater than its upper bound 12.25, so"
            + " this semantic assertion can never be satisfied. Write the lower bound first.");
    assertTestOf("    ASSERT VALUE BETWEEN 12.25 AND 100.5", "BT-00-Number",
        "PathNode/NumberField/number() &gt;= 12.25"
            + " and PathNode/NumberField/number() &lt;= 100.5");
  }

  /** OCCURS and LENGTH count, so they take whole numbers only, as before. */
  @Test
  void testBehaviour_OccursOrLengthWithADecimalNumber_IsSyntaxError() {
    assertBehaviourSyntaxError("    ASSERT LENGTH <= 12.5",
        "line 4:21 Syntax error: unexpected '12.5' in assert clause; expected an integer.");
    assertBehaviourSyntaxError("    ASSERT OCCURS BETWEEN 1 AND 12.5",
        "line 4:32 Syntax error: unexpected '12.5' in assert clause; expected an integer.");
  }

  private void assertTestOf(String clause, String target, String expectedTest) {
    Map<String, String> output = translator.translateRules(ruleWith(clause, target));
    assertTrue(output.get("static/validation-stage-1a-1.sch").contains(
        "test=\"" + expectedTest + "\""), () -> "Expected the test " + expectedTest + " in "
            + output.get("static/validation-stage-1a-1.sch"));
  }

  private String ruleWith(String clause, String target) {
    return lines(
        "---- STAGE 1a ----",
        "",
        "WITH ND-Root",
        clause,
        "    AS ERROR R-K7P-M2Q",
        "    FOR " + target + " IN 1;");
  }

  //#endregion Behaviour tests
}
