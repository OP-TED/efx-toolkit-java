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
package eu.europa.ted.efx.model.expressions.sequence;

import eu.europa.ted.efx.model.types.EfxDataTypeAssociation;
import eu.europa.ted.efx.model.types.EfxDataType;

/**
 * A date-time-typed sequence AST node in the expression tree built during EFX translation.
 *
 * Wraps a target-language script fragment that evaluates to a sequence of moments, each a date
 * with its time.
 */
@EfxDataTypeAssociation(dataType = EfxDataType.DateTimeSequence.class)
public class DateTimeSequenceExpression
    extends SequenceExpression.Impl<EfxDataType.DateTimeSequence> {

  public DateTimeSequenceExpression(final String script) {
    super(script, EfxDataType.DateTimeSequence.class);
  }

  protected DateTimeSequenceExpression(final String script,
      Class<? extends EfxDataType.DateTimeSequence> type) {
    super(script, type);
  }

  public static DateTimeSequenceExpression empty() {
    return new DateTimeSequenceExpression("");
  }
}
