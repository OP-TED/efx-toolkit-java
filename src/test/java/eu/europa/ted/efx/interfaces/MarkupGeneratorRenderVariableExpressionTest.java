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
package eu.europa.ted.efx.interfaces;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

import eu.europa.ted.efx.mock.MarkupGeneratorMock;
import eu.europa.ted.efx.model.expressions.Expression;
import eu.europa.ted.efx.model.expressions.scalar.DateExpression;
import eu.europa.ted.efx.model.expressions.scalar.StringExpression;
import eu.europa.ted.efx.model.templates.Markup;
import eu.europa.ted.efx.model.types.FieldTypes;

/**
 * The deprecated renderVariableExpression without a field type calls the one with a field type,
 * with the field type named like the EFX type of the value.
 */
class MarkupGeneratorRenderVariableExpressionTest {

  /** Records what the method with a field type receives. */
  private static final class RecordingMarkupGenerator extends MarkupGeneratorMock {
    Expression expression;
    FieldTypes fieldType;
    TranslatorContext translatorContext;

    @Override
    public Markup renderVariableExpression(final Expression valueReference,
        final FieldTypes fieldType, final TranslatorContext translatorContext) {
      this.expression = valueReference;
      this.fieldType = fieldType;
      this.translatorContext = translatorContext;
      return super.renderVariableExpression(valueReference, fieldType, translatorContext);
    }
  }

  @Test
  @SuppressWarnings({"deprecation", "removal"})
  void testWithoutFieldType_CallsTheMethodWithTheFieldTypeOfItsEfxType() {
    final RecordingMarkupGenerator markupGenerator = new RecordingMarkupGenerator();
    final StringExpression text = new StringExpression("'a'");
    assertEquals("eval('a')",
        markupGenerator.renderVariableExpression(text, TranslatorContext.DEFAULT).script);
    assertSame(text, markupGenerator.expression);
    assertEquals(FieldTypes.TEXT, markupGenerator.fieldType);
    assertSame(TranslatorContext.DEFAULT, markupGenerator.translatorContext);

    markupGenerator.renderVariableExpression(new DateExpression("d"), TranslatorContext.DEFAULT);
    assertEquals(FieldTypes.DATE, markupGenerator.fieldType);
  }
}
