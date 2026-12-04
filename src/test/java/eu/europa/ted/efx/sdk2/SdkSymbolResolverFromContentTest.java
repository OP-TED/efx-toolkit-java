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
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import eu.europa.ted.eforms.sdk.SdkSymbolResolver;
import eu.europa.ted.eforms.sdk.SdkVersion;
import eu.europa.ted.eforms.sdk.entity.SdkCodelist;
import eu.europa.ted.eforms.sdk.entity.SdkEntityFactory;
import eu.europa.ted.eforms.sdk.entity.SdkNoticeSubtype;
import eu.europa.ted.eforms.sdk.repository.SdkFieldRepository;
import eu.europa.ted.eforms.sdk.repository.SdkNodeRepository;
import eu.europa.ted.eforms.sdk.repository.SdkRepositoryFactory;
import eu.europa.ted.efx.EfxTranslator;
import eu.europa.ted.efx.EfxTranslatorOptions;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.model.DecimalFormat;
import eu.europa.ted.efx.model.PrivacySetting;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * An application that has the content of the SDK files but no SDK folder, as one that receives
 * them in a request, builds the repositories from that content and gives them to
 * {@link SdkSymbolResolver}. It resolves the symbols of the SDK 2 bundled with the tests as the
 * resolver that reads the folder.
 */
class SdkSymbolResolverFromContentTest {

  private static final String SDK_VERSION = "eforms-sdk-2.0";

  private static final String ORGANISATION_NAME = "BT-500-Organization-Company";

  private static final String TAILORED_CODELIST = "reserved-execution";

  /** A field whose code list is {@link #TAILORED_CODELIST}. */
  private static final String RESERVED_EXECUTION = "BT-736-Lot";

  private static final TranslatorOptions OPTIONS =
      new EfxTranslatorOptions("udf", DecimalFormat.EFX_DEFAULT);

  private static SdkSymbolResolver fromContent;

  private static SdkSymbolResolver fromFolder;

  private static Set<String> fieldIds;

  private static JsonNode read(final Path file) throws IOException {
    return new ObjectMapper().readTree(Files.readString(file));
  }

  @BeforeAll
  static void loadTheBundledSdk() throws IOException, InstantiationException {
    final SdkCorpus corpus =
        SdkCorpus.unpack(SDK_VERSION, Path.of("target", "from-content-test", "sdk"));
    final Path fwd = corpus.getSdkRoot().resolve("2.0").resolve("fields").resolve("fwd");
    final SdkVersion version = new SdkVersion(SDK_VERSION);

    final SdkNodeRepository nodes =
        SdkRepositoryFactory.getSdkNodeRepositoryFromJson(version, read(fwd.resolve("nodes.json")));
    final SdkFieldRepository fields = SdkRepositoryFactory.getSdkFieldRepositoryFromJson(version,
        read(fwd.resolve("fields.json")), nodes);
    // The application builds the code lists from the code list files it has. Here, one tailored
    // list, with the codes and the parent list of codelists/applicability_reserved-execution.gc.
    final Map<String, SdkCodelist> codelists = Map.of(TAILORED_CODELIST,
        SdkEntityFactory.getSdkCodelist(version, TAILORED_CODELIST, "2.0.0-alpha.6",
            List.of("no", "not-known", "yes"), Optional.of("applicability")));
    fromContent = new SdkSymbolResolver(nodes, fields, codelists,
        SdkRepositoryFactory.getSdkNoticeTypeRepositoryFromJson(version,
            read(corpus.getSdkRoot().resolve("2.0").resolve("notice-types")
                .resolve("notice-types.json"))),
        SdkRepositoryFactory.getSdkDataTypeRepositoryFromJson(version,
            read(fwd.resolve("data-types.json"))));
    fromFolder = new SdkSymbolResolver(SDK_VERSION, corpus.getSdkRoot());
    fieldIds = fields.keySet();
  }

  @Test
  void testPrivacyOfAFieldThatCanBeWithheld_IsTheSameAsFromTheFolder() {
    assertAll(
        () -> assertEquals(fromFolder.getPrivacyCodeOfField(ORGANISATION_NAME),
            fromContent.getPrivacyCodeOfField(ORGANISATION_NAME)),
        () -> assertEquals("eop-info", fromContent.getPrivacyCodeOfField(ORGANISATION_NAME)),
        () -> {
          for (final PrivacySetting setting : PrivacySetting.values()) {
            assertEquals(fromFolder.getPrivacySettingOfField(ORGANISATION_NAME, setting),
                fromContent.getPrivacySettingOfField(ORGANISATION_NAME, setting), setting.name());
          }
        },
        () -> assertEquals(fromFolder.getWithholdingConditionOfField(ORGANISATION_NAME),
            fromContent.getWithholdingConditionOfField(ORGANISATION_NAME)));
  }

  @Test
  void testTheNoticeSubtypes_AreTheSameAsFromTheFolder() {
    assertEquals(idsOf(fromFolder.getAllNoticeSubtypes()),
        idsOf(fromContent.getAllNoticeSubtypes()));
  }

  private static List<String> idsOf(final List<SdkNoticeSubtype> subtypes) {
    return subtypes.stream().map(SdkNoticeSubtype::getId).collect(Collectors.toList());
  }

  /** A code list built by the application, without the folder, is used as the one read from it. */
  @Test
  void testACodelistBuiltWithoutTheFolder_IsTheSameAsFromTheFolder() throws InstantiationException {
    assertEquals(fromFolder.expandCodelist(TAILORED_CODELIST),
        fromContent.expandCodelist(TAILORED_CODELIST));
    assertEquals("applicability", fromContent.getRootCodelistOfField(RESERVED_EXECUTION));
    final String expression = "WITH " + RESERVED_EXECUTION + " COMPUTE " + RESERVED_EXECUTION
        + " in [..." + TAILORED_CODELIST + "]";
    assertEquals(translate(fromFolder, expression), translate(fromContent, expression));
  }

  private static String translate(final SdkSymbolResolver resolver, final String expression)
      throws InstantiationException {
    return EfxTranslator.translateExpression(new SdkCorpusDependencyFactory(resolver), SDK_VERSION,
        expression, OPTIONS);
  }

  @Test
  void testMissingRepositories_AreRefused() {
    assertThrows(NullPointerException.class,
        () -> new SdkSymbolResolver(null, null, Map.of(), null, null));
  }

  @Test
  void testPathsAndTypesOfFields_AreTheSameAsFromTheFolder() {
    for (final String fieldId : fieldIds) {
      assertEquals(fromFolder.getTypeOfField(fieldId), fromContent.getTypeOfField(fieldId),
          fieldId);
      assertEquals(fromFolder.getAbsolutePathOfField(fieldId).getScript(),
          fromContent.getAbsolutePathOfField(fieldId).getScript(), fieldId);
    }
  }
}
