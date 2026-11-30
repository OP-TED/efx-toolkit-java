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
package eu.europa.ted.efx.model.templates;

import eu.europa.ted.efx.interfaces.MarkupGenerator;
import eu.europa.ted.efx.interfaces.TranslatorContext;
import eu.europa.ted.efx.model.expressions.Expression;
import eu.europa.ted.efx.model.expressions.scalar.NumericExpression;
import eu.europa.ted.efx.model.expressions.sequence.StringSequenceExpression;
import eu.europa.ted.efx.model.types.FieldTypes;

/**
 * A value displayed by an expression block, as described by the formattedExpressionBlock rule of the
 * grammar: the formatted value, followed by its unit when it has one. The field type of the value is
 * given to the markup generator with it.
 */
public class FormatContentTemplateFragment extends ContentTemplateFragment {

  private final Expression value;

  // The type of the field whose value is displayed, or for any other value the field type named like
  // its EFX type.
  private final FieldTypes fieldType;

  // The space that separates the unit from the value, the label key of the unit, and the quantity that
  // selects its plural form. They are empty when the value has no unit, or its unit is hidden. An absent
  // value has neither a space nor a unit.
  private final StringSequenceExpression unitSeparator;
  private final StringSequenceExpression unitKey;
  private final NumericExpression quantity;

  public FormatContentTemplateFragment(final Expression value, final FieldTypes fieldType) {
    this(value, fieldType, StringSequenceExpression.empty(), StringSequenceExpression.empty(),
        NumericExpression.empty());
  }

  public FormatContentTemplateFragment(final Expression value, final FieldTypes fieldType,
      final StringSequenceExpression unitSeparator, final StringSequenceExpression unitKey,
      final NumericExpression quantity) {
    this.value = value;
    this.fieldType = fieldType;
    this.unitSeparator = unitSeparator;
    this.unitKey = unitKey;
    this.quantity = quantity;
  }

  @Override
  public Markup render(MarkupGenerator markupGenerator, TranslatorContext translatorContext) {
    Markup markup = markupGenerator.renderVariableExpression(this.value, this.fieldType, translatorContext);
    if (this.unitKey.isEmpty()) {
      return markup;
    }
    return markup
        .join(markupGenerator.renderVariableExpression(this.unitSeparator, FieldTypes.TEXT, translatorContext))
        .join(markupGenerator.renderLabelFromExpression(this.unitKey, this.quantity, translatorContext));
  }
}
