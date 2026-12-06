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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.antlr.v4.runtime.misc.ParseCancellationException;
import org.junit.jupiter.api.Test;
import eu.europa.ted.efx.EfxTranslator;
import eu.europa.ted.efx.EfxTranslatorOptions;
import eu.europa.ted.efx.exceptions.InvalidUsageException;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.interfaces.Parameter;
import eu.europa.ted.efx.interfaces.TranslatorContext;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.mock.DependencyFactoryWithMarkupGenerator;
import eu.europa.ted.efx.mock.MarkupGeneratorMock;
import eu.europa.ted.efx.model.DecimalFormat;
import eu.europa.ted.efx.model.templates.Conditional;
import eu.europa.ted.efx.model.templates.FieldPrivacy;
import eu.europa.ted.efx.model.templates.FragmentOutline;
import eu.europa.ted.efx.model.templates.Markup;

/**
 * A template line that names fields after MASKED: its first alternative is chosen when any of the
 * fields is masked, and displays its caption followed by the non-disclosure information of the
 * fields. The markup generator receives it as the first conditional of the line.
 */
class EfxMaskedFieldsV2Test {

  private static final TranslatorOptions OPTIONS =
      new EfxTranslatorOptions("udf", DecimalFormat.EFX_DEFAULT);

  private static final String SDK_2 = "eforms-sdk-2.0";

  /** A field that can be withheld, of type number, in a repeatable node. */
  private static final String NUMBER = "BT-00-Number-In-Repeatable-Node";

  /** A field that can be withheld, of type indicator, in the same repeatable node. */
  private static final String INDICATOR = "BT-00-Indicator-In-Repeatable-Node";

  /** A field that cannot be withheld. */
  private static final String ALWAYS_PUBLISHED = "BT-00-Text";

  /**
   * What the markup generator receives for each line, the privacies given for the non-disclosure
   * information, and the privacy given with ${F}.
   */
  private static final class RecordingMarkupGenerator extends MarkupGeneratorMock {
    final List<List<Conditional>> conditionals = new ArrayList<>();
    final List<Markup> captions = new ArrayList<>();
    final List<Markup> contents = new ArrayList<>();
    final List<List<FieldPrivacy>> nondisclosed = new ArrayList<>();
    final List<FieldPrivacy> displayedPrivacies = new ArrayList<>();

    @Override
    public Markup composeFragmentDefinition(String name, FragmentOutline outline,
        List<Conditional> conditionals, Markup caption, Markup content, Markup children,
        Set<Parameter> parameters, TranslatorContext translatorContext) {
      this.conditionals.add(conditionals);
      this.captions.add(caption);
      this.contents.add(content);
      return super.composeFragmentDefinition(name, outline, conditionals, caption, content,
          children, parameters, translatorContext);
    }

    @Override
    public Markup renderNonDisclosureInformation(final List<FieldPrivacy> privacies,
        final TranslatorContext translatorContext) {
      this.nondisclosed.add(privacies);
      return super.renderNonDisclosureInformation(privacies, translatorContext);
    }

    @Override
    public Markup renderWithholdableField(final Markup value, final FieldPrivacy privacy,
        final TranslatorContext translatorContext) {
      this.displayedPrivacies.add(privacy);
      return super.renderWithholdableField(value, privacy, translatorContext);
    }
  }

  private static RecordingMarkupGenerator translate(final String... lines) throws Exception {
    final RecordingMarkupGenerator markup = new RecordingMarkupGenerator();
    EfxTranslator.translateTemplate(new DependencyFactoryWithMarkupGenerator(markup), SDK_2,
        String.join("\n", lines) + "\n", OPTIONS);
    return markup;
  }

  /** The privacy that a line gives with ${F} where it displays F from the same context. */
  private static FieldPrivacy privacyDisplayed(final String context, final String fieldId)
      throws Exception {
    return translate("WITH " + context + " DISPLAY ${" + fieldId + "};").displayedPrivacies.get(0);
  }

  /** The first conditional of the only line of a template. */
  private static Conditional maskedAlternative(final RecordingMarkupGenerator markup) {
    return markup.conditionals.get(0).get(0);
  }

  // #region UNLESS MASKED -------------------------------------------------------

  @Test
  void testUnlessMasked_IsChosenWhenTheFieldIsMasked() throws Exception {
    final RecordingMarkupGenerator markup = translate(
        "WITH " + NUMBER + " UNLESS MASKED " + NUMBER + " DISPLAY Twice: ${" + NUMBER + " * 2};");
    assertEquals(privacyDisplayed(NUMBER, NUMBER).isMasked().getScript(),
        maskedAlternative(markup).getCondition().getScript());
  }

  @Test
  void testUnlessMasked_DisplaysTheCaptionAndTheNonDisclosureInformation_ThenTheTemplateOtherwise()
      throws Exception {
    final RecordingMarkupGenerator markup = translate(
        "WITH " + NUMBER + " UNLESS MASKED " + NUMBER + " DISPLAY Twice: ${" + NUMBER + " * 2};");
    assertEquals(1, markup.conditionals.get(0).size());
    assertEquals("text('Twice')", maskedAlternative(markup).getCaption().script);
    assertTrue(maskedAlternative(markup).getMarkup().script.startsWith("nonDisclosure("),
        maskedAlternative(markup).getMarkup().script);
    assertEquals("text('Twice')", markup.captions.get(0).script);
    assertTrue(markup.contents.get(0).script.contains("* 2"), markup.contents.get(0).script);
  }

  @Test
  void testUnlessMasked_WithSeveralFields_IsChosenWhenAnyOfThemIsMasked() throws Exception {
    final RecordingMarkupGenerator markup = translate("WITH " + NUMBER + " UNLESS MASKED "
        + INDICATOR + ", " + NUMBER + " DISPLAY Both: ${" + NUMBER + " * 2};");
    assertEquals(privacyDisplayed(NUMBER, INDICATOR).isMasked().getScript() + " or "
        + privacyDisplayed(NUMBER, NUMBER).isMasked().getScript(),
        maskedAlternative(markup).getCondition().getScript());
  }

  @Test
  void testUnlessMasked_GivesThePrivacyOfEachField_InTheOrderTheLineNamesThem()
      throws Exception {
    final RecordingMarkupGenerator markup = translate("WITH " + NUMBER + " UNLESS MASKED "
        + INDICATOR + ", " + NUMBER + " DISPLAY Both: ${" + NUMBER + " * 2};");
    final List<FieldPrivacy> privacies = markup.nondisclosed.get(0);
    assertEquals(2, privacies.size());
    assertEquals(privacyDisplayed(NUMBER, INDICATOR).isMasked().getScript(),
        privacies.get(0).isMasked().getScript());
    assertEquals(privacyDisplayed(NUMBER, NUMBER).privacyCode().getScript(),
        privacies.get(1).privacyCode().getScript());
  }

  @Test
  void testUnlessMasked_OnABulletedLine() throws Exception {
    final RecordingMarkupGenerator markup = translate(
        "* WITH " + NUMBER + " UNLESS MASKED " + NUMBER + " DISPLAY Twice: ${" + NUMBER + " * 2};");
    assertEquals(1, markup.nondisclosed.size());
  }

  @Test
  void testUnlessMasked_OnAPartOfTheHeader() throws Exception {
    final RecordingMarkupGenerator markup = translate("DISPLAY x;", "--- HEADER ---",
        "#COUNTRY WITH " + NUMBER + " UNLESS MASKED " + NUMBER + " DISPLAY Twice: ${"
            + NUMBER + " * 2};");
    assertEquals(1, markup.nondisclosed.size());
  }

  @Test
  void testUnlessMasked_OnALineWithoutContext() throws Exception {
    final RecordingMarkupGenerator markup = translate(
        "UNLESS MASKED " + NUMBER + " DISPLAY Count: ${count(" + NUMBER + ")};",
        "* UNLESS MASKED " + NUMBER + " DISPLAY Count: ${count(" + NUMBER + ")};");
    assertEquals(2, markup.nondisclosed.size());
  }

  // #endregion UNLESS MASKED ----------------------------------------------------

  // #region WHEN MASKED ---------------------------------------------------------

  @Test
  void testWhenMasked_IsTheFirstAlternative_BeforeTheWhenAlternatives() throws Exception {
    final RecordingMarkupGenerator markup = translate("WITH " + INDICATOR
        + " WHEN MASKED " + INDICATOR + " DISPLAY Known"
        + " WHEN " + INDICATOR + " == TRUE DISPLAY Known: yes;");
    assertEquals(2, markup.conditionals.get(0).size());
    assertEquals(privacyDisplayed(INDICATOR, INDICATOR).isMasked().getScript(),
        maskedAlternative(markup).getCondition().getScript());
    assertEquals("text('Known')", maskedAlternative(markup).getCaption().script);
    assertTrue(maskedAlternative(markup).getMarkup().script.startsWith("nonDisclosure("));
    assertTrue(markup.contents.get(0).isEmpty());
  }

  @Test
  void testWhenMasked_FollowedByOtherwise() throws Exception {
    final RecordingMarkupGenerator markup = translate("WITH " + NUMBER + " WHEN MASKED " + NUMBER
        + " DISPLAY Twice OTHERWISE DISPLAY Twice: ${" + NUMBER + " * 2};");
    assertEquals(1, markup.conditionals.get(0).size());
    assertEquals("text('Twice')", maskedAlternative(markup).getCaption().script);
    assertEquals("text('Twice')", markup.captions.get(0).script);
  }

  @Test
  void testWhenMasked_WithNothingAfterDisplay_HasNoCaption() throws Exception {
    final RecordingMarkupGenerator markup = translate("WITH " + NUMBER + " WHEN MASKED " + NUMBER
        + " DISPLAY OTHERWISE DISPLAY ${" + NUMBER + " * 2};");
    assertTrue(maskedAlternative(markup).getCaption().isEmpty());
    assertTrue(maskedAlternative(markup).getMarkup().script.startsWith("nonDisclosure("));
  }

  @Test
  void testWhenMasked_InAHeading_HasACaption() throws Exception {
    final RecordingMarkupGenerator markup = translate("1 WITH " + NUMBER + " WHEN MASKED " + NUMBER
        + " DISPLAY Twice OTHERWISE DISPLAY Twice ${" + NUMBER + " * 2};");
    assertEquals("text('Twice')", maskedAlternative(markup).getCaption().script);
    assertTrue(maskedAlternative(markup).getMarkup().script.startsWith("nonDisclosure("));
  }

  @Test
  void testWhenMasked_InTheHeadingOfTheHeader_HasACaption() throws Exception {
    final RecordingMarkupGenerator markup = translate("DISPLAY x;", "--- HEADER ---",
        "#HEADING WITH " + NUMBER + " WHEN MASKED " + NUMBER + " DISPLAY Award"
            + " OTHERWISE DISPLAY Award ${" + NUMBER + " * 2};");
    final Conditional masked = markup.conditionals.stream()
        .filter(conditionals -> !conditionals.isEmpty()).findFirst().get().get(0);
    assertEquals("text('Award')", masked.getCaption().script);
  }

  @Test
  void testWhenMasked_InAHeadingOfTheNavigation_CannotDisplayAHyperlink() {
    final InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translate("#help WITH " + NUMBER + " DISPLAY Help;", "--- NAVIGATION ---",
            "#help WITH " + NUMBER + " WHEN MASKED " + NUMBER
                + " DISPLAY Help@{'https://example.com'} OTHERWISE DISPLAY Help;"));
    assertEquals(InvalidUsageException.ErrorCode.HYPERLINK_IN_NAVIGATION_HEADING,
        exception.getErrorCode());
  }

  // #endregion WHEN MASKED ------------------------------------------------------

  @Test
  void testALineThatNamesNoField_HasNoNonDisclosureInformation() throws Exception {
    final RecordingMarkupGenerator markup = translate("WITH " + NUMBER
        + " WHEN " + NUMBER + " > 1 DISPLAY a OTHERWISE DISPLAY b;");
    assertEquals(List.of(), markup.nondisclosed);
  }

  @Test
  void testAFieldThatCannotBeWithheld_IsRejectedWhereTheLineNamesIt() {
    final InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> translate("WITH " + NUMBER + " UNLESS MASKED " + NUMBER + ", "
            + ALWAYS_PUBLISHED + " DISPLAY a: b;"));
    assertEquals(InvalidUsageException.ErrorCode.FIELD_NOT_WITHHOLDABLE, exception.getErrorCode());
    assertTrue(exception.getMessage().startsWith("line 1:"
        + ("WITH " + NUMBER + " UNLESS MASKED " + NUMBER + ", ").length() + " "),
        exception.getMessage());
  }

  @Test
  void testAnUnknownField_IsRejected() {
    assertThrows(SymbolResolutionException.class,
        () -> translate("WITH " + NUMBER + " WHEN MASKED BT-00-Unknown DISPLAY a"
            + " OTHERWISE DISPLAY a: b;"));
  }

  @Test
  void testASyntaxError_NamesTheClause() {
    ParseCancellationException exception = assertThrows(ParseCancellationException.class,
        () -> translate("WITH " + NUMBER + " UNLESS MASKED DISPLAY a: b;"));
    assertEquals("line 1:51 Syntax error: unexpected 'DISPLAY' in list of fields; expected a field identifier.", exception.getMessage());
    exception = assertThrows(ParseCancellationException.class,
        () -> translate("WITH " + NUMBER + " UNLESS MASKED " + NUMBER + " DISPLAY a;"));
    assertEquals("line 1:92 Syntax error: unexpected ';' in unless masked clause; expected ':'.", exception.getMessage());
    exception = assertThrows(ParseCancellationException.class,
        () -> translate("WITH " + NUMBER + " WHEN MASKED " + NUMBER + " DISPLAY a;"));
    assertEquals("line 1:90 Syntax error: unexpected ';' in choose block; expected 'WHEN' or 'OTHERWISE'.", exception.getMessage());
  }

  @Test
  void testTheLimitsOfTheGrammar_AreSyntaxErrors() {
    // UNLESS MASKED needs a caption, which a heading does not have.
    assertThrows(ParseCancellationException.class, () -> translate("1 WITH " + NUMBER
        + " UNLESS MASKED " + NUMBER + " DISPLAY a: b;"));
    // UNLESS MASKED displays a single template.
    assertThrows(ParseCancellationException.class, () -> translate("WITH " + NUMBER
        + " UNLESS MASKED " + NUMBER + " DISPLAY a: b OTHERWISE DISPLAY c;"));
    assertThrows(ParseCancellationException.class, () -> translate("WITH " + NUMBER
        + " UNLESS MASKED " + NUMBER + " DISPLAY a: b WHEN TRUE DISPLAY c;"));
    // WHEN MASKED is the first alternative only.
    assertThrows(ParseCancellationException.class, () -> translate("WITH " + NUMBER
        + " WHEN TRUE DISPLAY a WHEN MASKED " + NUMBER + " DISPLAY b OTHERWISE DISPLAY c;"));
    // A line that invokes a template cannot check fields.
    assertThrows(ParseCancellationException.class, () -> translate("--- TEMPLATE t ---",
        "DISPLAY x;", "--- MAIN ---",
        "WITH " + NUMBER + " WHEN MASKED " + NUMBER + " INVOKE t();"));
  }

  @Test
  void testTheMarkupGenerator_DisplaysTheMaskedAlternativeFirst() throws Exception {
    final String output = EfxTranslator.translateTemplate(
        new DependencyFactoryWithMarkupGenerator(new MarkupGeneratorMock()), SDK_2,
        "WITH " + NUMBER + " UNLESS MASKED " + NUMBER + " DISPLAY Twice: ${" + NUMBER
            + " * 2};\n",
        OPTIONS);
    assertTrue(output.contains("caption(text('Twice'))nonDisclosure("), output);
    assertTrue(output.contains(", otherwise: caption(text('Twice'))"), output);
  }
}
