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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import eu.europa.ted.eforms.sdk.SdkSymbolResolver;
import eu.europa.ted.efx.model.PrivacySetting;

/**
 * Loads the SDK 2 bundled with the tests the way an application does, with
 * {@link SdkSymbolResolver}, which reads an SDK 2 from its fields/fwd folder. The file
 * fields/fields.json is removed first, so that loading fails if it is read.
 */
class SdkSymbolResolverLoadingTest {

  private static final String SDK_VERSION = "eforms-sdk-2.0";

  private static final String ORGANISATION_NAME = "BT-500-Organization-Company";

  private static SdkSymbolResolver resolver;

  @BeforeAll
  static void loadTheBundledSdk() throws IOException, InstantiationException {
    final SdkCorpus corpus =
        SdkCorpus.unpack(SDK_VERSION, Path.of("target", "loading-test", "sdk"));
    Files.deleteIfExists(corpus.getSdkRoot().resolve("2.0").resolve("fields").resolve("fields.json"));
    resolver = new SdkSymbolResolver(SDK_VERSION, corpus.getSdkRoot());
  }

  /**
   * The privacy code of a field that can be withheld is the group of its disclosure control. The
   * four companion fields are those that fields/fwd/fields.json names by their stable identifiers
   * or, when it names none, those that the eForms Core Library gives by default.
   */
  @Test
  void testPrivacyOfAFieldThatCanBeWithheld() {
    assertAll(
        () -> assertEquals("eop-info", resolver.getPrivacyCodeOfField(ORGANISATION_NAME)),
        () -> assertEquals("BT-195-notice",
            resolver.getPrivacySettingOfField(ORGANISATION_NAME,
                PrivacySetting.PRIVACY_CODE_FIELD)),
        () -> assertEquals("BT-197-notice",
            resolver.getPrivacySettingOfField(ORGANISATION_NAME,
                PrivacySetting.JUSTIFICATION_CODE_FIELD)),
        () -> assertEquals("BT-196-notice",
            resolver.getPrivacySettingOfField(ORGANISATION_NAME,
                PrivacySetting.JUSTIFICATION_DESCRIPTION_FIELD)),
        () -> assertEquals("BT-198-notice",
            resolver.getPrivacySettingOfField(ORGANISATION_NAME,
                PrivacySetting.PUBLICATION_DATE_FIELD)));
  }
}
