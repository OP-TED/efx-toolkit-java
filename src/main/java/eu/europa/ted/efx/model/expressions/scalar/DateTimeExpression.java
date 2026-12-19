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
package eu.europa.ted.efx.model.expressions.scalar;

import eu.europa.ted.efx.model.types.EfxDataTypeAssociation;
import eu.europa.ted.efx.model.types.EfxDataType;

/**
 * A date-time-typed scalar AST node in the expression tree built during EFX translation.
 *
 * Wraps a target-language script fragment that evaluates to a moment: a date with its time. No
 * field has this type: a date-time is the current moment, a date field joined with its time field,
 * a literal, or a text converted to a date-time.
 */
@EfxDataTypeAssociation(dataType = EfxDataType.DateTimeScalar.class)
public class DateTimeExpression extends ScalarExpression.Impl<EfxDataType.DateTimeScalar> {

  public DateTimeExpression(final String script) {
    super(script, EfxDataType.DateTimeScalar.class);
  }

  protected DateTimeExpression(final String script,
      Class<? extends EfxDataType.DateTimeScalar> type) {
    super(script, type);
  }

  public static DateTimeExpression empty() {
    return new DateTimeExpression("");
  }
}
