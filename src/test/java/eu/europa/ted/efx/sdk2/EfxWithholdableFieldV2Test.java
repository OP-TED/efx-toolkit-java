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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.misc.ParseCancellationException;
import org.junit.jupiter.api.Test;

import eu.europa.ted.efx.EfxTranslator;
import eu.europa.ted.efx.EfxTranslatorOptions;
import eu.europa.ted.efx.component.EfxTranslatorFactory;
import eu.europa.ted.efx.exceptions.InvalidUsageException;
import eu.europa.ted.efx.exceptions.SdkInconsistencyException;
import eu.europa.ted.efx.interfaces.EfxTemplateTranslator;
import eu.europa.ted.efx.interfaces.MarkupGenerator;
import eu.europa.ted.efx.interfaces.ScriptGenerator;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.TranslatorContext;
import eu.europa.ted.efx.interfaces.TranslatorDependencyFactory;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.interfaces.ValidatorGenerator;
import eu.europa.ted.efx.mock.DependencyFactoryMock;
import eu.europa.ted.efx.mock.DependencyFactoryWithMarkupGenerator;
import eu.europa.ted.efx.mock.MarkupGeneratorMock;
import eu.europa.ted.efx.model.DecimalFormat;
import eu.europa.ted.efx.model.expressions.Expression;
import eu.europa.ted.efx.model.expressions.TypedExpression;
import eu.europa.ted.efx.model.templates.FieldPrivacy;
import eu.europa.ted.efx.model.templates.Markup;
import eu.europa.ted.efx.model.types.EfxDataType;
import eu.europa.ted.efx.model.types.FieldTypes;
import eu.europa.ted.efx.sdk2.EfxParser.InstanceFieldPropertyExpressionContext;
import eu.europa.ted.efx.sdk2.EfxParser.LinkedFieldReferenceContext;
import eu.europa.ted.efx.sdk2.EfxParser.StaticFieldPropertyExpressionContext;
import eu.europa.ted.efx.translation.Subexpression;
import eu.europa.ted.efx.translation.EfxExpressionVisitor;

/**
 * A view template displays a field that can be withheld from publication with the privacy of the
 * field: what each of its privacy properties gives where the field is displayed. Any other value is
 * displayed without it.
 */
class EfxWithholdableFieldV2Test {

  private static final TranslatorOptions OPTIONS =
      new EfxTranslatorOptions("udf", DecimalFormat.EFX_DEFAULT);

  private static final String SDK_2 = "eforms-sdk-2.0";

  /** A field that can be withheld, in ND-Root. */
  private static final String MULTILINGUAL = "BT-00-Text-Multilingual";

  /** A field that can be withheld, in a repeatable node. */
  private static final String TEXT_IN_REPEATABLE_NODE = "BT-00-Text-In-Repeatable-Node";

  /** A field that can be withheld, of type number, in a repeatable node. */
  private static final String NUMBER_IN_REPEATABLE_NODE = "BT-00-Number-In-Repeatable-Node";

  /** A field that can be withheld, of type code, in a repeatable node. */
  private static final String CODE_IN_REPEATABLE_NODE = "BT-00-Code-In-Repeatable-Node";

  /** A field that can be withheld, of type indicator, in a repeatable node. */
  private static final String INDICATOR_IN_REPEATABLE_NODE = "BT-00-Indicator-In-Repeatable-Node";

  /** A field of a repeatable node, withheld only where BT-00-Text-In-Repeatable-Node is 'x'. */
  private static final String CONDITIONAL = "BT-00-Conditional-In-Repeatable-Node";

  /** A code field of a repeatable node, withheld only where BT-00-Text-In-Repeatable-Node is 'x'. */
  private static final String CONDITIONAL_CODE = "BT-00-Conditional-Code-In-Repeatable-Node";

  /** The withholding condition of these two fields, translated for an occurrence of the field. */
  private static final String CONDITION = "../TextField/normalize-space(text()) = 'x'";

  /** A field that can be withheld, of type amount, with a unit, in a repeatable node. */
  private static final String AMOUNT_IN_REPEATABLE_NODE = "BT-00-Amount-In-Repeatable-Node";

  /**
   * Records, in order, the scripts of the values given to renderVariableExpression and the
   * arguments of each call of renderWithholdableField.
   */
  private static final class RecordingMarkupGenerator extends MarkupGeneratorMock {
    final List<String> values = new ArrayList<>();
    final List<Markup> withholdableValues = new ArrayList<>();
    final List<FieldPrivacy> privacies = new ArrayList<>();

    @Override
    public Markup renderVariableExpression(final Expression valueReference,
        final FieldTypes fieldType, final TranslatorContext translatorContext) {
      this.values.add(valueReference.getScript());
      return super.renderVariableExpression(valueReference, fieldType, translatorContext);
    }

    @Override
    public Markup renderWithholdableField(final Markup value, final FieldPrivacy privacy,
        final TranslatorContext translatorContext) {
      this.withholdableValues.add(value);
      this.privacies.add(privacy);
      return super.renderWithholdableField(value, privacy, translatorContext);
    }
  }

  private static RecordingMarkupGenerator translate(final String sdkVersion,
      final String template) throws Exception {
    final RecordingMarkupGenerator markup = new RecordingMarkupGenerator();
    EfxTranslator.translateTemplate(new DependencyFactoryWithMarkupGenerator(markup), sdkVersion,
        template + "\n", OPTIONS);
    return markup;
  }

  /** The privacy given with the only field that a template line displays. */
  private static FieldPrivacy privacyDisplayed(final String context, final String expressionBlock)
      throws Exception {
    final RecordingMarkupGenerator markup =
        translate(SDK_2, "WITH " + context + " DISPLAY " + expressionBlock + ";");
    assertEquals(1, markup.privacies.size(), "calls of renderWithholdableField");
    return markup.privacies.get(0);
  }

  /**
   * What a privacy property of a field gives in a context, as the expression translator
   * translates it: the value of the property itself, before any expression block takes it.
   */
  private static TypedExpression propertyOf(final String context, final String fieldId,
      final String property) {
    final List<TypedExpression> values = new ArrayList<>();
    new EfxExpressionTranslatorV2(
        DependencyFactoryMock.INSTANCE.createSymbolResolver(SDK_2, ""),
        DependencyFactoryMock.INSTANCE.createScriptGenerator(SDK_2, "", OPTIONS),
        DependencyFactoryMock.INSTANCE.createErrorListener(),
        translation -> new EfxExpressionVisitor(translation) {

          @Override
          public Subexpression<?> visitStaticFieldPropertyExpression(
              final StaticFieldPropertyExpressionContext ctx) {
            final Subexpression<?> subexpression = super.visitStaticFieldPropertyExpression(ctx);
            values.add(subexpression.value());
            return subexpression;
          }

          @Override
          public Subexpression<?> visitInstanceFieldPropertyExpression(
              final InstanceFieldPropertyExpressionContext ctx) {
            final Subexpression<?> subexpression = super.visitInstanceFieldPropertyExpression(ctx);
            values.add(subexpression.value());
            return subexpression;
          }

          @Override
          public Subexpression<?> visitLinkedFieldReference(
              final LinkedFieldReferenceContext ctx) {
            final Subexpression<?> subexpression = super.visitLinkedFieldReference(ctx);
            values.add(subexpression.value());
            return subexpression;
          }
        }).translateExpression("WITH " + context + " COMPUTE " + fieldId + ":" + property);
    assertEquals(1, values.size(), "values of " + property);
    return values.get(0);
  }

  /**
   * Each part of the privacy given with a field is what the privacy property of the field gives
   * where the field is displayed: the same class, data type and script.
   */
  private static void assertPrivacyOfTheProperties(final String context, final String fieldId,
      final FieldPrivacy privacy) {
    final Map<String, TypedExpression> parts = Map.of(
        "wasWithheld", privacy.wasWithheld(),
        "isWithheld", privacy.isWithheld(),
        "isMasked", privacy.isMasked(),
        "isDisclosed", privacy.isDisclosed(),
        "privacyCode", privacy.privacyCode(),
        "publicationDate", privacy.publicationDate(),
        "justificationCode", privacy.justificationCode(),
        "justificationDescription", privacy.justificationDescription());
    for (Map.Entry<String, TypedExpression> part : parts.entrySet()) {
      final TypedExpression property = propertyOf(context, fieldId, part.getKey());
      assertEquals(property.getClass(), part.getValue().getClass(), part.getKey());
      assertEquals(property.getDataType(), part.getValue().getDataType(), part.getKey());
      assertEquals(property.getScript(), part.getValue().getScript(), part.getKey());
    }
  }

  // #region A field that can be withheld --------------------------------------

  @Test
  void testField() throws Exception {
    assertPrivacyOfTheProperties("ND-Root", MULTILINGUAL,
        privacyDisplayed("ND-Root", "${" + MULTILINGUAL + "}"));
  }

  @Test
  void testFieldInARepeatableNode() throws Exception {
    final FieldPrivacy privacy =
        privacyDisplayed("ND-RepeatableNode", "${" + TEXT_IN_REPEATABLE_NODE + "}");
    assertPrivacyOfTheProperties("ND-RepeatableNode", TEXT_IN_REPEATABLE_NODE, privacy);
    assertEquals(EfxDataType.DateScalar.class, privacy.publicationDate().getDataType());
  }

  /**
   * Displayed from above its repeatable node, the field still has the disclosure fields of the
   * notice, which the notice gives once: the publication date is a single date, as
   * {@code :publicationDate} is there.
   */
  @Test
  void testFieldInARepeatableNode_DisplayedFromAbove() throws Exception {
    final FieldPrivacy privacy =
        privacyDisplayed("ND-Root", "${" + TEXT_IN_REPEATABLE_NODE + "}");
    assertPrivacyOfTheProperties("ND-Root", TEXT_IN_REPEATABLE_NODE, privacy);
    assertEquals(EfxDataType.DateScalar.class, privacy.publicationDate().getDataType());
  }

  @Test
  void testContextField() throws Exception {
    assertPrivacyOfTheProperties(TEXT_IN_REPEATABLE_NODE, TEXT_IN_REPEATABLE_NODE,
        privacyDisplayed(TEXT_IN_REPEATABLE_NODE, "$value"));
  }

  /** The value is what the template displays for the field: the value with its format. */
  @Test
  void testValue() throws Exception {
    final RecordingMarkupGenerator markup = translate(SDK_2,
        "WITH ND-RepeatableNode DISPLAY ${" + NUMBER_IN_REPEATABLE_NODE + "|2};");
    assertEquals(1, markup.withholdableValues.size());
    assertEquals(1, markup.values.size());
    assertEquals("eval(" + markup.values.get(0) + ")",
        markup.withholdableValues.get(0).script);
    assertTrue(markup.values.get(0).contains("'# ##0,00'"), markup.values.get(0));
  }

  @Test
  void testValue_NoFormatting() throws Exception {
    final RecordingMarkupGenerator markup = translate(SDK_2,
        "WITH ND-RepeatableNode DISPLAY ${" + NUMBER_IN_REPEATABLE_NODE + "|no-formatting};");
    assertEquals(List.of("NumberField/text()"), markup.values);
    assertEquals("eval(NumberField/text())", markup.withholdableValues.get(0).script);
    assertPrivacyOfTheProperties("ND-RepeatableNode", NUMBER_IN_REPEATABLE_NODE,
        markup.privacies.get(0));
  }

  /** The value of a field with a unit is the number followed by its unit. */
  @Test
  void testFieldWithAUnit() throws Exception {
    final RecordingMarkupGenerator markup = translate(SDK_2,
        "WITH ND-RepeatableNode DISPLAY ${" + AMOUNT_IN_REPEATABLE_NODE + "};");
    assertEquals(1, markup.withholdableValues.size());
    assertEquals(2, markup.values.size(), "the number and the unit separator");
    final String value = markup.withholdableValues.get(0).script;
    assertTrue(value.startsWith("eval(" + markup.values.get(0) + ")eval("
        + markup.values.get(1) + ")label("), value);
    assertPrivacyOfTheProperties("ND-RepeatableNode", AMOUNT_IN_REPEATABLE_NODE,
        markup.privacies.get(0));
  }

  /** A field followed by a link block is displayed as a link, with its privacy inside. */
  @Test
  void testFieldWithALink() throws Exception {
    final RecordingMarkupGenerator markup = translate(SDK_2,
        "WITH ND-Root DISPLAY ${" + MULTILINGUAL + "}@{'http://example.com'};");
    assertEquals(1, markup.privacies.size());
    final String line =
        translateTemplate("WITH ND-Root DISPLAY ${" + MULTILINGUAL + "}@{'http://example.com'};");
    assertTrue(line.contains("hyperlink(withholdable(eval("), line);
  }

  /**
   * The text of a multilingual field in the preferred language is still the value of the field: it
   * is displayed with the privacy of the field.
   */
  @Test
  void testPreferredLanguageText() throws Exception {
    final RecordingMarkupGenerator markup = translate(SDK_2,
        "WITH ND-Root DISPLAY ${" + MULTILINGUAL + ":preferredLanguageText};");
    assertEquals(1, markup.privacies.size());
    assertEquals(1, markup.values.size());
    assertTrue(markup.values.get(0).startsWith("efx:preferred-language-text("),
        markup.values.get(0));
    assertEquals("eval(" + markup.values.get(0) + ")", markup.withholdableValues.get(0).script);
    assertPrivacyOfTheProperties("ND-Root", MULTILINGUAL, markup.privacies.get(0));
  }

  @Test
  void testPreferredLanguageText_Function() throws Exception {
    assertPrivacyOfTheProperties("ND-Root", MULTILINGUAL,
        privacyDisplayed("ND-Root", "${preferred-language-text(" + MULTILINGUAL + ")}"));
  }

  @Test
  void testPreferredLanguageText_NoFormatting() throws Exception {
    assertPrivacyOfTheProperties("ND-Root", MULTILINGUAL, privacyDisplayed("ND-Root",
        "${" + MULTILINGUAL + ":preferredLanguageText|no-formatting}"));
  }

  // #endregion A field that can be withheld -----------------------------------

  // #region The privacy properties of some occurrences of a field -------------

  /**
   * The four yes/no privacy properties of a field written with predicates or indexes are those of
   * the occurrences selected: the same as the privacy that a template displays these occurrences
   * with.
   */
  private static void assertPropertiesOfTheOccurrences(final String context, final String field)
      throws Exception {
    final FieldPrivacy displayed = privacyDisplayed(context, "${" + field + "}");
    final Map<String, TypedExpression> parts = Map.of(
        "wasWithheld", displayed.wasWithheld(),
        "isWithheld", displayed.isWithheld(),
        "isMasked", displayed.isMasked(),
        "isDisclosed", displayed.isDisclosed());
    for (Map.Entry<String, TypedExpression> part : parts.entrySet()) {
      final TypedExpression property = propertyOf(context, field, part.getKey());
      assertEquals(property.getClass(), part.getValue().getClass(), part.getKey());
      assertEquals(property.getScript(), part.getValue().getScript(), part.getKey());
    }
  }

  @Test
  void testPropertiesOfTheOccurrences_SelectedByAPredicate() throws Exception {
    final String field =
        NUMBER_IN_REPEATABLE_NODE + "[" + INDICATOR_IN_REPEATABLE_NODE + " == TRUE]";
    assertPropertiesOfTheOccurrences("ND-Root", field);
    assertTrue(propertyOf("ND-Root", field, "isMasked").getScript()
        .contains("RepeatableNode/NumberField[../IndicatorField/"));
  }

  @Test
  void testPropertiesOfTheOccurrences_SelectedByAnIndex() throws Exception {
    assertPropertiesOfTheOccurrences("ND-Root", NUMBER_IN_REPEATABLE_NODE + "[at 1]");
  }

  /**
   * For a field with a withholding condition, the occurrences selected by the predicate that
   * satisfy the condition.
   */
  @Test
  void testPropertiesOfTheOccurrences_OfAFieldWithAWithholdingCondition() throws Exception {
    final String field = CONDITIONAL + "[" + NUMBER_IN_REPEATABLE_NODE + " > 1]";
    assertPropertiesOfTheOccurrences("ND-Root", field);
    assertEquals(listedFrom("") + " and exists(RepeatableNode/ConditionalField"
        + "[../NumberField/number() > 1][" + CONDITION + "])",
        propertyOf("ND-Root", field, "wasWithheld").getScript());
  }

  /** Without predicates or indexes, the properties concern the field read from the context. */
  @Test
  void testPropertiesOfTheOccurrences_WithoutPredicate_AreThoseOfTheField() throws Exception {
    assertPropertiesOfTheOccurrences("ND-RepeatableNode", NUMBER_IN_REPEATABLE_NODE);
  }

  @Test
  void testPropertiesOfTheOccurrences_OfAFieldThatCannotBeWithheld_AreRejected() {
    final InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> propertyOf("ND-Root", "BT-00-Text[BT-00-Text == 'x']", "isMasked"));
    assertEquals(InvalidUsageException.ErrorCode.FIELD_NOT_WITHHOLDABLE, exception.getErrorCode());
  }

  /**
   * Whether a field can be withheld, and its privacy code, concern the field, not some of its
   * occurrences; a field linked to the privacy settings of another cannot be withheld.
   */
  @Test
  void testPropertiesOfTheField_TakeNoPredicate() {
    final String field =
        NUMBER_IN_REPEATABLE_NODE + "[" + INDICATOR_IN_REPEATABLE_NODE + " == TRUE]";
    assertThrows(ParseCancellationException.class,
        () -> propertyOf("ND-Root", field, "isWithholdable"));
    assertThrows(ParseCancellationException.class,
        () -> propertyOf("ND-Root", field, "privacyCode"));
    assertEquals(InvalidUsageException.ErrorCode.FIELD_NOT_WITHHOLDABLE,
        assertThrows(InvalidUsageException.class,
            () -> propertyOf("ND-Root", NUMBER_IN_REPEATABLE_NODE + ":publicationDate", "isMasked")).getErrorCode());
  }

  // #endregion The privacy properties of some occurrences of a field ----------

  // #region Any other value ---------------------------------------------------

  @Test
  void testFieldThatCannotBeWithheld() throws Exception {
    assertEquals(0, translate(SDK_2, "WITH ND-Root DISPLAY ${BT-00-Text};").privacies.size());
    assertEquals(0,
        translate(SDK_2, "WITH BT-00-Text DISPLAY $value;").privacies.size());
  }

  @Test
  void testParenthesizedFieldKeepsItsPrivacy() throws Exception {
    assertEquals(1,
        translate(SDK_2, "WITH ND-Root DISPLAY ${(" + MULTILINGUAL + ")};").privacies.size());
  }

  /** The language of a field is not its value: it is displayed without the privacy. */
  @Test
  void testPreferredLanguage() throws Exception {
    assertEquals(0, translate(SDK_2,
        "WITH ND-Root DISPLAY ${" + MULTILINGUAL + ":preferredLanguage};").privacies.size());
  }

  /** A multilingual field that cannot be withheld is displayed without the privacy. */
  @Test
  void testPreferredLanguageText_FieldThatCannotBeWithheld() throws Exception {
    assertEquals(0, translate(SDK_2,
        "WITH ND-Root DISPLAY ${BT-11-TextMultilingual:preferredLanguageText};").privacies.size());
  }

  @Test
  void testEfx1() throws Exception {
    assertEquals(0,
        translate("eforms-sdk-1.0", "{ND-Root} ${" + MULTILINGUAL + "}").privacies.size());
  }

  // #endregion Any other value ------------------------------------------------

  // #region A field read directly -----------------------------------------

  /**
   * A field selected by a predicate is still the value of the field. Its privacy concerns the
   * occurrences the predicate selects: the value compared with the privacy mask is theirs.
   */
  @Test
  void testFieldWithAPredicate() throws Exception {
    final FieldPrivacy privacy = privacyDisplayed("ND-Root",
        "${" + TEXT_IN_REPEATABLE_NODE + "[" + NUMBER_IN_REPEATABLE_NODE + " > 1]}");
    final String masked = "RepeatableNode/TextField[../NumberField/number() > 1]"
        + "/normalize-space(text()) = 'unpublished'";
    assertEquals(listedFrom("") + " and " + masked, privacy.isMasked().getScript());
    assertTrue(privacy.isDisclosed().getScript().endsWith(" and not(" + masked + ")"),
        privacy.isDisclosed().getScript());
    assertEquals(listedFrom(""), privacy.wasWithheld().getScript());
  }

  @Test
  void testFieldWithAPredicate_FormatOptions() throws Exception {
    final RecordingMarkupGenerator markup = translate(SDK_2, "WITH ND-Root DISPLAY ${"
        + NUMBER_IN_REPEATABLE_NODE + "[" + NUMBER_IN_REPEATABLE_NODE + " > 1]|2};");
    assertEquals(1, markup.privacies.size());
    assertEquals("eval(" + markup.values.get(0) + ")", markup.withholdableValues.get(0).script);
    assertTrue(markup.values.get(0).contains("RepeatableNode/NumberField[./number() > 1]"),
        markup.values.get(0));
  }

  /** A field read from the occurrence that a context variable holds is the value of the field. */
  @Test
  void testFieldFromAContextVariable() throws Exception {
    final RecordingMarkupGenerator markup = translate(SDK_2,
        "WITH context:$c = ND-RepeatableNode DISPLAY ${$c::" + CONDITIONAL + "};");
    assertEquals(1, markup.privacies.size());
    final String value = markup.values.get(0);
    final String path = value.substring(0, value.indexOf("/normalize-space("));
    assertTrue(path.startsWith("$c"), value);
    assertTrue(markup.privacies.get(0).wasWithheld().getScript()
        .endsWith(" and exists(" + path + "[" + CONDITION + "])"),
        markup.privacies.get(0).wasWithheld().getScript());
  }

  /** The raw value of a field is its value as it is written: it is displayed with its privacy. */
  @Test
  void testRawValue() throws Exception {
    final RecordingMarkupGenerator markup = translate(SDK_2, "WITH ND-RepeatableNode DISPLAY ${"
        + TEXT_IN_REPEATABLE_NODE + ":rawValue};");
    assertEquals(1, markup.privacies.size());
    assertPrivacyOfTheProperties("ND-RepeatableNode", TEXT_IN_REPEATABLE_NODE,
        markup.privacies.get(0));
  }

  // #endregion A field read directly -------------------------------------------

  // #region The label of the value of a field ---------------------------------

  @Test
  void testLabelOfTheValue_OfTheContextField() throws Exception {
    final RecordingMarkupGenerator markup =
        translate(SDK_2, "WITH " + CODE_IN_REPEATABLE_NODE + " DISPLAY #value;");
    assertEquals(1, markup.privacies.size());
    assertTrue(markup.withholdableValues.get(0).script.startsWith("label("),
        markup.withholdableValues.get(0).script);
    assertPrivacyOfTheProperties(CODE_IN_REPEATABLE_NODE, CODE_IN_REPEATABLE_NODE,
        markup.privacies.get(0));
  }

  @Test
  void testLabelOfTheValue_OfANamedField() throws Exception {
    assertPrivacyOfTheProperties("ND-RepeatableNode", CODE_IN_REPEATABLE_NODE,
        privacyDisplayed("ND-RepeatableNode", "#{{" + CODE_IN_REPEATABLE_NODE + "}}"));
  }

  @Test
  void testLabelOfTheValue_OfAnIndicator() throws Exception {
    assertPrivacyOfTheProperties(INDICATOR_IN_REPEATABLE_NODE, INDICATOR_IN_REPEATABLE_NODE,
        privacyDisplayed(INDICATOR_IN_REPEATABLE_NODE, "#value"));
  }

  /** The label of the value can be pluralised: the pluralised label has the privacy. */
  @Test
  void testLabelOfTheValue_Pluralised() throws Exception {
    final RecordingMarkupGenerator markup = translate(SDK_2,
        "WITH ND-RepeatableNode DISPLAY #{{" + CODE_IN_REPEATABLE_NODE + "};${2}};");
    assertEquals(1, markup.privacies.size());
    assertTrue(markup.withholdableValues.get(0).script.startsWith("label("),
        markup.withholdableValues.get(0).script);
    assertTrue(markup.withholdableValues.get(0).script.endsWith(", 2)"),
        markup.withholdableValues.get(0).script);
  }

  /** The name of a field, and a label computed from its value, are displayed without privacy. */
  @Test
  void testOtherLabels() throws Exception {
    assertEquals(0, translate(SDK_2,
        "WITH " + CODE_IN_REPEATABLE_NODE + " DISPLAY #{name};").privacies.size());
    assertEquals(0, translate(SDK_2, "WITH ND-RepeatableNode DISPLAY #{field|name|"
        + CODE_IN_REPEATABLE_NODE + "};").privacies.size());
    assertEquals(0, translate(SDK_2, "WITH ND-RepeatableNode DISPLAY #{${concat('code|name|"
        + "accessibility.', " + CODE_IN_REPEATABLE_NODE + ")}};").privacies.size());
  }

  /** Only the block that displays the field has its privacy; the rest of the line has none. */
  @Test
  void testOnlyTheBlockOfTheFieldHasItsPrivacy() throws Exception {
    final String line = translateTemplate("WITH ND-RepeatableNode DISPLAY #{field|name|"
        + TEXT_IN_REPEATABLE_NODE + "}: ${" + TEXT_IN_REPEATABLE_NODE + "} and #{{"
        + CODE_IN_REPEATABLE_NODE + "}};");
    assertTrue(line.contains("caption(label(concat('field', '|', 'name', '|', '"
        + TEXT_IN_REPEATABLE_NODE + "')))withholdable(eval(TextField/"), line);
    assertTrue(line.contains("text(' and ')withholdable(label("), line);
  }

  // #endregion The label of the value of a field ------------------------------

  // #region A field withheld only for some of its occurrences --------------------

  /**
   * A field without a withholding condition was withheld if the notice gives its privacy code,
   * wherever it is displayed.
   */
  @Test
  void testWithoutACondition() throws Exception {
    final FieldPrivacy privacy = privacyDisplayed("ND-Root",
        "${" + TEXT_IN_REPEATABLE_NODE + "[" + NUMBER_IN_REPEATABLE_NODE + " > 1]}");
    assertEquals(listedFrom(""), privacy.wasWithheld().getScript());
    assertFalse(privacy.isMasked().getScript().contains("exists("),
        privacy.isMasked().getScript());
  }

  /** Displayed from the field itself, the field was withheld if its occurrence satisfies the condition. */
  @Test
  void testCondition_DisplayedFromTheField() throws Exception {
    final FieldPrivacy privacy = privacyDisplayed(CONDITIONAL, "$value");
    assertEquals(listedFrom("../../") + " and exists(.[" + CONDITION + "])",
        privacy.wasWithheld().getScript());
    assertPrivacyOfTheProperties(CONDITIONAL, CONDITIONAL, privacy);
  }

  /** Displayed from its parent, the field was withheld if its occurrence satisfies the condition. */
  @Test
  void testCondition_DisplayedFromTheParent() throws Exception {
    final FieldPrivacy privacy = privacyDisplayed("ND-RepeatableNode", "${" + CONDITIONAL + "}");
    assertEquals(listedFrom("../") + " and exists(ConditionalField[" + CONDITION + "])",
        privacy.wasWithheld().getScript());
    assertPrivacyOfTheProperties("ND-RepeatableNode", CONDITIONAL, privacy);
  }

  /**
   * Displayed from above with a predicate, the field was withheld if one of the occurrences the
   * predicate selects satisfies the condition.
   */
  @Test
  void testCondition_DisplayedFromAboveWithAPredicate() throws Exception {
    final FieldPrivacy privacy = privacyDisplayed("ND-Root",
        "${" + CONDITIONAL + "[" + NUMBER_IN_REPEATABLE_NODE + " > 1]}");
    assertEquals(listedFrom("") + " and exists(RepeatableNode/ConditionalField"
        + "[../NumberField/number() > 1][" + CONDITION + "])", privacy.wasWithheld().getScript());
  }

  /** The other privacy properties follow from whether the field was withheld. */
  @Test
  void testCondition_TheOtherProperties() throws Exception {
    final FieldPrivacy privacy = privacyDisplayed("ND-RepeatableNode", "${" + CONDITIONAL + "}");
    final String wasWithheld = privacy.wasWithheld().getScript();
    assertTrue(privacy.isWithheld().getScript().startsWith(wasWithheld + " and "));
    assertTrue(privacy.isMasked().getScript().startsWith(wasWithheld + " and "));
    assertTrue(privacy.isDisclosed().getScript().startsWith(wasWithheld + " and "));
  }

  /** A privacy property of the field, in an expression, uses the condition too. */
  @Test
  void testCondition_PrivacyProperty() {
    assertEquals(listedFrom("../") + " and exists(ConditionalField[" + CONDITION + "])",
        propertyOf("ND-RepeatableNode", CONDITIONAL, "wasWithheld").getScript());
  }

  @Test
  void testCondition_LabelOfTheValue() throws Exception {
    final FieldPrivacy privacy = privacyDisplayed(CONDITIONAL_CODE, "#value");
    assertEquals(listedFrom("../../") + " and exists(.[" + CONDITION + "])",
        privacy.wasWithheld().getScript());
  }

  /**
   * A field's condition is translated once in a translation, however often it is needed. Only
   * translating the condition looks up the field it reads from the conditioned field.
   */
  @Test
  void testCondition_TranslatedOnce() throws Exception {
    final int[] translated = {0};
    final SymbolResolver resolver = DependencyFactoryMock.INSTANCE.createSymbolResolver(SDK_2, "");
    final SymbolResolver counting = (SymbolResolver) Proxy.newProxyInstance(
        SymbolResolver.class.getClassLoader(), new Class<?>[] {SymbolResolver.class},
        (proxy, method, arguments) -> {
          if ("getRelativePathOfField".equals(method.getName())
              && TEXT_IN_REPEATABLE_NODE.equals(arguments[0])
              && CONDITIONAL.equals(arguments[1])) {
            translated[0]++;
          }
          try {
            return method.invoke(resolver, arguments);
          } catch (final InvocationTargetException e) {
            throw e.getCause();
          }
        });
    final RecordingMarkupGenerator markup = new RecordingMarkupGenerator();
    final EfxTemplateTranslator translator = EfxTranslatorFactory.getEfxTemplateTranslator(SDK_2,
        dependenciesOf(counting, markup), OPTIONS);
    final String template = "WITH ND-RepeatableNode DISPLAY ${" + CONDITIONAL + "} ${"
        + CONDITIONAL + "} ${" + CONDITIONAL + "};\n";
    translator.renderTemplate(template, OPTIONS);
    assertEquals(3, markup.privacies.size());
    assertEquals(1, translated[0]);
    // The next file is a translation of its own, which translates the condition again.
    translator.renderTemplate(template, OPTIONS);
    assertEquals(2, translated[0]);
  }

  /**
   * For a field with a withholding condition, the value compared with the privacy mask is that of
   * the occurrences displayed that satisfy the condition.
   */
  @Test
  void testCondition_TheMaskConcernsTheOccurrencesThatSatisfyIt() throws Exception {
    final FieldPrivacy privacy = privacyDisplayed("ND-Root",
        "${" + CONDITIONAL + "[" + NUMBER_IN_REPEATABLE_NODE + " > 1]}");
    final String occurrences = "RepeatableNode/ConditionalField[../NumberField/number() > 1]["
        + CONDITION + "]";
    assertEquals(listedFrom("") + " and exists(" + occurrences + ") and " + occurrences
        + "/normalize-space(text()) = 'unpublished'", privacy.isMasked().getScript());
  }

  @Test
  void testCondition_SyntaxError() {
    assertInvalidCondition("WITH " + CONDITIONAL + " COMPUTE (" + TEXT_IN_REPEATABLE_NODE);
  }

  @Test
  void testCondition_NotAnIndicator() {
    assertInvalidCondition("WITH " + CONDITIONAL + " COMPUTE " + TEXT_IN_REPEATABLE_NODE);
  }

  @Test
  void testCondition_WrittenForAnotherField() {
    assertInvalidCondition("WITH " + TEXT_IN_REPEATABLE_NODE + " COMPUTE TRUE");
  }

  /** A condition can read the attribute of a field, as an expression can. */
  @Test
  void testCondition_ReadsAnAttribute() throws Exception {
    final RecordingMarkupGenerator markup = translate(resolverWithConditions(Map.of(CONDITIONAL,
        "WITH " + CONDITIONAL + " COMPUTE " + AMOUNT_IN_REPEATABLE_NODE + "@currencyID == 'EUR'")),
        "WITH ND-RepeatableNode DISPLAY ${" + CONDITIONAL + "};");
    assertTrue(markup.privacies.get(0).wasWithheld().getScript()
        .endsWith(" and exists(ConditionalField[../AmountField/@currencyID = 'EUR'])"),
        markup.privacies.get(0).wasWithheld().getScript());
  }

  @Test
  void testCondition_WithAParameter() {
    assertInvalidCondition("WITH " + CONDITIONAL + ", indicator:$p COMPUTE TRUE");
  }

  /**
   * A condition cannot see the variables of the template, although the template declares one of
   * the same name, nor declare its own.
   */
  @Test
  void testCondition_WithAVariable() {
    assertInvalidCondition("WITH " + CONDITIONAL + " COMPUTE $p");
    assertInvalidCondition("WITH " + CONDITIONAL
        + " COMPUTE some number:$n in [1, 2] satisfies $n > 1");
  }

  /** A condition cannot call the functions of the template, although the template declares it. */
  @Test
  void testCondition_WithAFunction() {
    assertInvalidCondition("WITH " + CONDITIONAL + " COMPUTE ?f()");
  }

  /**
   * A condition is SDK data, translated apart from the template: it cannot use what only a
   * template can, such as the built-in format-number.
   */
  @Test
  void testCondition_WithABuiltInOfTemplates() {
    assertInvalidCondition("WITH " + CONDITIONAL + " COMPUTE format-number(1, '0') == '1'");
  }

  /**
   * A condition cannot use the privacy properties that are translated with withholding conditions,
   * of its own field or of any other.
   */
  @Test
  void testCondition_WithAPrivacyPropertyThatNeedsACondition() {
    for (final String property : List.of("wasWithheld", "isWithheld", "isMasked", "isDisclosed")) {
      assertTrue(assertInvalidCondition("WITH " + CONDITIONAL + " COMPUTE " + CONDITIONAL + ":"
          + property).getMessage().contains("':" + property + "'"), property);
      assertTrue(assertInvalidCondition("WITH " + CONDITIONAL + " COMPUTE "
          + TEXT_IN_REPEATABLE_NODE + ":" + property).getMessage().contains("':" + property + "'"),
          property);
      assertTrue(assertInvalidCondition("WITH " + CONDITIONAL + " COMPUTE TRUE and (FALSE or "
          + CONDITIONAL + ":" + property + ")").getMessage().contains("':" + property + "'"),
          property);
    }
  }

  /** The other privacy properties do not need a condition: a condition can use them. */
  @Test
  void testCondition_WithOtherPrivacyProperties() throws Exception {
    final Map<String, String> read = Map.of(
        CONDITIONAL + ":privacyCode == 'test-priv'", "'test-priv' = 'test-priv'",
        TEXT_IN_REPEATABLE_NODE + ":isWithholdable", "true()",
        CONDITIONAL + ":publicationDate is present", "InformationDisclosureDate",
        CONDITIONAL + ":justificationCode is present", "NondisclosureJustificationCode",
        CONDITIONAL + ":justificationDescription is present",
        "NondisclosureJustificationDescription");
    for (final Map.Entry<String, String> condition : read.entrySet()) {
      final RecordingMarkupGenerator markup = translate(resolverWithConditions(Map.of(CONDITIONAL,
          "WITH " + CONDITIONAL + " COMPUTE " + condition.getKey())),
          "WITH ND-RepeatableNode DISPLAY ${" + CONDITIONAL + "};");
      final String wasWithheld = markup.privacies.get(0).wasWithheld().getScript();
      final String predicate = wasWithheld.substring(wasWithheld.indexOf("exists(ConditionalField["));
      assertTrue(predicate.contains(condition.getValue()), condition.getKey() + ": " + wasWithheld);
    }
  }

  /**
   * A condition that the translator cannot translate, here because of an invalid regular
   * expression, is invalid.
   */
  @Test
  void testCondition_CannotBeTranslated() {
    assertInvalidCondition(
        "WITH " + CONDITIONAL + " COMPUTE " + TEXT_IN_REPEATABLE_NODE + " like '('");
  }

  @Test
  void testCondition_WithoutAField() {
    assertInvalidCondition("WITH ND-RepeatableNode COMPUTE TRUE");
  }

  private static SdkInconsistencyException assertInvalidCondition(final String condition) {
    // The template declares the variable and the function that the conditions of the tests use,
    // so that they would be found if the condition could see them.
    final SdkInconsistencyException exception = assertThrows(SdkInconsistencyException.class,
        () -> translate(resolverWithConditions(Map.of(CONDITIONAL, condition)),
            "LET indicator:$p = TRUE;\nLET indicator:?f() = TRUE;\n"
                + "--- MAIN ---\nWITH ND-RepeatableNode DISPLAY ${" + CONDITIONAL + "};"));
    assertEquals(SdkInconsistencyException.ErrorCode.INVALID_WITHHOLDING_CONDITION,
        exception.getErrorCode());
    assertTrue(exception.getMessage().contains(condition), exception.getMessage());
    return exception;
  }

  /**
   * @param up the path from the current context to the root
   * @return the test that the notice gives the privacy code of the conditioned fields
   */
  private static String listedFrom(final String up) {
    return up + "NoticeInformationNondisclosure/NondisclosureReference/NondisclosureID/"
        + "normalize-space(text()) = 'test-priv'";
  }

  /**
   * The symbol resolver of the tests, which gives other withholding conditions for some fields.
   */
  private static SymbolResolver resolverWithConditions(final Map<String, String> conditions) {
    final SymbolResolver resolver = DependencyFactoryMock.INSTANCE.createSymbolResolver(SDK_2, "");
    return (SymbolResolver) Proxy.newProxyInstance(SymbolResolver.class.getClassLoader(),
        new Class<?>[] {SymbolResolver.class}, (proxy, method, arguments) -> {
          if ("getWithholdingConditionOfField".equals(method.getName())
              && conditions.containsKey(arguments[0])) {
            return conditions.get(arguments[0]);
          }
          try {
            return method.invoke(resolver, arguments);
          } catch (final InvocationTargetException e) {
            throw e.getCause();
          }
        });
  }

  private static RecordingMarkupGenerator translate(final SymbolResolver resolver,
      final String template) throws Exception {
    final RecordingMarkupGenerator markup = new RecordingMarkupGenerator();
    EfxTranslator.translateTemplate(dependenciesOf(resolver, markup), SDK_2, template + "\n",
        OPTIONS);
    return markup;
  }

  /**
   * @return the dependencies of the tests, with the given symbol resolver and markup generator
   */
  private static TranslatorDependencyFactory dependenciesOf(final SymbolResolver resolver,
      final MarkupGenerator markup) {
    return new TranslatorDependencyFactory() {

      @Override
      public SymbolResolver createSymbolResolver(final String sdkVersion, final String qualifier) {
        return resolver;
      }

      @Override
      public ScriptGenerator createScriptGenerator(final String sdkVersion,
          final String qualifier, final TranslatorOptions options) {
        return DependencyFactoryMock.INSTANCE.createScriptGenerator(sdkVersion, qualifier, options);
      }

      @Override
      public MarkupGenerator createMarkupGenerator(final String sdkVersion,
          final String qualifier, final TranslatorOptions options) {
        return markup;
      }

      @Override
      public ValidatorGenerator createValidatorGenerator(final String sdkVersion,
          final String qualifier, final TranslatorOptions options) {
        return null;
      }

      @Override
      public BaseErrorListener createErrorListener() {
        return DependencyFactoryMock.INSTANCE.createErrorListener();
      }
    };
  }

  // #endregion A field withheld only for some of its occurrences -----------------


  private static String translateTemplate(final String template) throws Exception {
    return EfxTranslator.translateTemplate(
        new DependencyFactoryWithMarkupGenerator(new MarkupGeneratorMock()), SDK_2,
        template + "\n", OPTIONS);
  }
}
