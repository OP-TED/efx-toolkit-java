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
package eu.europa.ted.efx.sdk2;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import eu.europa.ted.efx.EfxTranslator;
import eu.europa.ted.efx.EfxTranslatorOptions;
import eu.europa.ted.efx.interfaces.TranslatorContext;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.mock.DependencyFactoryWithMarkupGenerator;
import eu.europa.ted.efx.mock.MarkupGeneratorMock;
import eu.europa.ted.efx.model.DecimalFormat;
import eu.europa.ted.efx.model.expressions.Expression;
import eu.europa.ted.efx.model.templates.Markup;
import eu.europa.ted.efx.model.types.FieldTypes;

/**
 * The field type that a view template gives the markup generator with each value it displays: the
 * type of the field for the value of a field, and for any other value the field type named like its
 * EFX type.
 */
class EfxFieldTypeV2Test {

  private static final TranslatorOptions OPTIONS =
      new EfxTranslatorOptions("udf", DecimalFormat.EFX_DEFAULT);

  /** Records, in order, the field type of each value given to the markup generator to display. */
  private static final class RecordingMarkupGenerator extends MarkupGeneratorMock {
    final List<FieldTypes> fieldTypes = new ArrayList<>();

    @Override
    public Markup renderVariableExpression(final Expression valueReference,
        final FieldTypes fieldType, final TranslatorContext translatorContext) {
      this.fieldTypes.add(fieldType);
      return super.renderVariableExpression(valueReference, fieldType, translatorContext);
    }
  }

  /** The field types of the values a view template displays, in the order it displays them. */
  private static List<FieldTypes> displayed(final String template) throws Exception {
    final RecordingMarkupGenerator markupGenerator = new RecordingMarkupGenerator();
    EfxTranslator.translateTemplate(new DependencyFactoryWithMarkupGenerator(markupGenerator),
        "eforms-sdk-2.0", template + "\n", OPTIONS);
    return markupGenerator.fieldTypes;
  }

  /** The field type of the only value that an expression block displays. */
  private static FieldTypes block(final String expressionBlock) throws Exception {
    final List<FieldTypes> fieldTypes =
        displayed("WITH ND-Root DISPLAY ${" + expressionBlock + "};");
    assertEquals(1, fieldTypes.size(), "values displayed");
    return fieldTypes.get(0);
  }

  // #region The value of a field ----------------------------------------------

  @ParameterizedTest
  @CsvSource({"BT-00-Identifier, ID", "BT-00-Id-Ref, ID_REF", "BT-00-Text, TEXT",
      "BT-00-Text-Multilingual, TEXT_MULTILINGUAL", "BT-00-Indicator, INDICATOR",
      "BT-00-Amount, AMOUNT", "BT-00-Number, NUMBER", "BT-00-Measure, MEASURE",
      "BT-00-Duration, DURATION", "BT-00-Code, CODE", "BT-00-Internal-Code, INTERNAL_CODE",
      "BT-00-Integer, INTEGER", "BT-00-StartDate, DATE", "BT-00-Zoned-Date, ZONED_DATE",
      "BT-00-StartTime, TIME", "BT-00-Zoned-Time, ZONED_TIME", "BT-00-Url, URL",
      "BT-00-Phone, PHONE", "BT-00-Email, EMAIL"})
  void testField(final String fieldId, final FieldTypes fieldType) throws Exception {
    assertEquals(fieldType, displayed("WITH ND-Root DISPLAY ${" + fieldId + "};").get(0));
  }

  @ParameterizedTest
  @CsvSource({"BT-00-Identifier, ID", "BT-00-Id-Ref, ID_REF", "BT-00-Text, TEXT",
      "BT-00-Text-Multilingual, TEXT_MULTILINGUAL", "BT-00-Indicator, INDICATOR",
      "BT-00-Amount, AMOUNT", "BT-00-Number, NUMBER", "BT-00-Measure, MEASURE",
      "BT-00-Duration, DURATION", "BT-00-Code, CODE", "BT-00-Internal-Code, INTERNAL_CODE",
      "BT-00-Integer, INTEGER", "BT-00-StartDate, DATE", "BT-00-Zoned-Date, ZONED_DATE",
      "BT-00-StartTime, TIME", "BT-00-Zoned-Time, ZONED_TIME", "BT-00-Url, URL",
      "BT-00-Phone, PHONE", "BT-00-Email, EMAIL"})
  void testField_NoFormatting(final String fieldId, final FieldTypes fieldType) throws Exception {
    assertEquals(fieldType, block(fieldId + "|no-formatting"));
  }

  @Test
  void testField_Formatted() throws Exception {
    assertEquals(FieldTypes.NUMBER, block("BT-00-Number|2"));
    assertEquals(FieldTypes.INTEGER, block("BT-00-Integer|0"));
    assertEquals(FieldTypes.DATE, block("BT-00-StartDate|long"));
    assertEquals(FieldTypes.TIME, block("BT-00-StartTime|short"));
    assertEquals(FieldTypes.AMOUNT, block("BT-00-Amount|2 no-unit"));
  }

  /** The number of a field with a unit has the type of the field; the unit separator is text. */
  @Test
  void testFieldWithAUnit() throws Exception {
    assertEquals(List.of(FieldTypes.AMOUNT, FieldTypes.TEXT),
        displayed("WITH ND-Root DISPLAY ${BT-00-Amount};"));
    assertEquals(List.of(FieldTypes.MEASURE, FieldTypes.TEXT),
        displayed("WITH ND-Root DISPLAY ${BT-00-Measure};"));
  }

  @Test
  void testContextField() throws Exception {
    assertEquals(List.of(FieldTypes.URL), displayed("WITH BT-00-Url DISPLAY $value;"));
    assertEquals(List.of(FieldTypes.TEXT_MULTILINGUAL),
        displayed("WITH BT-00-Text-Multilingual DISPLAY $value;"));
  }

  @Test
  void testRepeatableField() throws Exception {
    assertEquals(FieldTypes.TEXT, block("BT-00-Repeatable-Text"));
    assertEquals(FieldTypes.DATE, block("BT-00-Repeatable-Date"));
    assertEquals(FieldTypes.DURATION, block("BT-00-Repeatable-Duration|no-unit"));
  }

  // #endregion The value of a field -------------------------------------------

  // #region A computed value --------------------------------------------------

  @Test
  void testComputedValue_TheFieldTypeNamedLikeItsEfxType() throws Exception {
    assertEquals(FieldTypes.TEXT, block("'a'"));
    assertEquals(FieldTypes.TEXT_MULTILINGUAL, block("(BT-00-Text-Multilingual)"));
    assertEquals(FieldTypes.NUMBER, block("1 + 1"));
    assertEquals(FieldTypes.INDICATOR, block("BT-00-Indicator and BT-00-Indicator"));
    assertEquals(FieldTypes.DATE, block("(BT-00-StartDate)"));
    assertEquals(FieldTypes.TIME, block("(BT-00-StartTime)"));
    assertEquals(FieldTypes.DURATION, block("(BT-00-Duration)|no-unit"));
    assertEquals(FieldTypes.DURATION, block("(BT-00-Duration)|no-formatting"));
  }

  @Test
  void testComputedSequence_TheFieldTypeNamedLikeItsEfxType() throws Exception {
    assertEquals(FieldTypes.TEXT, block("(BT-00-Repeatable-Text)"));
    assertEquals(FieldTypes.NUMBER, block("(BT-00-Repeatable-Number)"));
    assertEquals(FieldTypes.INDICATOR, block("(BT-00-Repeatable-Indicator)"));
    assertEquals(FieldTypes.DATE, block("(BT-00-Repeatable-Date)"));
    assertEquals(FieldTypes.TIME, block("(BT-00-Repeatable-Time)"));
    assertEquals(FieldTypes.DURATION, block("(BT-00-Repeatable-Duration)|no-unit"));
  }

  /** A computed duration has a unit: its number is a duration, its unit separator text. */
  @Test
  void testComputedDurationWithAUnit() throws Exception {
    assertEquals(List.of(FieldTypes.DURATION, FieldTypes.TEXT),
        displayed("WITH ND-Root DISPLAY ${(BT-00-Duration)};"));
  }

  /** A field inside a computed expression gives its value, whose field type is its EFX type's. */
  @Test
  void testGroupingKeepsFieldTypeAndCalculationUsesResultType() throws Exception {
    assertEquals(FieldTypes.URL, block("(BT-00-Url)"));
    assertEquals(FieldTypes.TEXT, block("if BT-00-Indicator then BT-00-Url else BT-00-Url"));
  }

  @Test
  void testVariable_TheFieldTypeNamedLikeItsEfxType() throws Exception {
    assertEquals(List.of(FieldTypes.TEXT),
        displayed("WITH ND-Root, text:$v = BT-00-Url DISPLAY ${$v};"));
  }

  // #endregion A computed value -----------------------------------------------
}
