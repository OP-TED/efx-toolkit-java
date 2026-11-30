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
package eu.europa.ted.efx.model.types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import eu.europa.ted.efx.exceptions.TranslatorConfigurationException;

/**
 * The field type named like the EFX type of a value.
 */
class EfxTypeTokenLookupTest {

  @Test
  void testToEformsType_Scalar() {
    assertEquals(FieldTypes.TEXT, EfxTypeTokenLookup.toEformsType(EfxDataType.StringScalar.class));
    assertEquals(FieldTypes.TEXT,
        EfxTypeTokenLookup.toEformsType(EfxDataType.MultilingualStringScalar.class));
    assertEquals(FieldTypes.NUMBER, EfxTypeTokenLookup.toEformsType(EfxDataType.NumberScalar.class));
    assertEquals(FieldTypes.INDICATOR,
        EfxTypeTokenLookup.toEformsType(EfxDataType.BooleanScalar.class));
    assertEquals(FieldTypes.INDICATOR,
        EfxTypeTokenLookup.toEformsType(EfxDataType.DynamicScalar.class));
    assertEquals(FieldTypes.DATE, EfxTypeTokenLookup.toEformsType(EfxDataType.DateScalar.class));
    assertEquals(FieldTypes.TIME, EfxTypeTokenLookup.toEformsType(EfxDataType.TimeScalar.class));
    assertEquals(FieldTypes.DURATION,
        EfxTypeTokenLookup.toEformsType(EfxDataType.DurationScalar.class));
  }

  @Test
  void testToEformsType_Sequence() {
    assertEquals(FieldTypes.TEXT, EfxTypeTokenLookup.toEformsType(EfxDataType.StringSequence.class));
    assertEquals(FieldTypes.TEXT,
        EfxTypeTokenLookup.toEformsType(EfxDataType.MultilingualStringSequence.class));
    assertEquals(FieldTypes.NUMBER,
        EfxTypeTokenLookup.toEformsType(EfxDataType.NumberSequence.class));
    assertEquals(FieldTypes.INDICATOR,
        EfxTypeTokenLookup.toEformsType(EfxDataType.BooleanSequence.class));
    assertEquals(FieldTypes.INDICATOR,
        EfxTypeTokenLookup.toEformsType(EfxDataType.DynamicSequence.class));
    assertEquals(FieldTypes.DATE, EfxTypeTokenLookup.toEformsType(EfxDataType.DateSequence.class));
    assertEquals(FieldTypes.TIME, EfxTypeTokenLookup.toEformsType(EfxDataType.TimeSequence.class));
    assertEquals(FieldTypes.DURATION,
        EfxTypeTokenLookup.toEformsType(EfxDataType.DurationSequence.class));
  }

  @Test
  void testToEformsType_Node() {
    assertThrows(TranslatorConfigurationException.class,
        () -> EfxTypeTokenLookup.toEformsType(EfxDataType.Node.class));
  }
}
