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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.io.FileUtils;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import eu.europa.ted.eforms.sdk.ComponentFactory;
import eu.europa.ted.eforms.sdk.SdkSymbolResolver;
import eu.europa.ted.efx.EfxTranslator;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.exceptions.ThrowingErrorListener;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement;
import eu.europa.ted.efx.interfaces.SymbolResolver.PropertyType;
import eu.europa.ted.efx.model.PrivacySetting;
import eu.europa.ted.efx.model.references.Notation;
import eu.europa.ted.efx.references.BusinessEntityResolver;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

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

  @Test
  void resolverCacheDistinguishesCopiesOfTheSameSdk(@TempDir Path temp) throws Exception {
    Path original = Path.of(getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    Path copy = temp.resolve("copy");
    FileUtils.copyDirectory(original.toFile(), copy.toFile());
    Path fields = copy.resolve("2.0/fields/fwd/fields.json");
    Files.writeString(fields, Files.readString(fields).replace("/*/Author/ID", "/*/Author/OtherID"));

    var first = ComponentFactory.getSymbolResolver(SDK_VERSION, original);
    var second = ComponentFactory.getSymbolResolver(SDK_VERSION, copy);
    assertNotSame(first, second);
    assertEquals("/*/Author/ID", first.getAbsolutePathOfField("BT-6-Author").getScript());
    assertEquals("/*/Author/OtherID", second.getAbsolutePathOfField("BT-6-Author").getScript());
    assertSame(first, ComponentFactory.getSymbolResolver(SDK_VERSION, "", original.resolve(".")));
    assertSame(second, ComponentFactory.getSymbolResolver(SDK_VERSION, copy));
  }

  @Test
  void sequenceOrderIsRelativeToTheParentAndIncludesIntermediateSteps() {
    assertEquals(Optional.of(List.of()), resolver.getSequenceOrder(DataElement.node("ND-Root")));
    assertEquals(Optional.of(List.of(42)), resolver.getSequenceOrder(DataElement.node("ND-Lot")));
    assertEquals(Optional.of(List.of(9, 10)), resolver.getSequenceOrder(DataElement.field("BT-720-Tender")));
    assertEquals(resolver.getSequenceOrder(DataElement.field("BT-720-Tender")),
        resolver.getSequenceOrder(DataElement.field("BT-720-Tender-Currency")));
    assertThrows(SymbolResolutionException.class, () -> resolver.getSequenceOrder(DataElement.field("absent")));
    assertThrows(SymbolResolutionException.class, () -> resolver.getSequenceOrder(DataElement.node("absent")));
  }

  @Test
  void aSharedSchemaPositionDoesNotMakeTwoSelectionsInterchangeable() {
    var lot = DataElement.node("ND-Lot");
    var part = DataElement.node("ND-Part");
    var entities = new BusinessEntityResolver(resolver);
    assertEquals(resolver.getSequenceOrder(lot), resolver.getSequenceOrder(part));
    assertFalse(entities.canReadFromNotice(lot, part));
    assertFalse(entities.canReadFromNotice(lot, DataElement.field("BT-137-Part")));
    assertTrue(entities.canReadFromNotice(lot, DataElement.node("ND-Organization")));
  }

  @Test
  void anAbsentSequenceOrderLeavesTheSelectionLocal(@TempDir Path sdk) throws Exception {
    Path original = Path.of(getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    FileUtils.copyDirectory(original.toFile(), sdk.toFile());
    var file = sdk.resolve("2.0/fields/fwd/nodes.json").toFile();
    var mapper = new ObjectMapper();
    var metadata = mapper.readTree(file);
    metadata.get("nodes").asArray().valueStream().filter(n -> "ND-Author".equals(n.get("id").asString()))
        .findFirst().orElseThrow().asObject().remove("xsdSequenceOrder");
    mapper.writeValue(file, metadata);
    var symbols = new SdkSymbolResolver(SDK_VERSION, sdk);
    assertTrue(symbols.getSequenceOrder(DataElement.node("ND-Author")).isEmpty());
    assertFalse(new BusinessEntityResolver(symbols).canReadFromNotice(
        DataElement.field("BT-1-Book"), DataElement.field("BT-6-Author")));
  }

  @Test
  void entityLookupsDistinguishAbsentAndUnboundProperties(@TempDir Path sdk) throws Exception {
    Path source = Path.of(this.getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    FileUtils.copyDirectory(source.toFile(), sdk.toFile());
    Path composition = sdk.resolve("2.0/fields/fwd/business-entity-composition.json");
    // A structural property can group bound fields without having a node of its own.
    Files.writeString(composition, Files.readString(composition).replace("\"nodeId\": \"ND-BookAddress\",", ""));
    var symbols = new SdkSymbolResolver(SDK_VERSION, sdk);
    String address = "notice.books.dispatchAddress";
    assertEquals(new PropertyType(null, "Address"), symbols.getTypeOfEntityProperty(address));
    assertNull(symbols.getDataElementOfEntityProperty(address));
    assertEquals("BT-9-Book", symbols.getDataElementOfEntityProperty(address + ".city").id());
    assertNull(symbols.getTypeOfEntityProperty(address + ".absent"));
    assertNull(symbols.getDataElementOfEntityProperty(address + ".absent"));
  }

  @Test
  void reverseLookupsDistinguishUnknownIdsFromKnownIdsWithoutAProperty() {
    assertEquals(SymbolResolutionException.ErrorCode.UNKNOWN_SYMBOL, assertThrows(SymbolResolutionException.class,
        () -> resolver.getEntityNotationsOfField("BT-999-Unknown")).getErrorCode());
    assertEquals(SymbolResolutionException.ErrorCode.UNKNOWN_SYMBOL, assertThrows(SymbolResolutionException.class,
        () -> resolver.getEntityNotationsOfNode("ND-Unknown")).getErrorCode());
    assertTrue(resolver.getEntityNotationsOfField("BT-195-notice").isEmpty());
  }

  @Test
  void attributesWithAndWithoutSdkFieldsUseTheSameSyntax() throws Exception {
    var deps = new SdkCorpusDependencyFactory(resolver);
    var extractor = new EfxComputeDependencyExtractor(resolver, ThrowingErrorListener.INSTANCE);
    String unbound = "WITH ND-Root COMPUTE BT-01-notice@listName";
    String bound = "WITH ND-Root COMPUTE BT-02-notice@listName";
    assertEquals("(/*) ! (cbc:RegulatoryDomain/@listName)", EfxTranslator.translateExpression(deps, SDK_VERSION, unbound));
    assertEquals("(/*) ! (cbc:NoticeTypeCode/@listName)", EfxTranslator.translateExpression(deps, SDK_VERSION, bound));
    assertEquals(Set.of("BT-01-notice"), extractor.extractDependencies(unbound));
    assertEquals(Set.of("BT-03-notice"), extractor.extractDependencies(bound));
  }

  @Test
  void malformedEntityNamesHaveNoBinding() {
    String name = "notice..lots";
    assertNull(resolver.getTypeOfEntityProperty(name));
    assertNull(resolver.getDataElementOfEntityProperty(name));
    assertNull(resolver.getLookupNodeOfEntityProperty(name));
  }

  @Test
  void resolvesLocalAndInheritedBuyerProperties() {
    assertEquals("Organisation", resolver.getDeclaringEntityOfEntityProperty("Buyer", "name"));
    assertEquals("Buyer", resolver.getDeclaringEntityOfEntityProperty("Buyer", "buyerLegalType"));
  }

  @Test
  void exposesTheSupertypeReferenceOnTheBuyerAndTheStructuralPropertyOnNotice() {
    assertEquals(new PropertyType(null, "Buyer"),
        resolver.getTypeOfEntityProperty("notice.buyers"));
    assertNull(resolver.getLookupNodeOfEntityProperty("notice.buyers"));
    String self = "notice.buyers._self_";
    assertEquals(new PropertyType("id-ref", "BuyerOrganisation"),
        resolver.getTypeOfEntityProperty(self));
    assertEquals(DataElement.field("OPT-300-Procedure-Buyer"), resolver.getDataElementOfEntityProperty(self));
    assertEquals("ND-Organization", resolver.getLookupNodeOfEntityProperty(self));
    assertNull(resolver.getTypeOfEntityProperty("notice.buyers._lookup_self_"));
  }

  @Test
  void onlyAReferenceWithALookupNodeReturnsOne() {
    String lot = "notice.result.lotResults.lotReference";
    assertEquals(DataElement.field("BT-13713-LotResult"), resolver.getDataElementOfEntityProperty(lot));
    assertEquals("ND-Lot", resolver.getLookupNodeOfEntityProperty(lot));
    assertEquals(DataElement.node("ND-Lot"), resolver.getDataElementOfEntityProperty("notice.lots"));
    assertNull(resolver.getLookupNodeOfEntityProperty("notice.lots"));
    assertNull(resolver.getLookupNodeOfEntityProperty("notice.lots.identifier"));
    assertNull(resolver.getLookupNodeOfEntityProperty("notice.lots.absent"));

    String section = "notice.result.tenders.lotReference";
    assertEquals(new PropertyType("id-ref", "Section"), resolver.getTypeOfEntityProperty(section));
    assertEquals(DataElement.field("BT-13714-Tender"), resolver.getDataElementOfEntityProperty(section));
    assertNull(resolver.getLookupNodeOfEntityProperty(section));
  }

  @Test
  void theBoundFieldDeterminesThePrimitiveType() {
    String path = "notice.lots.procurementScope.duration.periodNumber";
    String field = resolver.getDataElementOfEntityProperty(path).id();
    assertEquals(new PropertyType(resolver.getTypeOfField(field), null),
        resolver.getTypeOfEntityProperty(path));
  }

  @Test
  void referenceNavigationUsesTheDeclaredPropertyType(@TempDir Path sdk) throws Exception {
    Path source = Path.of(this.getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    FileUtils.copyDirectory(source.toFile(), sdk.toFile());
    Path composition = sdk.resolve("2.0/fields/fwd/business-entity-composition.json");
    Files.writeString(composition, Files.readString(composition).replace("\"primitiveType\": \"id-ref\"", "\"primitiveType\": \"text\""));
    var symbols = new SdkSymbolResolver(SDK_VERSION, sdk);
    String property = "notice.books.authorReference";
    assertEquals(new PropertyType("id-ref", "Author"),
        symbols.getTypeOfEntityProperty(property));
    assertEquals(DataElement.field("BT-4-Book"), symbols.getDataElementOfEntityProperty(property));
    assertEquals("ND-Author", symbols.getLookupNodeOfEntityProperty(property));
    assertEquals(List.of(property), symbols.getEntityNotationsOfField("BT-4-Book"));
    assertTrue(symbols.getEntityNotationsOfNode("ND-Author").containsAll(List.of(property, "notice.authors")));
    assertEquals(List.of("notice.books.editions", "notice.editions"), symbols.getEntityNotationsOfNode("ND-Edition"));
    assertEquals(List.of("notice"), symbols.getEntityNotationsOfNode(symbols.getRootNodeId()));
    assertNull(symbols.getTypeOfEntityProperty("notice.books._lookup_authorReference_"));
    var deps = new SdkCorpusDependencyFactory(symbols);
    assertEquals(EfxTranslator.translateExpression(deps, SDK_VERSION, "WITH ND-Root COMPUTE /BT-4-Book -> BT-7-Author"),
        EfxTranslator.translateExpression(deps, SDK_VERSION, "WITH ND-Root COMPUTE notice.books.authorReference.name"));
  }

  @Test
  void theTargetFieldCanBeDeclaredInheritedOrStoredOnARole() {
    assertEquals("BT-137-Lot", resolver.getIdentifierFieldOfTargetEntity("Lot"));
    assertEquals("BT-137-LotsGroup", resolver.getIdentifierFieldOfTargetEntity("LotsGroup"));
    assertNull(resolver.getIdentifierFieldOfTargetEntity("Section"));
    assertNull(resolver.getIdentifierFieldOfEntity("Tenderer"));
    assertEquals("OPT-300-Tenderer", resolver.getIdentifierFieldOfTargetEntity("Tenderer"));
    assertEquals("OPT-300-Contract-Signatory", resolver.getIdentifierFieldOfTargetEntity("ContractSignatory"));
    assertEquals("OPT-200-Organization-Company", resolver.getIdentifierFieldOfTargetEntity("BuyerOrganisation"));
    assertEquals("OPT-300-Procedure-Buyer", resolver.getIdentifierFieldOfTargetEntity("Buyer"));
    assertEquals("BUYER", resolver.getChangeIdentifierOfEntity("Buyer"));
    assertNull(resolver.getIdentifierFieldOfTargetEntity("Procedure"));
    assertEquals("PROCEDURE", resolver.getChangeIdentifierOfEntity("Procedure"));
    assertThrows(SymbolResolutionException.class, () -> resolver.getIdentifierFieldOfTargetEntity("Unknown"));
  }

  @Test
  void aLookupCanLocateAnEntityWithoutAnAnchor(@TempDir Path sdk) throws Exception {
    Path source = Path.of(this.getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    FileUtils.copyDirectory(source.toFile(), sdk.toFile());
    Path hierarchy = sdk.resolve("2.0/fields/fwd/business-entity-hierarchy.json");
    var mapper = new ObjectMapper();
    var metadata = mapper.readTree(hierarchy.toFile());
    for (var entity : metadata.get("hierarchy")) {
      if ("Author".equals(entity.get("id").asString())) {
        ((ObjectNode) entity).remove("nodeId");
      }
    }
    mapper.writeValue(hierarchy.toFile(), metadata);

    var symbols = new SdkSymbolResolver(SDK_VERSION, sdk);
    assertNull(symbols.getAnchorNodeOfEntity("Author"));
    assertEquals("BT-6-Author", symbols.getIdentifierFieldOfTargetEntity("Author"));
    assertEquals("ND-Author", symbols.getLookupNodeOfEntityProperty("notice.books.authorReference"));
    var deps = new SdkCorpusDependencyFactory(symbols);
    String entity = "WITH Book SELECT .authorReference.name";
    String fields = "WITH ND-Book SELECT BT-4-Book -> BT-7-Author";
    assertEquals(fields, EfxTranslator.rewriteExpression(deps, SDK_VERSION, entity, Notation.FIELD));
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, SDK_VERSION, fields, Notation.ENTITY));
    assertEquals(EfxTranslator.translateExpression(deps, SDK_VERSION, fields),
        EfxTranslator.translateExpression(deps, SDK_VERSION, entity));
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    var dependencies = extractor.extractDependencies(entity);
    assertEquals(extractor.extractDependencies(fields), dependencies);
    assertTrue(dependencies.containsAll(Set.of("BT-4-Book", "BT-6-Author", "BT-7-Author")));
  }

  @Test
  void aMissingLookupNodeDoesNotUseTheEntityAnchor(@TempDir Path sdk) throws Exception {
    Path source = Path.of(this.getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    FileUtils.copyDirectory(source.toFile(), sdk.toFile());
    Path composition = sdk.resolve("2.0/fields/fwd/business-entity-composition.json");
    var mapper = new ObjectMapper();
    var notice = mapper.readTree(composition.toFile());
    for (var property : notice.findParents("name")) {
      if ("_lookup_authorReference_".equals(property.get("name").asString())) {
        ((ObjectNode) property).remove("nodeId");
      }
    }
    mapper.writeValue(composition.toFile(), notice);

    var symbols = new SdkSymbolResolver(SDK_VERSION, sdk);
    String path = "notice.books.authorReference";
    assertEquals("ND-Author", symbols.getAnchorNodeOfEntity("Author"));
    assertEquals(DataElement.field("BT-4-Book"), symbols.getDataElementOfEntityProperty(path));
    assertNull(symbols.getLookupNodeOfEntityProperty(path));
    assertTrue(symbols.getEntityNotationsOfField("BT-4-Book").contains(path));
    assertFalse(symbols.getEntityNotationsOfNode("ND-Author").contains(path));
    var deps = new SdkCorpusDependencyFactory(symbols);
    String stored = "WITH Book SELECT .authorReference:identifier";
    String field = "WITH ND-Book SELECT BT-4-Book";
    assertEquals(field, EfxTranslator.rewriteExpression(deps, SDK_VERSION, stored, Notation.FIELD));
    assertEquals(stored, EfxTranslator.rewriteExpression(deps, SDK_VERSION, field, Notation.ENTITY));
    assertEquals(EfxTranslator.translateExpression(deps, SDK_VERSION, field),
        EfxTranslator.translateExpression(deps, SDK_VERSION, stored));
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    assertEquals(Set.of("ND-Book", "BT-4-Book"), extractor.extractDependencies(stored));
    assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.translateExpression(deps, SDK_VERSION, "WITH Book SELECT .authorReference.name"));
    assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.translateExpression(deps, SDK_VERSION, "WITH ND-Book SELECT BT-4-Book -> BT-7-Author"));
  }

  @Test
  void aReferenceKeepsBothTypesWithoutAFieldBinding(@TempDir Path sdk) throws Exception {
    Path source = Path.of(this.getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    FileUtils.copyDirectory(source.toFile(), sdk.toFile());
    Path composition = sdk.resolve("2.0/fields/fwd/business-entity-composition.json");
    var mapper = new ObjectMapper();
    var notice = mapper.readTree(composition.toFile());
    for (var member : notice.findParents("fieldId")) {
      if ("BT-4-Book".equals(member.get("fieldId").asString())) {
        ((ObjectNode) member).remove("fieldId");
      }
    }
    mapper.writeValue(composition.toFile(), notice);
    var symbols = new SdkSymbolResolver(SDK_VERSION, sdk);
    String reference = "notice.books.authorReference";
    assertNull(symbols.getDataElementOfEntityProperty(reference));
    assertEquals(new PropertyType("id-ref", "Author"), symbols.getTypeOfEntityProperty(reference));
    assertEquals(new PropertyType(null, "Author"), symbols.getTypeOfEntityProperty("notice.authors"));
    assertEquals("ND-Author", symbols.getLookupNodeOfEntityProperty(reference));
    assertEquals(DataElement.node("ND-Author"), symbols.getDataElementOfEntityProperty("notice.authors"));
    var deps = new SdkCorpusDependencyFactory(symbols);
    assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.translateExpression(deps, SDK_VERSION, "WITH Book SELECT .authorReference.name"));
  }

  @Test
  void aStandaloneIdRefIsStillAPrimitiveValue(@TempDir Path sdk) throws Exception {
    Path source = Path.of(this.getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    FileUtils.copyDirectory(source.toFile(), sdk.toFile());
    Path folder = sdk.resolve("2.0/fields/fwd");
    Files.writeString(folder.resolve("business-entity-properties.json"), """
        {"properties":[
          {"entityId":"Notice","name":"books","entityType":"Book"},
          {"entityId":"Book","name":"authorId","dataType":"id-ref"}
        ]}
        """);
    Files.writeString(folder.resolve("business-entity-composition.json"), """
        {"id":"Notice","properties":[
          {"name":"books","type":"entity","entityType":"Book","nodeId":"ND-Book","properties":[
            {"name":"authorId","type":"primitive","primitiveType":"id-ref","fieldId":"BT-4-Book"}
          ]}
        ]}
        """);
    var symbols = new SdkSymbolResolver(SDK_VERSION, sdk);
    String path = "notice.books.authorId";
    assertEquals(new PropertyType("id-ref", null), symbols.getTypeOfEntityProperty(path));
    assertEquals(DataElement.field("BT-4-Book"), symbols.getDataElementOfEntityProperty(path));
    assertNull(symbols.getLookupNodeOfEntityProperty(path));
  }

  @Test
  void aReferenceRequiresADeclaredReferenceType(@TempDir Path sdk) throws Exception {
    Path source = Path.of(this.getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    FileUtils.copyDirectory(source.toFile(), sdk.toFile());
    Path properties = sdk.resolve("2.0/fields/fwd/business-entity-properties.json");
    var mapper = new ObjectMapper();
    var declarations = mapper.readTree(properties.toFile());
    for (var property : declarations.get("properties")) {
      if ("Book".equals(property.get("entityId").asString())
          && "authorReference".equals(property.get("name").asString())) {
        ((ObjectNode) property).remove("dataType");
      }
    }
    mapper.writeValue(properties.toFile(), declarations);
    var symbols = new SdkSymbolResolver(SDK_VERSION, sdk);
    var error = assertThrows(SymbolResolutionException.class,
        () -> symbols.getTypeOfEntityProperty("notice.books.authorReference"));
    assertEquals(SymbolResolutionException.ErrorCode.BUSINESS_ENTITIES_UNAVAILABLE, error.getErrorCode());
    assertTrue(error.getCause() instanceof InstantiationException);
    assertTrue(error.getMessage().contains("Book._lookup_authorReference_"), error.getMessage());
    assertTrue(error.getMessage().contains("id-ref"), error.getMessage());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void invalidBusinessEntityFilesOnlyAffectOperationsThatUseThem(boolean missingFile, @TempDir Path sdk) throws Exception {
    Path source = Path.of(SdkSymbolResolverLoadingTest.class.getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    FileUtils.copyDirectory(source.toFile(), sdk.toFile());
    Path composition = sdk.resolve("2.0/fields/fwd/business-entity-composition.json");
    String valid = Files.readString(composition);
    if (missingFile) {
      Files.delete(composition);
    } else {
      Files.writeString(composition, valid.replace("BT-3-Book", "BT-999-Missing"));
    }

    var symbols = new SdkSymbolResolver(SDK_VERSION, sdk);
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ids = "WITH ND-Root COMPUTE for context:$b in ND-Book, context:$price in $b::BT-3-Book"
        + " return $price::BT-3-Book@currencyID";
    assertTrue(EfxTranslator.translateExpression(deps, SDK_VERSION, ids).contains("@currencyID"));
    assertEquals(Set.of("ND-Book", "BT-3-Book", "BT-3-Book-Currency"),
        EfxTranslator.extractComputeDependencies(deps, SDK_VERSION, ids));

    var graph = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE).extractDependencyGraph(
        "--- STAGE 1a ---\nWITH BT-3-Book[BT-2-Book is present]\n  ASSERT @currencyID == 'EUR' AS ERROR R-AAA-111 FOR BT-1-Book IN *;");
    assertEquals(Set.of("BT-3-Book", "BT-2-Book", "BT-3-Book-Currency"),
        graph.getOrCreateFieldEntry("BT-1-Book").getAssertDependencies().getFirst().getFields());

    String entityNotation = "WITH ND-Root SELECT notice.books.price";
    var failure = assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.translateExpression(deps, SDK_VERSION, entityNotation));
    assertEquals(SymbolResolutionException.ErrorCode.BUSINESS_ENTITIES_UNAVAILABLE, failure.getErrorCode());
    assertTrue(failure.getCause() instanceof InstantiationException);
    assertTrue(failure.getMessage().contains(missingFile ? composition.getFileName().toString() : "BT-999-Missing"),
        failure.getMessage());

    Files.writeString(composition, valid);
    assertTrue(EfxTranslator.translateExpression(deps, SDK_VERSION, entityNotation).contains("Book/Price"));
    assertEquals(new PropertyType(null, "Notice"), symbols.getTypeOfEntityProperty("notice"));
  }
}
