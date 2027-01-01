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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.antlr.v4.runtime.misc.ParseCancellationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import eu.europa.ted.efx.exceptions.InvalidUsageException;
import eu.europa.ted.efx.exceptions.SdkInconsistencyException;
import eu.europa.ted.efx.EfxTranslator;
import eu.europa.ted.efx.EfxTranslatorOptions;
import eu.europa.ted.efx.EfxTestsBase;
import eu.europa.ted.efx.exceptions.InvalidIdentifierException;
import eu.europa.ted.efx.component.EfxTranslatorFactory;
import eu.europa.ted.efx.interfaces.EfxTemplateTranslator;
import eu.europa.ted.efx.mock.DependencyFactoryMock;
import eu.europa.ted.efx.exceptions.InvalidArgumentException;
import eu.europa.ted.efx.exceptions.InvalidIndentationException;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.exceptions.TypeMismatchException;
import eu.europa.ted.efx.interfaces.IncludedFileResolver;
import eu.europa.ted.efx.model.DecimalFormat;

class EfxTemplateTranslatorV2Test extends EfxTestsBase {
  @Override
  protected String getSdkVersion() {
    return "eforms-sdk-2.0";
  }

  @Test
  void testTranslatorReused_WithAnotherIndentation() throws InstantiationException {
    final EfxTemplateTranslator translator = EfxTranslatorFactory
        .getEfxTemplateTranslator(this.getSdkVersion(), DependencyFactoryMock.INSTANCE, DEFAULT_OPTIONS);
    translator.renderTemplate(lines("WITH BT-00-Text DISPLAY foo;", "  WITH ND-Root DISPLAY bar;") + "\n", DEFAULT_OPTIONS);
    assertEquals(translateTemplate(lines("WITH BT-00-Text DISPLAY foo;", "\tWITH ND-Root DISPLAY bar;")),
        translator.renderTemplate(lines("WITH BT-00-Text DISPLAY foo;", "\tWITH ND-Root DISPLAY bar;") + "\n", DEFAULT_OPTIONS));
  }

  @Test
  void testTranslatorReused_WithTheSameDeclarations() throws InstantiationException {
    final EfxTemplateTranslator translator = EfxTranslatorFactory
        .getEfxTemplateTranslator(this.getSdkVersion(), DependencyFactoryMock.INSTANCE, DEFAULT_OPTIONS);
    final String template = lines("LET text:$t = 'test';", "--- TEMPLATE greeting ---", "DISPLAY Hello;",
        "--- MAIN ---", "DISPLAY this is a ${$t};", "INVOKE greeting();");
    translator.renderTemplate(template + "\n", DEFAULT_OPTIONS);
    assertEquals(translateTemplate(template), translator.renderTemplate(template + "\n", DEFAULT_OPTIONS));
  }

  @Test
  void testTranslatorReused_DoesNotKeepThePreviousDeclarations() throws InstantiationException {
    final EfxTemplateTranslator translator = EfxTranslatorFactory
        .getEfxTemplateTranslator(this.getSdkVersion(), DependencyFactoryMock.INSTANCE, DEFAULT_OPTIONS);
    translator.renderTemplate(lines("--- TEMPLATE greeting ---", "DISPLAY Hello;", "--- MAIN ---", "INVOKE greeting();") + "\n",
        DEFAULT_OPTIONS);
    assertThrows(InvalidIdentifierException.class, () -> translator.renderTemplate("INVOKE greeting();\n", DEFAULT_OPTIONS));
  }

  // #region Core Template Structure -------------------------------------------

  // #region templateSection ---------------------------------------------------

  @Test
  void testTemplateDefinition_InvokeTemplate() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let some-template(string:content) -> { text('Content: ')eval($content) }",
            "let body01() -> { call(some-template(string:content='test')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE some-template ---", "LET text:$content;", "DISPLAY Content\\: ${$content};",
            "--- MAIN ---", "INVOKE some-template('test');")));
  }

  @Test
  void testTemplateDefinition_NestedInvokeTemplate() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let other-template(string:value) -> { text('Value: ')eval($value) }",
            "let invoke-template(string:param) -> { call(other-template(string:value=$param)) }",
            "let body01() -> { call(invoke-template(string:param='test')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE other-template ---", "LET text:$value;", "DISPLAY Value\\: ${$value};",
            "--- TEMPLATE invoke-template ---", "LET text:$param;", "INVOKE other-template($param);",
            "--- MAIN ---", "INVOKE invoke-template('test');")));
  }

  @Test
  void testTemplateDefinition_ChooseTemplate() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let conditional-template(boolean:condition, string:value) -> { choose { when $condition: text('Condition met: ')eval($value), when $condition = false(): text('Condition not met'), otherwise: text('Unknown condition: ')eval($condition) } }",
            "let body01() -> { call(conditional-template(boolean:condition=true(), string:value='test')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE conditional-template ---", "LET indicator:$condition, text:$value;",
            "WHEN $condition DISPLAY Condition met\\: ${$value}",
            "WHEN $condition == FALSE DISPLAY Condition not met",
            "OTHERWISE DISPLAY Unknown condition\\: ${$condition};",
            "--- MAIN ---", "INVOKE conditional-template(TRUE, 'test');")));
  }

  @Test
  void testTemplateDefinition_ParameterValidation() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let param-validation-template(string:param1, decimal:param2) -> { text('Valid parameters') }",
            "let body01() -> { call(param-validation-template(string:param1='test', decimal:param2=42)) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE param-validation-template ---", "LET text:$param1, number:$param2;", "DISPLAY Valid parameters;",
            "--- MAIN ---", "INVOKE param-validation-template('test', 42);")));
  }

  // #endregion templateSection ------------------------------------------------

  // #region parametersDeclaration ---------------------------------------------

  @Test
  void testTemplateDeclaration_NoParameters() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let simple-template() -> { text('Hello World') }",
            "let body01() -> { call(simple-template()) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE simple-template ---", "DISPLAY Hello World;",
            "--- MAIN ---", "INVOKE simple-template();")));
  }

  @Test
  void testTemplateDeclaration_SingleParameter() {
    assertEquals(
        lines(
            "TEMPLATES:", 
            "let greeting-template(string:name) -> { text('Hello ')eval($name) }",
            "let body01() -> { call(greeting-template(string:name='World')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE greeting-template ---", "LET text:$name;", "DISPLAY Hello ${$name};",
            "--- MAIN ---", "INVOKE greeting-template('World');")));
  }

  @Test
  void testTemplateDeclaration_MultipleParameters() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let complex-template(string:first, decimal:second, boolean:third) -> { text('Values: ')eval($first)text(', ')eval(for $__item in $second return format-number($__item, '# ##0,#########'))text(', ')eval($third) }",
            "let body01() -> { call(complex-template(string:first='test', decimal:second=42, boolean:third=true())) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE complex-template ---", "LET text:$first, number:$second, indicator:$third;", "DISPLAY Values\\: ${$first}, ${$second}, ${$third};",
            "--- MAIN ---", "INVOKE complex-template('test', 42, TRUE);")));
  }

  @Test
  void testTemplateDeclaration_AllParameterTypes() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let all-types-template(string:str, decimal:num, boolean:bool, date:dt, time:tm, duration:dur) -> { text('Params: ')eval($str)text(', ')eval(for $__item in $num return format-number($__item, '# ##0,#########'))text(', ')eval($bool)text(', ')eval(format-date($dt, '[D01]/[M01]/[Y0001]'))text(', ')eval(format-time($tm, '[H01]:[m01] [Z]'))text(', ')eval(for $__item in (if ((years-from-duration($dur) * 12 + months-from-duration($dur)) != 0) then (years-from-duration($dur) * 12 + months-from-duration($dur)) else (xs:dayTimeDuration($dur) div xs:dayTimeDuration('P1D'))) return format-number(round($__item, 1), '# ##0,#'))eval(for $__code in for $__item in $dur return (if ((years-from-duration($__item) * 12 + months-from-duration($__item)) != 0) then 'MONTH' else 'DAY') return ' ')label(for $__code in for $__item in $dur return (if ((years-from-duration($__item) * 12 + months-from-duration($__item)) != 0) then 'MONTH' else 'DAY') return concat('code', '|', 'name', '|', 'timeperiod.', $__code), round((if ((years-from-duration($dur) * 12 + months-from-duration($dur)) != 0) then (years-from-duration($dur) * 12 + months-from-duration($dur)) else (xs:dayTimeDuration($dur) div xs:dayTimeDuration('P1D'))), 1)) }",
            "let body01() -> { call(all-types-template(string:str='text', decimal:num=123, boolean:bool=true(), date:dt=xs:date('2023-01-01'), time:tm=xs:time('12:00:00'), duration:dur=xs:dayTimeDuration('P1D'))) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE all-types-template ---", "LET text:$str, number:$num, indicator:$bool, date:$dt, time:$tm, duration:$dur;", "DISPLAY Params\\: ${$str}, ${$num}, ${$bool}, ${$dt}, ${$tm}, ${$dur};",
            "--- MAIN ---", "INVOKE all-types-template('text', 123, TRUE, date('2023-01-01'), time('12:00:00'), day-time-duration('P1D'));")));
  }

  @Test
  void testTemplateDeclaration_SpecialCharactersInName() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let template-with-dashes(string:param) -> { text('Template: ')eval($param) }",
            "let body01() -> { call(template-with-dashes(string:param='test')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE template-with-dashes ---", "LET text:$param;", "DISPLAY Template\\: ${$param};",
            "--- MAIN ---", "INVOKE template-with-dashes('test');")));
  }

  // #endregion parametersDeclaration ------------------------------------------

  // #region Template sections with several lines ------------------------------

  @Test
  void testTemplateSection_SeveralLines() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let two-lines(string:name) -> { ",
            "call(two-lines01(string:name=$name))",
            "call(two-lines02(string:name=$name)) }",
            "let two-lines01(string:name) -> { text('Hello ')eval($name) }",
            "let two-lines02(string:name) -> { text('Goodbye ')eval($name) }",
            "let body01() -> { call(two-lines(string:name='World')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE two-lines ---",
            "LET text:$name;",
            "DISPLAY Hello ${$name};",
            "DISPLAY Goodbye ${$name};",
            "--- MAIN ---",
            "INVOKE two-lines('World');")));
  }

  @Test
  void testTemplateSection_LineWithContext() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let texts(string:prefix) -> { ",
            "for-each(/*/PathNode/TextField).call(texts01(string:prefix=$prefix)) }",
            "let texts01(string:prefix) -> { eval($prefix)text(' ')eval(./normalize-space(text())) }",
            "let body01() -> { call(texts(string:prefix='Text:')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE texts ---",
            "LET text:$prefix;",
            "WITH BT-00-Text DISPLAY ${$prefix} ${BT-00-Text};",
            "--- MAIN ---",
            "WITH ND-Root INVOKE texts('Text:');")));
  }

  @Test
  void testTemplateSection_NestedLines_ReadTheParameters() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let nested(string:p) -> { text('Top ')eval($p)",
            "for-each(/*/PathNode/TextField).call(nested01(string:p=$p)) }",
            "let nested01(string:p) -> { text('Nested ')eval($p) }",
            "let body01() -> { call(nested(string:p='x')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE nested ---",
            "LET text:$p;",
            "DISPLAY Top ${$p};",
            "  WITH BT-00-Text DISPLAY Nested ${$p};",
            "--- MAIN ---",
            "INVOKE nested('x');")));
  }

  @Test
  void testTemplateSection_OutlineNumber() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let numbered() -> { ",
            "call(numbered01()) }",
            "let numbered01() -> { text('Numbered') }",
            "let body01() -> { call(numbered()) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE numbered ---",
            "3 DISPLAY Numbered;",
            "--- MAIN ---",
            "INVOKE numbered();")));
  }

  /**
   * A template section whose single line is marked with '#' keeps a block of its own for the line,
   * as with an outline number.
   */
  @Test
  void testTemplateSection_NoOutlineNumber() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let numbered() -> { ",
            "call(numbered01()) }",
            "let numbered01() -> { text('Numbered') }",
            "let body01() -> { call(numbered()) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE numbered ---",
            "# DISPLAY Numbered;",
            "--- MAIN ---",
            "INVOKE numbered();")));
  }

  @Test
  void testTemplateSection_InvokesAnotherTemplate() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let inner(string:v) -> { eval($v) }",
            "let outer() -> { ",
            "call(outer01())",
            "call(outer02()) }",
            "let outer01() -> { call(inner(string:v='a')) }",
            "let outer02() -> { call(inner(string:v='b')) }",
            "let body01() -> { call(outer()) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE inner ---",
            "LET text:$v;",
            "DISPLAY ${$v};",
            "--- TEMPLATE outer ---",
            "INVOKE inner('a');",
            "INVOKE inner('b');",
            "--- MAIN ---",
            "INVOKE outer();")));
  }

  @Test
  void testTemplateSection_ParametersAreNotVisibleOutside() {
    assertThrows(InvalidIdentifierException.class, () -> translateTemplate(lines(
        "--- TEMPLATE t ---",
        "LET text:$p;",
        "DISPLAY ${$p};",
        "--- MAIN ---",
        "DISPLAY ${$p};")));
  }

  @Test
  void testTemplateSection_FirstLineIndented_Throws() {
    InvalidIndentationException exception = assertThrows(InvalidIndentationException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE t ---",
            "  DISPLAY x;",
            "--- MAIN ---",
            "INVOKE t();")));
    assertEquals(InvalidIndentationException.ErrorCode.START_INDENT_AT_ZERO,
        exception.getErrorCode());
  }

  @Test
  void testTemplateSection_WithoutMainSectionHeader_IsSyntaxError() {
    assertSyntaxError(() -> translateTemplate(lines(
        "--- TEMPLATE t ---",
        "DISPLAY x;",
        "INVOKE t();")));
  }

  @Test
  void testTemplateSection_WithoutLines_IsSyntaxError() {
    assertSyntaxError(() -> translateTemplate(lines(
        "--- TEMPLATE t ---",
        "LET text:$p;",
        "--- MAIN ---",
        "DISPLAY x;")));
  }

  @Test
  void testTemplateSection_ParametersAfterALine_IsSyntaxError() {
    assertSyntaxError(() -> translateTemplate(lines(
        "--- TEMPLATE t ---",
        "DISPLAY x;",
        "LET text:$p;",
        "--- MAIN ---",
        "INVOKE t();")));
  }

  @Test
  void testTemplateSection_AfterMainSection_IsSyntaxError() {
    assertSyntaxError(() -> translateTemplate(lines(
        "--- MAIN ---",
        "DISPLAY x;",
        "--- TEMPLATE t ---",
        "DISPLAY y;")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"Item-Row", "date", "date-value", "INVOKE", "BT-01-Test"})
  void testTemplateSection_IdentifiersCanBeDeclaredAndInvoked(String name) {
    assertEquals(
        translateTemplate(lines(
            "--- TEMPLATE a ---",
            "DISPLAY x;",
            "--- MAIN ---",
            "INVOKE a();")).replace("a(", name + "("),
        translateTemplate(lines(
            "--- TEMPLATE " + name + " ---",
            "DISPLAY x;",
            "--- MAIN ---",
            "INVOKE " + name + "();")));
  }

  @Test
  void testTemplateSection_NameOfALineOfAnotherTemplate_Throws() {
    InvalidIdentifierException exception = assertThrows(InvalidIdentifierException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE t ---",
            "DISPLAY one;",
            "DISPLAY two;",
            "--- TEMPLATE t01 ---",
            "DISPLAY three;",
            "--- MAIN ---",
            "INVOKE t();",
            "INVOKE t01();")));
    assertEquals(InvalidIdentifierException.ErrorCode.NAME_IS_GENERATED, exception.getErrorCode());
    assertEquals("line 4:0 Template 't01' cannot be declared: the translator would give the same"
        + " name to two of the templates and template lines it translates.", exception.getMessage());
  }

  @Test
  void testTemplateSection_NameOfAMainLine_Throws() {
    InvalidIdentifierException exception = assertThrows(InvalidIdentifierException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE body01 ---",
            "DISPLAY x;",
            "--- MAIN ---",
            "INVOKE body01();")));
    assertEquals(InvalidIdentifierException.ErrorCode.NAME_IS_GENERATED, exception.getErrorCode());
  }

  @Test
  void testTemplateSection_LinesNamedAsMainLines_Throws() {
    InvalidIdentifierException exception = assertThrows(InvalidIdentifierException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE body ---",
            "DISPLAY one;",
            "DISPLAY two;",
            "--- MAIN ---",
            "INVOKE body();")));
    assertEquals(InvalidIdentifierException.ErrorCode.NAME_IS_GENERATED, exception.getErrorCode());
  }

  @Test
  void testTranslatorReused_AfterAnErrorInATemplateSection() throws InstantiationException {
    final EfxTemplateTranslator translator = EfxTranslatorFactory
        .getEfxTemplateTranslator(this.getSdkVersion(), DependencyFactoryMock.INSTANCE, DEFAULT_OPTIONS);
    assertThrows(InvalidIdentifierException.class, () -> translator.renderTemplate(
        lines("--- TEMPLATE t ---", "LET text:$p, text:$p;", "DISPLAY x;", "--- MAIN ---",
            "INVOKE t('a', 'b');") + "\n",
        DEFAULT_OPTIONS));
    assertEquals(translateTemplate("DISPLAY ok;"),
        translator.renderTemplate("DISPLAY ok;\n", DEFAULT_OPTIONS));
    // A failure after a line of the section leaves blocks behind.
    assertThrows(InvalidIdentifierException.class, () -> translator.renderTemplate(
        lines("--- TEMPLATE t ---", "DISPLAY x;", "  DISPLAY ${$missing};", "--- MAIN ---",
            "INVOKE t();") + "\n",
        DEFAULT_OPTIONS));
    assertEquals(translateTemplate("DISPLAY ok;"),
        translator.renderTemplate("DISPLAY ok;\n", DEFAULT_OPTIONS));
  }

  @Test
  void testTemplateSection_SameNameTwice_Throws() {
    assertThrows(InvalidIdentifierException.class, () -> translateTemplate(lines(
        "--- TEMPLATE t ---",
        "DISPLAY x;",
        "--- TEMPLATE t ---",
        "DISPLAY y;",
        "--- MAIN ---",
        "INVOKE t();")));
  }

  // #endregion Template sections with several lines ---------------------------

  // #region normalTemplate and headingTemplate ---------------------------------

  @Test
  void testNormalTemplate_Caption() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { caption(text('Name'))eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY Name: ${BT-00-Text};"));
  }

  @Test
  void testNormalTemplate_CaptionWithoutWhitespace() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { caption(text('Name'))eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY Name:${BT-00-Text};"));
  }

  @Test
  void testNormalTemplate_CaptionWithWhitespaceBeforeTheColon() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { caption(text('Name'))eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY Name : ${BT-00-Text};"));
  }

  @Test
  void testNormalTemplate_ColonAtTheEnd_IsDisplayed() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Title:') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY Title:;"));
  }

  @Test
  void testNormalTemplate_ColonAtTheEndAfterWhitespace_IsDisplayedWithoutTheWhitespaceAfterIt() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Title :') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY Title : ;"));
  }

  @Test
  void testNormalTemplate_EscapedColonInTheContent() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { caption(text('Time'))text('10:30') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY Time: 10\\:30;"));
  }

  @Test
  void testNormalTemplate_EscapedColonInAWord() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('See https://example.com') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY See https\\://example.com;"));
  }

  @Test
  void testNormalTemplate_EscapedColonBeforeALink_IsPartOfTheLinkText() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { hyperlink(text('Read:'), 'u') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY Read\\:@{'u'};"));
  }

  @Test
  void testHeadingTemplate_Colon_IsText() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Name: ')eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("1 WITH BT-00-Text DISPLAY Name: ${BT-00-Text};"));
  }

  @Test
  void testHeadingTemplate_ColonAtTheEnd_IsText() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Title:') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("1 WITH BT-00-Text DISPLAY Title:;"));
  }

  @Test
  void testHeadingTemplate_SeveralColons_AreText() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Time: 10:30') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("1 WITH BT-00-Text DISPLAY Time: 10:30;"));
  }

  @Test
  void testHeadingTemplate_EscapedColon_IsText() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('a:b') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("1 WITH BT-00-Text DISPLAY a\\:b;"));
  }

  @Test
  void testNormalTemplate_CaptionAndEndingColonInAlternatives() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { choose { when 1 = 1: caption(text('One'))eval(for $__item in 1 return format-number($__item, '# ##0,#########')), when 1 = 2: text('Two:'), otherwise: text('Three') } }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text WHEN 1 == 1 DISPLAY One: ${1} WHEN 1 == 2 DISPLAY Two: OTHERWISE DISPLAY Three;"));
  }

  @Test
  void testNormalTemplate_CaptionInATemplateSection() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let with-caption(string:content) -> { caption(text('Content'))eval($content) }",
            "let body01() -> { call(with-caption(string:content='test')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE with-caption ---", "LET text:$content;", "DISPLAY Content: ${$content};", "--- MAIN ---", "INVOKE with-caption('test');")));
  }

  @Test
  void testNormalTemplate_CaptionInTheSummarySection() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Main') }",
            "let summary01() -> { caption(text('Summary'))eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*).call(body01())",
            "SUMMARY:",
            "for-each(/*/PathNode/TextField).call(summary01())"),
        translateTemplate(lines(
            "DISPLAY Main;", "--- SUMMARY ---", "WITH BT-00-Text DISPLAY Summary: ${BT-00-Text};")));
  }

  @Test
  void testNormalTemplate_SecondColon_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate("WITH BT-00-Text DISPLAY a: b: c;"));
    assertEquals("line 1:28 Syntax error: unexpected ': ' in template line; expected ';'. Write a colon that is text as '\\:'.", exception.getMessage());
  }

  @Test
  void testNormalTemplate_ColonAtTheStart_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate("WITH BT-00-Text DISPLAY : x;"));
    assertEquals("line 1:24 Syntax error: unexpected ': ' in template content. Write a colon that is text as '\\:'.", exception.getMessage());
  }

  @Test
  void testHeadingTemplate_ColonAtTheStart_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate("1 WITH BT-00-Text DISPLAY : x;"));
    assertEquals("line 1:26 Syntax error: unexpected ': ' in template content. Write a colon that is text as '\\:'.", exception.getMessage());
  }

  @Test
  void testNormalTemplate_ColonBeforeALink_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate("WITH BT-00-Text DISPLAY Read:@{'u'};"));
    assertEquals("line 1:29 Syntax error: unexpected '@{' in template line; expected ';'.", exception.getMessage());
  }

  // #endregion normalTemplate and headingTemplate ------------------------------

  // #region templateFragment --------------------------------------------------

  @Test
  void testTemplateFragment_TextAndExpression() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Value is: ')eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY Value is\\: ${BT-00-Text};"));
  }

  @Test
  void testTemplateFragment_TextAndLabel() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Field: ')label(concat('field', '|', 'name', '|', 'BT-00-Text')) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY Field\\: #{field|name|BT-00-Text};"));
  }

  @Test
  void testTemplateFragment_MixedContent() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Label: ')label(concat('field', '|', 'name', '|', 'BT-00-Text'))text(' Value: ')eval(./normalize-space(text()))text(' End') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY Label\\: #{field|name|BT-00-Text} Value\\: ${BT-00-Text} End;"));
  }

  @Test
  void testTemplateFragment_OnlyExpression() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY ${BT-00-Text};"));
  }

  @Test
  void testTemplateFragment_OnlyLabel() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(concat('field', '|', 'name', '|', 'BT-00-Text')) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{field|name|BT-00-Text};"));
  }

  @Test
  void testTemplateFragment_MultipleExpressions() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { eval(for $__item in ./number() return format-number($__item, '# ##0,#########'))text(' + ')eval(for $__item in ./number() return format-number($__item, '# ##0,#########'))text(' = ')eval(for $__item in ./number() + ./number() return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*/PathNode/NumberField).call(body01())"),
        translateTemplate("WITH BT-00-Number DISPLAY ${BT-00-Number} + ${BT-00-Number} = ${BT-00-Number + BT-00-Number};"));
  }

  // #region textBlock ---------------------------------------------------------

  @Test
  void testTextBlock_SimpleText() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Simple text content') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("DISPLAY Simple text content;"));
  }

  @Test
  void testTextBlock_WithWhitespace() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Text with   spaces') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("DISPLAY   Text with   spaces  ;"));
  }

  @Test
  void testTextBlock_WithSpecialCharacters() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Text with special chars: &#60;&#62;&#38;&#34;&#39;') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("DISPLAY Text with special chars\\: <>&#38;\"';"));
  }

  @Test
  void testTextBlock_MultipleTextBlocks() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('First block ')eval('')text(' Second block') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("DISPLAY First block ${''} Second block;"));
  }

  @Test
  void testTextBlock_WithNewlines() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Line 1')line-break()text('Line 2')line-break()text('Line 3') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("DISPLAY Line 1 \\nLine 2\\n  Line 3;"));
  }

  @Test
  void testTextBlock_WithEscapedCharacters() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Text with quotes: &#34;&#39; and backslash: \\\\') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("DISPLAY Text with quotes\\: \"' and backslash\\: \\\\;"));
  }

  // #endregion textBlock ------------------------------------------------------

  // #region linkedTextBlock ---------------------------------------------------
  
  @Test
  void testLinkedTextBlock() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('here is a ')hyperlink(text('Link'), 'http://example.com')text('. How about it?') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("DISPLAY here is a Link@{'http://example.com'}. How about it?;"));
  }

  @Test
  void testLinkedTextBlock_WithSpecialCharacters_IsEscaped() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('see ')hyperlink(text('a&#60;b'), 'http://example.com') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("DISPLAY see a<b@{'http://example.com'};"));
  }

  @Test
  void testLinkedLabelBlock() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('here is a linked label: ')hyperlink(label(concat('field', '|', 'name', '|', 'BT-00-Text')), 'http://example.com')text('. How about it?') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("DISPLAY here is a linked label\\: #{field|name|BT-00-Text}@{'http://example.com'}. How about it?;"));
  }

    @Test
  void testLinkedExpressionBlock() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('here is a ')hyperlink(eval('multi word link'), 'http://example.com')text('. How about it?') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("DISPLAY here is a ${'multi word link'}@{'http://example.com'}. How about it?;"));
  }

  // #endregion linkedTextBlock ------------------------------------------------

  // #endregion templateFragment -----------------------------------------------

  @Test
  void testTemplate_ComplexNesting() {
    assertEquals(
        lines(
            "TEMPLATES:", 
            "let complex-template(string:field) -> { text('name ')eval($field)text(' label ')label(concat('field', '|', 'name', '|', $field)) }",
            "let body01() -> { call(complex-template(string:field='BT-00-Text')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE complex-template ---", "LET text:$field;", "DISPLAY name ${$field} label #{field|name|${$field}};",
            "--- MAIN ---", "INVOKE complex-template('BT-00-Text');")));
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
    final EfxTemplateTranslator translator = EfxTranslatorFactory
        .getEfxTemplateTranslator(this.getSdkVersion(), DependencyFactoryMock.INSTANCE, DEFAULT_OPTIONS);
    final String template = "DISPLAY Hello;";
    assertEquals(translateTemplate(template),
        translator.renderTemplate(lines(template, lastLine), DEFAULT_OPTIONS));
  }

  // #endregion Core Template Structure ----------------------------------------

  // #region Globals -----------------------------------------------------------

  @Test
  void testGlobals_VariableDeclaration() {
    assertEquals(
        lines(
            "GLOBALS:",
            "string:t3='a'",
            "decimal:n1=12",
            "string:t1=$t3",
            "string:test(string:p1, decimal:p2) -> { concat($p1, $t1) }",
            "decimal:n2=$n1 + 1",
            "string:t4=udf:test($t3, 22)",
            "TEMPLATES:",
            "let body01(string:t2) -> { eval(PathNode/TextField/normalize-space(text())) }",
            "MAIN:",
            "for-each(/*).call(body01(string:t2=udf:test($t3, 99)))"), //
        translateTemplate(lines(
            "// comment", //
            "LET text:$t3='a'; // comment",
            "LET number:$n1=12;",
            " // comment",
            "LET text:$t1=$t3;",
            "LET text:?test(text:$p1, number:$p2) = concat($p1, $t1);",
            "LET number:$n2 = $n1 + 1;",
            "LET text:$t4= ?test($t3, 22);",
            "WITH ND-Root, text:$t2=?test($t3, 99) DISPLAY ${BT-00-Text};")));
  }

  @Test
  void testGlobals_NamedTemplates() {
    assertEquals(
        lines(
            "GLOBALS:",
            "string:t3='a'",
            "decimal:n1=12",
            "string:t1=$t3",
            "string:test(string:p1, decimal:p2) -> { concat($p1, $t1) }",
            "decimal:n2=$n1 + 1",
            "string:t4=udf:test($t3, 22)",
            "TEMPLATES:",
            "let some-template(string:text1, string:text2) -> { eval(/*/PathNode/TextField/normalize-space(text()))text(' dokimi&#59; ')eval($text2)text(' &#59;')",
            "for-each(/*/PathNode/NumberField).call(some-template01(string:text1=$text1, string:text2=$text2)) }",
            "let some-template01(string:text1, string:text2) -> { eval(../TextField/normalize-space(text())) }",
            "let body01(string:ctx2) -> { #2: eval(./normalize-space(text()))text(' lala')",
            "for-each(../NumberField).call(body0101(string:ctx2=$ctx2, decimal:ctx3=.))",
            "for-each(.).call(body0102(string:ctx2=$ctx2, string:ctx=., string:t2=udf:test($t3, 99)))",
            "for-each(.).call(body0103(string:ctx2=$ctx2, string:ctx4=., string:t5=udf:test($t3, 99))) }",
            "let body0101(string:ctx2, decimal:ctx3) -> { eval(../TextField/normalize-space(text())) }",
            "let body0102(string:ctx2, string:ctx, string:t2) -> { call(some-template(string:text1=$ctx/normalize-space(text()), string:text2=$t2) with nestingLevelOffset 1, headingLevelOffset 1 and navIdPrefix '2') }",
            "let body0103(string:ctx2, string:ctx4, string:t5) -> { eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01(string:ctx2=.))"),
        translateTemplate(lines(
            "// comment", //
            "LET text:$t3='a';// comment",
            "LET number:$n1 = 12; // comment",
            "LET text:$t1 = $t3;",
            "LET text:?test(text:$p1, number:$p2) = concat($p1, $t1);",
            "LET number:$n2 = $n1 + 1;",
            "LET text:$t4= ?test($t3, 22);",
            "--- TEMPLATE some-template ---", "LET text:$text1, text:$text2;", "DISPLAY ${BT-00-Text} dokimi&#59; ${$text2} &#59;;",
            "  WITH BT-00-Number DISPLAY ${BT-00-Text};",
            "--- MAIN ---", "2 WITH context:$ctx2=BT-00-Text DISPLAY ${BT-00-Text} lala;",
            "  3 WITH context:$ctx3=BT-00-Number DISPLAY ${BT-00-Text};",
            "  WITH context:$ctx = BT-00-Text, text:$t2 = ?test($t3, 99) INVOKE some-template($ctx, $t2);",
            "  WITH context:$ctx4 = BT-00-Text, text:$t5 = ?test($t3, 99) DISPLAY ${BT-00-Text};")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"1", "?", "#", "#tag"})
  void testInvokeTemplate_FromAHeading_IsASyntaxError(final String marker) {
    // The template takes the place of the line that invokes it, so the line cannot be a heading.
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE t ---", "DISPLAY T;",
            "--- MAIN ---", marker + " WITH ND-Root INVOKE t();")));
    assertTrue(exception.getMessage().endsWith(
        "A heading cannot invoke a template. Invoke it from a line under the heading."),
        exception.getMessage());
  }

  @Test
  void testInvokeTemplate_FromAHeadingWithAlternatives_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE t ---", "DISPLAY T;",
            "--- MAIN ---", "#tag WHEN 1 == 1 INVOKE t();")));
    assertTrue(exception.getMessage().endsWith(
        "A heading cannot invoke a template. Invoke it from a line under the heading."),
        exception.getMessage());
  }

  @ParameterizedTest
  @ValueSource(strings = {"#tag DISPLAY ${1 INVOKE};", "#tag WHEN (1 == 1 INVOKE) DISPLAY x;"})
  void testInvokeTemplate_InvokeInAnExpression_KeepsItsOwnMessage(final String line) {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("--- MAIN ---", line)));
    assertFalse(exception.getMessage().contains("A heading cannot invoke a template"),
        exception.getMessage());
  }

  @Test
  void testInvokeTemplate_ErrorInTheArguments_KeepsItsOwnMessage() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE t ---", "DISPLAY T;",
            "--- MAIN ---", "WHEN 1 == 1 INVOKE t(,);")));
    assertTrue(exception.getMessage().endsWith("Syntax error: unexpected ',' in invoke clause."),
        exception.getMessage());
  }

  @Test
  void testInvokeTemplate_WhenDisplayOtherwiseInvoke_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE t ---", "DISPLAY T;",
            "--- MAIN ---", "WITH ND-Root WHEN 1 == 1 DISPLAY x OTHERWISE INVOKE t();")));
    assertTrue(exception.getMessage().endsWith(
        "A line cannot both display content and invoke a template. Use DISPLAY in all its alternatives, or INVOKE in all of them."),
        exception.getMessage());
  }

  @Test
  void testInvokeTemplate_WhenInvokeOtherwiseDisplay_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE t ---", "DISPLAY T;",
            "--- MAIN ---", "WITH ND-Root WHEN 1 == 1 INVOKE t() OTHERWISE DISPLAY x;")));
    assertTrue(exception.getMessage().endsWith(
        "A line cannot both display content and invoke a template. Use DISPLAY in all its alternatives, or INVOKE in all of them."),
        exception.getMessage());
  }

  @Test
  void testInvokeTemplate_LinesNestedInAnInvokingLineOfATemplate() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE t ---", "DISPLAY T;",
            "--- TEMPLATE u ---", "WITH ND-Root WHEN 1 == 1 INVOKE t() OTHERWISE INVOKE t();",
            "\tDISPLAY nested;",
            "--- MAIN ---", "WITH ND-Root INVOKE u();")));
    assertEquals(InvalidUsageException.ErrorCode.LINES_NESTED_IN_INVOCATION,
        exception.getErrorCode());
  }

  @Test
  void testInvokeTemplate_InEveryAlternative_IsAllowed() {
    // Both alternatives invoke a template: the line chooses which template takes its place.
    assertEquals(
        lines(
            "TEMPLATES:",
            "let t() -> { text('T') }",
            "let u() -> { text('U') }",
            "let body01() -> { #1: text('A')",
            "for-each(.).call(body0101()) }",
            "let body0101() -> { choose { when 1 = 1: call(t() with nestingLevelOffset 1, headingLevelOffset 1 and navIdPrefix '1'), otherwise: call(u() with nestingLevelOffset 1, headingLevelOffset 1 and navIdPrefix '1') } }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE t ---", "DISPLAY T;",
            "--- TEMPLATE u ---", "DISPLAY U;",
            "--- MAIN ---",
            "1 WITH ND-Root DISPLAY A;",
            "\tWITH ND-Root WHEN 1 == 1 INVOKE t() OTHERWISE INVOKE u();")));
  }

  @Test
  void testInvokeTemplate_Nesting() {
    // The template takes the place of the line that invokes it, so nothing can be nested in it.
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE some-template ---", "LET text:$t;", "DISPLAY --${$t}--;",
            "--- MAIN ---", "WITH context:$ctx1 = BT-00-Text, text:$tx='++' INVOKE some-template($tx);",
            "  WITH BT-00-StartDate DISPLAY Nested content;")));
    assertEquals(InvalidUsageException.ErrorCode.LINES_NESTED_IN_INVOCATION,
        exception.getErrorCode());
  }

  @Test
  void testGlobals_NoTemplateLines() {
    assertEquals(
        lines(
            "GLOBALS:",
            "string:t3='a'",
            "decimal:n1=12",
            "string:t1=$t3",
            "string:test(string:p1, decimal:p2) -> { concat($p1, $t1) }",
            "decimal:n2=$n1 + 1",
            "string:t4=udf:test($t3, 22)"), //
        translateTemplate(lines(
            "// comment", //
            "LET text:$t3='a';// comment",
            "LET number:$n1=12;",
            "LET text:$t1=$t3;",
            "LET text:?test(text:$p1, number:$p2) = concat($p1, $t1);",
            "LET number:$n2 = $n1 + 1;",
            "LET text:$t4= ?test($t3, 22);")));
  }

  @Test
  void testGlobals_DictionaryDeclaration() {
    assertEquals(
        lines(
            "GLOBALS:", 
            "let dic index /*/PathNode/NumberField by ../TextField/normalize-space(text());",
            "TEMPLATES:",
            "let body01() -> { eval(for $__item in key('dic', 'key') return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET $dic INDEX BT-00-Number BY BT-00-Text;",
            "DISPLAY ${$dic[of 'key']};")));
  }

  @Test
  void testDictionaryLookup_WithAVariableKeyAndAPosition() {
    var template = this.lines(
        "LET $entries INDEX BT-00-Text BY BT-00-Text;",
        "WITH ND-Root, text:$key = 'x' DISPLAY ${$entries[of $key][at 1]};");
    var result = this.translateTemplate(template);
    assertTrue(result.contains("key('entries', $key)"), result);
  }

  @Test
  void testDictionaryLookup_InIndexOnPath() {
    // A lookup reads the root, which each element of the path reads the same, so the position is
    // not bound
    assertEquals(
        lines(
            "GLOBALS:",
            "let d index /*/PathNode/TextField by ./normalize-space(text());",
            "TEMPLATES:",
            "let body01() -> { withholdable(eval((PathNode/RepeatableTextField)[count(key('d', 'x'))]/normalize-space(text())), "
                + "wasWithheld: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv', "
                + "isWithheld: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and (not(exists(NoticeInformationNondisclosure/InformationDisclosureDate)) or NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date()), "
                + "isMasked: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and (PathNode/RepeatableTextField)[count(key('d', 'x'))]/normalize-space(text()) = 'unpublished', "
                + "isDisclosed: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and not((not(exists(NoticeInformationNondisclosure/InformationDisclosureDate)) or NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date())) and not((PathNode/RepeatableTextField)[count(key('d', 'x'))]/normalize-space(text()) = 'unpublished'), "
                + "privacyCode: 'rep-text-priv', "
                + "publicationDate: NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()), "
                + "justificationCode: NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationCode/normalize-space(text()), "
                + "justificationDescription: NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationDescription/normalize-space(text())) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET $d INDEX BT-00-Text BY BT-00-Text;",
            "WITH ND-Root DISPLAY ${BT-00-Repeatable-Text[at count($d[of 'x'])]};")));
  }

  @Test
  void testDictionaryLookup_InFilterInIndexOnList() {
    // The filter reads the root from each of its own elements, not from the values of the list
    assertEquals(
        lines(
            "GLOBALS:",
            "let d index /*/PathNode/TextField by ./normalize-space(text());",
            "TEMPLATES:",
            "let body01() -> { eval(for $__item in for $c in . return (1,2)[count($c/PathNode/RepeatableTextField[count(key('d', 'x')) = 1]/normalize-space(text()))] return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET $d INDEX BT-00-Text BY BT-00-Text;",
            "WITH ND-Root DISPLAY ${for context:$c in ND-Root return [1, 2][at count($c::BT-00-Repeatable-Text[count($d[of 'x']) == 1])]};")));
  }

  // #endregion Globals --------------------------------------------------------

  @Test
  void testDisplayTemplate() {
    assertEquals(
        lines(
            "GLOBALS:",
            "string:t='test'",
            "TEMPLATES:",
            "let body01() -> { text('this is a ')eval($t) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET text:$t = 'test';",
            "DISPLAY this is a ${$t};")));
  }

  // #region Sequence variable declarations ------------------------------------

  @Test
  void testDisplayTemplate_WithTextSequenceVariable() {
    assertEquals(
        lines(
            "GLOBALS:",
            "string*:items=('a','b','c')",
            "TEMPLATES:",
            "let body01() -> { text('count: ')eval(for $__item in count($items) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET text*:$items = ['a', 'b', 'c'];",
            "DISPLAY count\\: ${count($items)};")));
  }

  @Test
  void testDisplayTemplate_WithNumericSequenceVariable() {
    assertEquals(
        lines(
            "GLOBALS:",
            "decimal*:nums=(1,2,3)",
            "TEMPLATES:",
            "let body01() -> { text('count: ')eval(for $__item in count($nums) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET number*:$nums = [1, 2, 3];",
            "DISPLAY count\\: ${count($nums)};")));
  }

  @Test
  void testDisplayTemplate_WithBooleanSequenceVariable() {
    assertEquals(
        lines(
            "GLOBALS:",
            "boolean*:flags=(true(),false())",
            "TEMPLATES:",
            "let body01() -> { text('count: ')eval(for $__item in count($flags) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET indicator*:$flags = [TRUE, FALSE];",
            "DISPLAY count\\: ${count($flags)};")));
  }

  @Test
  void testDisplayTemplate_WithDateSequenceVariable() {
    assertEquals(
        lines(
            "GLOBALS:",
            "date*:dates=(xs:date('2024-01-01Z'),xs:date('2024-12-31Z'))",
            "TEMPLATES:",
            "let body01() -> { text('count: ')eval(for $__item in count($dates) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET date*:$dates = [2024-01-01Z, 2024-12-31Z];",
            "DISPLAY count\\: ${count($dates)};")));
  }

  @Test
  void testDisplayTemplate_WithTimeSequenceVariable() {
    assertEquals(
        lines(
            "GLOBALS:",
            "time*:times=(xs:time('10:00:00Z'),xs:time('18:00:00Z'))",
            "TEMPLATES:",
            "let body01() -> { text('count: ')eval(for $__item in count($times) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET time*:$times = [10:00:00Z, 18:00:00Z];",
            "DISPLAY count\\: ${count($times)};")));
  }

  @Test
  void testDisplayTemplate_WithDurationSequenceVariable() {
    assertEquals(
        lines(
            "GLOBALS:",
            "duration*:durs=(xs:yearMonthDuration('P1Y'),xs:yearMonthDuration('P2M'))",
            "TEMPLATES:",
            "let body01() -> { text('count: ')eval(for $__item in count($durs) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET duration*:$durs = [P1Y, P2M];",
            "DISPLAY count\\: ${count($durs)};")));
  }

  // #endregion Sequence variable declarations ---------------------------------

  // #region Function declarations ---------------------------------------------

  @Test
  void testDisplayTemplate_WithNumericFunction() {
    assertEquals(
        lines(
            "GLOBALS:",
            "decimal:twice(decimal:n) -> { $n * 2 }",
            "TEMPLATES:",
            "let body01() -> { text('twice: ')eval(for $__item in udf:twice(21) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET number:?twice(number:$n) = $n * 2;",
            "DISPLAY twice\\: ${?twice(21)};")));
  }

  @Test
  void testDisplayTemplate_WithDateFunction() {
    assertEquals(
        lines(
            "GLOBALS:",
            "date:nextDay(date:d) -> { ($d + xs:dayTimeDuration('P1D')) }",
            "TEMPLATES:",
            "let body01() -> { text('next day: ')eval(format-date(udf:nextDay(xs:date('2024-01-01Z')), '[D01]/[M01]/[Y0001]')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET date:?nextDay(date:$d) = add-duration($d, P1D);",
            "DISPLAY next day\\: ${?nextDay(2024-01-01Z)};")));
  }

  @Test
  void testDisplayTemplate_DatePlusDuration_IsDisplayedAsADate() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('deadline: ')eval(format-date((PathNode/StartDateField/xs:date(text()) + xs:dayTimeDuration('P3D')), '[D01]/[M01]/[Y0001]')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("DISPLAY deadline\\: ${BT-00-StartDate + P3D};"));
  }

  @Test
  void testDisplayTemplate_DateTimePlusDuration_IsDisplayedAsADateTime() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('reply by: ')eval(format-dateTime((current-dateTime() + xs:dayTimeDuration('P3D')), '[D01]/[M01]/[Y0001] [H01]:[m01] [Z]')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY reply by\\: ${current-date-time() + P3D};"));
  }

  @Test
  void testDisplayTemplate_WithTimeFunction() {
    assertEquals(
        lines(
            "GLOBALS:",
            "time:noon() -> { xs:time('12:00:00Z') }",
            "TEMPLATES:",
            "let body01() -> { text('noon: ')eval(format-time(udf:noon(), '[H01]:[m01] [Z]')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET time:?noon() = 12:00:00Z;",
            "DISPLAY noon\\: ${?noon()};")));
  }

  @Test
  void testDisplayTemplate_WithDurationFunction() {
    assertEquals(
        lines(
            "GLOBALS:",
            "duration:week() -> { xs:dayTimeDuration('P7D') }",
            "TEMPLATES:",
            "let body01() -> { text('days: ')eval(for $__item in days-from-duration(udf:week()) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET duration:?week() = P1W;",
            "DISPLAY days\\: ${days(?week())};")));
  }

  /** A function can give a date-time, which the template compares with another. */
  @Test
  void testDisplayTemplate_WithDateTimeFunction() {
    assertEquals(
        lines(
            "GLOBALS:",
            "dateTime:now() -> { current-dateTime() }",
            "TEMPLATES:",
            "let body01() -> { text('late: ')eval(dateTime(adjust-date-to-timezone(PathNode/StartTimeField/../StartDateField/xs:date(text()), ()), PathNode/StartTimeField/xs:time(text())) < udf:now()) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET date-time:?now() = current-date-time();",
            "DISPLAY late\\: ${BT-00-StartTime:dateTime < ?now()};")));
  }

  /** A template parameter can be a date-time, and an invocation passes it. */
  @Test
  void testTemplateParameter_DateTime() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let late(dateTime:p) -> { text('late: ')eval(dateTime(adjust-date-to-timezone(/*/PathNode/StartTimeField/../StartDateField/xs:date(text()), ()), /*/PathNode/StartTimeField/xs:time(text())) < $p) }",
            "let body01() -> { call(late(dateTime:p=current-dateTime())) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE late ---",
            "LET date-time:$p;",
            "DISPLAY late\\: ${BT-00-StartTime:dateTime < $p};",
            "--- MAIN ---",
            "INVOKE late(current-date-time());")));
  }

  /** A date-time is displayed as its date followed by its time, by default in the short style. */
  @Test
  void testExpressionBlock_DateTime_DisplaysItsDateAndTime() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { eval(format-dateTime(current-dateTime(), '[D01]/[M01]/[Y0001] [H01]:[m01] [Z]')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${current-date-time()};"));
  }

  /** A date-time literal is displayed as any date-time. */
  @Test
  void testExpressionBlock_DateTimeLiteral() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { eval(format-dateTime(xs:dateTime('2026-12-17T10:00:00Z'), '[D01]/[M01]/[Y0001] [H01]:[m01] [Z]')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${2026-12-17T10:00:00Z};"));
  }

  @Test
  void testExpressionBlock_DateTimeInTheLongStyle() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { eval(format-dateTime(current-dateTime(), '[D01] [MNn] [Y0001] [H01]:[m01]:[s01] [Z]', 'en', (), ())) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${current-date-time()|long};"));
  }

  /** A list of date-times displays each, as dates and times do. */
  @Test
  void testExpressionBlock_DateTimesOfAField_DisplaysEach() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { eval(for $__item in for $__occurrence in SubNode/RepeatableInSubNode/Time return dateTime(adjust-date-to-timezone($__occurrence/../Date/xs:date(text()), ()), $__occurrence/xs:time(text())) return format-dateTime($__item, '[D01] [MNn,3-3] [Y0001] [H01]:[m01]:[s01]', 'en', (), ())) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-13-Time:dateTime|medium};"));
  }

  /** format-short of a date-time reads the same as format-short of its date and its time. */
  @Test
  void testFormatShortFunction_DateTime() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { eval(format-dateTime(current-dateTime(), '[D01]/[M01]/[Y0001] [H01]:[m01] [Z]')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${format-short(current-date-time())};"));
  }

  // A function's parameters are declared in its own scope, which closes after its body.

  @Test
  void testFunctionScope_ParameterIsNotDeclaredInTheNextFunction() {
    InvalidIdentifierException exception = assertThrows(InvalidIdentifierException.class,
        () -> translateTemplate(lines("LET text:?a(text:$x) = $x;", "LET text:?b() = $x;",
            "DISPLAY ${?b()};")));
    assertEquals(InvalidIdentifierException.ErrorCode.UNDECLARED_IDENTIFIER,
        exception.getErrorCode());
    assertEquals("line 2:16 Variable '$x' is not declared.", exception.getMessage());
  }

  @Test
  void testFunctionScope_ParameterIsNotDeclaredInATemplateLine() {
    InvalidIdentifierException exception = assertThrows(InvalidIdentifierException.class,
        () -> translateTemplate(lines("LET text:?a(text:$x) = $x;", "DISPLAY ${$x};")));
    assertEquals(InvalidIdentifierException.ErrorCode.UNDECLARED_IDENTIFIER,
        exception.getErrorCode());
    assertEquals("line 2:10 Variable '$x' is not declared.", exception.getMessage());
  }

  @Test
  void testFunctionScope_TwoFunctionsTakeParametersOfTheSameName() {
    assertEquals(
        lines(
            "GLOBALS:",
            "string:a(string:x) -> { $x }",
            "string:b(string:x) -> { $x }",
            "TEMPLATES:",
            "let body01() -> { eval(udf:b('c')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines("LET text:?a(text:$x) = $x;", "LET text:?b(text:$x) = $x;",
            "DISPLAY ${?b('c')};")));
  }

  @Test
  void testFunctionScope_VariableTakesTheNameOfAParameter() {
    assertEquals(
        lines(
            "GLOBALS:",
            "string:a(string:x) -> { $x }",
            "string:x='b'",
            "TEMPLATES:",
            "let body01() -> { eval($x) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines("LET text:?a(text:$x) = $x;", "LET text:$x = 'b';",
            "DISPLAY ${$x};")));
  }

  @Test
  void testFunctionScope_FunctionTakesTheNameOfAParameter() {
    assertEquals(
        lines(
            "GLOBALS:",
            "string:a(string:x) -> { $x }",
            "string:x() -> { 'd' }",
            "TEMPLATES:",
            "let body01() -> { eval(udf:x()) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines("LET text:?a(text:$x) = $x;", "LET text:?x() = 'd';",
            "DISPLAY ${?x()};")));
  }

  @Test
  void testFunctionScope_TemplateTakesAParameterOfTheSameName() {
    assertEquals(
        lines(
            "GLOBALS:",
            "string:a(string:x) -> { $x }",
            "TEMPLATES:",
            "let t(string:x) -> { eval($x) }",
            "let body01() -> { call(t(string:x='c')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines("LET text:?a(text:$x) = $x;",
            "--- TEMPLATE t ---", "LET text:$x;", "DISPLAY ${$x};", "--- MAIN ---", "INVOKE t('c');")));
  }

  @Test
  void testFunctionScope_FunctionCannotTakeTheNameOfItsParameter() {
    assertNameClash("line 1:0 Function '?x' has the same name as Parameter '$x', already"
        + " declared in this scope.", "LET text:?x(text:$x) = $x;", "DISPLAY ${?x('c')};");
  }

  // #endregion Function declarations ------------------------------------------

  // #region Sequence function declarations ------------------------------------

  @Test
  void testDisplayTemplate_WithTextSequenceFunction() {
    assertEquals(
        lines(
            "GLOBALS:",
            "string*:getItems() -> { ('a','b','c') }",
            "TEMPLATES:",
            "let body01() -> { text('count: ')eval(for $__item in count(udf:getItems()) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET text*:?getItems() = ['a', 'b', 'c'];",
            "DISPLAY count\\: ${count(?getItems())};")));
  }

  @Test
  void testDisplayTemplate_WithNumericSequenceFunction() {
    assertEquals(
        lines(
            "GLOBALS:",
            "decimal*:getNumbers() -> { (1,2,3) }",
            "TEMPLATES:",
            "let body01() -> { text('count: ')eval(for $__item in count(udf:getNumbers()) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET number*:?getNumbers() = [1, 2, 3];",
            "DISPLAY count\\: ${count(?getNumbers())};")));
  }

  @Test
  void testDisplayTemplate_WithBooleanSequenceFunction() {
    assertEquals(
        lines(
            "GLOBALS:",
            "boolean*:getFlags() -> { (true(),false()) }",
            "TEMPLATES:",
            "let body01() -> { text('count: ')eval(for $__item in count(udf:getFlags()) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET indicator*:?getFlags() = [TRUE, FALSE];",
            "DISPLAY count\\: ${count(?getFlags())};")));
  }

  @Test
  void testDisplayTemplate_WithDateSequenceFunction() {
    assertEquals(
        lines(
            "GLOBALS:",
            "date*:getDates() -> { (xs:date('2024-01-01Z'),xs:date('2024-12-31Z')) }",
            "TEMPLATES:",
            "let body01() -> { text('count: ')eval(for $__item in count(udf:getDates()) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET date*:?getDates() = [2024-01-01Z, 2024-12-31Z];",
            "DISPLAY count\\: ${count(?getDates())};")));
  }

  @Test
  void testDisplayTemplate_WithTimeSequenceFunction() {
    assertEquals(
        lines(
            "GLOBALS:",
            "time*:getTimes() -> { (xs:time('10:00:00Z'),xs:time('18:00:00Z')) }",
            "TEMPLATES:",
            "let body01() -> { text('count: ')eval(for $__item in count(udf:getTimes()) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET time*:?getTimes() = [10:00:00Z, 18:00:00Z];",
            "DISPLAY count\\: ${count(?getTimes())};")));
  }

  @Test
  void testDisplayTemplate_WithDurationSequenceFunction() {
    assertEquals(
        lines(
            "GLOBALS:",
            "duration*:getDurations() -> { (xs:yearMonthDuration('P1Y'),xs:yearMonthDuration('P2M')) }",
            "TEMPLATES:",
            "let body01() -> { text('count: ')eval(for $__item in count(udf:getDurations()) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET duration*:?getDurations() = [P1Y, P2M];",
            "DISPLAY count\\: ${count(?getDurations())};")));
  }

  // #endregion Sequence function declarations ---------------------------------

  // #region Sequence parameter declarations -----------------------------------

  @Test
  void testDisplayTemplate_WithTextSequenceParameter() {
    assertEquals(
        lines(
            "GLOBALS:",
            "string*:processItems(string*:items) -> { $items }",
            "TEMPLATES:",
            "let body01() -> { text('done') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET text*:?processItems(text*:$items) = $items;",
            "DISPLAY done;")));
  }

  @Test
  void testDisplayTemplate_WithNumericSequenceParameter() {
    assertEquals(
        lines(
            "GLOBALS:",
            "decimal*:processNumbers(decimal*:nums) -> { $nums }",
            "TEMPLATES:",
            "let body01() -> { text('done') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET number*:?processNumbers(number*:$nums) = $nums;",
            "DISPLAY done;")));
  }

  @Test
  void testDisplayTemplate_WithBooleanSequenceParameter() {
    assertEquals(
        lines(
            "GLOBALS:",
            "boolean*:processFlags(boolean*:flags) -> { $flags }",
            "TEMPLATES:",
            "let body01() -> { text('done') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET indicator*:?processFlags(indicator*:$flags) = $flags;",
            "DISPLAY done;")));
  }

  @Test
  void testDisplayTemplate_WithDateSequenceParameter() {
    assertEquals(
        lines(
            "GLOBALS:",
            "date*:processDates(date*:dates) -> { $dates }",
            "TEMPLATES:",
            "let body01() -> { text('done') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET date*:?processDates(date*:$dates) = $dates;",
            "DISPLAY done;")));
  }

  @Test
  void testDisplayTemplate_WithTimeSequenceParameter() {
    assertEquals(
        lines(
            "GLOBALS:",
            "time*:processTimes(time*:times) -> { $times }",
            "TEMPLATES:",
            "let body01() -> { text('done') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET time*:?processTimes(time*:$times) = $times;",
            "DISPLAY done;")));
  }

  @Test
  void testDisplayTemplate_WithDurationSequenceParameter() {
    assertEquals(
        lines(
            "GLOBALS:",
            "duration*:processDurations(duration*:durs) -> { $durs }",
            "TEMPLATES:",
            "let body01() -> { text('done') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET duration*:?processDurations(duration*:$durs) = $durs;",
            "DISPLAY done;")));
  }

  // #endregion Sequence parameter declarations --------------------------------

  // #region templateLine ------------------------------------------------------

  @Test
  void testTemplateLine_NoIndentation() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('foo') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY foo;"));
  }

  /**
   * A line marked with '?' gets the next number among the lines at its level. The number of a line
   * without nested lines is not displayed.
   */
  @Test
  void testTemplateLine_AutogeneratedOutline() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('Implicit 1 (shown)')",
            "for-each(../..).call(body0101()) }",
            "let body0101() -> { #1.1: text('Implicit 1.1 (shown)')",
            "for-each(PathNode/NumberField).call(body010101()) }",
            "let body010101() -> { text('Implicit 1.1.1 (hidden)') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"), //
        translateTemplate(lines(
            "? WITH BT-00-Text DISPLAY Implicit 1 (shown);",
            "\t? WITH ND-Root DISPLAY Implicit 1.1 (shown);",
            "\t\tWITH BT-00-Number DISPLAY Implicit 1.1.1 (hidden);")));
  }

  @Test
  @ResourceLock(Resources.LOCALE)
  void testTemplateLine_AutogeneratedOutline_AsciiDigitsWhateverTheDefaultLocale() {
    Locale formatLocale = Locale.getDefault(Locale.Category.FORMAT);
    try {
      Locale.setDefault(Locale.Category.FORMAT, Locale.of("ar", "EG"));
      assertEquals(
          lines(
              "TEMPLATES:",
              "let body01() -> { #1: text('Implicit 1 (shown)')",
              "for-each(../..).call(body0101()) }",
              "let body0101() -> { #1.1: text('Implicit 1.1 (shown)')",
              "for-each(PathNode/NumberField).call(body010101()) }",
              "let body010101() -> { text('Implicit 1.1.1 (hidden)') }",
              "MAIN:",
              "for-each(/*/PathNode/TextField).call(body01())"), //
          translateTemplate(lines(
              "? WITH BT-00-Text DISPLAY Implicit 1 (shown);",
              "\t? WITH ND-Root DISPLAY Implicit 1.1 (shown);",
              "\t\tWITH BT-00-Number DISPLAY Implicit 1.1.1 (hidden);")));
    } finally {
      Locale.setDefault(Locale.Category.FORMAT, formatLocale);
    }
  }

  /**
   * A line marked with a number gets this number. The number of a line without nested lines is not
   * displayed.
   */
  @Test
  void testTemplateLine_ExplicitOutline() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #2: text('foo')",
            "for-each(../..).call(body0101()) }",
            "let body0101() -> { #2.3: text('bar')",
            "for-each(PathNode/NumberField).call(body010101()) }",
            "let body010101() -> { text('foo') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"), //
        translateTemplate(lines(
            "2 WITH BT-00-Text DISPLAY foo;",
            "\t3WITH ND-Root DISPLAY bar;",
            "\t\tWITH BT-00-Number DISPLAY foo;")));
  }

  /**
   * A line marked with '?' after a line marked with a number gets the next number. The number of a
   * line without nested lines is not displayed.
   */
  @Test
  void testTemplateLine_MixedOutline() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #2: text('foo')",
            "for-each(../..).call(body0101()) }",
            "let body0101() -> { #2.1: text('bar')",
            "for-each(PathNode/NumberField).call(body010101()) }",
            "let body010101() -> { text('foo') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"), //
        translateTemplate(lines(
            "2WITH BT-00-Text DISPLAY foo;",
            "\t? WITH ND-Root DISPLAY bar;",
            "\t\tWITH BT-00-Number DISPLAY foo;")));
  }

  /**
   * A line marked with '#' gets no number, and the numbers of the lines nested in it do not include
   * one for it.
   */
  @Test
  void testTemplateLine_SuppressedOutline() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #2: text('foo')",
            "for-each(../..).call(body0101()) }",
            "let body0101() -> { text('bar')",
            "for-each(PathNode/NumberField).call(body010101()) }",
            "let body010101() -> { text('foo') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"), //
        translateTemplate(lines(
            "2WITH BT-00-Text DISPLAY foo;",
            "\t#WITH ND-Root DISPLAY bar;",
            "\t\tWITH BT-00-Number DISPLAY foo;")));
  }

  /**
   * A line marked with '#' gets no number. A line nested in it and marked with '?' starts the
   * numbering again.
   */
  @Test
  void testTemplateLine_SuppressedOutlineAtParent() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('foo')",
            "for-each(../..).call(body0101()) }",
            "let body0101() -> { #1: text('bar')",
            "for-each(PathNode/NumberField).call(body010101()) }",
            "let body010101() -> { text('foo') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"), //
        translateTemplate(lines(
            "#WITH BT-00-Text DISPLAY foo;",
            "\t? WITH ND-Root DISPLAY bar;",
            "\t\tWITH BT-00-Number DISPLAY foo;")));
  }

  /**
   * A line without a marker gets no number, even when lines are nested in it.
   */
  @Test
  void testTemplateLine_NoOutlineMarker() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('foo')",
            "for-each(../..).call(body0101()) }",
            "let body0101() -> { text('bar')",
            "for-each(PathNode/NumberField).call(body010101()) }",
            "let body010101() -> { text('foo') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"), //
        translateTemplate(lines(
            "WITH BT-00-Text DISPLAY foo;",
            "\tWITH ND-Root DISPLAY bar;",
            "\t\tWITH BT-00-Number DISPLAY foo;")));
  }

  /**
   * A line marked with '?' that has no nested lines gets a number, which is not displayed, and which
   * the next line marked with '?' counts from.
   */
  @Test
  void testTemplateLine_AutogeneratedOutline_AfterALineWithoutNestedLines() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('foo') }",
            "let body02() -> { #2: text('bar')",
            "for-each(../NumberField).call(body0201()) }",
            "let body0201() -> { text('foo') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())",
            "for-each(/*/PathNode/TextField).call(body02())"), //
        translateTemplate(lines(
            "? WITH BT-00-Text DISPLAY foo;",
            "? WITH BT-00-Text DISPLAY bar;",
            "\tWITH BT-00-Number DISPLAY foo;")));
  }

  /**
   * Zero is not an outline number: '#' marks a line without a number.
   */
  @Test
  void testTemplateLine_OutlineNumberZero_IsASyntaxError() {
    final ParseCancellationException error = assertThrows(ParseCancellationException.class,
        () -> translateTemplate("0 WITH BT-00-Text DISPLAY foo;"));
    assertEquals("line 1:0 Syntax error: unexpected character '0'.", error.getMessage());
  }

  /**
   * A line marked with '#' at the top of the main template gets no number.
   */
  @Test
  void testTemplateLine_NoOutlineNumber_AtTopLevel() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('foo') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"), //
        translateTemplate(lines(
            "# WITH BT-00-Text DISPLAY foo;")));
  }

  @Test
  void testTemplateLine_OutlineNumberTooLarge() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate("2147483648 WITH BT-00-Text DISPLAY foo;"));
    assertEquals(InvalidUsageException.ErrorCode.OUTLINE_NUMBER_TOO_LARGE, exception.getErrorCode());
    assertEquals("line 1:0 Outline number '2147483648' is too large: the largest is 2147483647.",
        exception.getMessage());
  }

  @Test
  void testTemplateLine_Tag() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('foo') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"), //
        translateTemplate(lines(
            "#notice-info WITH BT-00-Text DISPLAY foo;")));
  }

  @Test
  void testNavigationAddress_GivenTwiceForTheSameElement() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "#lot WITH BT-00-Text DISPLAY foo;",
            "#lot WITH BT-00-Text DISPLAY bar;")));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_ADDRESS_GIVEN_TWICE,
        exception.getErrorCode());
    assertEquals(
        "line 2:0 Another heading displayed for the same element has the navigation address 'lot'. Give the two headings different numbers or tags, or place them under different headings.",
        exception.getMessage());
  }

  @Test
  void testNavigationAddress_GivenTwice_ByAHeadingAndATemplate() {
    // A heading of the main section and the heading of a template invoked under the same heading.
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE lines ---",
            "#lot DISPLAY foo;",
            "--- MAIN ---",
            "1 WITH BT-00-Text DISPLAY bar;",
            "\t#lot DISPLAY foo;",
            "\tINVOKE lines();")));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_ADDRESS_GIVEN_TWICE,
        exception.getErrorCode());
  }

  @Test
  void testNavigationAddress_GivenTwice_ByTwoCallsUnderTheSameHeading() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE org ---",
            "#details DISPLAY foo;",
            "--- MAIN ---",
            "1 WITH ND-Root DISPLAY bar;",
            "\tINVOKE org();",
            "\tINVOKE org();")));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_ADDRESS_GIVEN_TWICE,
        exception.getErrorCode());
  }

  @Test
  void testNavigationAddress_TheSameTemplateUnderTwoHeadings() {
    assertDoesNotThrow(() -> translateTemplate(lines(
        "--- TEMPLATE org ---",
        "#details DISPLAY foo;",
        "--- MAIN ---",
        "1 WITH ND-Root DISPLAY Buyer;",
        "\tINVOKE org();",
        "2 WITH ND-Root DISPLAY Review body;",
        "\tINVOKE org();",
        "--- NAVIGATION ---",
        "1 WITH ND-Root DISPLAY Buyer;",
        "\t#details DISPLAY foo;",
        "2 WITH ND-Root DISPLAY Review body;",
        "\t#details DISPLAY foo;")));
  }

  @Test
  void testNavigationAddress_TwoCallsWithArgumentsThatSelectDifferentElements() {
    // The context uses the parameter, so each call can display the heading for another element.
    assertDoesNotThrow(() -> translateTemplate(lines(
        "--- TEMPLATE info ---",
        "LET text:$lot;",
        "#details WITH BT-00-Text[BT-00-Text == $lot] DISPLAY Lot ${BT-00-Text};",
        "--- MAIN ---",
        "WITH ND-Root INVOKE info('LOT-0001');",
        "WITH ND-Root INVOKE info('LOT-0002');")));
  }

  @Test
  void testNavigationAddress_TwoCallsWithTheSameArguments() {
    // Both calls select the same element: the heading is displayed twice with the same address.
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE info ---",
            "LET text:$lot;",
            "#details WITH BT-00-Text[BT-00-Text == $lot] DISPLAY Lot ${BT-00-Text};",
            "--- MAIN ---",
            "WITH ND-Root INVOKE info('LOT-0001');",
            "WITH ND-Root INVOKE info('LOT-0001');")));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_ADDRESS_GIVEN_TWICE,
        exception.getErrorCode());
  }

  @Test
  void testNavigationAddress_TwoCallsWithTheSameParameterInATemplate() {
    // Both calls of info receive the same value through pair: the collision is found once pair is
    // called.
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE info ---",
            "LET text:$lot;",
            "#details WITH BT-00-Text[BT-00-Text == $lot] DISPLAY Lot;",
            "--- TEMPLATE pair ---",
            "LET text:$id;",
            "INVOKE info($id);",
            "INVOKE info($id);",
            "--- MAIN ---",
            "WITH ND-Root INVOKE pair('A');")));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_ADDRESS_GIVEN_TWICE,
        exception.getErrorCode());
  }

  @Test
  void testNavigationAddress_AnArgumentThatNamesAParameterOfTheCaller() {
    // $b in the argument is the parameter of outer, not the second parameter of info.
    assertDoesNotThrow(() -> translateTemplate(lines(
        "--- TEMPLATE info ---",
        "LET text:$a, text:$b;",
        "#details WITH BT-00-Text[BT-00-Text == $a] DISPLAY Lot;",
        "--- TEMPLATE outer ---",
        "LET text:$b;",
        "INVOKE info($b, 'fixed');",
        "--- MAIN ---",
        "WITH ND-Root INVOKE outer('A');",
        "WITH ND-Root INVOKE outer('B');")));
  }

  @Test
  void testNavigationAddress_AnArgumentThatDependsOnTheElementOfTheCall() {
    // The same argument is evaluated for different elements, so it can have different values.
    assertDoesNotThrow(() -> translateTemplate(lines(
        "--- TEMPLATE info ---",
        "LET text:$lot;",
        "#details WITH BT-00-Text[BT-00-Text == $lot] DISPLAY Lot;",
        "--- MAIN ---",
        "WITH BT-00-Text[BT-00-Text == 'A'] INVOKE info(BT-00-Text);",
        "WITH BT-00-Text[BT-00-Text == 'B'] INVOKE info(BT-00-Text);")));
  }

  @Test
  void testNavigationAddress_CallsWithDifferentArgumentsAreNotEstablishedAsTheSameElement() {
    // A known miss: the heading does not use the parameter, but the arguments differ.
    assertDoesNotThrow(() -> translateTemplate(lines(
        "--- TEMPLATE info ---",
        "LET number:$n;",
        "#details WITH BT-00-Text[BT-00-Text == 'a'] DISPLAY Literal;",
        "--- MAIN ---",
        "WITH ND-Root INVOKE info(1);",
        "WITH ND-Root INVOKE info(2);")));
  }

  @Test
  void testNavigationAddress_TwoHeadingsWhosePredicatesExcludeEachOther() {
    // Their contexts differ by their predicates, so they are not taken as the same element.
    assertDoesNotThrow(() -> translateTemplate(lines(
        "1 WITH ND-Root DISPLAY Notice;",
        "\t#x WITH ND-Root[BT-00-Text == 'a'] DISPLAY A;",
        "\t#x WITH ND-Root[BT-00-Text != 'a'] DISPLAY B;")));
  }

  @Test
  void testNavigationAddress_ALineWithoutContextAndALineThatDeclaresTheSameOne() {
    // A line without a context is displayed in the context above, as the line that declares it.
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "1 WITH ND-Root DISPLAY Notice;",
            "\t#x WITH ND-Root DISPLAY A;",
            "\t#x DISPLAY B;")));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_ADDRESS_GIVEN_TWICE,
        exception.getErrorCode());
  }

  @Test
  void testNavigationAddress_TheSameContextAfterAParameterIsGivenAnotherValue() {
    // In select, $x is 'B', so its context selects other elements than the same one in outer.
    assertDoesNotThrow(() -> translateTemplate(lines(
        "--- TEMPLATE select ---",
        "LET text:$x;",
        "#details WITH BT-00-Text[BT-00-Text == $x] DISPLAY B;",
        "--- TEMPLATE inherit ---",
        "LET text:$x;",
        "#details DISPLAY A;",
        "--- TEMPLATE outer ---",
        "LET text:$x;",
        "WITH BT-00-Text[BT-00-Text == $x] INVOKE select('B');",
        "WITH BT-00-Text[BT-00-Text == $x] INVOKE inherit('B');",
        "--- MAIN ---",
        "WITH ND-Root INVOKE outer('A');")));
  }

  @Test
  void testNavigationAddress_TheSameContextWithAConditionOnTheCurrentElement() {
    // The condition depends on the element it is declared in, so the same context can select
    // another element at each level.
    assertDoesNotThrow(() -> translateTemplate(lines(
        "WITH ND-RepeatableNode[at 1] DISPLAY Start;",
        "\t#x WITH /ND-RepeatableNode[at BT-00-Number-In-Repeatable-Node] DISPLAY A;",
        "\tWITH /ND-RepeatableNode[at BT-00-Number-In-Repeatable-Node] DISPLAY Middle;",
        "\t\t#x WITH /ND-RepeatableNode[at BT-00-Number-In-Repeatable-Node] DISPLAY B;")));
  }

  @Test
  void testNavigationAddress_ANestedContextOnTheSameElementIsAKnownMiss() {
    // A known miss: the nested WITH ND-Root is a step of its own, so the paths differ.
    assertDoesNotThrow(() -> translateTemplate(lines(
        "WITH ND-Root DISPLAY Notice;",
        "\t#x WITH ND-Root DISPLAY A;",
        "#x WITH ND-Root DISPLAY B;")));
  }

  @Test
  void testNavigationAddress_TwoHeadingsWhoseContextsHaveDifferentPredicates() {
    // The predicates can select different elements: the check cannot establish a collision.
    assertDoesNotThrow(() -> translateTemplate(lines(
        "#details WITH BT-00-Text[BT-00-Text == 'a'] DISPLAY A;",
        "#details WITH BT-00-Text[BT-00-Text == 'b'] DISPLAY B;")));
  }

  @Test
  void testNavigationAddress_TwoHeadingsWhoseContextsHaveTheSamePredicate() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "#details WITH BT-00-Text[BT-00-Text == 'a'] DISPLAY A;",
            "#details WITH BT-00-Text[BT-00-Text == 'a'] DISPLAY B;")));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_ADDRESS_GIVEN_TWICE,
        exception.getErrorCode());
  }

  @Test
  void testNavigationAddress_ATemplateThatPassesItsParameterOn() {
    // The argument of the outer call reaches the inner template through its parameter.
    assertDoesNotThrow(() -> translateTemplate(lines(
        "--- TEMPLATE info ---",
        "LET text:$lot;",
        "#details WITH BT-00-Text[BT-00-Text == $lot] DISPLAY Lot ${BT-00-Text};",
        "--- TEMPLATE outer ---",
        "LET text:$id;",
        "WITH ND-Root INVOKE info($id);",
        "--- MAIN ---",
        "WITH ND-Root INVOKE outer('LOT-0001');",
        "WITH ND-Root INVOKE outer('LOT-0002');")));
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE info ---",
            "LET text:$lot;",
            "#details WITH BT-00-Text[BT-00-Text == $lot] DISPLAY Lot ${BT-00-Text};",
            "--- TEMPLATE outer ---",
            "LET text:$id;",
            "WITH ND-Root INVOKE info($id);",
            "--- MAIN ---",
            "WITH ND-Root INVOKE outer('LOT-0001');",
            "WITH ND-Root INVOKE outer('LOT-0001');")));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_ADDRESS_GIVEN_TWICE,
        exception.getErrorCode());
  }

  @Test
  void testNavigationAddress_TwoCallsUnderOneHeadingForDifferentElements() {
    assertDoesNotThrow(() -> translateTemplate(lines(
        "--- TEMPLATE org ---",
        "#details DISPLAY foo;",
        "--- MAIN ---",
        "1 WITH ND-Root DISPLAY bar;",
        "\tWITH BT-00-Text INVOKE org();",
        "\tWITH BT-00-Number INVOKE org();")));
  }

  @Test
  void testNavigationAddress_CallsInAlternativesOfOneLine() {
    assertDoesNotThrow(() -> translateTemplate(lines(
        "--- TEMPLATE org ---",
        "#details DISPLAY foo;",
        "--- MAIN ---",
        "1 WITH ND-Root DISPLAY a;",
        "\tWITH ND-Root WHEN 1 == 2 INVOKE org() OTHERWISE INVOKE org();")));
  }

  @Test
  void testNavigationAddress_ThroughNestedTemplates() {
    assertDoesNotThrow(() -> translateTemplate(lines(
        "--- TEMPLATE info ---",
        "#lala DISPLAY foo;",
        "--- TEMPLATE outer ---",
        "#details DISPLAY bar;",
        "\tINVOKE info();",
        "--- MAIN ---",
        "1 WITH ND-Root DISPLAY a;",
        "\t2 WITH ND-Root DISPLAY b;",
        "\t\tWITH ND-Root INVOKE outer();",
        "--- NAVIGATION ---",
        "1 WITH ND-Root DISPLAY a;",
        "\t2 WITH ND-Root DISPLAY b;",
        "\t\t#details DISPLAY bar;",
        "\t\t\t#lala DISPLAY foo;")));
  }

  @Test
  void testNavigationSection_ATemplateInvokedByANormalLine() {
    // Its headings are navigation entries, which need headings in the main section.
    final String template = String.join("\n",
        "--- TEMPLATE org ---",
        "#details DISPLAY foo;",
        "--- MAIN ---",
        "%s",
        "--- NAVIGATION ---",
        "1 WITH ND-Root DISPLAY Buyer;",
        "\tINVOKE org();");
    assertDoesNotThrow(() -> translateTemplate(lines(String.format(template,
        "1 WITH ND-Root DISPLAY Buyer;\n\tINVOKE org();"))));
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(String.format(template, "1 WITH ND-Root DISPLAY Buyer;"))));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_ENTRY_WITHOUT_HEADING,
        exception.getErrorCode());
  }

  @Test
  void testTemplate_ManyTemplatesInvokingEachOther_AreCheckedQuickly() {
    // Each template invokes the one before it twice: the check visits each template once.
    final List<String> template = new ArrayList<>(List.of("--- TEMPLATE t0 ---", "DISPLAY leaf;"));
    for (int index = 1; index <= 30; index++) {
      template.add("--- TEMPLATE t" + index + " ---");
      template.add("INVOKE t" + (index - 1) + "();");
      template.add("INVOKE t" + (index - 1) + "();");
    }
    template.add("--- MAIN ---");
    template.add("WITH ND-Root DISPLAY Main;");
    assertTimeoutPreemptively(Duration.ofSeconds(10),
        () -> translateTemplate(lines(template.toArray(new String[0]))));
  }

  @Test
  void testTemplate_ManyTemplatesInvokingEachOtherInAlternatives_WithAHeading_AreCheckedQuickly() {
    // The heading reached through both alternatives of each template is counted once.
    final List<String> template =
        new ArrayList<>(List.of("--- TEMPLATE t0 ---", "#leaf DISPLAY leaf;"));
    for (int index = 1; index <= 30; index++) {
      template.add("--- TEMPLATE t" + index + " ---");
      template.add("WHEN 1 == 1 INVOKE t" + (index - 1) + "() OTHERWISE INVOKE t" + (index - 1)
          + "();");
    }
    template.add("--- MAIN ---");
    template.add("WITH ND-Root INVOKE t30();");
    assertTimeoutPreemptively(Duration.ofSeconds(10),
        () -> translateTemplate(lines(template.toArray(new String[0]))));
  }

  @Test
  void testTemplate_ManyTemplatesInvokingEachOtherTwice_WithAHeading_FailQuickly() {
    // The heading is displayed twice with the same address, which is found without counting the
    // ways to reach it.
    final List<String> template =
        new ArrayList<>(List.of("--- TEMPLATE t0 ---", "#leaf DISPLAY leaf;"));
    for (int index = 1; index <= 30; index++) {
      template.add("--- TEMPLATE t" + index + " ---");
      template.add("INVOKE t" + (index - 1) + "();");
      template.add("INVOKE t" + (index - 1) + "();");
    }
    template.add("--- MAIN ---");
    template.add("WITH ND-Root INVOKE t30();");
    InvalidUsageException exception = assertTimeoutPreemptively(Duration.ofSeconds(10),
        () -> assertThrows(InvalidUsageException.class,
            () -> translateTemplate(lines(template.toArray(new String[0])))));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_ADDRESS_GIVEN_TWICE,
        exception.getErrorCode());
  }

  @Test
  void testNavigationAddress_GivenTwice_ByATemplateWhoseLinesHaveTheSameContext() {
    // One line of pair inherits the context of the invocation, the other declares the same one.
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE leaf ---",
            "#leaf DISPLAY Leaf;",
            "--- TEMPLATE pair ---",
            "INVOKE leaf();",
            "WITH ND-Root INVOKE leaf();",
            "--- MAIN ---",
            "WITH ND-Root INVOKE pair();")));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_ADDRESS_GIVEN_TWICE,
        exception.getErrorCode());
  }

  @Test
  void testNavigationSection_HeadingWithoutTagInAnInvokedTemplate() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE info ---",
            "# DISPLAY Info;",
            "--- MAIN ---",
            "WITH ND-Root INVOKE info();",
            "--- NAVIGATION ---",
            "WITH ND-Root INVOKE info();")));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_HEADING_WITHOUT_TAG,
        exception.getErrorCode());
  }

  @Test
  void testMainSection_HeadingWithoutTagInAnInvokedTemplate() {
    // A bare '#' is allowed in a template that the navigation section does not invoke.
    translateTemplate(lines(
        "--- TEMPLATE info ---",
        "# DISPLAY Info;",
        "--- MAIN ---",
        "WITH ND-Root INVOKE info();"));
  }

  @Test
  void testTemplate_ManyTemplatesInvokingEachOtherInAlternatives_AreCheckedQuickly() {
    // Each template invokes the one before it in both alternatives: each template is analysed once.
    final List<String> template = new ArrayList<>(List.of("--- TEMPLATE t0 ---", "DISPLAY leaf;"));
    for (int index = 1; index <= 30; index++) {
      template.add("--- TEMPLATE t" + index + " ---");
      template.add("WHEN 1 == 1 INVOKE t" + (index - 1) + "() OTHERWISE INVOKE t" + (index - 1)
          + "();");
    }
    template.add("--- MAIN ---");
    template.add("WITH ND-Root INVOKE t30();");
    assertTimeoutPreemptively(Duration.ofSeconds(10),
        () -> translateTemplate(lines(template.toArray(new String[0]))));
  }

  @Test
  void testInvokeTemplate_UnderTwoHeadings_AddsTheAddressOfEachHeading() {
    // Each call puts the level and the address of the line it is in above the template; a line puts nothing.
    assertEquals(
        lines(
            "TEMPLATES:",
            "let org() -> { ",
            "call(org01()) }",
            "let org01() -> { text('foo') }",
            "let body01() -> { #1: text('Buyer')",
            "for-each(.).call(body0101()) }",
            "let body0101() -> { call(org() with nestingLevelOffset 1, headingLevelOffset 1 and navIdPrefix '1') }",
            "let body02() -> { #2: text('Review body')",
            "for-each(.).call(body0201()) }",
            "let body0201() -> { call(org() with nestingLevelOffset 1, headingLevelOffset 1 and navIdPrefix '2') }",
            "MAIN:",
            "for-each(/*).call(body01())",
            "for-each(/*).call(body02())"),
        translateTemplate(lines(
        "--- TEMPLATE org ---",
        "#details DISPLAY foo;",
        "--- MAIN ---",
        "1 WITH ND-Root DISPLAY Buyer;",
        "\tINVOKE org();",
        "2 WITH ND-Root DISPLAY Review body;",
        "\tINVOKE org();")));
  }

  @Test
  void testInvokeTemplate_InATemplate_AddsTheAddressInThatTemplate() {
    // The call of outer puts 1_2 above it, and the call of info in outer puts details.
    assertEquals(
        lines(
            "TEMPLATES:",
            "let info() -> { ",
            "call(info01()) }",
            "let info01() -> { text('foo') }",
            "let outer() -> { ",
            "call(outer01()) }",
            "let outer01() -> { text('bar')",
            "for-each(/*).call(outer0101()) }",
            "let outer0101() -> { call(info() with nestingLevelOffset 1, headingLevelOffset 1 and navIdPrefix 'details') }",
            "let body01() -> { #1: text('a')",
            "for-each(.).call(body0101()) }",
            "let body0101() -> { #1.2: text('b')",
            "for-each(.).call(body010101()) }",
            "let body010101() -> { call(outer() with nestingLevelOffset 2, headingLevelOffset 2 and navIdPrefix '1_2') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
        "--- TEMPLATE info ---",
        "#lala DISPLAY foo;",
        "--- TEMPLATE outer ---",
        "#details DISPLAY bar;",
        "\tINVOKE info();",
        "--- MAIN ---",
        "1 WITH ND-Root DISPLAY a;",
        "\t2 WITH ND-Root DISPLAY b;",
        "\t\tWITH ND-Root INVOKE outer();")));
  }

  @Test
  void testInvokeTemplate_InAlternatives_AddsTheAddressInEachBranch() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let org() -> { ",
            "call(org01()) }",
            "let org01() -> { text('foo') }",
            "let body01() -> { #1: text('a')",
            "for-each(.).call(body0101()) }",
            "let body0101() -> { choose { when 1 = 2: call(org() with nestingLevelOffset 1, headingLevelOffset 1 and navIdPrefix '1'), otherwise: call(org() with nestingLevelOffset 1, headingLevelOffset 1 and navIdPrefix '1') } }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
        "--- TEMPLATE org ---",
        "#details DISPLAY foo;",
        "--- MAIN ---",
        "1 WITH ND-Root DISPLAY a;",
        "\tWITH ND-Root WHEN 1 == 2 INVOKE org() OTHERWISE INVOKE org();")));
  }

  @Test
  void testInvokeTemplate_FromTheNavigationSection_AddsTheAddressAsInTheMainSection() {
    // The navigation entry is addressed as the heading of the main section that it links to.
    assertEquals(
        lines(
            "TEMPLATES:",
            "let org() -> { ",
            "call(org01()) }",
            "let org01() -> { text('foo') }",
            "let body01() -> { #1: text('Buyer')",
            "for-each(.).call(body0101()) }",
            "let body0101() -> { call(org() with nestingLevelOffset 1, headingLevelOffset 1 and navIdPrefix '1') }",
            "let nav01() -> { #1: text('Buyer')",
            "for-each(.).call(nav0101()) }",
            "let nav0101() -> { call(org() with nestingLevelOffset 1, headingLevelOffset 1 and navIdPrefix '1') }",
            "MAIN:",
            "for-each(/*).call(body01())",
            "",
            "NAV:",
            "for-each(/*).call(nav01())"),
        translateTemplate(lines(
        "--- TEMPLATE org ---",
        "#details DISPLAY foo;",
        "--- MAIN ---",
        "1 WITH ND-Root DISPLAY Buyer;",
        "\tINVOKE org();",
        "--- NAVIGATION ---",
        "1 WITH ND-Root DISPLAY Buyer;",
        "\tINVOKE org();")));
  }

  @Test
  void testTemplate_InvokingItselfThroughAnother() {
    // A template is declared before the lines that invoke it, so a circle through two templates
    // cannot be written: the first template invokes one that is not declared yet.
    InvalidIdentifierException exception = assertThrows(InvalidIdentifierException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE first ---",
            "#lala DISPLAY foo;",
            "\tINVOKE second();",
            "--- TEMPLATE second ---",
            "#lili DISPLAY bar;",
            "\tINVOKE first();",
            "--- MAIN ---",
            "INVOKE first();")));
    assertEquals("line 3:1 Template 'second' is not declared.", exception.getMessage());
  }

  @Test
  void testTemplate_InvokingItself() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE again ---",
            "#lala DISPLAY foo;",
            "\tINVOKE again();",
            "--- MAIN ---",
            "INVOKE again();")));
    assertEquals(InvalidUsageException.ErrorCode.RECURSIVE_TEMPLATE_INVOCATION,
        exception.getErrorCode());
    assertEquals(
        "line 3:1 Template 'again' invokes itself, directly or through other templates. A template cannot be invoked recursively.",
        exception.getMessage());
  }

  @Test
  void testTemplateLine_TagReserved() {
    // Without a space after it, '#include' is read as a tag, which the translator rejects.
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate("#includeWITH BT-00-Text DISPLAY foo;"));
    assertEquals(InvalidUsageException.ErrorCode.TAG_RESERVED, exception.getErrorCode());
    assertEquals(
        "line 1:0 'include' cannot be a tag: '#include' starts an include directive.",
        exception.getMessage());
  }

  @Test
  void testTemplateLine_SameOutlineNumberTwice() {
    // Alternative headings, displayed for different elements, may have the same number.
    assertDoesNotThrow(() -> translateTemplate(lines(
        "1 WITH BT-00-Text DISPLAY foo;",
        "1 WITH BT-00-Number DISPLAY bar;")));
  }

  @Test
  void testNavigationSection_EntriesLinkToTheirHeadings() {
    // A tag of a template section, a tag and a number of the main section can be linked to.
    assertDoesNotThrow(() -> translateTemplate(lines(
        "--- TEMPLATE lines ---",
        "#lot WITH BT-00-Text DISPLAY foo;",
        "--- MAIN ---",
        "#notice-info WITH ND-Root DISPLAY foo;",
        "\t1 WITH BT-00-Text DISPLAY bar;",
        "INVOKE lines();",
        "--- NAVIGATION ---",
        "#lot WITH BT-00-Text DISPLAY foo;",
        "#notice-info WITH ND-Root DISPLAY foo;",
        "\t1 WITH BT-00-Text DISPLAY bar;",
        "WITH BT-00-Text DISPLAY a normal line;")));
  }

  @Test
  void testNavigationSection_HyperlinkInAHeading() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "#help WITH ND-Root DISPLAY Help;",
            "--- NAVIGATION ---",
            "#help WITH ND-Root DISPLAY Help@{'https://example.com'};")));
    assertEquals(InvalidUsageException.ErrorCode.HYPERLINK_IN_NAVIGATION_HEADING,
        exception.getErrorCode());
    assertEquals(
        "line 3:0 A heading of the navigation section cannot display a hyperlink block, because what it displays is the link to its heading in the main section.",
        exception.getMessage());
  }

  @Test
  void testNavigationSection_HyperlinkInANormalLineOfAnInvokedTemplate() {
    // The navigation heading displays nothing itself; the line of the template, with its
    // hyperlink, is displayed outside any link.
    assertDoesNotThrow(() -> translateTemplate(lines(
        "--- TEMPLATE help-link ---",
        "DISPLAY Help@{'https://example.com'};",
        "--- TEMPLATE help ---",
        "INVOKE help-link();",
        "--- MAIN ---",
        "#help WITH ND-Root DISPLAY Help;",
        "--- NAVIGATION ---",
        "#help WITH ND-Root DISPLAY Help;",
        "\tWITH ND-Root INVOKE help();")));
  }

  @Test
  void testNavigationSection_HyperlinkInAHeadingOfAnInvokedTemplate() {
    // The heading of the template is a navigation heading too: what it displays is a link.
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE help ---",
            "#help DISPLAY Help@{'https://example.com'};",
            "--- MAIN ---",
            "WITH ND-Root INVOKE help();",
            "--- NAVIGATION ---",
            "WITH ND-Root INVOKE help();")));
    assertEquals(InvalidUsageException.ErrorCode.HYPERLINK_IN_NAVIGATION_HEADING,
        exception.getErrorCode());
    assertTrue(exception.getMessage().startsWith("line 2:"), exception.getMessage());
  }

  @Test
  void testNavigationSection_HyperlinkInANormalLine() {
    // A line without an outline marker is not a link to a heading, so it may hold a hyperlink.
    assertDoesNotThrow(() -> translateTemplate(lines(
        "#help WITH ND-Root DISPLAY Help;",
        "--- NAVIGATION ---",
        "#help WITH ND-Root DISPLAY Help;",
        "\tWITH ND-Root DISPLAY More@{'https://example.com'};")));
  }

  @Test
  void testNavigationSection_TagOfATemplateInvokedThroughAnother() {
    assertDoesNotThrow(() -> translateTemplate(lines(
        "--- TEMPLATE lot ---",
        "#lot WITH BT-00-Text DISPLAY foo;",
        "--- TEMPLATE lots ---",
        "INVOKE lot();",
        "--- MAIN ---",
        "INVOKE lots();",
        "--- NAVIGATION ---",
        "#lot WITH BT-00-Text DISPLAY foo;")));
  }

  @Test
  void testNavigationSection_TagOfATemplateThatTheMainSectionDoesNotInvoke() {
    // Neither a template that nothing invokes nor one that only the summary section invokes.
    for (String summary : new String[] {"WITH BT-00-Text DISPLAY bar;", "INVOKE lot();"}) {
      InvalidUsageException exception = assertThrows(InvalidUsageException.class,
          () -> translateTemplate(lines(
              "--- TEMPLATE lot ---",
              "#lot WITH BT-00-Text DISPLAY foo;",
              "--- MAIN ---",
              "WITH BT-00-Text DISPLAY bar;",
              "--- SUMMARY ---",
              summary,
              "--- NAVIGATION ---",
              "#lot WITH BT-00-Text DISPLAY foo;")));
      assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_ENTRY_WITHOUT_HEADING, exception.getErrorCode());
    }
  }

  @Test
  void testNavigationSection_HeadingWithoutTag() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "# WITH BT-00-Text DISPLAY foo;",
            "--- NAVIGATION ---",
            "# WITH BT-00-Text DISPLAY foo;")));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_HEADING_WITHOUT_TAG,
        exception.getErrorCode());
    assertEquals(
        "line 3:0 A heading of the navigation section needs an outline number or a tag, as in '#notice-info', to name the heading it links to.",
        exception.getMessage());
  }

  @Test
  void testNavigationSection_TagWithoutHeading() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "#notice-info WITH BT-00-Text DISPLAY foo;",
            "--- SUMMARY ---",
            "#lot WITH BT-00-Text DISPLAY foo;",
            "--- NAVIGATION ---",
            "#lot WITH BT-00-Text DISPLAY foo;")));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_ENTRY_WITHOUT_HEADING,
        exception.getErrorCode());
    assertEquals(
        "line 5:0 No heading of the main section, or of a template it invokes, has the navigation address 'lot' of this navigation entry, so it has no heading to link to.",
        exception.getMessage());
  }

  @Test
  void testNavigationSection_OutlineNumberWithoutHeading() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines(
            "1 WITH ND-Root DISPLAY foo;",
            "\t1 WITH BT-00-Text DISPLAY bar;",
            "--- NAVIGATION ---",
            "1 WITH ND-Root DISPLAY foo;",
            "\t2 WITH BT-00-Text DISPLAY bar;")));
    assertEquals(InvalidUsageException.ErrorCode.NAVIGATION_ENTRY_WITHOUT_HEADING,
        exception.getErrorCode());
    assertEquals(
        "line 5:1 No heading of the main section, or of a template it invokes, has the navigation address '1_2' of this navigation entry, so it has no heading to link to.",
        exception.getMessage());
  }

  @Test
  void testTemplateLine_OutlineNumberTooLarge_OnIndentedLine() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(lines("WITH ND-Root DISPLAY foo;", "\t2147483648 WITH BT-00-Text DISPLAY bar;")));
    assertEquals("line 2:1 Outline number '2147483648' is too large: the largest is 2147483647.",
        exception.getMessage());
  }

  @Test
  void testTemplateLine_IndentationWithTabs() {
    assertEquals(
        lines("TEMPLATES:", //
            "let body01() -> { #1: text('foo')", "for-each(.).call(body0101()) }", //
            "let body0101() -> { text('bar') }", //
            "MAIN:", //
            "for-each(/*/PathNode/TextField).call(body01())"), //
        translateTemplate(lines(
            "? WITH BT-00-Text DISPLAY foo;",
            "\tWITH BT-00-Text DISPLAY bar;")));
  }

  @Test
  void testTemplateLine_IndentationWithSpaces() {
    assertEquals(
        lines("TEMPLATES:", //
            "let body01() -> { #1: text('foo')", "for-each(.).call(body0101()) }", //
            "let body0101() -> { text('bar') }", //
            "MAIN:", //
            "for-each(/*/PathNode/TextField).call(body01())"), //
        translateTemplate(lines("? WITH BT-00-Text DISPLAY foo;", "    WITH BT-00-Text DISPLAY bar;")));
  }

  @Test
  void testTemplateLine_LowerIndentation() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('foo')", "for-each(.).call(body0101()) }",
            "let body0101() -> { text('bar') }",
            "let body02() -> { text('code') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())",
            "for-each(/*/PathNode/CodeField).call(body02())"),
        translateTemplate(lines(
            "? WITH BT-00-Text DISPLAY foo;",
            "\tWITH BT-00-Text DISPLAY bar;",
            "WITH BT-00-Code DISPLAY code;")));
  }

  @Test
  void testTemplateLine_LineJoining() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('foo')", "for-each(.).call(body0101()) }",
            "let body0101() -> { text('bar joined more') }",
            "let body02() -> { text('code') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())",
            "for-each(/*/PathNode/CodeField).call(body02())"),
        translateTemplate(lines(
            "? WITH BT-00-Text DISPLAY foo;",
            "\tWITH BT-00-Text DISPLAY bar \\ \n  joined \\\n\\\nmore;",
            "WITH BT-00-Code DISPLAY code;")));
  }

  @Test
  void testTemplateLine_VariableScope() {
    assertEquals(
        lines(
            "TEMPLATES:", //
            "let body01() -> { #1: eval(for $x in ./normalize-space(text()) return $x)", //
            "for-each(.).call(body0101()) }", //
            "let body0101() -> { eval(for $x in ./normalize-space(text()) return $x) }", //
            "MAIN:", //
            "for-each(/*/PathNode/TextField).call(body01())"), //
        translateTemplate(lines(
            "? WITH BT-00-Text DISPLAY ${for text:$x in BT-00-Text return $x};",
            "    WITH BT-00-Text DISPLAY ${for text:$x in BT-00-Text return $x};")));
  }

  @Test
  void testTemplateLine_ContextVariable() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(string:xyz, string:ctx, string:t) -> { #1: eval(for $x in ./normalize-space(text()) return concat($x, $t))", //
            "for-each(.).call(body0101(string:xyz=$xyz, string:ctx=$ctx, string:t=$t, string:t2='test'))", //
            "for-each(.).call(body0102(string:xyz=$xyz, string:ctx=$ctx, string:t=$t, string:t2='test3')) }", //
            "let body0101(string:xyz, string:ctx, string:t, string:t2) -> { #1.1: eval(for $y in ./normalize-space(text()) return concat($y, $t, $t2))", //
            "for-each(.).call(body010101(string:xyz=$xyz, string:ctx=$ctx, string:t=$t, string:t2=$t2))", //
            "for-each(.).call(body010102(string:xyz=$xyz, string:ctx=$ctx, string:t=$t, string:t2=$t2)) }", //
            "let body010101(string:xyz, string:ctx, string:t, string:t2) -> { eval(for $z in ./normalize-space(text()) return concat($z, $t, $ctx/normalize-space(text()))) }", //
            "let body010102(string:xyz, string:ctx, string:t, string:t2) -> { eval(for $z in ./normalize-space(text()) return concat($z, $t, $ctx/normalize-space(text()))) }", //
            "let body0102(string:xyz, string:ctx, string:t, string:t2) -> { eval(for $z in ./normalize-space(text()) return concat($z, $t2, $ctx/normalize-space(text()))) }", //
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01(string:xyz='a', string:ctx=., string:t=./normalize-space(text())))"), //
        translateTemplate(lines(
            "? WITH text:$xyz='a', context:$ctx = BT-00-Text, text:$t = BT-00-Text DISPLAY ${for text:$x in BT-00-Text return concat($x, $t)};",
            "    ? WITH BT-00-Text, text:$t2 = 'test' DISPLAY ${for text:$y in BT-00-Text return concat($y, $t, $t2)};",
            "        WITH BT-00-Text DISPLAY ${for text:$z in BT-00-Text return concat($z, $t, $ctx)};",
            "        WITH BT-00-Text DISPLAY ${for text:$z in BT-00-Text return concat($z, $t, $ctx)};",
            "    WITH BT-00-Text, text:$t2 = 'test3' DISPLAY ${for text:$z in BT-00-Text return concat($z, $t2, $ctx)};")));

  }

  @Test
  void testTemplateLine_SecondaryTemplate() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(concat('field', '|', 'name', '|', 'BT-00-Text'))line-break()text('some text') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{field|name|BT-00-Text} \\n some text;"));
  }

  @Test
  void testTemplateLine_LineBreak() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(concat('field', '|', 'name', '|', 'BT-00-Text'))line-break() }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{field|name|BT-00-Text} \\n;"));
  }

  @Test
  void testTemplateLine_EndOfLineComments() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(concat('field', '|', 'name', '|', 'BT-00-Text'))text(' blah blah') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY #{name|BT-00-Text} blah blah; // comment blah blah"));
  }

  @Test
  void testTemplateLine_Indentation_DeepNesting() {
    assertEquals(
        lines(
            "TEMPLATES:", "let body01() -> { #1: text('Level 1')",
            "for-each(.).call(body0101()) }",
            "let body0101() -> { #1.1: text('Level 2')",
            "for-each(.).call(body010101()) }",
            "let body010101() -> { text('Level 3') }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate(lines(
            "? WITH BT-00-Text DISPLAY Level 1;",
            "  ? WITH BT-00-Text DISPLAY Level 2;",
            "    WITH BT-00-Text DISPLAY Level 3;")));
  }

  // #endregion templateLine ---------------------------------------------------


  // #region otherSections -----------------------------------------------------

  @Test
  void testOtherSections_SummarySection() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Summary: ')eval(./normalize-space(text())) }",
            "let summary01() -> { text('Summary: ')eval(./normalize-space(text())) }",
            "let summary02() -> { text('Summary: ')eval(./normalize-space(text())) }",
            "let summary03() -> { text('Summary: ')eval(./normalize-space(text())) }",
            "let nav01() -> { text('Summary: ')eval(./normalize-space(text())) }",
            "let nav02() -> { text('Summary: ')eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())",
            "SUMMARY:",
            "for-each(/*/PathNode/TextField).call(summary01())",
            "for-each(/*/PathNode/TextField).call(summary02())",
            "for-each(/*/PathNode/TextField).call(summary03())",
            "NAV:",
            "for-each(/*/PathNode/TextField).call(nav01())",
            "for-each(/*/PathNode/TextField).call(nav02())"),
        translateTemplate(lines(
            "WITH BT-00-Text DISPLAY Summary\\: ${BT-00-Text};",
            "--- SUMMARY ---",
            "WITH BT-00-Text DISPLAY Summary\\: ${BT-00-Text};",
            "WITH BT-00-Text DISPLAY Summary\\: ${BT-00-Text};",
            "WITH BT-00-Text DISPLAY Summary\\: ${BT-00-Text};",
            "--- NAVIGATION ---",
            "WITH BT-00-Text DISPLAY Summary\\: ${BT-00-Text};",
            "WITH BT-00-Text DISPLAY Summary\\: ${BT-00-Text};")));
  }

  @Test
  void testMainSectionHeader_TranslatesAsWithout() {
    assertEquals(
        translateTemplate(lines(
            "LET text:$t = 'x';",
            "WITH BT-00-Text DISPLAY ${BT-00-Text};",
            "    WITH ND-Root DISPLAY ${$t};",
            "--- SUMMARY ---",
            "WITH BT-00-Text DISPLAY Summary: ${BT-00-Text};")),
        translateTemplate(lines(
            "LET text:$t = 'x';",
            "--- MAIN ---",
            "WITH BT-00-Text DISPLAY ${BT-00-Text};",
            "    WITH ND-Root DISPLAY ${$t};",
            "--- SUMMARY ---",
            "WITH BT-00-Text DISPLAY Summary: ${BT-00-Text};")));
  }

  @Test
  void testMainSectionHeader_WithoutDeclarations() {
    assertEquals(
        translateTemplate("WITH BT-00-Text DISPLAY ${BT-00-Text};"),
        translateTemplate(lines(
            "--- MAIN ---",
            "WITH BT-00-Text DISPLAY ${BT-00-Text};")));
  }

  @Test
  void testMainSectionHeader_Twice_IsSyntaxError() {
    assertSyntaxError(() -> translateTemplate(lines(
        "--- MAIN ---",
        "--- MAIN ---",
        "WITH BT-00-Text DISPLAY ${BT-00-Text};")));
  }

  @Test
  void testMainSectionHeader_AfterATemplateLine_IsSyntaxError() {
    assertSyntaxError(() -> translateTemplate(lines(
        "WITH BT-00-Text DISPLAY ${BT-00-Text};",
        "--- MAIN ---",
        "WITH BT-00-Text DISPLAY ${BT-00-Text};")));
  }

  @Test
  void testMainSectionHeader_BeforeADeclaration_IsSyntaxError() {
    assertSyntaxError(() -> translateTemplate(lines(
        "--- MAIN ---",
        "LET text:$t = 'x';",
        "WITH BT-00-Text DISPLAY ${$t};")));
  }

  // #endregion otherSections --------------------------------------------------

  // #region Bulleted lines ---------------------------------------------------

  @Test
  void testBulletedLine() {
    assertEquals(
        lines("TEMPLATES:", "let body01() -> { * text('a') }", "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("* DISPLAY a;"));
  }

  @Test
  void testBulletedLine_WithACaption() {
    assertEquals(
        lines("TEMPLATES:", "let body01() -> { * caption(text('a'))text('b') }", "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("* DISPLAY a: b;"));
  }

  @Test
  void testBulletedLine_WithAContextAndAlternatives() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { * choose { when true(): text('x'), otherwise: text('y') } }", "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("* WITH BT-00-Text WHEN TRUE DISPLAY x OTHERWISE DISPLAY y;"));
  }

  @Test
  void testBulletedLine_UnderAHeading() {
    assertEquals(
        lines("TEMPLATES:", "let body01() -> { #1: text('h')", "for-each(.).call(body0101()) }",
            "let body0101() -> { * text('a') }", "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate(lines("1 DISPLAY h;", "\t* DISPLAY a;")));
  }

  @Test
  void testBulletedLine_UnderANormalLine() {
    assertEquals(
        lines("TEMPLATES:", "let body01() -> { text('n:')", "for-each(.).call(body0101())",
            "for-each(.).call(body0102()) }", "let body0101() -> { * text('a') }",
            "let body0102() -> { * text('b') }", "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate(lines("DISPLAY n:;", "\t* DISPLAY a;", "\t* DISPLAY b;")));
  }

  @Test
  void testBulletedLine_UnderABulletedLine() {
    assertEquals(
        lines("TEMPLATES:", "let body01() -> { * text('a')", "for-each(.).call(body0101()) }",
            "let body0101() -> { * text('b') }", "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate(lines("* DISPLAY a;", "\t* DISPLAY b;")));
  }

  @Test
  void testBulletedLine_WithNestedNormalLines() {
    assertEquals(
        lines("TEMPLATES:", "let body01() -> { * text('a')", "for-each(.).call(body0101()) }",
            "let body0101() -> { text('b') }", "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate(lines("* DISPLAY a;", "\tDISPLAY b;")));
  }

  @Test
  void testBulletedLine_SingleLineOfATemplateSection() {
    // Like a line with an outline marker, the bulleted line keeps its own fragment in the template.
    assertEquals(
        lines("TEMPLATES:", "let t() -> { ", "call(t01()) }", "let t01() -> { * text('a') }",
            "let body01() -> { text('n:')", "for-each(.).call(body0101()) }",
            "let body0101() -> { call(t() with nestingLevelOffset 1, headingLevelOffset 0 and navIdPrefix '') }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate(lines("--- TEMPLATE t ---", "* DISPLAY a;", "--- MAIN ---", "DISPLAY n:;",
            "\tINVOKE t();")));
  }

  @Test
  void testBulletedLine_InTheSummarySection() {
    assertEquals(
        lines("TEMPLATES:", "let body01() -> { text('m') }", "let summary01() -> { * text('a') }",
            "MAIN:", "for-each(/*).call(body01())", "SUMMARY:", "for-each(/*).call(summary01())"),
        translateTemplate(lines("DISPLAY m;", "--- SUMMARY ---", "* DISPLAY a;")));
  }

  @Test
  void testBulletedLine_InTheNavigationSection() {
    assertEquals(
        lines("TEMPLATES:", "let body01() -> { text('m') }", "let nav01() -> { * text('a') }",
            "MAIN:", "for-each(/*).call(body01())", "", "NAV:", "for-each(/*).call(nav01())"),
        translateTemplate(lines("1 DISPLAY m;", "--- NAVIGATION ---", "* DISPLAY a;")));
  }

  @Test
  void testBulletedLine_ThatInvokes_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("--- TEMPLATE t ---", "DISPLAY x;", "--- MAIN ---",
            "* INVOKE t();")));
    assertEquals("line 4:2 Syntax error: unexpected 'INVOKE' in template line.", exception.getMessage());
  }

  @Test
  void testBulletedLine_WithAnAlternativeThatInvokes_IsASyntaxErrorWithoutAdvice() {
    // A bulleted line cannot invoke a template, so the message gives no advice on it.
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("--- TEMPLATE t ---", "DISPLAY x;", "--- MAIN ---",
            "* WHEN TRUE INVOKE t();")));
    assertEquals("line 4:12 Syntax error: unexpected 'INVOKE' in display clause; expected 'DISPLAY'.", exception.getMessage());
    exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("--- TEMPLATE t ---", "DISPLAY x;", "--- MAIN ---",
            "* WHEN TRUE DISPLAY x OTHERWISE INVOKE t();")));
    assertEquals("line 4:32 Syntax error: unexpected 'INVOKE' in otherwise clause.", exception.getMessage());
  }

  @Test
  void testBulletedLine_WithAnOutlineNumber_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate("* 1 DISPLAY a;"));
    assertEquals("line 1:2 Syntax error: unexpected '1' in template line.", exception.getMessage());
  }

  @Test
  void testBulletedLine_AfterAnOutlineNumber_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate("1 * DISPLAY a;"));
    assertEquals("line 1:2 Syntax error: unexpected '*' in template line; expected 'WITH' or 'WHEN' or 'DISPLAY'.", exception.getMessage());
  }

  @Test
  void testBulletedLine_InTheHeaderSection_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("DISPLAY Main;", "--- HEADER ---", "* DISPLAY a;")));
    assertEquals("line 3:0 Syntax error: unexpected '*' in header section.", exception.getMessage());
  }

  @Test
  void testBulletedLine_TwoStars_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate("** DISPLAY a;"));
    assertEquals("line 1:1 Syntax error: unexpected character '*'.", exception.getMessage());
  }

  // #endregion Bulleted lines ------------------------------------------------

  // #region headerSection -----------------------------------------------------

  @Test
  void testHeaderSection_EveryPart() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Main') }",
            "let header01() -> { text('h') }",
            "let header02() -> { text('s') }",
            "let header03() -> { text('t') }",
            "let header04() -> { text('c') }",
            "let header05() -> { text('mc') }",
            "let header06() -> { text('mn') }",
            "let header07() -> { text('ft') }",
            "let header08() -> { text('nt') }",
            "let header09() -> { text('pn') }",
            "let header10() -> { text('oj') }",
            "let header11() -> { text('pd') }",
            "MAIN:",
            "for-each(/*).call(body01())",
            "",
            "",
            "HEADER:",
            "header { HEADING: for-each(/*).call(header01()), SUBHEADING: for-each(/*).call(header02()), "
                + "TITLE: for-each(/*).call(header03()), COUNTRY: for-each(/*).call(header04()), "
                + "MAIN_CLASSIFICATION: for-each(/*).call(header05()), MAIN_NATURE: for-each(/*).call(header06()), "
                + "FORM_TYPE: for-each(/*).call(header07()), NOTICE_TYPE: for-each(/*).call(header08()), "
                + "PUBLICATION_NUMBER: for-each(/*).call(header09()), OJ_ISSUE: for-each(/*).call(header10()), "
                + "PUBLICATION_DATE: for-each(/*).call(header11()); lines:  }"),
        translateTemplate(lines(
            "DISPLAY Main;",
            "--- HEADER ---",
            "#HEADING DISPLAY h;",
            "#SUBHEADING DISPLAY s;",
            "#TITLE DISPLAY t;",
            "#COUNTRY DISPLAY c;",
            "#MAIN-CLASSIFICATION DISPLAY mc;",
            "#MAIN-NATURE DISPLAY mn;",
            "#FORM-TYPE DISPLAY ft;",
            "#NOTICE-TYPE DISPLAY nt;",
            "#PUBLICATION-NUMBER DISPLAY pn;",
            "#OJ-ISSUE DISPLAY oj;",
            "#PUBLICATION-DATE DISPLAY pd;")));
  }

  @Test
  void testHeaderSection_SomeParts_InTheirOrder() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Main') }",
            "let header01() -> { text('t') }",
            "let header02() -> { text('pd') }",
            "MAIN:",
            "for-each(/*).call(body01())",
            "",
            "",
            "HEADER:",
            "header { TITLE: for-each(/*).call(header01()), PUBLICATION_DATE: for-each(/*).call(header02()); lines:  }"),
        translateTemplate(lines(
            "DISPLAY Main;", "--- HEADER ---", "#TITLE DISPLAY t;", "#PUBLICATION-DATE DISPLAY pd;")));
  }

  @Test
  void testHeaderSection_PartWithACaption() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Main') }",
            "let header01() -> { caption(text('Number'))text('123') }",
            "MAIN:",
            "for-each(/*).call(body01())",
            "",
            "",
            "HEADER:",
            "header { PUBLICATION_NUMBER: for-each(/*).call(header01()); lines:  }"),
        translateTemplate(lines(
            "DISPLAY Main;", "--- HEADER ---", "#PUBLICATION-NUMBER DISPLAY Number: 123;")));
  }

  @Test
  void testHeaderSection_PartWithAlternatives() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Main') }",
            "let header01() -> { choose { when true(): caption(text('a'))text('b'), otherwise: text('c') } }",
            "MAIN:",
            "for-each(/*).call(body01())",
            "",
            "",
            "HEADER:",
            "header { TITLE: for-each(/*).call(header01()); lines:  }"),
        translateTemplate(lines(
            "DISPLAY Main;", "--- HEADER ---", "#TITLE WHEN TRUE DISPLAY a: b OTHERWISE DISPLAY c;")));
  }

  @Test
  void testHeaderSection_PartWithAContext() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Main') }",
            "let header01() -> { caption(label(concat('field', '|', 'name', '|', 'BT-00-Text')))eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*).call(body01())",
            "",
            "",
            "HEADER:",
            "header { COUNTRY: for-each(/*/PathNode/TextField).call(header01()); lines:  }"),
        translateTemplate(lines(
            "DISPLAY Main;", "--- HEADER ---", "#COUNTRY WITH BT-00-Text DISPLAY #{name}: $value;")));
  }

  @Test
  void testHeaderSection_PartWithAVariable() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Main') }",
            "let header01(string:x) -> { eval($x) }",
            "MAIN:",
            "for-each(/*).call(body01())",
            "",
            "",
            "HEADER:",
            "header { TITLE: for-each(/*/PathNode/TextField).call(header01(string:x='q')); lines:  }"),
        translateTemplate(lines(
            "DISPLAY Main;", "--- HEADER ---", "#TITLE WITH BT-00-Text, text:$x = 'q' DISPLAY ${$x};")));
  }

  @Test
  void testHeaderSection_HeadingAndSubheading_HaveNoCaption() {
    // The heading and the subheading are heading templates: their colons are text.
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Main') }",
            "let header01() -> { text('a: b: c') }",
            "let header02() -> { text('a: b') }",
            "MAIN:",
            "for-each(/*).call(body01())",
            "",
            "",
            "HEADER:",
            "header { HEADING: for-each(/*).call(header01()), SUBHEADING: for-each(/*).call(header02()); lines:  }"),
        translateTemplate(lines(
            "DISPLAY Main;", "--- HEADER ---", "#HEADING DISPLAY a: b: c;", "#SUBHEADING DISPLAY a: b;")));
  }

  @Test
  void testHeaderSection_LinesAfterTheParts() {
    // The lines after the parts are lines like those of the other sections, with their own nested
    // lines.
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Main') }",
            "let header01() -> { text('t') }",
            "let header02() -> { text('x')",
            "for-each(.).call(header0201()) }",
            "let header0201() -> { text('y') }",
            "let header03() -> { caption(label(concat('auxiliary', '|', 'text', '|', 'z')))text('z') }",
            "MAIN:",
            "for-each(/*).call(body01())",
            "",
            "",
            "HEADER:",
            "header { TITLE: for-each(/*).call(header01()); lines: for-each(/*).call(header02()), for-each(/*).call(header03()) }"),
        translateTemplate(lines(
            "DISPLAY Main;",
            "--- HEADER ---",
            "#TITLE DISPLAY t;",
            "DISPLAY x;",
            "\tDISPLAY y;",
            "DISPLAY #{auxiliary|text|z}: z;")));
  }

  @Test
  void testHeaderSection_OnlyLines() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Main') }",
            "let header01() -> { text('x') }",
            "let header02() -> { text('y')",
            "for-each(.).call(header0201()) }",
            "let header0201() -> { text('z') }",
            "MAIN:",
            "for-each(/*).call(body01())",
            "",
            "",
            "HEADER:",
            "header { ; lines: for-each(/*).call(header01()), for-each(/*).call(header02()) }"),
        translateTemplate(lines(
            "DISPLAY Main;", "--- HEADER ---", "DISPLAY x;", "DISPLAY y;", "\tDISPLAY z;")));
  }

  @Test
  void testHeaderSection_Empty_TranslatesAsWithout() {
    assertEquals(translateTemplate("DISPLAY Main;"),
        translateTemplate(lines("DISPLAY Main;", "--- HEADER ---")));
  }

  @Test
  void testHeaderSection_BetweenTheOtherSections() {
    final String expected = lines(
        "TEMPLATES:",
        "let body01() -> { text('Main') }",
        "let summary01() -> { text('s') }",
        "let nav01() -> { text('n') }",
        "let header01() -> { text('t') }",
        "MAIN:",
        "for-each(/*).call(body01())",
        "SUMMARY:",
        "for-each(/*).call(summary01())",
        "NAV:",
        "for-each(/*).call(nav01())",
        "HEADER:",
        "header { TITLE: for-each(/*).call(header01()); lines:  }");
    final String main = "1 DISPLAY Main;";
    final String[] header = {"--- HEADER ---", "#TITLE DISPLAY t;"};
    final String[] summary = {"--- SUMMARY ---", "DISPLAY s;"};
    final String[] navigation = {"--- NAVIGATION ---", "1 DISPLAY n;"};
    assertEquals(expected, translateTemplate(lines(main, header[0], header[1], summary[0],
        summary[1], navigation[0], navigation[1])));
    assertEquals(expected, translateTemplate(lines(main, navigation[0], navigation[1], header[0],
        header[1], summary[0], summary[1])));
    assertEquals(expected, translateTemplate(lines(main, summary[0], summary[1], navigation[0],
        navigation[1], header[0], header[1])));
  }

  @Test
  void testHeaderSection_LineNestedInAPart_IsAnError() {
    assertInvalidUsage(InvalidUsageException.ErrorCode.LINES_NESTED_IN_HEADER_PART,
        "line 4:0 A line that displays a part of the header, such as #TITLE, cannot have nested lines.",
        lines("DISPLAY Main;", "--- HEADER ---", "#TITLE DISPLAY t;", "\tDISPLAY n;"));
  }

  @Test
  void testHeaderSection_LineNestedInALineAfterTheParts() {
    assertDoesNotThrow(() -> translateTemplate(lines(
        "DISPLAY Main;", "--- HEADER ---", "#TITLE DISPLAY t;", "DISPLAY x;", "\tDISPLAY n;")));
  }

  @Test
  void testHeaderSection_IndentedFirstLine_IsAnError() {
    assertThrows(InvalidIndentationException.class, () -> translateTemplate(lines(
        "DISPLAY Main;", "--- HEADER ---", "\tDISPLAY x;")));
  }

  @Test
  void testHeaderSection_PartOutOfOrder_IsASyntaxError() {
    assertHeaderSyntaxError(
        "line 4:0 Syntax error: unexpected '#HEADING' in template; expected end of input. " + HEADER_PART_ORDER,
        "#TITLE DISPLAY t;", "#HEADING DISPLAY h;");
  }

  @Test
  void testHeaderSection_PartTwice_IsASyntaxError() {
    assertHeaderSyntaxError(
        "line 4:0 Syntax error: unexpected '#TITLE' in template; expected end of input. " + HEADER_PART_ORDER,
        "#TITLE DISPLAY t;", "#TITLE DISPLAY t;");
  }

  @Test
  void testHeaderSection_PartAfterALine_IsASyntaxError() {
    assertHeaderSyntaxError(
        "line 4:0 Syntax error: unexpected '#TITLE' in template; expected end of input. " + HEADER_PART_ORDER,
        "DISPLAY x;", "#TITLE DISPLAY t;");
  }

  @Test
  void testHeaderSection_PartInTheMainSection_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("DISPLAY a;", "#TITLE DISPLAY t;")));
    assertEquals("line 2:0 Syntax error: unexpected '#TITLE' in template. A part of the header, such as #TITLE, can only be written in the header section.", exception.getMessage());
  }

  @Test
  void testHeaderSection_PartInTheSummarySection_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("DISPLAY a;", "--- SUMMARY ---", "#TITLE DISPLAY t;")));
    assertEquals("line 3:0 Syntax error: unexpected '#TITLE' in summary section. A part of the header, such as #TITLE, can only be written in the header section.", exception.getMessage());
  }

  @Test
  void testHeaderSection_PartInTheNavigationSection_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("DISPLAY a;", "--- NAVIGATION ---", "#TITLE DISPLAY t;")));
    assertEquals("line 3:0 Syntax error: unexpected '#TITLE' in navigation section. A part of the header, such as #TITLE, can only be written in the header section.", exception.getMessage());
  }

  @Test
  void testHeaderSection_IndentedPartInTheMainSection_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("DISPLAY a;", "\t#TITLE DISPLAY t;")));
    assertEquals("line 2:0 Syntax error: unexpected '\\t#TITLE' in template line. A part of the header, such as #TITLE, can only be written in the header section.", exception.getMessage());
  }

  @Test
  void testHeaderSection_IndentedPartUnderALine_IsASyntaxError() {
    assertHeaderSyntaxError(
        "line 4:1 Syntax error: unexpected '#TITLE' in template line. " + HEADER_PART_ORDER,
        "DISPLAY x;", "\t#TITLE DISPLAY t;");
  }

  @Test
  void testHeaderSection_HeadingThatInvokes_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("--- TEMPLATE t ---", "DISPLAY x;", "--- MAIN ---",
            "DISPLAY Main;", "--- HEADER ---", "#HEADING WHEN TRUE INVOKE t();")));
    assertEquals("line 6:19 Syntax error: unexpected 'INVOKE' in display clause; expected 'DISPLAY'.", exception.getMessage());
  }

  @Test
  void testHeaderSection_PartWithAnAlternativeThatInvokes_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("--- TEMPLATE t ---", "DISPLAY x;", "--- MAIN ---",
            "DISPLAY Main;", "--- HEADER ---", "#TITLE WHEN TRUE INVOKE t();")));
    assertEquals("line 6:17 Syntax error: unexpected 'INVOKE' in display clause; expected 'DISPLAY'.", exception.getMessage());
  }

  @Test
  void testHeaderSection_HeadingOrInvokingLineAfterTheParts_IsASyntaxError() {
    // After the parts, the header section holds normal lines only.
    assertHeaderSyntaxError("line 4:0 Syntax error: unexpected '#info' in template; expected end of input.",
        "#TITLE DISPLAY t;", "#info DISPLAY x;");
    assertHeaderSyntaxError("line 4:0 Syntax error: unexpected '1' in template; expected end of input.",
        "#TITLE DISPLAY t;", "1 DISPLAY x;");
    assertHeaderSyntaxError("line 4:0 Syntax error: unexpected '#' in template; expected end of input.",
        "#TITLE DISPLAY t;", "# DISPLAY x;");
    assertHeaderSyntaxError("line 4:0 Syntax error: unexpected '?' in template; expected end of input.",
        "#TITLE DISPLAY t;", "? DISPLAY x;");
    assertHeaderSyntaxError("line 5:0 Syntax error: unexpected '1' in template; expected end of input.",
        "#TITLE DISPLAY t;", "DISPLAY y;", "1 DISPLAY x;");
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("--- TEMPLATE t ---", "DISPLAY x;", "--- MAIN ---",
            "DISPLAY Main;", "--- HEADER ---", "#TITLE DISPLAY t;", "INVOKE t();")));
    assertEquals("line 7:0 Syntax error: unexpected 'INVOKE' in template; expected end of input.", exception.getMessage());
  }

  @Test
  void testHeaderSection_LineWithAnAlternativeThatInvokes_IsASyntaxErrorWithoutAdvice() {
    // No line of the header section can invoke a template, so the message gives no advice on it.
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("--- TEMPLATE t ---", "DISPLAY x;", "--- MAIN ---",
            "DISPLAY Main;", "--- HEADER ---", "WHEN TRUE INVOKE t();")));
    assertEquals("line 6:10 Syntax error: unexpected 'INVOKE' in display clause; expected 'DISPLAY'.", exception.getMessage());
    exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("--- TEMPLATE t ---", "DISPLAY x;", "--- MAIN ---",
            "DISPLAY Main;", "--- HEADER ---", "WHEN TRUE DISPLAY a OTHERWISE INVOKE t();")));
    assertEquals("line 6:30 Syntax error: unexpected 'INVOKE' in otherwise clause.", exception.getMessage());
  }

  @Test
  void testHeaderSection_HeadingOrInvokingLineAlone_IsASyntaxError() {
    assertHeaderSyntaxError("line 3:0 Syntax error: unexpected '#info' in header section.", "#info DISPLAY x;");
    assertHeaderSyntaxError("line 3:0 Syntax error: unexpected '1' in header section.", "1 DISPLAY x;");
    assertHeaderSyntaxError("line 3:0 Syntax error: unexpected '#' in header section.", "# DISPLAY x;");
    assertHeaderSyntaxError("line 3:0 Syntax error: unexpected '?' in header section.", "? DISPLAY x;");
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("--- TEMPLATE t ---", "DISPLAY x;", "--- MAIN ---",
            "DISPLAY Main;", "--- HEADER ---", "INVOKE t();")));
    assertEquals("line 6:0 Syntax error: unexpected 'INVOKE' in header section.", exception.getMessage());
  }

  @Test
  void testHeaderSection_SecondColonInAPart_IsASyntaxError() {
    assertHeaderSyntaxError(
        "line 3:19 Syntax error: unexpected ': ' in header section; expected ';'. Write a colon that is text as '\\:'.",
        "#TITLE DISPLAY a: b: c;");
  }

  @Test
  void testHeaderSection_PartThatInvokes_IsASyntaxError() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines("--- TEMPLATE t ---", "DISPLAY x;", "--- MAIN ---",
            "DISPLAY Main;", "--- HEADER ---", "#TITLE INVOKE t();")));
    assertEquals("line 6:7 Syntax error: unexpected 'INVOKE' in header section.", exception.getMessage());
  }

  // A main section that ends with lines nested two levels deep, the middle one declaring $x. The
  // variables of its lines go out of scope at the next section.
  private static final String[] MAIN_WITH_NESTED_VARIABLE = {
      "DISPLAY a;", "\tWITH BT-00-Text, text:$x = 'q' DISPLAY ${$x};", "\t\tDISPLAY b;"};

  private String translateAfterNestedVariable(final String... section) {
    final List<String> template = new ArrayList<>(List.of(MAIN_WITH_NESTED_VARIABLE));
    template.addAll(List.of(section));
    return translateTemplate(lines(template.toArray(new String[0])));
  }

  private void assertNotDeclaredAfterNestedVariable(final String expected, final String... section) {
    InvalidIdentifierException exception = assertThrows(InvalidIdentifierException.class,
        () -> translateAfterNestedVariable(section));
    assertEquals(expected, exception.getMessage());
  }

  @Test
  void testVariableOfTheMainSection_CanBeDeclaredAgainInTheNextSection() {
    final String line = "WITH BT-00-Text, text:$x = 'r' DISPLAY ${$x};";
    assertDoesNotThrow(() -> translateAfterNestedVariable("--- SUMMARY ---", line));
    assertDoesNotThrow(() -> translateAfterNestedVariable("--- NAVIGATION ---", line));
    assertDoesNotThrow(() -> translateAfterNestedVariable("--- HEADER ---", line));
    assertDoesNotThrow(() -> translateAfterNestedVariable("--- HEADER ---", "#TITLE " + line));
  }

  @Test
  void testVariableOfTheMainSection_IsNotDeclaredInTheNextSection() {
    assertNotDeclaredAfterNestedVariable("line 5:10 Variable '$x' is not declared.",
        "--- SUMMARY ---", "DISPLAY ${$x};");
    assertNotDeclaredAfterNestedVariable("line 5:10 Variable '$x' is not declared.",
        "--- NAVIGATION ---", "DISPLAY ${$x};");
    assertNotDeclaredAfterNestedVariable("line 5:10 Variable '$x' is not declared.",
        "--- HEADER ---", "DISPLAY ${$x};");
    assertNotDeclaredAfterNestedVariable("line 5:17 Variable '$x' is not declared.",
        "--- HEADER ---", "#TITLE DISPLAY ${$x};");
  }

  private static final String HEADER_PART_ORDER = "The parts of the header are written in this order, each at most once, before any other line: #HEADING, #SUBHEADING, #TITLE, #COUNTRY, #MAIN-CLASSIFICATION, #MAIN-NATURE, #FORM-TYPE, #NOTICE-TYPE, #PUBLICATION-NUMBER, #OJ-ISSUE, #PUBLICATION-DATE.";

  /**
   * Checks the syntax error of a header section that holds the given lines, after a main section.
   */
  private void assertHeaderSyntaxError(final String expected, final String... headerLines) {
    final List<String> template = new ArrayList<>(List.of("DISPLAY Main;", "--- HEADER ---"));
    template.addAll(List.of(headerLines));
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines(template.toArray(new String[0]))));
    assertEquals(expected, exception.getMessage());
  }

  // #endregion headerSection --------------------------------------------------

  // #region Labels ------------------------------------------------------------

  @Test
  void testLabelBlock_StandardLabelReference() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(concat('field', '|', 'name', '|', 'BT-00-Text')) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{field|name|BT-00-Text};"));
  }

  @Test
  void testLabelBlock_StandardLabelReferenceWithPluraliser() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(concat('field', '|', 'name', '|', 'BT-00-Text'), ../NumberField/number()) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{field|name|BT-00-Text;${BT-00-Number}};"));
  }

  @Test
  void testLabelBlock_StandardLabelReferenceWithSequenceOfAssetIds() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in ('BT-00-Text','BT-00-Number') return concat('field', '|', 'name', '|', $__item))) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{field|name|${['BT-00-Text', 'BT-00-Number']}};"));
  }

  @Test
  void testLabelBlock_StandardLabelReferenceWithSequenceOfAssetIdsAndPluraliser() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in ('BT-00-Text','BT-00-Number') return concat('field', '|', 'name', '|', $__item)), ../NumberField/number()) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{field|name|${['BT-00-Text', 'BT-00-Number']};${BT-00-Number}};"));
  }

  @Test
  void testStandardLabelReference_UsingLabelTypeAsAssetId() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(concat('auxiliary', '|', 'text', '|', 'value')) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{auxiliary|text|value};"));
  }

  @Test
  void testLabelBlock_ComputedLabelReference() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(string-join(('field','|','name','|','BT-00-Text'), ', ')) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{${string-join(['field', '|', 'name', '|', 'BT-00-Text'], ', ')}};"));
  }

  @Test
  void testLabelBlock_ShorthandBtLabelReference() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(concat('business-term', '|', 'name', '|', 'BT-00')) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{name|BT-00};"));
  }

  @Test
  void testLabelBlock_ShorthandFieldLabelReference() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(concat('field', '|', 'name', '|', 'BT-00-Text')) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{name|BT-00-Text};"));
  }

  @Test
  void testLabelBlock_ShorthandBtLabelReferenceMissingLabelType() {
    var error = assertThrows(InvalidUsageException.class,
        () -> translateTemplate("WITH BT-00-Text DISPLAY #{BT-01};"));
    assertEquals(InvalidUsageException.ErrorCode.UNKNOWN_SHORTHAND_LABEL_TYPE, error.getErrorCode());
  }

  @Test
  void testLabelBlock_ShorthandIndirectLabelReferenceForIndicator() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in ../IndicatorField/(normalize-space(text()) = ('true', '1')) return concat('indicator', '|', 'when', '-', $__item, '|', 'BT-00-Indicator'))) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{{BT-00-Indicator}};"));
  }

  @Test
  void testLabelBlock_ShorthandIndirectLabelReferenceForCode() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in ../CodeField/normalize-space(text()) return concat('code', '|', 'name', '|', 'main-activity', '.', $__item))) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{{BT-00-Code}};"));
  }

  @Test
  void testLabelBlock_ShorthandIndirectLabelReferenceForInternalCode() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in ../InternalCodeField/normalize-space(text()) return concat('code', '|', 'name', '|', 'main-activity', '.', $__item))) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{{BT-00-Internal-Code}};"));
  }

  @Test
  void testLabelBlock_ShorthandIndirectLabelReferenceForCodeAttribute() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in ../CodeField/@attribute return concat('code', '|', 'name', '|', 'main-activity', '.', $__item))) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{{BT-00-CodeAttribute}};"));
  }

  @Test
  void testLabelBlock_ShorthandIndirectLabelReferenceForCodeAttributeWithSameAttributeInContext() {
    assertEquals(
        this.lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in . return concat('code', '|', 'name', '|', 'main-activity', '.', $__item))) }",
            "MAIN:",
            "for-each(/*/PathNode/CodeField/@attribute).call(body01())"),
        this.translateTemplate("WITH BT-00-CodeAttribute DISPLAY #{{BT-00-CodeAttribute}};"));
  }

  @Test
  void testShorthandIndirectLabelReferenceForCodeAttribute_WithSameElementInContext() {
    assertEquals(
        this.lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in @attribute return concat('code', '|', 'name', '|', 'main-activity', '.', $__item))) }",
            "MAIN:",
            "for-each(/*/PathNode/CodeField).call(body01())"),
        this.translateTemplate("WITH BT-00-Code DISPLAY #{{BT-00-CodeAttribute}};"));
  }

  @Test
  void anIndirectLabelErrorQuotesTheOriginalReference() {
    String label = "#{{BT-00-Text-In-Repeatable-Node[at 1]}}";
    var ex = assertThrows(InvalidUsageException.class,
        () -> translateTemplate("WITH ND-Root DISPLAY " + label + ";"));
    assertTrue(ex.getMessage().contains(label), ex.getMessage());
  }

  @Test
  void testShorthandIndirectLabelReferenceForText() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate("WITH BT-00-Text DISPLAY #{{BT-00-Text}};"));
    assertEquals(InvalidUsageException.ErrorCode.SHORTHAND_REQUIRES_CODE_OR_INDICATOR,
        exception.getErrorCode());
    assertEquals(
        "line 1:24 '#{{BT-00-Text}}' needs a field of type 'code' or 'indicator', but 'BT-00-Text' is of type 'text'.",
        exception.getMessage());
  }

  @Test
  void testShorthandIndirectLabelReferenceForAttribute() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate("WITH BT-00-Text DISPLAY #{{BT-00-Attribute}};"));
    assertEquals(InvalidUsageException.ErrorCode.SHORTHAND_REQUIRES_CODE_OR_INDICATOR,
        exception.getErrorCode());
  }

  @Test
  void testLabelBlock_ShorthandIndirectLabelReferenceForUnit_IsPluralisedByItsNumber() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in ../DurationField/@unitCode return concat('code', '|', 'name', '|', 'timeperiod', '.', $__item)), ../DurationField/number()) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{{BT-00-Duration-Unit}};"));
  }

  @Test
  void testLabelBlock_ShorthandIndirectLabelReferenceForCurrency_IsPluralisedByItsAmount() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in ../AmountField/@currencyID return concat('code', '|', 'name', '|', 'currency', '.', $__item)), ../AmountField/number()) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{{BT-00-Amount-Currency}};"));
  }

  @Test
  void testLabelBlock_ShorthandIndirectLabelReferenceForMeasureUnit_IsPluralisedByItsMeasure() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in ../MeasureField/@unitCode return concat('code', '|', 'name', '|', 'measurement-unit', '.', $__item)), ../MeasureField/number()) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{{BT-00-Measure-Unit}};"));
  }

  @Test
  void testLabelBlock_ShorthandIndirectLabelReferenceForUnit_WithPluraliser() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in ../DurationField/@unitCode return concat('code', '|', 'name', '|', 'timeperiod', '.', $__item)), ../NumberField/number()) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{{BT-00-Duration-Unit};${BT-00-Number}};"));
  }

  @Test
  void testLabelBlock_ShorthandIndirectLabelReferenceForUnitOfRepeatableField_IsNotPluralised() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in ../RepeatableDurationField/@unitCode return concat('code', '|', 'name', '|', 'timeperiod', '.', $__item))) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{{BT-00-Repeatable-Duration-Unit}};"));
  }

  @Test
  void testShorthandLabelReferenceFromContext_WithValueLabelTypeAndIndicatorField() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(concat('field', '|', 'name', '|', 'BT-00-Indicator')) }",
            "MAIN:",
            "for-each(/*/PathNode/IndicatorField).call(body01())"),
        translateTemplate("WITH BT-00-Indicator DISPLAY #{name};"));
  }

  @Test
  void testShorthandLabelReferenceFromContext_WithValueLabelTypeAndCodeField() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(concat('field', '|', 'name', '|', 'BT-00-Code')) }",
            "MAIN:",
            "for-each(/*/PathNode/CodeField).call(body01())"),
        translateTemplate("WITH BT-00-Code DISPLAY #{name};"));
  }

  @Test
  void testShorthandLabelReferenceFromContext_WithValueLabelTypeAndTextField() {
    var error = assertThrows(InvalidUsageException.class,
        () -> translateTemplate("WITH BT-00-Text DISPLAY #{value};"));
    assertEquals(InvalidUsageException.ErrorCode.UNKNOWN_SHORTHAND_LABEL_TYPE, error.getErrorCode());
  }

  @Test
  void testShorthandLabelReferenceFromContext_WithOtherLabelType() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(concat('field', '|', 'name', '|', 'BT-00-Text')) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("WITH BT-00-Text DISPLAY #{name};"));
  }

  @Test
  void testShorthandLabelReferenceFromContext_WithUnknownLabelType() {
    var error = assertThrows(InvalidUsageException.class,
        () -> translateTemplate("WITH BT-00-Text DISPLAY #{whatever};"));
    assertEquals(InvalidUsageException.ErrorCode.UNKNOWN_SHORTHAND_LABEL_TYPE, error.getErrorCode());
  }

  @Test
  void testLabelBlock_ShorthandLabelReferenceFromContext_WithNodeContext() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(concat('node', '|', 'name', '|', 'ND-Root')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY #{name};"));
  }

  @Test
  void testLabelBlock_ShorthandIndirectLabelReferenceFromContextField() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in ./normalize-space(text()) return concat('code', '|', 'name', '|', 'main-activity', '.', $__item))) }",
            "MAIN:",
            "for-each(/*/PathNode/CodeField).call(body01())"),
        translateTemplate("WITH BT-00-Code DISPLAY #value;"));
  }

  @Test
  void testLabelBlock_ShorthandIndirectLabelReferenceFromContextField_WithUnitContext() {
    assertEquals(
        this.lines(
            "TEMPLATES:",
            "let body01() -> { label(distinct-values(for $__item in . return concat('code', '|', 'name', '|', 'timeperiod', '.', $__item)), ../number()) }",
            "MAIN:",
            "for-each(/*/PathNode/DurationField/@unitCode).call(body01())"),
        this.translateTemplate("WITH BT-00-Duration-Unit DISPLAY #value;"));
  }

  @Test
  void testLabelBlock_ShorthandIndirectLabelReferenceFromContextField_WithNodeContext() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate("WITH ND-Root DISPLAY #value;"));
    assertEquals(InvalidUsageException.ErrorCode.SHORTHAND_REQUIRES_FIELD_CONTEXT,
        exception.getErrorCode());
    assertEquals("line 1:21 '#value' can only be used when the context is a field.",
        exception.getMessage());
  }

  @Test
  void testLabelBlock_Expression_AssetId() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(string:assetId) -> { label(concat('field', '|', 'name', '|', $assetId)) }",
            "MAIN:",
            "for-each(/*).call(body01(string:assetId='BT-00-Text'))"),
        translateTemplate("WITH ND-Root, text:$assetId='BT-00-Text' DISPLAY #{field|name|${$assetId}};"));
  }

  @Test
  void testLabelBlock_Expression_LabelType() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(string:labelType) -> { label(concat('field', '|', $labelType, '|', 'BT-00-Text')) }",
            "MAIN:",
            "for-each(/*).call(body01(string:labelType='name'))"),
        translateTemplate("WITH ND-Root, text:$labelType='name' DISPLAY #{field|${$labelType}|BT-00-Text};"));
  }

  @Test
  void testLabelBlock_Expression_AssetType() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(string:assetType) -> { label(concat($assetType, '|', 'name', '|', 'BT-00-Text')) }",
            "MAIN:",
            "for-each(/*).call(body01(string:assetType='field'))"),
        translateTemplate("WITH ND-Root, text:$assetType='field' DISPLAY #{${$assetType}|name|BT-00-Text};"));
  }

  @Test
  void testLabelBlock_Expression_LabelTypeWithPluraliser() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(string:labelType) -> { label(concat('field', '|', $labelType, '|', 'BT-00-Text'), 2) }",
            "MAIN:",
            "for-each(/*).call(body01(string:labelType='name'))"),
        translateTemplate("WITH ND-Root, text:$labelType='name' DISPLAY #{field|${$labelType}|BT-00-Text;${2}};"));
  }

  @Test
  void testLabelBlock_Expression_NestedExpressions() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(string:assetType, string:labelType, string:assetId) -> { label(concat($assetType, '|', $labelType, '|', $assetId)) }",
            "MAIN:",
            "for-each(/*).call(body01(string:assetType='field', string:labelType='name', string:assetId='BT-00-Text'))"),
        translateTemplate(
            "WITH ND-Root, text:$assetType='field', text:$labelType='name', text:$assetId='BT-00-Text' DISPLAY #{${$assetType}|${$labelType}|${$assetId}};"));
  }

  /**
   * A label of several asset ids loops over them with a variable of its own, which the label type
   * reads inside the loop; the generated name cannot hide a variable of the template.
   */
  @Test
  void testLabelBlock_SeveralAssetIds_TemplateVariableNamedItem_IsNotHidden() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(string:item) -> { label(distinct-values(for $__item in ('BT-00-Text','BT-00-Number') return concat('field', '|', $item, '|', $__item))) }",
            "MAIN:",
            "for-each(/*).call(body01(string:item='name'))"),
        translateTemplate(
            "WITH ND-Root, text:$item='name' DISPLAY #{field|${$item}|${['BT-00-Text', 'BT-00-Number']}};"));
  }

  // #endregion Labels ---------------------------------------------------------

  // #region Displaying $value -------------------------------------------------

  @Test
  void testDisplay_DollarValue() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/PathNode/CodeField).call(body01())"),
        translateTemplate("WITH BT-00-Code DISPLAY $value;"));
  }

  @Test
  void testDisplay_DollarValue_WithText() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('blah ')label(distinct-values(for $__item in ./normalize-space(text()) return concat('code', '|', 'name', '|', 'main-activity', '.', $__item)))text(' blah ')eval(./normalize-space(text()))text(' blah') }",
            "MAIN:",
            "for-each(/*/PathNode/CodeField).call(body01())"),
        translateTemplate("WITH BT-00-Code DISPLAY blah #value blah $value blah;"));
  }

  @Test
  void testDisplay_DollarValue_WithNodeContext() {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translateTemplate("WITH ND-Root DISPLAY $value;"));
    assertEquals(InvalidUsageException.ErrorCode.SHORTHAND_REQUIRES_FIELD_CONTEXT,
        exception.getErrorCode());
    assertEquals("line 1:21 '$value' can only be used when the context is a field.",
        exception.getMessage());
  }

  // #endregion Displaying $value ----------------------------------------------

  // #region Formatting functions ------------------------------------------------

  @Test
  void testFormatShortDate() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(format-date(xs:date('2026-02-15'), '[D01]/[M01]/[Y0001]')) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${format-short(date('2026-02-15'))};"));
  }

  @Test
  void testFormatShortDate_WithFieldReference() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(format-date(PathNode/StartDateField/xs:date(text()), '[D01]/[M01]/[Y0001]')) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${format-short(BT-00-StartDate)};"));
  }

  @Test
  void testFormatMediumDate() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(format-date(xs:date('2026-02-15'), '[D01] [MNn,3-3] [Y0001]', 'en', (), ())) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${format-medium(date('2026-02-15'))};"));
  }

  @Test
  void testFormatLongDate() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(format-date(xs:date('2026-02-15'), '[D01] [MNn] [Y0001]', 'en', (), ())) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${format-long(date('2026-02-15'))};"));
  }

  @Test
  void testFormatShortTime() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(format-time(xs:time('14:30:00Z'), '[H01]:[m01] [Z]')) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${format-short(time('14:30:00Z'))};"));
  }

  @Test
  void testFormatMediumTime() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(format-time(xs:time('14:30:00Z'), '[H01]:[m01]:[s01]')) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${format-medium(time('14:30:00Z'))};"));
  }

  @Test
  void testFormatLongTime() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(format-time(xs:time('14:30:00Z'), '[H01]:[m01]:[s01] [Z]')) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${format-long(time('14:30:00Z'))};"));
  }

  @Test
  void testFormatShortDateTime() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(concat(format-date(xs:date('2026-02-15'), '[D01]/[M01]/[Y0001]'), ' ', format-time(xs:time('14:30:00Z'), '[H01]:[m01] [Z]'))) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${format-short(date('2026-02-15'), time('14:30:00Z'))};"));
  }

  @Test
  void testFormatMediumDateTime() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(concat(format-date(xs:date('2026-02-15'), '[D01] [MNn,3-3] [Y0001]', 'en', (), ()), ' ', format-time(xs:time('14:30:00Z'), '[H01]:[m01]:[s01]'))) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${format-medium(date('2026-02-15'), time('14:30:00Z'))};"));
  }

  @Test
  void testFormatLongDateTime() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(concat(format-date(xs:date('2026-02-15'), '[D01] [MNn] [Y0001]', 'en', (), ()), ' ', format-time(xs:time('14:30:00Z'), '[H01]:[m01]:[s01] [Z]'))) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${format-long(date('2026-02-15'), time('14:30:00Z'))};"));
  }

  @Test
  void testFormatNumber_WithFieldReference() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(format-number(PathNode/NumberField/number(), '# ##0,00')) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${format-number(BT-00-Number, '#,##0.00')};"));
  }

  // #endregion Formatting functions ---------------------------------------------

  // #region Formatted expression blocks -------------------------------------------

  // Without options, a value is formatted according to its type.

  @Test
  void testFormattedExpressionBlock_Number_HasUpToNineDecimals() {
    assertEquals(lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/NumberField/number() return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Number};"));
  }

  @Test
  void testFormattedExpressionBlock_Date_IsShort() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${format-short(BT-00-StartDate)};"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-StartDate};"));
  }

  @Test
  void testFormattedExpressionBlock_Time_IsShort() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${format-short(BT-00-StartTime)};"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-StartTime};"));
  }

  @Test
  void testFormattedExpressionBlock_Text_IsDisplayedAsItIs() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(PathNode/TextField/normalize-space(text())) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Text};"));
  }

  @Test
  void testFormattedExpressionBlock_NumericExpression_HasUpToNineDecimals() {
    assertEquals(lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/NumberField/number() * 2 return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Number * 2};"));
  }

  @Test
  void testFormattedExpressionBlock_Duration_DisplaysItsNumberAndUnit() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/DurationField/number() return format-number($__item, '# ##0,#########'))eval(for $__code in PathNode/DurationField/@unitCode return ' ')label(for $__code in PathNode/DurationField/@unitCode return concat('code', '|', 'name', '|', 'timeperiod.', $__code), PathNode/DurationField/number()) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Duration};"));
  }

  @Test
  void testFormattedExpressionBlock_CalculatedDuration_DisplaysMonthsOrDays() {
    final String duration = "xs:dayTimeDuration(PathNode/EndDateField/xs:date(text()) - PathNode/StartDateField/xs:date(text()))";
    final String months = "(years-from-duration(" + duration + ") * 12 + months-from-duration(" + duration + "))";
    final String days = "(if (" + months + " != 0) then " + months + " else (xs:dayTimeDuration(" + duration
        + ") div xs:dayTimeDuration('P1D')))";
    final String number = "round(" + days + ", 1)";
    final String unitCode = "for $__item in " + duration + " return (if ((years-from-duration($__item) * 12"
        + " + months-from-duration($__item)) != 0) then 'MONTH' else 'DAY')";
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in " + days + " return format-number(round($__item, 1), '# ##0,#'))"
                + "eval(for $__code in " + unitCode + " return ' ')"
                + "label(for $__code in " + unitCode + " return concat('code', '|', 'name', '|', 'timeperiod.', $__code), "
                + number + ") }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-EndDate - BT-00-StartDate};"));
  }

  @Test
  void testFormattedExpressionBlock_ContextFieldValue() {
    assertEquals(translateTemplate("WITH BT-00-Number DISPLAY ${BT-00-Number};"),
        translateTemplate("WITH BT-00-Number DISPLAY $value;"));
  }

  @Test
  void testFormattedExpressionBlock_ContextDurationFieldValue_DisplaysItsNumberAndUnit() {
    assertEquals(translateTemplate("WITH BT-00-Duration DISPLAY ${BT-00-Duration};"),
        translateTemplate("WITH BT-00-Duration DISPLAY $value;"));
  }

  @Test
  void testFormattedExpressionBlock_AttributeField() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(PathNode/CodeField/@attribute) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-CodeAttribute};"));
  }

  @Test
  void testFormattedExpressionBlock_ContextAttributeFieldValue() {
    assertEquals(
        this.lines("TEMPLATES:",
            "let body01() -> { eval(.) }",
            "MAIN:",
            "for-each(/*/PathNode/CodeField/@attribute).call(body01())"),
        this.translateTemplate("WITH BT-00-CodeAttribute DISPLAY $value;"));
  }

  @Test
  void testFormattedExpressionBlock_NoFormatting_AttributeField() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${BT-00-CodeAttribute};"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-CodeAttribute|no-formatting};"));
  }

  @Test
  void testFormattedExpressionBlock_ContextFieldValue_WithNodeContext_IsError() {
    assertThrows(InvalidUsageException.class, () -> translateTemplate("WITH ND-Root DISPLAY $value;"));
  }

  @Test
  void testFormattedExpressionBlock_WithHyperlink() {
    assertEquals(lines("TEMPLATES:",
            "let body01() -> { hyperlink(eval(for $__item in PathNode/NumberField/number() return format-number($__item, '# ##0,#########')), 'http://example.com') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Number}@{'http://example.com'};"));
  }

  // Dates and times: the options give the same result as the format-short/medium/long functions.

  @Test
  void testFormattedExpressionBlock_DateShort() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${format-short(BT-00-StartDate)};"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-StartDate|short};"));
  }

  @Test
  void testFormattedExpressionBlock_DateMedium() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${format-medium(BT-00-StartDate)};"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-StartDate|medium};"));
  }

  @Test
  void testFormattedExpressionBlock_DateLong() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${format-long(BT-00-StartDate)};"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-StartDate|long};"));
  }

  @Test
  void testFormattedExpressionBlock_TimeLong() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${format-long(BT-00-StartTime)};"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-StartTime|long};"));
  }

  @Test
  void testFormattedExpressionBlock_DateTimeShort() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${format-short(BT-00-StartTime:dateTime)};"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-StartTime:dateTime|short};"));
  }

  @Test
  void testFormattedExpressionBlock_DateTimeMedium() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${format-medium(BT-00-StartTime:dateTime)};"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-StartTime:dateTime|medium};"));
  }

  @Test
  void testFormattedExpressionBlock_DateTimeLong() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${format-long(BT-00-StartTime:dateTime)};"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-StartTime:dateTime|long};"));
  }

  @Test
  void testFormattedExpressionBlock_WithSurroundingText() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY Date: ${format-medium(BT-00-StartDate)} end;"),
        translateTemplate("WITH ND-Root DISPLAY Date: ${BT-00-StartDate|medium} end;"));
  }

  @Test
  void testFormattedExpressionBlock_WithOptionsAndHyperlink() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${format-medium(BT-00-StartDate)}@{'http://example.com'};"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-StartDate|medium}@{'http://example.com'};"));
  }

  // Numbers: the options give the same result as format-number.

  @Test
  void testFormattedExpressionBlock_NumberWithDecimals() {
    assertEquals(lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/NumberField/number() return format-number(round($__item, 2), '# ##0,00')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Number|2};"));
  }

  @Test
  void testFormattedExpressionBlock_NumberWithoutDecimals() {
    assertEquals(lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/NumberField/number() return format-number(round($__item, 0), '# ##0')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Number|0};"));
  }

  @Test
  void testFormattedExpressionBlock_NumberWithNineDecimals() {
    assertEquals(lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/NumberField/number() return format-number(round($__item, 9), '# ##0,000000000')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Number|9};"));
  }

  @Test
  void testFormattedExpressionBlock_MoreThanNineDecimals_IsSyntaxError() {
    assertSyntaxError(() -> translateTemplate("WITH ND-Root DISPLAY ${BT-00-Number|10};"));
  }
  @Test
  void testContextDeclaration_Shortcuts_AreSyntaxErrors() {
    assertSyntaxError(() -> translateTemplate("WITH . DISPLAY a;"));
    assertSyntaxError(() -> translateTemplate("WITH .. DISPLAY a;"));
    assertSyntaxError(() -> translateTemplate("WITH / DISPLAY a;"));
    assertSyntaxError(() -> translateTemplate("WITH . DISPLAY a;"));
    assertSyntaxError(() -> translateTemplate("WITH .. DISPLAY a;"));
    assertSyntaxError(() -> translateTemplate("WITH / DISPLAY a;"));
    assertSyntaxError(() -> translateTemplate("WITH context:$x = / DISPLAY a;"));
  }


  @Test
  void testFormattedExpressionBlock_WhitespaceAroundThePipe() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${BT-00-Number|2};"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Number | 2};"));
  }

  // Units.

  @Test
  void testFormattedExpressionBlock_Amount_DisplaysItsCurrency() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/AmountField/number() return format-number(round($__item, 2), '# ##0,00'))eval(for $__code in PathNode/AmountField/@currencyID return ' ')label(for $__code in PathNode/AmountField/@currencyID return concat('code', '|', 'name', '|', 'currency.', $__code), round(PathNode/AmountField/number(), 2)) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Amount|2};"));
  }

  @Test
  void testFormattedExpressionBlock_AmountWithoutUnit() {
    assertEquals(lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/AmountField/number() return format-number(round($__item, 2), '# ##0,00')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Amount|2 no-unit};"));
  }

  @Test
  void testFormattedExpressionBlock_DurationWithoutUnit_DisplaysItsNumber() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/DurationField/number() return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Duration|no-unit};"));
  }

  @Test
  void onlyDisplayingTheUnitRequiresItsAttributeField() {
    var error = assertThrows(SdkInconsistencyException.class,
        () -> this.translateTemplate("WITH ND-Root DISPLAY ${BT-11-Duration};"));
    assertTrue(error.getMessage().contains("BT-11-Duration"));
  }

  @Test
  void aCodeLabelRequiresACodelist() {
    var error = assertThrows(SdkInconsistencyException.class,
        () -> this.translateTemplate("WITH ND-Root DISPLAY #{{BT-195(BT-00)-Text-In-Repeatable-Node}};"));
    assertTrue(error.getMessage().contains("BT-195(BT-00)-Text-In-Repeatable-Node"));
  }

  @Test
  void testFormattedExpressionBlock_DurationWithoutUnit_NeedsNoUnitField() {
    // BT-11-Duration has no attribute field for its unit: without the unit, none is looked up.
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in SubNode/SubSubNode/Duration/number() return format-number(round($__item, 2), '# ##0,00')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-11-Duration|2 no-unit};"));
  }

  /**
   * The time between two date-times has hours: it is displayed as its days with up to one decimal,
   * so 21 hours is 0.9 days.
   */
  @Test
  void testFormattedExpressionBlock_DurationBetweenDateTimes_DisplaysDaysWithADecimal() {
    final String duration = "xs:dayTimeDuration(current-dateTime() - dateTime(adjust-date-to-timezone(PathNode/StartTimeField/../StartDateField/xs:date(text()), ()), PathNode/StartTimeField/xs:time(text())))";
    final String months = "(years-from-duration(" + duration + ") * 12 + months-from-duration(" + duration + "))";
    final String days = "(if (" + months + " != 0) then " + months + " else (xs:dayTimeDuration(" + duration
        + ") div xs:dayTimeDuration('P1D')))";
    final String number = "round(" + days + ", 1)";
    final String unitCode = "for $__item in " + duration + " return (if ((years-from-duration($__item) * 12"
        + " + months-from-duration($__item)) != 0) then 'MONTH' else 'DAY')";
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in " + days + " return format-number(round($__item, 1), '# ##0,#'))"
                + "eval(for $__code in " + unitCode + " return ' ')"
                + "label(for $__code in " + unitCode + " return concat('code', '|', 'name', '|', 'timeperiod.', $__code), "
                + number + ") }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("DISPLAY ${current-date-time() - BT-00-StartTime:dateTime};"));
  }

  /**
   * A number of decimals given in the format options applies to the days of a calculated duration. The number
   * is rounded to them once, and the rounded number is both displayed and used to choose the plural form of
   * the unit.
   */
  @Test
  void testFormattedExpressionBlock_CalculatedDurationWithDecimals_IsRoundedToThem() {
    final String duration = "xs:dayTimeDuration(current-dateTime() - dateTime(adjust-date-to-timezone(PathNode/StartTimeField/../StartDateField/xs:date(text()), ()), PathNode/StartTimeField/xs:time(text())))";
    final String months = "(years-from-duration(" + duration + ") * 12 + months-from-duration(" + duration + "))";
    final String days = "(if (" + months + " != 0) then " + months + " else (xs:dayTimeDuration(" + duration
        + ") div xs:dayTimeDuration('P1D')))";
    final String number = "round(" + days + ", 2)";
    final String unitCode = "for $__item in " + duration + " return (if ((years-from-duration($__item) * 12"
        + " + months-from-duration($__item)) != 0) then 'MONTH' else 'DAY')";
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in " + days + " return format-number(round($__item, 2), '# ##0,00'))"
                + "eval(for $__code in " + unitCode + " return ' ')"
                + "label(for $__code in " + unitCode + " return concat('code', '|', 'name', '|', 'timeperiod.', $__code), "
                + number + ") }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("DISPLAY ${current-date-time() - BT-00-StartTime:dateTime|2};"));
  }

  /**
   * A calculated duration of months is displayed as its months. Its days are only taken when it has no
   * months, after the duration is converted to a duration of days: a duration of zero months gives zero
   * days, since a duration of months cannot be divided by a duration of days.
   */
  @Test
  void testFormattedExpressionBlock_CalculatedDurationOfMonths_IsConvertedBeforeItsDaysAreTaken() {
    final String duration = "xs:yearMonthDuration('P2M')";
    final String months = "(years-from-duration(" + duration + ") * 12 + months-from-duration(" + duration + "))";
    final String days = "(if (" + months + " != 0) then " + months + " else (xs:dayTimeDuration(" + duration
        + ") div xs:dayTimeDuration('P1D')))";
    final String number = "round(" + days + ", 0)";
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in " + days + " return format-number(round($__item, 0), '# ##0')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${P2M|0 no-unit};"));
  }

  @Test
  void testFormattedExpressionBlock_CalculatedDurationWithoutUnit_DisplaysItsNumber() {
    final String duration = "xs:dayTimeDuration('P1D')";
    final String months = "(years-from-duration(" + duration + ") * 12 + months-from-duration(" + duration + "))";
    final String days = "(if (" + months + " != 0) then " + months + " else (xs:dayTimeDuration(" + duration
        + ") div xs:dayTimeDuration('P1D')))";
    final String number = "round(" + days + ", 1)";
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in " + days + " return format-number(round($__item, 1), '# ##0,#')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${P1D|no-unit};"));
  }

  @Test
  void testFormattedExpressionBlock_NoUnitOnNumber_IsError() {
    assertInvalidUsage(InvalidUsageException.ErrorCode.NO_UNIT_NOT_APPLICABLE,
        "line 1:21 Format option 'no-unit' cannot format a value of type 'number': it is for an amount, a measure or a duration.",
        "WITH ND-Root DISPLAY ${BT-00-Number|2 no-unit};");
  }

  @Test
  void testFormattedExpressionBlock_NoUnitOnDate_IsError() {
    assertInvalidUsage(InvalidUsageException.ErrorCode.NO_UNIT_NOT_APPLICABLE,
        "line 1:21 Format option 'no-unit' cannot format a value of type 'date': it is for an amount, a measure or a duration.",
        "WITH ND-Root DISPLAY ${BT-00-StartDate|no-unit};");
  }

  @Test
  void testFormattedExpressionBlock_NoUnitAfterStyle_IsSyntaxError() {
    assertSyntaxError(() -> translateTemplate("WITH ND-Root DISPLAY ${BT-00-StartDate|medium no-unit};"));
  }

  @Test
  void testFormattedExpressionBlock_StyleOnDurationField_IsError() {
    assertInvalidUsage(InvalidUsageException.ErrorCode.STYLE_NOT_APPLICABLE,
        "line 1:21 Format option 'short' cannot format a value of type 'duration': it is for a date, a time or a date-time.",
        "WITH ND-Root DISPLAY ${BT-00-Duration|short};");
  }

  @Test
  void testFormattedExpressionBlock_StyleOnRepeatableDurationField_IsErrorOfTheStyle() {
    assertInvalidUsage(InvalidUsageException.ErrorCode.STYLE_NOT_APPLICABLE,
        "line 1:21 Format option 'short' cannot format a value of type 'duration*': it is for a date, a time or a date-time.",
        "WITH ND-Root DISPLAY ${BT-00-Repeatable-Duration|short};");
  }

  @Test
  void testFormattedExpressionBlock_NoUnitOnText_IsError() {
    assertThrows(InvalidUsageException.class, () -> translateTemplate("WITH ND-Root DISPLAY ${BT-00-Text|no-unit};"));
  }

  @Test
  void testFormattedExpressionBlock_UnitOfRepeatableField_IsError() {
    assertThrows(InvalidUsageException.class, () -> translateTemplate("WITH ND-Root DISPLAY ${BT-00-Repeatable-Duration};"));
  }

  @Test
  void testFormattedExpressionBlock_RepeatableFieldWithoutUnit_FormatsEachValue() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/RepeatableDurationField/number() return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Repeatable-Duration|no-unit};"));
  }

  /** A number of decimals given in the format options applies to each duration of a list. */
  @Test
  void testFormattedExpressionBlock_CalculatedDurationsWithDecimals_AreRoundedToThem() {
    final String months = "(years-from-duration($__item) * 12 + months-from-duration($__item))";
    final String number = "round((if (" + months + " != 0) then " + months + " else (xs:dayTimeDuration($__item) div xs:dayTimeDuration('P1D'))), 2)";
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in (xs:dayTimeDuration('P1D'),xs:yearMonthDuration('P2M')) return format-number("
                + number + ", '# ##0,00')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${[P1D, P2M]|2 no-unit};"));
  }

  @Test
  void testFormattedExpressionBlock_CalculatedDurationsWithoutUnit_FormatsEachValue() {
    final String months = "(years-from-duration($__item) * 12 + months-from-duration($__item))";
    final String number = "round((if (" + months + " != 0) then " + months + " else (xs:dayTimeDuration($__item) div xs:dayTimeDuration('P1D'))), 1)";
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in (xs:dayTimeDuration('P1D'),xs:yearMonthDuration('P2M')) return format-number("
                + number + ", '# ##0,#')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${[P1D, P2M]|no-unit};"));
  }

  @Test
  void testFormattedExpressionBlock_RepeatableDurationFieldWithPredicateWithoutUnit_FormatsEachValue() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/RepeatableDurationField[true()]/number() return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Repeatable-Duration[TRUE]|no-unit};"));
  }

  @Test
  void testFormattedExpressionBlock_UnitOfCalculatedDurations_IsError() {
    assertThrows(InvalidUsageException.class, () -> translateTemplate("WITH ND-Root DISPLAY ${[P1D, P2M]};"));
  }

  // No formatting: the value is displayed as it is, without its unit.

  @Test
  void testFormattedExpressionBlock_NoFormatting_Number() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(PathNode/NumberField/text()) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Number|no-formatting};"));
  }

  @Test
  void testFormattedExpressionBlock_NoFormatting_Date() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(PathNode/StartDateField/text()) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-StartDate|no-formatting};"));
  }

  @Test
  void testFormattedExpressionBlock_NoFormatting_AmountWithoutItsCurrency() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(PathNode/AmountField/text()) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Amount|no-formatting};"));
  }

  @Test
  void testFormattedExpressionBlock_NoFormatting_Duration() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(PathNode/DurationField/text()) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Duration|no-formatting};"));
  }

  @Test
  void testFormattedExpressionBlock_NoFormatting_CalculatedDuration() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(xs:dayTimeDuration(PathNode/EndDateField/xs:date(text()) - PathNode/StartDateField/xs:date(text()))) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-EndDate - BT-00-StartDate|no-formatting};"));
  }

  @Test
  void testFormattedExpressionBlock_NoFormatting_Text() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${BT-00-Text};"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Text|no-formatting};"));
  }

  @Test
  void testFormattedExpressionBlock_NoFormattingWithOtherOptions_IsSyntaxError() {
    assertSyntaxError(() -> translateTemplate("WITH ND-Root DISPLAY ${BT-00-Number|2 no-formatting};"));
  }

  // Expressions: formatted according to the type of their result.

  @Test
  void testFormattedExpressionBlock_NumericExpression() {
    assertEquals(lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/NumberField/number() * 2 return format-number(round($__item, 2), '# ##0,00')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Number * 2|2};"));
  }

  @Test
  void testFormattedExpressionBlock_DateExpression() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${format-medium(date('2026-02-15'))};"),
        translateTemplate("WITH ND-Root DISPLAY ${date('2026-02-15')|medium};"));
  }

  @Test
  void testFormattedExpressionBlock_TimeExpression() {
    assertEquals(translateTemplate("WITH ND-Root DISPLAY ${format-long(time('14:30:00Z'))};"),
        translateTemplate("WITH ND-Root DISPLAY ${time('14:30:00Z')|long};"));
  }

  @Test
  void testFormattedExpressionBlock_ExpressionWithHyperlink() {
    assertEquals(lines("TEMPLATES:",
            "let body01() -> { hyperlink(eval(for $__item in PathNode/NumberField/number() * 2 return format-number(round($__item, 2), '# ##0,00')), 'http://example.com') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Number * 2|2}@{'http://example.com'};"));
  }

  @Test
  void testFormattedExpressionBlock_TextExpression_IsError() {
    assertInvalidUsage(InvalidUsageException.ErrorCode.DECIMALS_NOT_APPLICABLE,
        "line 1:21 Format option '2' cannot format a value of type 'text': it is for a number or a duration.",
        "WITH ND-Root DISPLAY ${'abc'|2};");
  }

  @Test
  void testFormattedExpressionBlock_DateStyleOnNumericExpression_IsError() {
    assertInvalidUsage(InvalidUsageException.ErrorCode.STYLE_NOT_APPLICABLE,
        "line 1:21 Format option 'short' cannot format a value of type 'number': it is for a date, a time or a date-time.",
        "WITH ND-Root DISPLAY ${BT-00-Number * 2|short};");
  }

  // Sequences: each value is formatted.

  @Test
  void testFormattedExpressionBlock_RepeatableField_FormatsEachValue() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/RepeatableNumberField/number() return format-number(round($__item, 2), '# ##0,00')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Repeatable-Number|2};"));
  }

  @Test
  void testFormattedExpressionBlock_RepeatableDate_FormatsEachValue() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/RepeatableDateField/xs:date(text()) return format-date($__item, '[D01] [MNn,3-3] [Y0001]', 'en', (), ())) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Repeatable-Date|medium};"));
  }

  @Test
  void testFormattedExpressionBlock_RepeatableTime_FormatsEachValue() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/RepeatableTimeField/xs:time(text()) return format-time($__item, '[H01]:[m01]:[s01] [Z]')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Repeatable-Time|long};"));
  }

  @Test
  void testFormattedExpressionBlock_SequenceExpression_FormatsEachValue() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(for $__item in PathNode/RepeatableNumberField[./number() > 1]/number() return format-number(round($__item, 2), '# ##0,00')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Repeatable-Number[BT-00-Repeatable-Number > 1]|2};"));
  }

  @Test
  void testFormattedExpressionBlock_TextSequence_IsError() {
    assertThrows(InvalidUsageException.class,
        () -> translateTemplate("WITH ND-Root DISPLAY ${BT-00-Repeatable-Text|2};"));
  }

  @Test
  void testFormattedExpressionBlock_DecimalsOnDateField_IsError() {
    assertInvalidUsage(InvalidUsageException.ErrorCode.DECIMALS_NOT_APPLICABLE,
        "line 1:21 Format option '2' cannot format a value of type 'date': it is for a number or a duration.",
        "WITH ND-Root DISPLAY ${BT-00-StartDate|2};");
  }

  @Test
  void testFormattedExpressionBlock_DecimalsOnDateTime_IsError() {
    assertInvalidUsage(InvalidUsageException.ErrorCode.DECIMALS_NOT_APPLICABLE,
        "line 1:21 Format option '2' cannot format a value of type 'date-time': it is for a number or a duration.",
        "WITH ND-Root DISPLAY ${BT-00-StartTime:dateTime|2};");
  }

  @Test
  void testFormattedExpressionBlock_NoUnitOnDateTime_IsError() {
    assertInvalidUsage(InvalidUsageException.ErrorCode.NO_UNIT_NOT_APPLICABLE,
        "line 1:21 Format option 'no-unit' cannot format a value of type 'date-time': it is for an amount, a measure or a duration.",
        "WITH ND-Root DISPLAY ${BT-00-StartTime:dateTime|no-unit};");
  }

  @Test
  void testFormattedExpressionBlock_DateStyleOnNumberField_IsError() {
    assertThrows(RuntimeException.class, () -> translateTemplate("WITH ND-Root DISPLAY ${BT-00-Number|short};"));
  }

  @Test
  void testFormattedExpressionBlock_DecimalsOnTextField_IsError() {
    assertThrows(RuntimeException.class, () -> translateTemplate("WITH ND-Root DISPLAY ${BT-00-Text|2};"));
  }

  // Labels: the expressions in a label are not formatted, and take no options.

  @Test
  void testFormattedExpressionBlock_OptionsInLabel_IsSyntaxError() {
    assertSyntaxError(() -> translateTemplate("WITH ND-Root DISPLAY #{${'field|name|BT-00-Text'|2}};"));
  }

  // #endregion Formatted expression blocks ----------------------------------------

  // #region Preferred language functions ----------------------------------------

  @Test
  void testPreferredLanguageFunction() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(efx:preferred-language(PathNode/TextMultilingualField)) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${preferred-language(BT-00-Text-Multilingual)};"));
  }

  @Test
  void testPreferredLanguageTextFunction() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { withholdable(eval(efx:preferred-language-text(PathNode/TextMultilingualField)), "
                + "wasWithheld: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv', "
                + "isWithheld: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv' and (not(exists(NoticeInformationNondisclosure/InformationDisclosureDate)) or NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date()), "
                + "isMasked: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv' and PathNode/TextMultilingualField/normalize-space(text()) = 'unpublished', "
                + "isDisclosed: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv' and not((not(exists(NoticeInformationNondisclosure/InformationDisclosureDate)) or NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date())) and not(PathNode/TextMultilingualField/normalize-space(text()) = 'unpublished'), "
                + "privacyCode: 'ml-text-priv', "
                + "publicationDate: NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()), "
                + "justificationCode: NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationCode/normalize-space(text()), "
                + "justificationDescription: NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationDescription/normalize-space(text())) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${preferred-language-text(BT-00-Text-Multilingual)};"));
  }

  @Test
  void testPreferredLanguageFunction_WithPredicate() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(efx:preferred-language(PathNode/TextMultilingualField['a' = 'a'])) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${preferred-language(BT-00-Text-Multilingual['a' == 'a'])};"));
  }

  @Test
  void testPreferredLanguageTextFunction_WithPredicate() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { withholdable(eval(efx:preferred-language-text(PathNode/TextMultilingualField['a' = 'a'])), "
                + "wasWithheld: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv', "
                + "isWithheld: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv' and (not(exists(NoticeInformationNondisclosure/InformationDisclosureDate)) or NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date()), "
                + "isMasked: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv' and PathNode/TextMultilingualField['a' = 'a']/normalize-space(text()) = 'unpublished', "
                + "isDisclosed: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv' and not((not(exists(NoticeInformationNondisclosure/InformationDisclosureDate)) or NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date())) and not(PathNode/TextMultilingualField['a' = 'a']/normalize-space(text()) = 'unpublished'), "
                + "privacyCode: 'ml-text-priv', "
                + "publicationDate: NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()), "
                + "justificationCode: NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationCode/normalize-space(text()), "
                + "justificationDescription: NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationDescription/normalize-space(text())) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${preferred-language-text(BT-00-Text-Multilingual['a' == 'a'])};"));
  }

  @Test
  void testPreferredLanguageFunction_RepeatableField() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(efx:preferred-language(SubNode/RepeatableInSubNode/TextMultilingual)) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${preferred-language(BT-13-TextMultilingual)};"));
  }

  @Test
  void testPreferredLanguageTextFunction_RepeatableField() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(efx:preferred-language-text(SubNode/RepeatableInSubNode/TextMultilingual)) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${preferred-language-text(BT-13-TextMultilingual)};"));
  }

  @Test
  void testPreferredLanguageFunction_RepeatableFieldWithIndexer() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(efx:preferred-language((SubNode/RepeatableInSubNode/TextMultilingual)[1])) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${preferred-language(BT-13-TextMultilingual[at 1])};"));
  }

  @Test
  void testPreferredLanguageTextFunction_RepeatableFieldWithIndexer() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(efx:preferred-language-text((SubNode/RepeatableInSubNode/TextMultilingual)[1])) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${preferred-language-text(BT-13-TextMultilingual[at 1])};"));
  }

  @Test
  void testPreferredLanguageTextFunction_RepeatableFieldWithPredicateAndIndexer() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(efx:preferred-language-text((SubNode/RepeatableInSubNode/TextMultilingual['a' = 'a'])[1])) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${preferred-language-text(BT-13-TextMultilingual['a' == 'a'][at 1])};"));
  }

  @Test
  void testPreferredLanguageFunction_NonMultilingualField_Throws() {
    assertThrows(TypeMismatchException.class,
        () -> translateTemplate("WITH ND-Root DISPLAY ${preferred-language(BT-00-Text)};"));
  }

  @Test
  void testPreferredLanguageTextFunction_NonMultilingualField_Throws() {
    assertThrows(TypeMismatchException.class,
        () -> translateTemplate("WITH ND-Root DISPLAY ${preferred-language-text(BT-00-Text)};"));
  }

  // Property syntax: fieldContext:preferredLanguage / fieldContext:preferredLanguageText

  @Test
  void testPreferredLanguageProperty() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(efx:preferred-language(PathNode/TextMultilingualField)) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Text-Multilingual:preferredLanguage};"));
  }

  @Test
  void testPreferredLanguageTextProperty() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { withholdable(eval(efx:preferred-language-text(PathNode/TextMultilingualField)), "
                + "wasWithheld: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv', "
                + "isWithheld: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv' and (not(exists(NoticeInformationNondisclosure/InformationDisclosureDate)) or NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date()), "
                + "isMasked: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv' and PathNode/TextMultilingualField/normalize-space(text()) = 'unpublished', "
                + "isDisclosed: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv' and not((not(exists(NoticeInformationNondisclosure/InformationDisclosureDate)) or NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date())) and not(PathNode/TextMultilingualField/normalize-space(text()) = 'unpublished'), "
                + "privacyCode: 'ml-text-priv', "
                + "publicationDate: NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()), "
                + "justificationCode: NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationCode/normalize-space(text()), "
                + "justificationDescription: NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationDescription/normalize-space(text())) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Text-Multilingual:preferredLanguageText};"));
  }

  @Test
  void testPreferredLanguageProperty_WithPredicate() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(efx:preferred-language(PathNode/TextMultilingualField['a' = 'a'])) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Text-Multilingual['a' == 'a']:preferredLanguage};"));
  }

  @Test
  void testPreferredLanguageTextProperty_WithPredicate() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { withholdable(eval(efx:preferred-language-text(PathNode/TextMultilingualField['a' = 'a'])), "
                + "wasWithheld: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv', "
                + "isWithheld: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv' and (not(exists(NoticeInformationNondisclosure/InformationDisclosureDate)) or NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date()), "
                + "isMasked: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv' and PathNode/TextMultilingualField['a' = 'a']/normalize-space(text()) = 'unpublished', "
                + "isDisclosed: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'ml-text-priv' and not((not(exists(NoticeInformationNondisclosure/InformationDisclosureDate)) or NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date())) and not(PathNode/TextMultilingualField['a' = 'a']/normalize-space(text()) = 'unpublished'), "
                + "privacyCode: 'ml-text-priv', "
                + "publicationDate: NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()), "
                + "justificationCode: NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationCode/normalize-space(text()), "
                + "justificationDescription: NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationDescription/normalize-space(text())) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Text-Multilingual['a' == 'a']:preferredLanguageText};"));
  }

  @Test
  void testPreferredLanguageProperty_RepeatableField() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(efx:preferred-language(SubNode/RepeatableInSubNode/TextMultilingual)) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-13-TextMultilingual:preferredLanguage};"));
  }

  @Test
  void testPreferredLanguageTextProperty_RepeatableField() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(efx:preferred-language-text(SubNode/RepeatableInSubNode/TextMultilingual)) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-13-TextMultilingual:preferredLanguageText};"));
  }

  @Test
  void testPreferredLanguageProperty_RepeatableFieldWithIndexer() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(efx:preferred-language((SubNode/RepeatableInSubNode/TextMultilingual)[1])) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-13-TextMultilingual[at 1]:preferredLanguage};"));
  }

  @Test
  void testPreferredLanguageTextProperty_RepeatableFieldWithIndexer() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(efx:preferred-language-text((SubNode/RepeatableInSubNode/TextMultilingual)[1])) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-13-TextMultilingual[at 1]:preferredLanguageText};"));
  }

  @Test
  void testPreferredLanguageTextProperty_RepeatableFieldWithPredicateAndIndexer() {
    assertEquals(
        lines("TEMPLATES:",
            "let body01() -> { eval(efx:preferred-language-text((SubNode/RepeatableInSubNode/TextMultilingual['a' = 'a'])[1])) }",
            "MAIN:", "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY ${BT-13-TextMultilingual['a' == 'a'][at 1]:preferredLanguageText};"));
  }

  @Test
  void testPreferredLanguageProperty_NonMultilingualField_Throws() {
    assertThrows(TypeMismatchException.class,
        () -> translateTemplate("WITH ND-Root DISPLAY ${BT-00-Text:preferredLanguage};"));
  }

  @Test
  void testPreferredLanguageTextProperty_NonMultilingualField_Throws() {
    assertThrows(TypeMismatchException.class,
        () -> translateTemplate("WITH ND-Root DISPLAY ${BT-00-Text:preferredLanguageText};"));
  }

  // #endregion Preferred language functions -------------------------------------

  // #region contextDeclarationBlock -------------------------------------------

  @Test
  void testContextDeclarationBlock_ContextFieldVariable() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(string:ctx) -> { text('Context: ')eval($ctx/normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01(string:ctx=.))"),
        translateTemplate("WITH context:$ctx = BT-00-Text DISPLAY Context\\: ${$ctx};"));
  }

  @Test
  void testContextDeclarationBlock_ContextVariableNameReusedOnALaterLine() {
    // The context variable of the first line is out of scope on the second, where the name is a
    // text variable
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(string:ctx) -> { text('Context: ')eval($ctx/normalize-space(text())) }",
            "let body02(string:ctx) -> { text('Text: ')eval($ctx) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01(string:ctx=.))",
            "for-each(/*/PathNode/TextField).call(body02(string:ctx='a'))"),
        translateTemplate(lines("WITH context:$ctx = BT-00-Text DISPLAY Context\\: ${$ctx};",
            "WITH BT-00-Text, text:$ctx = 'a' DISPLAY Text\\: ${$ctx};")));
  }

  @Test
  void testContextDeclarationBlock_ContextNodeVariable() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(context:ctx) -> { text('Context: ')eval($ctx/PathNode/TextField/normalize-space(text())) }",
            "MAIN:",
            "for-each(/*).call(body01(context:ctx=.))"),
        translateTemplate("WITH context:$ctx = ND-Root DISPLAY Context\\: ${$ctx::BT-00-Text};"));
  }

  @Test
  void testContextDeclarationBlock_MultipleVariables() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(string:var1, decimal:var2) -> { text('Variables: ')eval($var1)text(', ')eval(for $__item in $var2 return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01(string:var1='hello', decimal:var2=42))"),
        translateTemplate("WITH text:$var1='hello', number:$var2=42, BT-00-Text DISPLAY Variables\\: ${$var1}, ${$var2};"));
  }

  @Test
  void testContextDeclarationBlock_VariableBeforeContext() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(string:prefix) -> { text('Prefix: ')eval($prefix)text(' Value: ')eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01(string:prefix='test'))"),
        translateTemplate("WITH text:$prefix='test', BT-00-Text DISPLAY Prefix\\: ${$prefix} Value\\: ${BT-00-Text};"));
  }

  @Test
  void testContextDeclarationBlock_OnlyVariables() {
    assertSyntaxError(() -> translateTemplate(
        "WITH text:$var1='test', number:$var2=123, indicator:$var3=TRUE DISPLAY Only vars: ${$var1}, ${$var2}, ${$var3};"));
  }

  /**
   * Context variables are always scalar even when the context field is repeatable,
   * because the template iterates over values and the variable holds each iteration's value.
   */
  @Test
  void testContextDeclarationBlock_RepeatableFieldContextVariable_UsedAsScalar() {
    String result = translateTemplate("WITH context:$ctx = BT-13-Number DISPLAY Value plus one\\: ${$ctx + 1};");

    assertTrue(result.contains("decimal:ctx"),
        "Context variable should be scalar (decimal:ctx), not sequence. Actual: " + result);
    assertFalse(result.contains("decimal*:ctx"),
        "Context variable should NOT be typed as sequence. Actual: " + result);

    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(decimal:ctx) -> { text('Value plus one: ')eval(for $__item in $ctx/number() + 1 return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*/SubNode/RepeatableInSubNode/Number).call(body01(decimal:ctx=.))"),
        result);
  }

  @Test
  void testWithDisplay_RootContext_ForLoop() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { eval(for $x in PathNode/RepeatableTextField/normalize-space(text()) return $x) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(
            "WITH ND-Root DISPLAY ${for text:$x in BT-00-Repeatable-Text return $x};"));
  }

  @Test
  void testWithDisplay_RootContext_ForConcatenatedIterations() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { eval(for $x in PathNode/RepeatableTextField/normalize-space(text()) return PathNode/RepeatableTextField[../TextField/normalize-space(text()) = $x]/normalize-space(text())) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(
            "WITH ND-Root DISPLAY ${for text:$x in BT-00-Repeatable-Text return BT-00-Repeatable-Text[BT-00-Text == $x]};"));
  }

  @Test
  void testWithDisplay_PredicateWithForLoop_VarInRepeatableField() {
    // Working variant: $var in repeatable-field inside a sub-predicate.
    // Analogous to: OPT-316-Contract[$tender in BT-3202-Contract]
    translateTemplate(
        "WITH ND-Root[count(for text:$x in BT-00-Repeatable-Text, text:$y in BT-00-Text[$x in BT-00-Repeatable-Text] return $y) > 0] DISPLAY foo;");
  }

  @Test
  void testWithDisplay_PredicateWithForLoop_RepeatableFieldEqVar() {
    // Broken variant: repeatable-field == $var inside a sub-predicate.
    // Analogous to: OPT-316-Contract[BT-3202-Contract == $tender]
    // This should produce a meaningful error about scalar/multiple mismatch,
    // not a confusing syntax error like "expected {When, Display, Invoke}".
    assertThrows(TypeMismatchException.class, () -> translateTemplate(
        "WITH BT-00-Number[count(for text:$x in BT-00-Repeatable-Text, text:$y in BT-00-Text[BT-00-Repeatable-Text == $x] return $y) > 0] DISPLAY foo;"));
  }

  // #endregion contextDeclarationBlock ----------------------------------------

  // #region chooseTemplate ----------------------------------------------------

  @Test
  void testChooseTemplate_WhenBlock_MultipleConditions() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let multi-when-template(string:status) -> { choose { when $status = 'active': text('Status: Active'), when $status = 'inactive': text('Status: Inactive'), when $status = 'pending': text('Status: Pending'), otherwise: text('Status: Unknown') } }",
            "let body01() -> { call(multi-when-template(string:status='active')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE multi-when-template ---", "LET text:$status;",
            "WHEN $status == 'active' DISPLAY Status\\: Active",
            "WHEN $status == 'inactive' DISPLAY Status\\: Inactive",
            "WHEN $status == 'pending' DISPLAY Status\\: Pending",
            "OTHERWISE DISPLAY Status\\: Unknown;",
            "--- MAIN ---", "INVOKE multi-when-template('active');")));
  }

  @Test
  void testChooseTemplate_WhenBlock_ComplexBooleanExpressions() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let complex-when-template(decimal:value) -> { choose { when $value > 0 and $value < 100: text('In range'), when $value <= 0: text('Too low'), otherwise: text('Too high') } }",
            "let body01() -> { call(complex-when-template(decimal:value=50)) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE complex-when-template ---", "LET number:$value;",
            "WHEN $value > 0 and $value < 100 DISPLAY In range",
            "WHEN $value <= 0 DISPLAY Too low",
            "OTHERWISE DISPLAY Too high;",
            "--- MAIN ---", "INVOKE complex-when-template(50);")));
  }

  @Test
  void testChooseTemplate_OtherwiseBlock_InvokeTemplate() {
    // A line either displays content or invokes a template in all of its alternatives.
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE fallback-template ---", "LET text:$reason;", "DISPLAY Fallback: ${$reason};",
            "--- TEMPLATE otherwise-invoke-template ---", "LET indicator:$condition, text:$reason;",
            "WHEN $condition DISPLAY Condition met",
            "OTHERWISE INVOKE fallback-template($reason);",
            "--- MAIN ---", "INVOKE otherwise-invoke-template(FALSE, 'default');")));
    assertTrue(exception.getMessage().endsWith(
        "A line cannot both display content and invoke a template. Use DISPLAY in all its alternatives, or INVOKE in all of them."),
        exception.getMessage());
  }

  @Test
  void testChooseTemplate_WhenOtherwise() {
    // A line either displays content or invokes a template in all of its alternatives.
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translateTemplate(lines(
            "// test",
            "--- TEMPLATE some-template ---", "LET text:$txt;", "DISPLAY >${$txt}<;",
            "--- MAIN ---", "WITH BT-00-Text, text:$t='test'",
            "WHEN 1 > 2 DISPLAY foo",
            "WHEN 2 < 3 DISPLAY bar",
            "WHEN 3 > 3 INVOKE some-template('1')",
            "OTHERWISE DISPLAY foo-bar;")));
    assertTrue(exception.getMessage().endsWith(
        "A line cannot both display content and invoke a template. Use DISPLAY in all its alternatives, or INVOKE in all of them."),
        exception.getMessage());
  }

  @Test
  void testChooseTemplate_WhenNoOtherwise() {
    assertEquals(
        lines(
            "GLOBALS:",
            "string:t='text'",
            "TEMPLATES:",
            "let body01() -> { choose { when true(): eval(./normalize-space(text()))text(' is a ')eval($t), otherwise nothing } }",
            "MAIN:",
            "for-each(/*/PathNode/TextField[true()]).call(body01())"),
        translateTemplate(lines(
            "LET text:$t = 'text';",
            "WITH BT-00-Text[TRUE] WHEN TRUE DISPLAY ${BT-00-Text} is a ${$t};")));
  }

  @Test
  void testChooseTemplate_WhenNoOtherwiseNoContext() {
    assertEquals(
        lines(
            "GLOBALS:",
            "string:t='test'",
            "TEMPLATES:",
            "let body01() -> { choose { when true(): text('this is a ')eval($t), otherwise nothing } }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "LET text:$t = 'test';",
            "WHEN TRUE DISPLAY this is a ${$t};")));
  }

  // #endregion chooseTemplate -------------------------------------------------

  // #region variableList ------------------------------------------------------

  @Test
  void testVariableList_WithAllDataTypes() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(string:str, decimal:num, boolean:bool, date:dt, time:tm, duration:dur) -> { text('All types: ')eval($str)text(', ')eval(for $__item in $num return format-number($__item, '# ##0,#########'))text(', ')eval($bool)text(', ')eval(format-date($dt, '[D01]/[M01]/[Y0001]'))text(', ')eval(format-time($tm, '[H01]:[m01] [Z]'))text(', ')eval(for $__item in (if ((years-from-duration($dur) * 12 + months-from-duration($dur)) != 0) then (years-from-duration($dur) * 12 + months-from-duration($dur)) else (xs:dayTimeDuration($dur) div xs:dayTimeDuration('P1D'))) return format-number(round($__item, 1), '# ##0,#'))eval(for $__code in for $__item in $dur return (if ((years-from-duration($__item) * 12 + months-from-duration($__item)) != 0) then 'MONTH' else 'DAY') return ' ')label(for $__code in for $__item in $dur return (if ((years-from-duration($__item) * 12 + months-from-duration($__item)) != 0) then 'MONTH' else 'DAY') return concat('code', '|', 'name', '|', 'timeperiod.', $__code), round((if ((years-from-duration($dur) * 12 + months-from-duration($dur)) != 0) then (years-from-duration($dur) * 12 + months-from-duration($dur)) else (xs:dayTimeDuration($dur) div xs:dayTimeDuration('P1D'))), 1)) }",
            "MAIN:",
            "for-each(/*).call(body01(string:str='text', decimal:num=42, boolean:bool=true(), date:dt=xs:date('2023-01-01'), time:tm=xs:time('12:00:00'), duration:dur=xs:dayTimeDuration('P1D')))"),
        translateTemplate(
            "WITH ND-Root, text:$str='text', number:$num=42, indicator:$bool=TRUE, date:$dt=date('2023-01-01'), time:$tm=time('12:00:00'), duration:$dur=day-time-duration('P1D') DISPLAY All types\\: ${$str}, ${$num}, ${$bool}, ${$dt}, ${$tm}, ${$dur};"));
  }

  @Test
  void testVariableList_ExpressionInitializers() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(string:computed) -> { text('Computed: ')eval($computed) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01(string:computed=concat('prefix-', ./normalize-space(text()))))"),
        translateTemplate("WITH BT-00-Text, text:$computed=concat('prefix-', BT-00-Text) DISPLAY Computed\\: ${$computed};"));
  }

  // #endregion variableList ---------------------------------------------------

  // #region templateLine edge cases -------------------------------------------

  @Test
  void testTemplateLine_OutlineNumber_Only() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('text') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("1 DISPLAY text;"));
  }

  @Test
  void testTemplateLine_OutlineNumber_WithContext() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Value: ')eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField).call(body01())"),
        translateTemplate("1 WITH BT-00-Text DISPLAY Value: ${BT-00-Text};"));
  }

  // #endregion templateLine edge cases ----------------------------------------

  // #region InvalidIndentationException ---------------------------------------

  @Test
  void testTemplateLine_InvalidIndentation_FirstIndentation() {
    InvalidIndentationException exception = assertThrows(InvalidIndentationException.class,
        () -> translateTemplate("  WITH BT-00-Text DISPLAY foo;"));
    assertEquals(InvalidIndentationException.ErrorCode.START_INDENT_AT_ZERO,
        exception.getErrorCode());
    assertEquals(
        "line 1:0 This line cannot be indented: there is no line above it to nest under.",
        exception.getMessage());
  }

  @Test
  void testTemplateLine_InvalidIndentation_FirstIndentation_TwoLevels() {
    InvalidIndentationException exception = assertThrows(InvalidIndentationException.class,
        () -> translateTemplate("\t\tWITH BT-00-Text DISPLAY foo;"));
    assertEquals(InvalidIndentationException.ErrorCode.START_INDENT_AT_ZERO,
        exception.getErrorCode());
    assertEquals(
        "line 1:0 This line cannot be indented: there is no line above it to nest under.",
        exception.getMessage());
  }

  @Test
  void testTemplateLine_InvalidIndentation_MixedIndentation() {
    InvalidIndentationException ex = assertThrows(InvalidIndentationException.class,
        () -> translateTemplate("WITH BT-00-Text DISPLAY foo;\n\t  WITH BT-00-Text DISPLAY bar;"));
    assertEquals(InvalidIndentationException.ErrorCode.MIXED_INDENTATION, ex.getErrorCode());
    assertEquals(
        "line 2:0 Indentation mixes tabs and spaces: a template is indented with tabs only or with spaces only.",
        ex.getMessage());
  }

  @Test
  void testTemplateLine_InvalidIndentation_MixedSpaceThenTab() {
    assertThrows(InvalidIndentationException.class,
        () -> translateTemplate("WITH BT-00-Text DISPLAY foo;\n  \tWITH BT-00-Text DISPLAY bar;"));
  }

  @Test
  void testTemplateLine_InvalidIndentation_SkippedIndentation() {
    InvalidIndentationException exception = assertThrows(InvalidIndentationException.class,
        () -> translateTemplate("WITH BT-00-Text DISPLAY foo;\n\t\tWITH BT-00-Text DISPLAY bar;"));
    assertEquals(InvalidIndentationException.ErrorCode.INDENTATION_LEVEL_SKIPPED,
        exception.getErrorCode());
    assertEquals(
        "line 2:0 This line is indented more than one level deeper than the line above it.",
        exception.getMessage());
  }

  @Test
  void testTemplateLine_InvalidIndentation_InconsistentSpaces() {
    InvalidIndentationException exception = assertThrows(InvalidIndentationException.class,
        () -> translateTemplate(
            lines("WITH BT-00-Text DISPLAY foo;", "  WITH BT-00-Text DISPLAY bar;", "   WITH BT-00-Text DISPLAY baz;")));
    assertEquals(InvalidIndentationException.ErrorCode.INCONSISTENT_INDENTATION_SPACES,
        exception.getErrorCode());
    assertEquals(
        "line 3:0 This line is indented with 3 spaces, not a multiple of 2, the indentation of the first indented line.",
        exception.getMessage());
  }

  // #endregion InvalidIndentationException ------------------------------------

  // #region TypeMismatchException ---------------------------------------------

  @Test
  void testTemplateDefinition_InvalidParameters() {
    var template = lines(
        "--- TEMPLATE param-validation-template ---", "LET text:$param1, number:$param2;", "DISPLAY Valid parameters;",
        "--- MAIN ---", "INVOKE param-validation-template('test', 'test');");
    assertThrows(TypeMismatchException.class, () -> translateTemplate(template));
  }

  @Test
  void testDictionaryLookup_NumericKey_Throws() {
    var template = lines(
        "LET $dic INDEX BT-00-Number BY BT-00-Text;",
        "DISPLAY ${$dic[of 1]};");
    assertThrows(TypeMismatchException.class, () -> translateTemplate(template));
  }

  @Test
  void testDictionaryLookup_RequiresOfBeforeTheKey() {
    var template = this.lines(
        "LET $dic INDEX BT-00-Number BY BT-00-Text;",
        "DISPLAY ${$dic['key']};");
    var error = assertThrows(InvalidIdentifierException.class, () -> this.translateTemplate(template));
    assertEquals(InvalidIdentifierException.ErrorCode.DICTIONARY_WITHOUT_KEY, error.getErrorCode());
    assertTrue(error.getMessage().contains("$dic[of 'key']"));
  }

  @Test
  void testDictionaryName_WithIndex_Throws() {
    // The name of a dictionary has no value that an index could select from
    var template = lines(
        "LET $dic INDEX BT-00-Number BY BT-00-Text;",
        "DISPLAY ${$dic[at 1]};");
    InvalidIdentifierException exception =
        assertThrows(InvalidIdentifierException.class, () -> translateTemplate(template));
    assertEquals(InvalidIdentifierException.ErrorCode.DICTIONARY_WITHOUT_KEY,
        exception.getErrorCode());
    assertEquals("line 2:10 Dictionary '$dic' has no value of its own: look up a key in it,"
        + " as in $dic[of 'key'].", exception.getMessage());
  }

  @Test
  void testUndeclaredDictionary_NamesItAsWritten() {
    InvalidIdentifierException exception = assertThrows(InvalidIdentifierException.class,
        () -> this.translateTemplate("DISPLAY ${$dic[of 'key']};"));
    assertEquals(InvalidIdentifierException.ErrorCode.UNDECLARED_IDENTIFIER,
        exception.getErrorCode());
    assertEquals("line 1:10 Dictionary '$dic' is not declared.", exception.getMessage());
  }

  @Test
  void testUndeclaredTemplate_NamesItAsWritten() {
    InvalidIdentifierException exception = assertThrows(InvalidIdentifierException.class,
        () -> translateTemplate("INVOKE nothing('a');"));
    assertEquals("line 1:0 Template 'nothing' is not declared.", exception.getMessage());
  }

  @Test
  void testNameClash_FunctionThenVariable_NamesBoth() {
    assertNameClash("line 2:0 Variable '$x' has the same name as Function '?x', already declared"
        + " in this scope.", "LET text:?x() = 'a';", "LET text:$x = 'b';");
  }

  @Test
  void testNameClash_VariableThenFunction_NamesBoth() {
    assertNameClash("line 2:0 Function '?x' has the same name as Variable '$x', already declared"
        + " in this scope.", "LET text:$x = 'b';", "LET text:?x() = 'a';");
  }

  @Test
  void testNameClash_TwoVariables_NamesOne() {
    assertNameClash("line 2:0 Variable '$x' is already declared in this scope.",
        "LET text:$x = 'b';", "LET text:$x = 'c';");
  }

  @Test
  void testNameClash_ParameterThenIterator_NamesBoth() {
    assertNameClash("line 1:28 Variable '$p' has the same name as Parameter '$p', already"
        + " declared in this scope.",
        "LET text*:?f(text:$p) = for text:$p in BT-00-Text return $p;");
  }

  @Test
  void testParameterReference_Sequence_NamesItAsWritten() {
    TypeMismatchException exception = assertThrows(TypeMismatchException.class,
        () -> translateTemplate("LET text:?first(text*:$items) = upper-case($items);"));
    assertEquals(TypeMismatchException.ErrorCode.IDENTIFIER_IS_SEQUENCE, exception.getErrorCode());
    assertEquals("line 1:43 Type mismatch. Function 'upper-case' cannot take 'text*'."
        + " Its argument must be 'text'. Parameter '$items' is declared as a sequence.",
        exception.getMessage());
  }

  @Test
  void testParameterReference_AsContext_NamesItAsWritten() {
    InvalidIdentifierException exception = assertThrows(InvalidIdentifierException.class,
        () -> translateTemplate("LET text:?f(text:$p) = $p::BT-00-Text;"));
    assertEquals(InvalidIdentifierException.ErrorCode.NOT_A_CONTEXT_VARIABLE,
        exception.getErrorCode());
    assertEquals("line 1:23 Parameter '$p' is not a context variable.", exception.getMessage());
  }

  @Test
  void testTemplateParameterReference_Sequence_NamesItAsWritten() {
    TypeMismatchException exception = assertThrows(TypeMismatchException.class,
        () -> translateTemplate(lines("--- TEMPLATE t ---", "LET text*:$items;",
            "DISPLAY ${upper-case($items)};", "--- MAIN ---")));
    assertEquals(TypeMismatchException.ErrorCode.IDENTIFIER_IS_SEQUENCE, exception.getErrorCode());
    assertEquals("line 3:21 Type mismatch. Function 'upper-case' cannot take 'text*'."
        + " Its argument must be 'text'. Parameter '$items' is declared as a sequence.",
        exception.getMessage());
  }

  private void assertNameClash(final String message, final String... template) {
    InvalidIdentifierException exception = assertThrows(InvalidIdentifierException.class,
        () -> translateTemplate(lines(template)));
    assertEquals(InvalidIdentifierException.ErrorCode.IDENTIFIER_ALREADY_DECLARED,
        exception.getErrorCode());
    assertEquals(message, exception.getMessage());
  }

  @Test
  void testDictionaryName_AsValue_Throws() {
    var template = lines(
        "LET $dic INDEX BT-00-Number BY BT-00-Text;",
        "DISPLAY ${$dic};");
    InvalidIdentifierException exception =
        assertThrows(InvalidIdentifierException.class, () -> translateTemplate(template));
    assertEquals(InvalidIdentifierException.ErrorCode.DICTIONARY_WITHOUT_KEY,
        exception.getErrorCode());
    assertEquals("line 2:10 Dictionary '$dic' has no value of its own: look up a key in it,"
        + " as in $dic[of 'key'].", exception.getMessage());
  }

  @Test
  void testDictionaryName_AsContext_Throws() {
    var template = lines(
        "LET $dic INDEX BT-00-Number BY BT-00-Text;",
        "DISPLAY ${$dic::BT-00-Number};");
    InvalidIdentifierException exception =
        assertThrows(InvalidIdentifierException.class, () -> translateTemplate(template));
    assertEquals(InvalidIdentifierException.ErrorCode.DICTIONARY_WITHOUT_KEY,
        exception.getErrorCode());
  }

  @Test
  void testVariableDeclaration_ReservedName_Throws() {
    var template = lines(
        "LET text:$__index = 'a';",
        "DISPLAY ${$__index};");
    InvalidIdentifierException exception =
        assertThrows(InvalidIdentifierException.class, () -> translateTemplate(template));
    assertEquals(InvalidIdentifierException.ErrorCode.IDENTIFIER_IS_RESERVED,
        exception.getErrorCode());
  }

  @Test
  void testFunctionDeclaration_ReservedName_Throws() {
    var template = lines(
        "LET number:?__twice(number:$n) = $n * 2;",
        "DISPLAY ${?__twice(21)};");
    InvalidIdentifierException exception =
        assertThrows(InvalidIdentifierException.class, () -> translateTemplate(template));
    assertEquals(InvalidIdentifierException.ErrorCode.IDENTIFIER_IS_RESERVED,
        exception.getErrorCode());
  }

  @Test
  void testTemplateDeclaration_ReservedName_Throws() {
    var template = lines(
        "--- TEMPLATE __greeting ---", "DISPLAY Hello;",
        "--- MAIN ---", "INVOKE __greeting();");
    InvalidIdentifierException exception =
        assertThrows(InvalidIdentifierException.class, () -> translateTemplate(template));
    assertEquals(InvalidIdentifierException.ErrorCode.IDENTIFIER_IS_RESERVED,
        exception.getErrorCode());
  }

  @Test
  void testComputedExpressionBlock_Node_Throws() {
    assertThrows(TypeMismatchException.class,
        () -> translateTemplate("WITH ND-Root DISPLAY ${ND-SubNode};"));
  }

  @Test
  void testTemplateInvocation_NodeArgument_Throws() {
    var template = lines(
        "--- TEMPLATE greeting ---", "LET text:$name;", "DISPLAY Hello ${$name};",
        "--- MAIN ---", "INVOKE greeting(ND-SubNode);");
    assertThrows(TypeMismatchException.class, () -> translateTemplate(template));
  }

  @Test
  void testChooseTemplate_NumericCondition_Throws() {
    assertThrows(TypeMismatchException.class,
        () -> translateTemplate("WHEN 1 DISPLAY this is one;"));
  }

  @Test
  void testVariableDeclaration_ValueOfAnotherType_Throws() {
    var template = lines(
        "LET text:$x = 1;",
        "DISPLAY ${$x};");
    assertThrows(TypeMismatchException.class, () -> translateTemplate(template));
  }

  @Test
  void testVariableDeclaration_IndexOnListReadingAField() {
    // No context is declared for a global variable: the field is read from the root, which the
    // target language would do for each value of the list, so the position is bound first
    var template = lines(
        "LET number:$n = [1, 2][at BT-00-Number];",
        "DISPLAY ${$n};");
    assertEquals(
        lines(
            "GLOBALS:",
            "decimal:n=(for $__index in /*/PathNode/NumberField/number() return (1,2)[$__index])",
            "TEMPLATES:",
            "let body01() -> { eval(for $__item in $n return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(template));
  }

  @Test
  void testVariable_IndexReadingAField() {
    var template = lines(
        "LET text*:$list = ['a', 'b'];",
        "WITH ND-Root DISPLAY ${$list[at BT-00-Number]};");
    assertEquals(
        lines(
            "GLOBALS:",
            "string*:list=('a','b')",
            "TEMPLATES:",
            "let body01() -> { eval((for $__index in PathNode/NumberField/number() return $list[$__index])) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(template));
  }

  @Test
  void testDictionaryLookup_InIndexOnList() {
    // A lookup starts from the root, which the target language would read for each value, so the
    // position is bound first
    var template = lines(
        "LET $d INDEX BT-00-Text BY BT-00-Text;",
        "WITH ND-Root DISPLAY ${[1, 2][at count($d[of 'x'])]};");
    assertEquals(
        lines(
            "GLOBALS:",
            "let d index /*/PathNode/TextField by ./normalize-space(text());",
            "TEMPLATES:",
            "let body01() -> { eval(for $__item in (for $__index in count(key('d', 'x')) return (1,2)[$__index]) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(template));
  }

  // Each type error says what its construct was given, and what the operand at fault must be. One
  // test for each construct of a template pins its whole message.

  @Test
  void testTypeErrorMessage_ExpressionBlock() {
    assertTypeError(TypeMismatchException.ErrorCode.CANNOT_CONVERT,
        "line 1:23 Type mismatch. Expression block cannot take 'node'."
            + " Its expression must be a value or a sequence of values.",
        "WITH ND-Root DISPLAY ${ND-SubNode};");
  }

  @Test
  void testTypeErrorMessage_Variable() {
    assertTypeError(TypeMismatchException.ErrorCode.CANNOT_CONVERT,
        "line 1:14 Type mismatch. Variable 'text:$x' cannot take 'number'."
            + " Its value must be 'text'.",
        lines("LET text:$x = 1;", "WITH ND-Root DISPLAY ${$x};"));
  }

  @Test
  void testTypeErrorMessage_FunctionDeclaration() {
    assertTypeError(TypeMismatchException.ErrorCode.CANNOT_CONVERT,
        "line 1:16 Type mismatch. Function 'text:?f' cannot take 'number'."
            + " Its value must be 'text'.",
        lines("LET text:?f() = 1;", "WITH ND-Root DISPLAY ${?f()};"));
  }

  @Test
  void testTypeErrorMessage_When() {
    assertTypeError(TypeMismatchException.ErrorCode.CANNOT_CONVERT,
        "line 1:5 Type mismatch. Clause 'WHEN' cannot take 'number'."
            + " Its condition must be 'indicator'.",
        "WHEN 1 DISPLAY this is one;");
  }

  @Test
  void testTypeErrorMessage_Hyperlink() {
    assertTypeError(TypeMismatchException.ErrorCode.CANNOT_CONVERT,
        "line 1:24 Type mismatch. Hyperlink cannot take 'number'. Its URL must be 'text'.",
        "DISPLAY here is a Link@{1};");
  }

  /**
   * The URL of a link is checked before the rest of the line, so the first mistake of the line is
   * the one reported, whether the link follows a text, a label or an expression block.
   */
  @Test
  void testTypeErrorMessage_Hyperlink_BeforeTheRestOfTheLine() {
    assertTypeError(TypeMismatchException.ErrorCode.CANNOT_CONVERT,
        "line 1:24 Type mismatch. Hyperlink cannot take 'number'. Its URL must be 'text'.",
        "WITH ND-Root DISPLAY a@{1} #{{BT-999-Unknown}};");
    assertTypeError(TypeMismatchException.ErrorCode.CANNOT_CONVERT,
        "line 1:24 Type mismatch. Hyperlink cannot take 'number'. Its URL must be 'text'.",
        "WITH ND-Root DISPLAY a@{1} b@{TRUE};");
    assertTypeError(TypeMismatchException.ErrorCode.CANNOT_CONVERT,
        "line 1:47 Type mismatch. Hyperlink cannot take 'number'. Its URL must be 'text'.",
        "WITH ND-Root DISPLAY #{field|name|BT-00-Text}@{1} #{{BT-999-Unknown}};");
    assertTypeError(TypeMismatchException.ErrorCode.CANNOT_CONVERT,
        "line 1:36 Type mismatch. Hyperlink cannot take 'number'. Its URL must be 'text'.",
        "WITH ND-Root DISPLAY ${BT-00-Text}@{1} #{{BT-999-Unknown}};");
  }

  @Test
  void testTypeErrorMessage_LabelBlock() {
    assertTypeError(TypeMismatchException.ErrorCode.CANNOT_CONVERT,
        "line 1:21 Type mismatch. Label block cannot take 'number'. Its asset id must be 'text'.",
        "WITH ND-Root DISPLAY #{field|name|${1}};");
  }

  @Test
  void testTypeErrorMessage_FunctionInvocation() {
    TypeMismatchException ex = assertThrows(TypeMismatchException.class,
        () -> translateTemplate(lines(
            "LET text:?greeting(text:$name) = concat('Hello ', $name);",
            "WITH ND-Root DISPLAY ${?greeting(1)};")));
    assertEquals(TypeMismatchException.ErrorCode.CANNOT_CONVERT, ex.getErrorCode());
    assertEquals("line 2:23 Type mismatch. Function '?greeting' cannot take 'number'."
        + " Its argument must be 'text'.", ex.getMessage());
  }

  @Test
  void testTypeErrorMessage_TemplateInvocation() {
    TypeMismatchException ex = assertThrows(TypeMismatchException.class,
        () -> translateTemplate(lines(
            "--- TEMPLATE greeting ---", "LET text:$name;", "DISPLAY Hello ${$name};",
            "--- MAIN ---", "INVOKE greeting(ND-SubNode);")));
    assertEquals(TypeMismatchException.ErrorCode.CANNOT_CONVERT, ex.getErrorCode());
    assertEquals("line 5:0 Type mismatch. Template 'greeting' cannot take 'node'."
        + " Its argument must be 'text'.", ex.getMessage());
  }

  @Test
  void testTypeErrorMessage_PreferredLanguage_NotAField() {
    assertTypeError(TypeMismatchException.ErrorCode.CANNOT_CONVERT,
        "line 1:23 Type mismatch. Function 'preferred-language' cannot take 'text'."
            + " Its argument must be a field reference.",
        "WITH ND-Root DISPLAY ${preferred-language('a')};");
  }

  @Test
  void testTypeErrorMessage_PreferredLanguage_NotMultilingual() {
    assertTypeError(TypeMismatchException.ErrorCode.CANNOT_CONVERT,
        "line 1:23 Type mismatch. Function 'preferred-language' cannot take 'text'."
            + " Its argument must be a multilingual field.",
        "WITH ND-Root DISPLAY ${preferred-language(BT-00-Text)};");
  }

  @Test
  void testPreferredLanguageFunction_FilteredField_AsThePostfixForm() {
    assertEquals(
        translateTemplate("WITH ND-Root DISPLAY ${BT-00-Text-Multilingual[BT-00-Text == 'a']:preferredLanguage};"),
        translateTemplate("WITH ND-Root DISPLAY ${preferred-language(BT-00-Text-Multilingual[BT-00-Text == 'a'])};"));
  }

  private void assertTypeError(final TypeMismatchException.ErrorCode code, final String message,
      final String template) {
    TypeMismatchException ex = assertThrows(TypeMismatchException.class,
        () -> translateTemplate(template));
    assertEquals(code, ex.getErrorCode());
    assertEquals(message, ex.getMessage());
  }

  private void assertInvalidUsage(final InvalidUsageException.ErrorCode code, final String message,
      final String template) {
    InvalidUsageException ex = assertThrows(InvalidUsageException.class,
        () -> translateTemplate(template));
    assertEquals(code, ex.getErrorCode());
    assertEquals(message, ex.getMessage());
  }

  // #endregion TypeMismatchException ------------------------------------------

  // #region Repeatable Fields in Expression Blocks ----------------------------

  @Test
  void testExpressionBlock_RepeatableFieldDirect() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Value: ')withholdable(eval(PathNode/RepeatableTextField/normalize-space(text())), "
                + "wasWithheld: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv', "
                + "isWithheld: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and (not(exists(NoticeInformationNondisclosure/InformationDisclosureDate)) or NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date()), "
                + "isMasked: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and PathNode/RepeatableTextField/normalize-space(text()) = 'unpublished', "
                + "isDisclosed: NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and not((not(exists(NoticeInformationNondisclosure/InformationDisclosureDate)) or NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date())) and not(PathNode/RepeatableTextField/normalize-space(text()) = 'unpublished'), "
                + "privacyCode: 'rep-text-priv', "
                + "publicationDate: NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()), "
                + "justificationCode: NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationCode/normalize-space(text()), "
                + "justificationDescription: NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationDescription/normalize-space(text())) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY Value\\: ${BT-00-Repeatable-Text};"));
  }

  @Test
  void testExpressionBlock_RepeatableFieldWithForLoop() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Value: ')eval(for $x in PathNode/RepeatableTextField/normalize-space(text()) return $x) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY Value\\: ${for text:$x in BT-00-Repeatable-Text return $x};"));
  }

  @Test
  void testExpressionBlock_ScalarField() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Value: ')eval(PathNode/TextField/normalize-space(text())) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY Value\\: ${BT-00-Text};"));
  }

  @Test
  void testExpressionBlock_LiteralNumericSequence() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Values: ')eval(for $__item in (1,2,3) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY Values\\: ${[1,2,3]};"));
  }

  @Test
  void testExpressionBlock_MixedSequenceWithField() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Values: ')eval(for $__item in (1,2,PathNode/NumberField/number()) return format-number($__item, '# ##0,#########')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate("WITH ND-Root DISPLAY Values\\: ${[1,2,BT-00-Number]};"));
  }

  @Test
  void testExpressionBlock_ConditionalWithRepeatableField() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { text('Values: ')eval((if (PathNode/IndicatorField/(normalize-space(text()) = ('true', '1'))) then PathNode/RepeatableTextField/normalize-space(text()) else 'a')) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(
            "WITH ND-Root DISPLAY Values\\: ${if BT-00-Indicator then BT-00-Repeatable-Text else 'a'};"));
  }

  // #endregion Repeatable Fields in Expression Blocks -------------------------

  // #region Errors raised with no position ------------------------------------

  @Test
  void testUnknownFieldInExpressionBlock_IsPlacedAtTheField() {
    SymbolResolutionException ex = assertThrows(SymbolResolutionException.class,
        () -> translateTemplate(
            lines("WITH ND-Root DISPLAY a;", "WITH ND-Root DISPLAY b;", "WITH ND-Root DISPLAY ${BT-99-Nonexistent};")));
    assertEquals("line 3:23 Unknown symbol 'BT-99-Nonexistent'.", ex.getMessage());
  }

  @Test
  void testUnknownNodeAsLineContext_IsPlacedAtTheContext() {
    SymbolResolutionException ex = assertThrows(SymbolResolutionException.class,
        () -> translateTemplate(lines("WITH ND-Root DISPLAY a;", "WITH ND-NONEXISTENT DISPLAY b;")));
    assertEquals("line 2:5 Unknown symbol 'ND-NONEXISTENT'.", ex.getMessage());
  }

  @Test
  void testUnknownFieldInFieldExpressionBlock_IsPlacedAtTheField() {
    SymbolResolutionException ex = assertThrows(SymbolResolutionException.class,
        () -> translateTemplate(lines("WITH ND-Root DISPLAY a;", "WITH ND-Root DISPLAY ${BT-999-Unknown};")));
    assertEquals("line 2:23 Unknown symbol 'BT-999-Unknown'.", ex.getMessage());
  }

  @Test
  void testUnknownFieldInFieldExpressionBlockWithOptions_IsPlacedAtTheField() {
    SymbolResolutionException ex = assertThrows(SymbolResolutionException.class,
        () -> translateTemplate("WITH ND-Root DISPLAY ${BT-999-Unknown|2};"));
    assertEquals("line 1:23 Unknown symbol 'BT-999-Unknown'.", ex.getMessage());
  }

  @Test
  void testOptionsThatDoNotFitTheField_ArePlacedAtTheBlock() {
    InvalidUsageException ex = assertThrows(InvalidUsageException.class,
        () -> translateTemplate("WITH ND-Root DISPLAY ${BT-00-Text|2};"));
    assertEquals(
        "line 1:21 Format option '2' cannot format a value of type 'text': it is for a number or a duration.",
        ex.getMessage());
  }

  @Test
  void testUnknownFieldInIndirectLabelReference_IsPlacedAtTheField() {
    SymbolResolutionException ex = assertThrows(SymbolResolutionException.class,
        () -> translateTemplate("WITH ND-Root DISPLAY #{{BT-999-Unknown};${1}};"));
    assertEquals("line 1:24 Unknown symbol 'BT-999-Unknown'.", ex.getMessage());
  }

  @Test
  void testUnknownFieldInShorthandFieldLabelReference_IsPlacedAtTheField() {
    SymbolResolutionException ex = assertThrows(SymbolResolutionException.class,
        () -> translateTemplate("WITH ND-Root DISPLAY #{name|BT-999-Unknown};"));
    assertEquals("line 1:28 Unknown symbol 'BT-999-Unknown'.", ex.getMessage());
  }

  @Test
  void contextualLabelsNeedAnIdentifiableContextInCallableTemplates() {
    for (String label : List.of("#{name}", "#value")) {
      var failure = assertThrows(InvalidUsageException.class,
          () -> translateTemplate(lines("--- TEMPLATE caption ---", "DISPLAY " + label + ";",
              "--- MAIN ---", "INVOKE caption();")));
      assertTrue(failure.getMessage().contains("context"), failure.getMessage());
    }
  }

  @Test
  void aLabelReferenceMustConsumeItsWholeAssetId() {
    for (String id : List.of("BT-00-Text//x", "BT-00-Text.", "BT-00-Text[1]", "BT-00-Text$")) {
      var failure = assertThrows(InvalidUsageException.class,
          () -> translateTemplate("WITH ND-Root DISPLAY #{field|name|" + id + "};"));
      assertEquals(InvalidUsageException.ErrorCode.INVALID_SYMBOLIC_ASSET_ID, failure.getErrorCode());
    }
  }

  @Test
  void shorthandDoesNotAcceptComputedParts() {
    assertSyntaxError(() -> translateTemplate("WITH ND-Root DISPLAY #{${'name'}|BT-00-Text};"));
    assertSyntaxError(() -> translateTemplate("WITH ND-Root DISPLAY #{name|${'BT-00-Text'}};"));
  }

  @Test
  void aLabelPartCannotSpanALineBreak() {
    for (String lineBreak : List.of("\r", "\n", "\f")) {
      assertSyntaxError(() -> translateTemplate("WITH ND-Root DISPLAY #{code|name|a" + lineBreak + "b};"));
    }
  }

  @Test
  void customLabelPartsAreOpaqueOnlyInTheFullForm() {
    var full = translateTemplate("WITH ND-Root DISPLAY #{my-asset|caption|X.y[1]$};");
    assertTrue(full.contains("concat('my-asset', '|', 'caption', '|', 'X.y[1]$')"), full);
    for (String id : List.of("caption", "caption|BT-00-Text", "BT-00-Code")) {
      var failure = assertThrows(InvalidUsageException.class,
          () -> translateTemplate("WITH ND-Root DISPLAY #{" + id + "};"));
      assertEquals(InvalidUsageException.ErrorCode.UNKNOWN_SHORTHAND_LABEL_TYPE, failure.getErrorCode());
    }
  }

  // #endregion Errors raised with no position ---------------------------------

  // #region IllegalArgumentException ------------------------------------------

  @Test
  void testTemplateDefinition_InvalidTooManyParameters() {
    var template = lines(
        "--- TEMPLATE param-validation-template ---", "LET text:$param1, number:$param2;", "DISPLAY Valid parameters;",
        "--- MAIN ---", "INVOKE param-validation-template('test', 42, 43);");
    assertThrows(InvalidArgumentException.class, () -> translateTemplate(template));
  }

  @Test
  void testTemplateDefinition_InvalidTooFewParameters() {
    var template = lines(
        "--- TEMPLATE param-validation-template ---", "LET text:$param1, number:$param2;", "DISPLAY Valid parameters;",
        "--- MAIN ---", "INVOKE param-validation-template('test');");
    assertThrows(InvalidArgumentException.class, () -> translateTemplate(template));
  }

  @Test
  void testTemplateDefinition_InvalidNoArguments() {
    var template = lines(
        "--- TEMPLATE greeting ---", "LET text:$name;", "DISPLAY Hello ${$name};",
        "--- MAIN ---", "INVOKE greeting();");
    InvalidArgumentException ex =
        assertThrows(InvalidArgumentException.class, () -> translateTemplate(template));
    assertEquals(InvalidArgumentException.ErrorCode.ARGUMENT_NUMBER_MISMATCH, ex.getErrorCode());
    assertEquals(
        "line 5:0 Argument number mismatch. Template 'greeting' takes 1 argument but got 0.",
        ex.getMessage());
  }

  @Test
  @ResourceLock(Resources.LOCALE)
  void testTemplateDefinition_InvalidNoArguments_AsciiDigitsWhateverTheDefaultLocale() {
    var template = lines(
        "--- TEMPLATE greeting ---", "LET text:$name;", "DISPLAY Hello ${$name};",
        "--- MAIN ---", "INVOKE greeting();");
    Locale formatLocale = Locale.getDefault(Locale.Category.FORMAT);
    try {
      Locale.setDefault(Locale.Category.FORMAT, Locale.of("ar", "EG"));
      InvalidArgumentException ex =
          assertThrows(InvalidArgumentException.class, () -> translateTemplate(template));
      assertEquals(
          "line 5:0 Argument number mismatch. Template 'greeting' takes 1 argument but got 0.",
          ex.getMessage());
    } finally {
      Locale.setDefault(Locale.Category.FORMAT, formatLocale);
    }
  }

  @Test
  void testFunctionDeclaration_InvalidNoArguments() {
    var template = lines(
        "LET text:?greeting(text:$name) = concat('Hello ', $name);",
        "DISPLAY ${?greeting()};");
    InvalidArgumentException ex =
        assertThrows(InvalidArgumentException.class, () -> translateTemplate(template));
    assertEquals(InvalidArgumentException.ErrorCode.ARGUMENT_NUMBER_MISMATCH, ex.getErrorCode());
    assertEquals(
        "line 2:10 Argument number mismatch. Function '?greeting' takes 1 argument but got 0.",
        ex.getMessage());
  }

  @Test
  void testFunctionDeclaration_InvalidTooManyArguments_ReportsTheirNumber() {
    var template = lines(
        "LET text:?greeting(text:$name) = concat('Hello ', $name);",
        "DISPLAY ${?greeting('a', 'b', 'c')};");
    InvalidArgumentException ex =
        assertThrows(InvalidArgumentException.class, () -> translateTemplate(template));
    assertEquals(InvalidArgumentException.ErrorCode.ARGUMENT_NUMBER_MISMATCH, ex.getErrorCode());
    assertEquals(
        "line 2:10 Argument number mismatch. Function '?greeting' takes 1 argument but got 3.",
        ex.getMessage());
  }

  // #endregion IllegalArgumentException ---------------------------------------

  @Test
  void testContextualizer_WithPredicate() {
    assertEquals(
        lines(
            "TEMPLATES:", 
            "let body01() -> { #1: text('line1: ')eval(.[1 = 1]/normalize-space(text()))",
            "for-each(.[1 = 2]).call(body0101()) }",
            "let body0101() -> { #1.1: text('line2: ')eval(.[1 = 4]/normalize-space(text()))",
            "for-each(.[1 = 4]).call(body010101()) }",
            "let body010101() -> { text('line3: ')eval(.[1 = 5]/normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/SubNode/SubSubNode/SubTextField[0 = 0]).call(body01())"),
        translateTemplate(lines(
            "? WITH BT-01-SubSubNode-Text DISPLAY line1\\: ${BT-01-SubSubNode-Text[1==1]};",
            "  ? WITH BT-01-SubSubNode-Text[1==2] DISPLAY line2\\: ${BT-01-SubSubNode-Text[1==4]};",
            "    WITH BT-01-SubSubNode-Text[1==4] DISPLAY line3\\: ${BT-01-SubSubNode-Text[1==5]};")));
  }

  @Test
  void testContextualizer_WithFieldInPredicate() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('line1')",
            "for-each(SubTextField).call(body0101()) }",
            "let body0101() -> { text('line2') }",
            "MAIN:",
            "for-each(/*/SubNode[exists(SubTextField)]).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-SubNode[BT-01-SubNode-Text is present] DISPLAY line1;",
            "  WITH BT-01-SubNode-Text DISPLAY line2;")));
  }

  // #region Include directive ---------------------------------------------------

  @Test
  void testInclude_SingleFile_SameOutputAsInlined() throws Exception {
    String includedContent = "WITH BT-00-Code DISPLAY Code: ${BT-00-Code};\n";

    String templateWithInclude = lines(
        "WITH BT-00-Text DISPLAY Text: ${BT-00-Text};",
        "#include \"extra-lines.efx\"") + "\n";

    String templateInlined = lines(
        "WITH BT-00-Text DISPLAY Text: ${BT-00-Text};",
        "WITH BT-00-Code DISPLAY Code: ${BT-00-Code};") + "\n";

    IncludedFileResolver resolver = path -> {
      if ("extra-lines.efx".equals(path)) {
        return includedContent;
      }
      throw new java.io.IOException("Unknown include: " + path);
    };

    EfxTranslatorOptions options = new EfxTranslatorOptions(
        false, null, "udf", DecimalFormat.EFX_DEFAULT, resolver, Locale.ENGLISH);

    String withInclude = EfxTranslator.translateTemplate(
        DependencyFactoryMock.INSTANCE, getSdkVersion(), templateWithInclude, options);
    String inlined = translateTemplate(lines(
        "WITH BT-00-Text DISPLAY Text: ${BT-00-Text};",
        "WITH BT-00-Code DISPLAY Code: ${BT-00-Code};"));

    assertEquals(inlined, withInclude,
        "Template with #include should produce the same output as the equivalent inlined template");
  }

  @Test
  void testUnknownFieldInIncludedFile_IsPlacedInThatFile() {
    String includedContent = lines(
        "WITH BT-00-Code DISPLAY Code: ${BT-00-Code};",
        "WITH BT-999-Unknown DISPLAY Text: ${BT-00-Text};") + "\n";

    String templateWithInclude = lines(
        "WITH BT-00-Text DISPLAY Text: ${BT-00-Text};",
        "#include \"extra-lines.efx\"",
        "WITH BT-00-Number DISPLAY Number: ${BT-00-Number};") + "\n";

    IncludedFileResolver resolver = path -> {
      if ("extra-lines.efx".equals(path)) {
        return includedContent;
      }
      throw new java.io.IOException("Unknown include: " + path);
    };

    EfxTranslatorOptions options = new EfxTranslatorOptions(
        false, null, "udf", DecimalFormat.EFX_DEFAULT, resolver, Locale.ENGLISH);

    SymbolResolutionException exception = assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.translateTemplate(
            DependencyFactoryMock.INSTANCE, getSdkVersion(), templateWithInclude, options));
    assertEquals("line 2:5 in 'extra-lines.efx' Unknown symbol 'BT-999-Unknown'.",
        exception.getMessage());
  }

  // #endregion Include directive ------------------------------------------------

  // #region: fieldContext structural variations in template context declarations

  @Test
  void testContextDeclaration_WithFieldContextIndexer() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { withholdable(eval(./normalize-space(text())), "
                + "wasWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv', "
                + "isWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and (not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date()), "
                + "isMasked: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and ./normalize-space(text()) = 'unpublished', "
                + "isDisclosed: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and not((not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date())) and not(./normalize-space(text()) = 'unpublished'), "
                + "privacyCode: 'rep-text-priv', "
                + "publicationDate: ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()), "
                + "justificationCode: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationCode/normalize-space(text()), "
                + "justificationDescription: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationDescription/normalize-space(text())) }",
            "MAIN:",
            "for-each((/*/PathNode/RepeatableTextField)[1]).call(body01())"),
        translateTemplate("WITH BT-00-Repeatable-Text[at 1] DISPLAY ${BT-00-Repeatable-Text};"));
  }

  @Test
  void testContextDeclaration_WithFieldContextIndexReadingAField() {
    // No context is declared above the line, so the field is read from the root, which is the
    // same for each element, and the position is not bound first
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { withholdable(eval(./normalize-space(text())), "
                + "wasWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv', "
                + "isWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and (not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date()), "
                + "isMasked: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and ./normalize-space(text()) = 'unpublished', "
                + "isDisclosed: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and not((not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date())) and not(./normalize-space(text()) = 'unpublished'), "
                + "privacyCode: 'rep-text-priv', "
                + "publicationDate: ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()), "
                + "justificationCode: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationCode/normalize-space(text()), "
                + "justificationDescription: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationDescription/normalize-space(text())) }",
            "MAIN:",
            "for-each((/*/PathNode/RepeatableTextField)[/*/PathNode/NumberField/number()]).call(body01())"),
        translateTemplate("WITH BT-00-Repeatable-Text[at BT-00-Number] DISPLAY ${BT-00-Repeatable-Text};"));
  }

  @Test
  void testContextDeclaration_Nested_WithFieldContextIndexReadingAField() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: eval(PathNode/TextField/normalize-space(text()))",
            "for-each((for $__index in PathNode/NumberField/number() return (PathNode/RepeatableTextField)[$__index])).call(body0101()) }",
            "let body0101() -> { withholdable(eval(./normalize-space(text())), "
                + "wasWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv', "
                + "isWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and (not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date()), "
                + "isMasked: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and ./normalize-space(text()) = 'unpublished', "
                + "isDisclosed: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and not((not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date())) and not(./normalize-space(text()) = 'unpublished'), "
                + "privacyCode: 'rep-text-priv', "
                + "publicationDate: ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()), "
                + "justificationCode: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationCode/normalize-space(text()), "
                + "justificationDescription: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationDescription/normalize-space(text())) }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-Root DISPLAY ${BT-00-Text};",
            "  WITH BT-00-Repeatable-Text[at BT-00-Number] DISPLAY ${BT-00-Repeatable-Text};")));
  }

  @Test
  void testContextDeclaration_WithFieldContextPredicate() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField['a' = 'a']).call(body01())"),
        translateTemplate("WITH BT-00-Text['a' == 'a'] DISPLAY ${BT-00-Text};"));
  }

  @Test
  void testContextDeclaration_WithFieldContextPredicateAndIndexer() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { withholdable(eval(./normalize-space(text())), "
                + "wasWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv', "
                + "isWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and (not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date()), "
                + "isMasked: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and ./normalize-space(text()) = 'unpublished', "
                + "isDisclosed: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and not((not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date())) and not(./normalize-space(text()) = 'unpublished'), "
                + "privacyCode: 'rep-text-priv', "
                + "publicationDate: ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()), "
                + "justificationCode: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationCode/normalize-space(text()), "
                + "justificationDescription: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationDescription/normalize-space(text())) }",
            "MAIN:",
            "for-each((/*/PathNode/RepeatableTextField['a' = 'a'])[1]).call(body01())"),
        translateTemplate("WITH BT-00-Repeatable-Text['a' == 'a'][at 1] DISPLAY ${BT-00-Repeatable-Text};"));
  }

  @Test
  void testContextDeclaration_AbsoluteReferenceWithPredicate() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { eval(./normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/PathNode/TextField['a' = 'a']).call(body01())"),
        translateTemplate("WITH /BT-00-Text['a' == 'a'] DISPLAY ${BT-00-Text};"));
  }

  @Test
  void testContextDeclaration_AbsoluteReferenceWithIndexer() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { withholdable(eval(./normalize-space(text())), "
                + "wasWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv', "
                + "isWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and (not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date()), "
                + "isMasked: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and ./normalize-space(text()) = 'unpublished', "
                + "isDisclosed: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'rep-text-priv' and not((not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date())) and not(./normalize-space(text()) = 'unpublished'), "
                + "privacyCode: 'rep-text-priv', "
                + "publicationDate: ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()), "
                + "justificationCode: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationCode/normalize-space(text()), "
                + "justificationDescription: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationDescription/normalize-space(text())) }",
            "MAIN:",
            "for-each((/*/PathNode/RepeatableTextField)[1]).call(body01())"),
        translateTemplate("WITH /BT-00-Repeatable-Text[at 1] DISPLAY ${BT-00-Repeatable-Text};"));
  }

  // #endregion: fieldContext structural variations in template context declarations

  // #region Context declarations of nested template lines ---------------------

  @Test
  void testContextDeclaration_NestedInRepeatingNode_NodeContextIndex() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((NonRepeatableSubNode)[2]).call(body0101()) }",
            "let body0101() -> { text('b') }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  WITH ND-NonRepeatableSubNode[at 2] DISPLAY b;")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_NodeContextIndexReadingAField() {
    // The position reads the field in each element of the line above
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((for $__index in count(TextField/normalize-space(text())) return (RepeatableInRepeatableNode)[$__index])).call(body0101()) }",
            "let body0101() -> { text('b') }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  WITH ND-RepeatableInRepeatableNode[at count(BT-00-Text-In-Repeatable-Node)] DISPLAY b;")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_FieldContextIndex() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((TextField)[2]).call(body0101()) }",
            "let body0101() -> { withholdable(eval(./normalize-space(text())), "
                + "wasWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'test-priv', "
                + "isWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'test-priv' and (not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date()), "
                + "isMasked: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'test-priv' and ./normalize-space(text()) = 'unpublished', "
                + "isDisclosed: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'test-priv' and not((not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date())) and not(./normalize-space(text()) = 'unpublished'), "
                + "privacyCode: 'test-priv', "
                + "publicationDate: ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()), "
                + "justificationCode: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationCode/normalize-space(text()), "
                + "justificationDescription: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationDescription/normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  WITH BT-00-Text-In-Repeatable-Node[at 2] DISPLAY ${BT-00-Text-In-Repeatable-Node};")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_FieldContextIndexReadingAField() {
    // The position reads the field in each element of the line above, where it is a single value
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((for $__index in NumberField/number() return (TextField)[$__index])).call(body0101()) }",
            "let body0101() -> { text('b') }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  WITH BT-00-Text-In-Repeatable-Node[at BT-00-Number-In-Repeatable-Node] DISPLAY b;")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_TwoLevels_IndexReadingAField() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each(NonRepeatableSubNode).call(body0101()) }",
            "let body0101() -> { #1.1: text('b')",
            "for-each((for $__index in count(TextField/normalize-space(text())) return (RepeatableSubSubNode)[$__index])).call(body010101()) }",
            "let body010101() -> { text('c') }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  ? WITH ND-NonRepeatableSubNode DISPLAY b;",
            "    WITH ND-RepeatableSubSubNode[at count(BT-00-Text-In-NonRepeatableSubNode)] DISPLAY c;")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_TwoLevels_BothIndexed() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((RepeatableInRepeatableNode)[1]).call(body0101()) }",
            "let body0101() -> { #1.1: text('b')",
            "for-each((../TextField)[2]).call(body010101()) }",
            "let body010101() -> { text('c') }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  ? WITH ND-RepeatableInRepeatableNode[at 1] DISPLAY b;",
            "    WITH BT-00-Text-In-Repeatable-Node[at 2] DISPLAY c;")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_WithClauseIndex() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((NonRepeatableSubNode)[2]).call(body0101()) }",
            "let body0101() -> { text('b') }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  WITH ND-NonRepeatableSubNode[at 2] DISPLAY b;")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_ContextVariableIndex() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((RepeatableInRepeatableNode)[2]).call(body0101(context:c=.)) }",
            "let body0101(context:c) -> { withholdable(eval($c/../TextField/normalize-space(text())), "
                + "wasWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'test-priv', "
                + "isWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'test-priv' and (not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date()), "
                + "isMasked: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'test-priv' and $c/../TextField/normalize-space(text()) = 'unpublished', "
                + "isDisclosed: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'test-priv' and not((not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date())) and not($c/../TextField/normalize-space(text()) = 'unpublished'), "
                + "privacyCode: 'test-priv', "
                + "publicationDate: ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()), "
                + "justificationCode: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationCode/normalize-space(text()), "
                + "justificationDescription: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationDescription/normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  WITH context:$c = ND-RepeatableInRepeatableNode[at 2] DISPLAY ${$c::BT-00-Text-In-Repeatable-Node};")));
  }

  @Test
  void testContextOverride_InAFunctionArgumentOrAVariable_SuggestsAContextVariable() {
    for (final String template : List.of(
        lines("LET text:?f(text:$p) = $p;", "DISPLAY ${?f(ND-Root::BT-00-Text)};"),
        lines("LET text:$v = ND-Root::BT-00-Text;", "DISPLAY ${$v};"))) {
      final ParseCancellationException error = assertThrows(ParseCancellationException.class,
          () -> translateTemplate(template));
      assertTrue(error.getMessage().endsWith(" write 'BT-2[BT-1 is present]'."),
          error::getMessage);
    }
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_FieldOfTheParentLineInIndex() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((for $__index in count(../PathNode/RepeatableTextField/normalize-space(text())) return (RepeatableInRepeatableNode)[$__index])).call(body0101()) }",
            "let body0101() -> { text('b') }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  WITH ND-RepeatableInRepeatableNode[at count(BT-00-Repeatable-Text)] DISPLAY b;")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_ContextVariableOverrideInIndex() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01(context:r) -> { #1: text('a')",
            "for-each((RepeatableInRepeatableNode)[count($r/TextField/normalize-space(text()))]).call(body0101(context:r=$r)) }",
            "let body0101(context:r) -> { text('b') }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01(context:r=.))"),
        translateTemplate(lines(
            "? WITH context:$r = ND-RepeatableNode DISPLAY a;",
            "  WITH ND-RepeatableInRepeatableNode[at count($r::BT-00-Text-In-Repeatable-Node)] DISPLAY b;")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_IndexedLineRepeated() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((RepeatableInRepeatableNode)[2]).call(body0101())",
            "for-each((RepeatableInRepeatableNode)[2]).call(body0102()) }",
            "let body0101() -> { text('b') }",
            "let body0102() -> { text('c') }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  WITH ND-RepeatableInRepeatableNode[at 2] DISPLAY b;",
            "  WITH ND-RepeatableInRepeatableNode[at 2] DISPLAY c;")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_AttributeFieldInIndexedLine() {
    assertEquals(
        this.lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((TextField)[2]).call(body0101()) }",
            "let body0101() -> { eval(@attribute) }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        this.translateTemplate(this.lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  WITH BT-00-Text-In-Repeatable-Node[at 2] DISPLAY ${BT-00-Attribute-In-Repeatable-Node};")));
  }

  @Test
  void testContextDeclaration_NestedInFieldContext_NodeContextIndex() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((../RepeatableInRepeatableNode)[2]).call(body0101()) }",
            "let body0101() -> { text('b') }",
            "MAIN:",
            "for-each(/*/RepeatableNode/TextField).call(body01())"),
        translateTemplate(lines(
            "? WITH BT-00-Text-In-Repeatable-Node DISPLAY a;",
            "  WITH ND-RepeatableInRepeatableNode[at 2] DISPLAY b;")));
  }

  @Test
  void testContextDeclaration_NestedInFieldContext_NodeContextIndexReadingAField() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((for $__index in ../NumberField/number() return (../RepeatableInRepeatableNode)[$__index])).call(body0101()) }",
            "let body0101() -> { text('b') }",
            "MAIN:",
            "for-each(/*/RepeatableNode/TextField).call(body01())"),
        translateTemplate(lines(
            "? WITH BT-00-Text-In-Repeatable-Node DISPLAY a;",
            "  WITH ND-RepeatableInRepeatableNode[at BT-00-Number-In-Repeatable-Node] DISPLAY b;")));
  }

  @Test
  void testContextDeclaration_NestedInFieldContext_WithClauseIndex() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((../RepeatableInRepeatableNode)[2]).call(body0101()) }",
            "let body0101() -> { text('b') }",
            "MAIN:",
            "for-each(/*/RepeatableNode/TextField).call(body01())"),
        translateTemplate(lines(
            "? WITH BT-00-Text-In-Repeatable-Node DISPLAY a;",
            "  WITH ND-RepeatableInRepeatableNode[at 2] DISPLAY b;")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_LineAfterAnIndexedLineAndItsChild() {
    // The last line stands in the element of the first, as the indexed line does
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((RepeatableInRepeatableNode)[2]).call(body0101())",
            "for-each((TextField)[1]).call(body0102()) }",
            "let body0101() -> { #1.1: text('b')",
            "for-each(../TextField).call(body010101()) }",
            "let body010101() -> { text('c') }",
            "let body0102() -> { text('d') }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  ? WITH ND-RepeatableInRepeatableNode[at 2] DISPLAY b;",
            "    WITH BT-00-Text-In-Repeatable-Node DISPLAY c;",
            "  WITH BT-00-Text-In-Repeatable-Node[at 1] DISPLAY d;")));
  }


  @Test
  void testContextDeclaration_NestedInTemplateDeclaration_NodeContextIndex() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let t() -> { text('x')",
            "for-each(/*/RepeatableNode).call(t01()) }",
            "let t01() -> { #1: text('a')",
            "for-each((RepeatableInRepeatableNode)[2]).call(t0101()) }",
            "let t0101() -> { text('b') }",
            "let body01() -> { text('c') }",
            "MAIN:",
            "for-each(/*).call(body01())"),
        translateTemplate(lines(
            "--- TEMPLATE t ---", "DISPLAY x;",
            "  ? WITH ND-RepeatableNode DISPLAY a;",
            "    WITH ND-RepeatableInRepeatableNode[at 2] DISPLAY b;",
            "--- MAIN ---", "WITH ND-Root DISPLAY c;")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_ContextVariableInNestedLine() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((RepeatableInRepeatableNode)[2]).call(body0101(context:c=.)) }",
            "let body0101(context:c) -> { #1.1: text('b')",
            "for-each(.).call(body010101(context:c=$c)) }",
            "let body010101(context:c) -> { #1.1.1: text('c')",
            "for-each(.).call(body01010101(context:c=$c)) }",
            "let body01010101(context:c) -> { withholdable(eval($c/../TextField/normalize-space(text())), "
                + "wasWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'test-priv', "
                + "isWithheld: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'test-priv' and (not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date()), "
                + "isMasked: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'test-priv' and $c/../TextField/normalize-space(text()) = 'unpublished', "
                + "isDisclosed: ../../NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/normalize-space(text()) = 'test-priv' and not((not(exists(../../NoticeInformationNondisclosure/InformationDisclosureDate)) or ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()) > current-date())) and not($c/../TextField/normalize-space(text()) = 'unpublished'), "
                + "privacyCode: 'test-priv', "
                + "publicationDate: ../../NoticeInformationNondisclosure/InformationDisclosureDate/xs:date(text()), "
                + "justificationCode: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationCode/normalize-space(text()), "
                + "justificationDescription: ../../NoticeInformationNondisclosure/NondisclosureJustification/NondisclosureJustificationDescription/normalize-space(text())) }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  ? WITH context:$c = ND-RepeatableInRepeatableNode[at 2] DISPLAY b;",
            "    ? WITH ND-RepeatableInRepeatableNode DISPLAY c;",
            "      WITH ND-RepeatableInRepeatableNode DISPLAY ${$c::BT-00-Text-In-Repeatable-Node};")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_Plain() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each(NonRepeatableSubNode).call(body0101()) }",
            "let body0101() -> { text('b') }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  WITH ND-NonRepeatableSubNode DISPLAY b;")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_Predicate() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each(NonRepeatableSubNode[TextField/normalize-space(text()) = 'x']).call(body0101()) }",
            "let body0101() -> { text('b') }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  WITH ND-NonRepeatableSubNode[BT-00-Text-In-NonRepeatableSubNode == 'x'] DISPLAY b;")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_AbsoluteReference() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each(/*/SubNode).call(body0101()) }",
            "let body0101() -> { text('b') }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  WITH /ND-SubNode DISPLAY b;")));
  }

  @Test
  void testContextDeclaration_NestedInRepeatingNode_AbsoluteReferenceWithIndex() {
    assertEquals(
        lines(
            "TEMPLATES:",
            "let body01() -> { #1: text('a')",
            "for-each((/*/RepeatableNode)[2]).call(body0101()) }",
            "let body0101() -> { text('b') }",
            "MAIN:",
            "for-each(/*/RepeatableNode).call(body01())"),
        translateTemplate(lines(
            "? WITH ND-RepeatableNode DISPLAY a;",
            "  WITH /ND-RepeatableNode[at 2] DISPLAY b;")));
  }

  @Test
  void testContextDeclaration_AttributeFieldInIndexedLine() {
    assertEquals(
        this.lines(
            "TEMPLATES:",
            "let body01() -> { eval(@attribute) }",
            "MAIN:",
            "for-each((/*/RepeatableNode/TextField)[2]).call(body01())"),
        this.translateTemplate("WITH BT-00-Text-In-Repeatable-Node[at 2] DISPLAY ${BT-00-Attribute-In-Repeatable-Node};"));
  }

  // #endregion Context declarations of nested template lines ------------------
}