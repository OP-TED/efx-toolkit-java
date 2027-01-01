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

import static eu.europa.ted.efx.interfaces.SymbolResolver.DataElement.field;
import static eu.europa.ted.efx.interfaces.SymbolResolver.DataElement.node;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamSource;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.misc.ParseCancellationException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement;
import eu.europa.ted.eforms.sdk.SdkSymbolResolver;
import eu.europa.ted.eforms.sdk.SdkVersion;
import eu.europa.ted.eforms.sdk.repository.SdkRepositoryFactory;
import eu.europa.ted.efx.EfxTranslator;
import eu.europa.ted.efx.EfxTranslatorOptions;
import eu.europa.ted.efx.component.EfxTranslatorFactory;
import eu.europa.ted.efx.exceptions.InvalidUsageException;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.exceptions.ThrowingErrorListener;
import eu.europa.ted.efx.exceptions.TypeMismatchException;
import eu.europa.ted.efx.interfaces.Argument;
import eu.europa.ted.efx.interfaces.MarkupGenerator;
import eu.europa.ted.efx.interfaces.Parameter;
import eu.europa.ted.efx.interfaces.TranslatorContext;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.mock.MarkupGeneratorMock;
import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.model.DecimalFormat;
import eu.europa.ted.efx.references.BusinessEntityResolver;
import eu.europa.ted.efx.model.expressions.Expression;
import eu.europa.ted.efx.model.expressions.PathExpression;
import eu.europa.ted.efx.model.expressions.scalar.NodePath;
import eu.europa.ted.efx.model.expressions.scalar.NumericExpression;
import eu.europa.ted.efx.model.expressions.scalar.StringExpression;
import eu.europa.ted.efx.model.identifiers.Variable;
import eu.europa.ted.efx.model.templates.FieldPrivacy;
import eu.europa.ted.efx.model.templates.Conditional;
import eu.europa.ted.efx.model.templates.FragmentOutline;
import eu.europa.ted.efx.model.templates.Markup;
import eu.europa.ted.efx.model.templates.OutlineOffset;
import eu.europa.ted.efx.model.types.FieldTypes;
import eu.europa.ted.efx.model.references.FieldReference;
import eu.europa.ted.efx.model.references.EntityReference;
import eu.europa.ted.efx.model.references.Notation;
import eu.europa.ted.efx.rewriter.EfxReferenceRewriter;
import net.sf.saxon.s9api.Axis;
import net.sf.saxon.s9api.Processor;
import net.sf.saxon.s9api.XPathCompiler;
import net.sf.saxon.s9api.XQueryCompiler;
import net.sf.saxon.s9api.XdmItem;
import net.sf.saxon.s9api.XdmNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import eu.europa.ted.efx.includes.FileSystemIncludedFileResolver;
import eu.europa.ted.efx.includes.IncludeProcessor;
import eu.europa.ted.efx.translation.EfxExpressionVisitor;
import eu.europa.ted.efx.translation.TranslatorListener;

class SdkBusinessEntityResolverTest {
  private static final String VERSION = "eforms-sdk-2.0";
  private static final String NAME = "BT-500-Organization-Company";
  private static final String STREET = "BT-510(a)-Organization-Company";
  private static final String TITLE = "BT-21-Lot";
  private static final String BUYER_REFERENCE = "OPT-300-Procedure-Buyer";
  private static final String ORGANISATION = "ND-Organization";
  private static final String ORGANISATION_ID = "OPT-200-Organization-Company";
  private static final String LOT_REFERENCE = "BT-13713-LotResult";
  private static final String LOT_ID = "BT-137-Lot";
  private static SdkSymbolResolver symbols;
  private static SdkCorpus corpus;
  private static BusinessEntityResolver resolver;
  private static XdmNode notice;
  private static final Processor processor = new Processor(false);
  private static XPathCompiler xpath;

  @BeforeAll
  static void loadSdkAndNotice() throws Exception {
    corpus = SdkCorpus.unpack(VERSION, Path.of("target", "business-entity-test", "sdk"));
    symbols = new SdkSymbolResolver(VERSION, corpus.getSdkRoot());
    resolver = new BusinessEntityResolver(symbols);
    var document = processor.newDocumentBuilder().build(new StreamSource(
        SdkBusinessEntityResolverTest.class.getResource("SdkBusinessEntityResolverTest/notice.xml").toExternalForm()));
    xpath = processor.newXPathCompiler();
    xpath.declareNamespace("fn", "http://www.w3.org/2005/xpath-functions");
    xpath.declareNamespace("efbc", "http://data.europa.eu/p27/eforms-ubl-extension-basic-components/1");
    notice = (XdmNode) xpath.evaluateSingle("/*", document);
    notice.axisIterator(Axis.NAMESPACE).forEachRemaining(ns -> {
      if (ns.getNodeName() != null) {
        xpath.declareNamespace(ns.getNodeName().getLocalName(), ns.getStringValue());
      }
    });
  }

  private static void roundTrip(EntityReference entity, FieldReference identifiers) {
    assertEquals(identifiers, resolver.toFieldReference(entity));
    var candidates = resolver.toEntityReferences(identifiers);
    assertEquals(entity, candidates.getFirst());
    for (var candidate : candidates) {
      assertEquals(identifiers, resolver.toFieldReference(candidate));
    }
  }

  private static FieldReference relative(String context, String reference, String target) {
    return new FieldReference(List.of(node(context)), List.of(field(reference), field(target)));
  }

  /** A single evaluation computes the values for all occurrences of the declared context. */
  private static List<String> evaluate(FieldReference reference) throws Exception {
    assertEquals(1, reference.context().size());
    String context = reference.context().getFirst().id();
    String expression = String.join(" -> ", reference.target().stream().map(DataElement::id).toList());
    var script = EfxTranslator.translateExpression(new SdkCorpusDependencyFactory(symbols), VERSION,
        "WITH " + context + " COMPUTE " + expression, EfxTranslatorOptions.DEFAULT);
    return xpath.evaluate(script, notice.getRoot()).stream().map(XdmItem::getStringValue).toList();
  }

  @Test
  void aShorterAnchorSelectsTheSameLotsFromATender() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    var input = retainedFixture("repeated-field-contexts.xml");
    var tender = xpath.evaluateSingle("//efac:NoticeResult/efac:LotTender[1]", input);
    for (String suffix : List.of("", ".identifier", "[at 1]")) {
      String anchor = "WITH Tender COMPUTE count(Lot" + suffix + ")";
      String viaNotice = "WITH Tender COMPUTE count(this.NoticeResult.Notice.lots" + suffix + ")";
      String ids = "WITH ND-LotTender COMPUTE count("
          + (suffix.equals(".identifier") ? "BT-137-Lot" : "ND-Lot" + suffix) + ")";
      var script = EfxTranslator.translateExpression(deps, VERSION, ids);
      assertEquals("1", xpath.evaluateSingle(script, tender).getStringValue());
      for (String source : List.of(anchor, viaNotice, viaNotice.replace("this.", "."), ids)) {
        assertEquals(anchor, EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.ENTITY));
        assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.FIELD));
        assertEquals(extractor.extractDependencies(ids), extractor.extractDependencies(source));
        assertEquals(script, EfxTranslator.translateExpression(deps, VERSION, source));
      }
    }
    String absolute = "WITH Tender COMPUTE count(notice.lots)";
    assertEquals(absolute, EfxTranslator.rewriteExpression(deps, VERSION, absolute, Notation.ENTITY));
    String variable = "WITH notice COMPUTE for context:$t in Tender return count($t.NoticeResult.Notice.lots)";
    assertEquals(variable, EfxTranslator.rewriteExpression(deps, VERSION, variable, Notation.ENTITY));
  }

  @Test
  void readsAnchoredRootsAndTheStructuralOwnerOfAField() throws Exception {
    assertEquals(List.of("Works", "Supplies"), evaluateEfx("WITH notice COMPUTE Lot.procurementScope.title"));
    var deps = new SdkCorpusDependencyFactory(symbols);
    var titles = "(" + symbols.getAbsolutePathOfField(TITLE).getScript() + ")";
    var title = xpath.evaluateSingle(titles + "[1]", notice);
    for (String context : List.of("Lot.procurementScope.title", TITLE)) {
      for (String expression : List.of("this.LotProcurementScope.Lot.identifier", "Lot.identifier[at 1]")) {
        var script = deps.bodyAtOccurrence(VERSION, "WITH " + context + " COMPUTE " + expression);
        assertEquals("LOT-0001", xpath.evaluateSingle(script, title).getStringValue());
      }
      var script = deps.bodyAtOccurrence(VERSION, "WITH " + context + " SELECT this");
      assertEquals(title, xpath.evaluateSingle(script, title));
    }
    var name = xpath.evaluateSingle("(" + symbols.getAbsolutePathOfField(NAME).getScript() + ")[last()]", notice);
    for (String spelling : List.of(".Organisation.name", "this.Organisation.name")) {
      var script = deps.bodyAtOccurrence(VERSION, "WITH Organisation.name COMPUTE " + spelling);
      assertEquals(List.of("Unrelated", "Trois"), xpath.evaluate(script, name).stream().map(XdmItem::getStringValue).toList());
    }
    var script = deps.bodyAtOccurrence(VERSION, "WITH " + TITLE + " COMPUTE this.LotProcurementScope.Lot.identifier");
    var second = xpath.evaluateSingle(titles + "[2]", notice);
    assertEquals("LOT-0002", xpath.evaluateSingle(script, second).getStringValue());
  }

  @Test
  void rewritesStructuralReceiversOnlyWhenTheySelectTheSameOccurrences() throws Exception {
    var titles = xpath.evaluate(symbols.getAbsolutePathOfField(TITLE).getScript(), notice);
    for (int i = 0; i < titles.size(); i++) {
      checkRewriteAtOccurrence("WITH Lot.procurementScope.title COMPUTE Lot.identifier",
          "WITH BT-21-Lot COMPUTE BT-137-Lot", titles.itemAt(i), List.of("LOT-000" + (i + 1)));
    }
    var name = xpath.evaluateSingle("(" + symbols.getAbsolutePathOfField(NAME).getScript() + ")[last()]", notice);
    checkRewriteAtOccurrence("WITH Organisation.name COMPUTE this.Organisation.name", "WITH " + NAME + " COMPUTE this.Organisation.name",
        name, List.of("Unrelated", "Trois"));
    var deps = new SdkCorpusDependencyFactory(symbols);
    assertTrue(EfxTranslator.rewriteExpression(deps, VERSION, "WITH " + NAME + " COMPUTE " + NAME, Notation.ENTITY)
        .endsWith(" COMPUTE this"));
    String review = "WITH ND-LotReviewTerms COMPUTE BT-137-Lot";
    assertEquals("WITH Lot.tenderingTerms.appealTerms COMPUTE Lot.identifier",
        EfxTranslator.rewriteExpression(deps, VERSION, review, Notation.ENTITY));
    var receiver = resolver.findReceiverReference(node("ND-LotReviewTerms"), null, List.of(field(LOT_ID))).orElseThrow();
    assertEquals(List.of("LotTenderingTerms", "Lot"), receiver.owners());
  }

  @Test
  void climbsEachNamedParentFromTheFieldsOwner() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var title = xpath.evaluateSingle("(" + symbols.getAbsolutePathOfField(TITLE).getScript() + ")[2]", notice);
    String context = "WITH Lot.procurementScope.title COMPUTE ";
    for (String parent : List.of(".LotProcurementScope.Lot.identifier", "this.LotProcurementScope.Lot.identifier")) {
      var script = deps.bodyAtOccurrence(VERSION, context + parent);
      assertEquals("LOT-0002", xpath.evaluateSingle(script, title).getStringValue());
    }
    for (String root : List.of(".LotProcurementScope.Lot.Notice", "this.LotProcurementScope.Lot.Notice")) {
      var script = EfxTranslator.translateExpression(deps, VERSION, context + root + ".formType");
      assertEquals(List.of("competition", "competition"), valuesAt(script, notice.getRoot()));
    }
    checkRewriteAtOccurrence("WITH Lot.procurementScope.title SELECT this",
        "WITH BT-21-Lot SELECT BT-21-Lot", title, List.of("Supplies"));
    var formType = resolver.resolveAnchor("Notice", List.of("formType")).symbol();
    checkRewriteAtOccurrence(context + "this.LotProcurementScope.Lot.Notice.formType", "WITH BT-21-Lot COMPUTE " + formType, title, List.of("competition"));
    String tooFar = context + "this.LotProcurementScope.Lot.Notice.Lot.identifier";
    var error = assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(deps, VERSION, tooFar));
    assertEquals(SymbolResolutionException.ErrorCode.INVALID_STRUCTURAL_PARENT, error.getErrorCode());
    assertTrue(error.getMessage().contains("line 1:" + tooFar.lastIndexOf("Lot")), error.getMessage());
    checkRewrite("WITH notice COMPUTE for context:$title in Lot.procurementScope.title return $title.LotProcurementScope.Lot.identifier",
        "WITH ND-Root COMPUTE for context:$title in BT-21-Lot return $title::BT-137-Lot",
        notice, List.of("LOT-0001", "LOT-0002"));
    var selected = EfxTranslator.translateExpression(deps, VERSION,
        "WITH notice.lots.procurementScope.title SELECT this.LotProcurementScope.Lot.Notice");
    assertEquals(notice, xpath.evaluateSingle(selected, title));
  }

  @Test
  void theDefaultTargetFieldLookupAgreesWithCoreForEverySdkEntity() throws Exception {
    // Use the same metadata through the original resolver methods, without Core's shortcut.
    var custom = (SymbolResolver) Proxy.newProxyInstance(SymbolResolver.class.getClassLoader(),
        new Class<?>[] {SymbolResolver.class}, (proxy, method, args) ->
            method.getName().equals("getIdentifierFieldOfTargetEntity")
                ? InvocationHandler.invokeDefault(proxy, method, args) : method.invoke(symbols, args));
    var version = new SdkVersion(VERSION);
    var nodes = SdkRepositoryFactory.getSdkNodeRepository(version, corpus.getSdkRoot());
    var fields = SdkRepositoryFactory.getSdkFieldRepository(version, corpus.getSdkRoot(), nodes);
    var entities = SdkRepositoryFactory.getSdkBusinessEntityRepository(version, corpus.getSdkRoot(), fields, nodes);
    for (var type : entities.getBusinessEntities().keySet()) {
      assertEquals(symbols.getIdentifierFieldOfTargetEntity(type), custom.getIdentifierFieldOfTargetEntity(type), type);
    }
  }

  @Test
  void usesTheDeclaredAnchorForEverySdkType() throws Exception {
    var version = new SdkVersion(VERSION);
    var nodes = SdkRepositoryFactory.getSdkNodeRepository(version, corpus.getSdkRoot());
    var fields = SdkRepositoryFactory.getSdkFieldRepository(version, corpus.getSdkRoot(), nodes);
    var entities = SdkRepositoryFactory.getSdkBusinessEntityRepository(version, corpus.getSdkRoot(), fields, nodes);
    for (var type : entities.getBusinessEntities().values()) {
      if (type.getNode() != null) {
        assertEquals(List.of(node(type.getNode().getId())), resolver.resolveAnchor(type.getId(), List.of()).fieldNotation(), type.getId());
      } else {
        assertEquals(SymbolResolutionException.ErrorCode.UNANCHORED_BUSINESS_ENTITY,
            assertThrows(SymbolResolutionException.class, () -> resolver.resolveAnchor(type.getId(), List.of())).getErrorCode());
      }
    }
  }

  @Test
  void usesTheSameReceiverInExpressionsTemplatesAndRules() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String scope = "Lot.procurementScope.title";
    String line = "WITH " + scope + " DISPLAY ${this.LotProcurementScope.Lot.identifier is present};";
    String idLine = line.replace(scope, "/BT-21-Lot").replace("this.LotProcurementScope.Lot.identifier", "BT-137-Lot");
    assertEquals(EfxTranslator.translateTemplate(deps, VERSION, idLine),
        EfxTranslator.translateTemplate(deps, VERSION, line));
    String rule = "---- STAGE 1a ----\nWITH " + scope + "\n    ASSERT this.LotProcurementScope.Lot.identifier is present AS ERROR R-K7P-M2Q FOR BT-137-Lot IN 1;";
    String idRule = rule.replace(scope, "/BT-21-Lot").replace("this.LotProcurementScope.Lot.identifier", "BT-137-Lot");
    assertEquals(EfxTranslator.translateRules(deps, VERSION, idRule),
        EfxTranslator.translateRules(deps, VERSION, rule));
    var source = "WITH " + scope + " COMPUTE this.LotProcurementScope.Lot.identifier";
    var rewritten = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.FIELD);
    assertEquals("WITH BT-21-Lot COMPUTE BT-137-Lot", rewritten);
    for (var expression : List.of(source, rewritten)) {
      assertEquals(Set.of(TITLE, LOT_ID, "ND-Lot"), EfxTranslator.extractComputeDependencies(deps, VERSION, expression));
    }
    assertEquals("WITH " + NAME + " COMPUTE this.Organisation.name",
        EfxTranslator.rewriteExpression(deps, VERSION, "WITH Organisation.name COMPUTE this.Organisation.name", Notation.FIELD));
  }

  @Test
  void diagnosesUnanchoredUnknownAndInvalidParentReferencesAtTheirUse() {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (var entry : Map.of("Address", SymbolResolutionException.ErrorCode.UNANCHORED_BUSINESS_ENTITY,
        "ImaginaryEntity", SymbolResolutionException.ErrorCode.UNKNOWN_SYMBOL).entrySet()) {
      var error = assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(deps, VERSION,
          "WITH notice COMPUTE " + entry.getKey()));
      assertEquals(entry.getValue(), error.getErrorCode());
      assertTrue(error.getMessage().contains("line 1:20"), error.getMessage());
    }
    var termsReview = List.of("lots", "tenderingTerms", "appealTerms");
    assertEquals(LOT_ID, resolver.resolveOwners(node("ND-LotReviewTerms"), termsReview,
        List.of("LotTenderingTerms", "Lot"), List.of("identifier")).target().symbol());
    assertEquals("BT-717-Lot", resolver.resolveOwners(node("ND-LotReviewTerms"), termsReview, List.of("LotTenderingTerms"),
        List.of("cleanVehiclesDirective")).target().symbol());
    var error = assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(deps, VERSION,
        "WITH notice.result.lotResults.lotReference COMPUTE this.LotResult.identifier"));
    assertEquals(SymbolResolutionException.ErrorCode.INVALID_STRUCTURAL_PARENT, error.getErrorCode());
  }

  @Test
  void bothSpellingsSelectTheSameFieldOccurrencesAsTheIdentifierPredicate() throws Exception {
    String source = BUYER_REFERENCE;
    String key = ORGANISATION_ID;
    String membership = NAME + "[" + key + " in /" + source + "]";
    var expected = evaluateEfx("WITH ND-Root COMPUTE " + membership);
    assertEquals(List.of("Alpha", "Beta"), expected);
    for (String expression : List.of("notice.buyers.name", source + " -> " + NAME)) {
      assertEquals(expected, evaluateEfx("WITH ND-Root COMPUTE " + expression), expression);
    }
    assertEquals(List.of("Beta"), evaluateEfx("WITH notice COMPUTE notice.buyers.name[at 2]"));
    assertEquals(List.of("Beta"), evaluateEfx("WITH notice COMPUTE notice.buyers.name["
        + key + " == 'ORG-0002']"));
    assertEquals(expected, evaluateEfx("WITH notice SELECT notice.buyers.name"));
    assertEquals(expected, evaluateEfx("WITH notice COMPUTE notice.buyers.name:rawValue"));
    assertEquals(List.of("ENG", "ENG"), evaluateEfx("WITH notice COMPUTE notice.buyers.name@languageID"));
    assertEquals(List.of("false"), evaluateEfx("WITH notice COMPUTE every text:$id in " + source
        + " satisfies ($id in /" + key + ")"));
  }

  @Test
  void equalNamesOnDifferentOrganisationsRemainSeparateFields() throws Exception {
    var document = processor.newDocumentBuilder().build(new StreamSource(new StringReader(
        notice.toString().replace(">Beta<", ">Alpha<"))));
    var noticeElement = xpath.evaluateSingle("/*", document);
    var deps = new SdkCorpusDependencyFactory(symbols);
    String reference = NAME + "[" + ORGANISATION_ID + " in /" + BUYER_REFERENCE + "]";
    var expected = xpath.evaluate(EfxTranslator.translateExpression(deps, VERSION,
        "WITH ND-Root SELECT " + reference), noticeElement).stream().toList();
    assertEquals(List.of("Alpha", "Alpha"), expected.stream().map(XdmItem::getStringValue).toList());
    assertNotEquals(expected.getFirst(), expected.getLast());
    for (String path : List.of("notice.buyers.name", BUYER_REFERENCE + " -> " + NAME)) {
      var actual = xpath.evaluate(EfxTranslator.translateExpression(deps, VERSION,
          "WITH ND-Root SELECT " + path), noticeElement).stream().toList();
      assertEquals(expected, actual, path);
    }
  }

  private static List<String> evaluateEfx(String efx) throws Exception {
    var script = EfxTranslator.translateExpression(new SdkCorpusDependencyFactory(symbols), VERSION,
        efx, EfxTranslatorOptions.DEFAULT);
    return xpath.evaluate(script, notice).stream().map(XdmItem::getStringValue).toList();
  }

  @Test
  void rewritesReferencesInsideExplicitLoopsWithoutCollapsingTheirIterations() throws Exception {
    var rewriter = new EfxReferenceRewriter(symbols,
        lexer -> TranslatorListener.parserOf(lexer, ThrowingErrorListener.INSTANCE));
    String prefix = "WITH ND-Root  COMPUTE ";
    String entity = "WITH notice  COMPUTE Buyer.name;";
    String arrow = prefix + BUYER_REFERENCE + " -> " + NAME + ";";
    String loop = prefix + "for text:$org-id in " + BUYER_REFERENCE + " return "
        + NAME + "[" + ORGANISATION_ID + " == $org-id];";
    var toEntityNotation = Notation.ENTITY;
    var toFieldNotation = Notation.FIELD;
    String rewrittenLoop = EfxTranslator.rewriteExpression(new SdkCorpusDependencyFactory(symbols),
        VERSION, loop, toEntityNotation);
    assertTrue(rewrittenLoop.contains("for text:$org-id in "), rewrittenLoop);
    assertEquals(arrow, rewriter.rewrite(entity, toFieldNotation));
    assertEquals(entity, rewriter.rewrite(arrow, toEntityNotation));
    for (var explicit : List.of(loop, rewrittenLoop, rewriter.rewrite(rewrittenLoop, toFieldNotation))) {
      assertEquals(List.of("Beta", "Alpha", "Beta"), evaluateEfx(explicit), explicit);
    }
    for (String other : List.of(
        prefix + NAME + "[" + ORGANISATION_ID + " in /" + BUYER_REFERENCE + "]",
        loop.replace(BUYER_REFERENCE, "$org-ids"), loop.replace(" return ", " return distinct "),
        loop.replace(" == ", " != "), loop.replace("$org-id]", "$another]"),
        loop.replace(ORGANISATION_ID, NAME),
        loop.replace(" == $org-id]", " == $org-id and TRUE]"),
        loop.replace("ND-Root", "ND-Lot"), loop.replace("];", "]:preferredLanguageText;"))) {
      String rewritten = rewriter.rewrite(other, toEntityNotation);
      if (other.contains("for text:")) {
        assertTrue(rewritten.contains("for text:$org-id in "), rewritten);
      } else {
        assertTrue(rewritten.contains(" in "), rewritten);
      }
      assertEquals(rewriter.rewrite(other, toFieldNotation), rewriter.rewrite(rewritten, toFieldNotation));
    }
    String absolute = "WITH notice.buyers COMPUTE notice.buyers.name";
    assertEquals(absolute, rewriter.rewrite(rewriter.rewrite(absolute, toFieldNotation), toEntityNotation));
  }

  @Test
  void navigationReadsInheritedFieldsAndLeavesLocalFieldsOnTheRole() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String context = "WITH ND-ContractingParty SELECT ";
    for (var member : Map.of("name", BUYER_REFERENCE + " -> " + NAME,
        "identifier", BUYER_REFERENCE + " -> " + ORGANISATION_ID,
        "buyerLegalType", "BT-11-Procedure-Buyer").entrySet()) {
      String entity = "WITH Buyer SELECT ." + member.getKey();
      String fields = context + member.getValue();
      assertEquals(fields, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
      assertEquals(EfxTranslator.translateExpression(deps, VERSION, fields),
          EfxTranslator.translateExpression(deps, VERSION, entity));
    }
    assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(deps, VERSION,
        context + BUYER_REFERENCE + " -> BT-11-Procedure-Buyer"));
  }

  @ParameterizedTest
  @CsvSource({
      "Lot,ND-Lot,.tenderingTerms.documentProviderParty[is Organisation].name,OPT-301-Lot-DocProvider -> BT-500-Organization-Company,2,First",
      "Lot,ND-Lot,.tenderingTerms.documentProviderParty[is Touchpoint].name,OPT-301-Lot-DocProvider -> BT-500-Organization-TouchPoint,1,Desk",
      "Tender,ND-LotTender,.lotReference[is Lot].identifier,BT-13714-Tender -> BT-137-Lot,1,LOT-0001",
      "Tender,ND-LotTender,.lotReference[is LotsGroup].identifier,BT-13714-Tender -> BT-137-LotsGroup,2,GLO-0001",
      "ChangedSection,ND-ChangedSection,.internalReference[is Lot].identifier,BT-13716-notice -> BT-137-Lot,4,LOT-0001",
      "ChangedSection,ND-ChangedSection,.internalReference[is Procedure].procedureType,BT-13716-notice -> BT-105-Procedure,2,open",
      "ChangedSection,ND-ChangedSection,.internalReference[is NoticeResult].totalValue,BT-13716-notice -> BT-161-NoticeResult,3,150",
      "Tender,ND-LotTender,.lotReference[is Lot].tenderingTerms.documentProviderParty[is Touchpoint].name,"
          + "BT-13714-Tender -> OPT-301-Lot-DocProvider -> BT-500-Organization-TouchPoint,1,Desk"
  })
  void aReferenceMatchesOnlyTheRequestedType(String entity, String node, String member, String arrows,
      int matchingOccurrence, String value) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    String source = "WITH " + entity + " SELECT " + member;
    String fields = "WITH " + node + " SELECT " + arrows;
    assertEquals(fields, EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.FIELD));
    assertEquals(source, EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY));
    assertEquals(extractor.extractDependencies(fields), extractor.extractDependencies(source));
    String script = deps.bodyAtOccurrence(VERSION, source);
    assertEquals(script, deps.bodyAtOccurrence(VERSION, fields));
    String mixed = "WITH " + node + " SELECT " + member;
    assertEquals(script, deps.bodyAtOccurrence(VERSION, mixed));
    assertEquals(extractor.extractDependencies(fields), extractor.extractDependencies(mixed));
    var input = retainedFixture("reference-targets.xml");
    for (String expression : List.of(source, fields, mixed)) {
      var standalone = EfxTranslator.translateExpression(deps, VERSION, expression);
      assertEquals(List.of(value), valuesAt(standalone, input), expression);
    }
    int occurrence = 0;
    for (var item : xpath.evaluate(symbols.getAbsolutePathOfNode(node).getScript(), input)) {
      var values = xpath.evaluate(script, item).stream().map(XdmItem::getStringValue).toList();
      assertEquals(++occurrence == matchingOccurrence ? List.of(value) : List.of(), values, source);
    }
    assertTrue(occurrence >= matchingOccurrence);
  }

  @ParameterizedTest
  @CsvSource({
      "BT-13716-notice, ChangedSection.internalReference",
      "BT-1501(p)-Contract, ModifiedSection.internalReference",
      "BT-786-Review, ReviewStatus.appealedSectionIdentifiers"
  })
  void aStoredIdentifierContinuesThePathAfterATypeFilter(String field, String path) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (var operation : List.of("COMPUTE", "SELECT")) {
      var original = "WITH ND-Root " + operation + " " + field + " -> " + BUYER_REFERENCE;
      var rewritten = EfxTranslator.rewriteExpression(deps, VERSION, original, Notation.ENTITY);
      assertEquals("WITH notice " + operation + " " + path + "[is Buyer]:identifier", rewritten);
      assertEquals(original, EfxTranslator.rewriteExpression(deps, VERSION, rewritten, Notation.FIELD));
      assertEquals(EfxTranslator.translateExpression(deps, VERSION, original),
          EfxTranslator.translateExpression(deps, VERSION, rewritten));
      assertEquals(EfxTranslator.extractComputeDependencies(deps, VERSION, original),
          EfxTranslator.extractComputeDependencies(deps, VERSION, rewritten));
    }
  }

  @Test
  void aBuyerIdentifierAfterATypeFilterRoundTripsInTemplatesAndRules() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var arrows = "BT-13716-notice -> " + BUYER_REFERENCE;
    var member = "ChangedSection.internalReference[is Buyer]:identifier";
    var template = "WITH ND-Root DISPLAY ${" + arrows + "};";
    var view = EfxTranslator.rewriteTemplate(deps, VERSION, template, Notation.ENTITY);
    assertTrue(view.contains(member), view);
    assertEquals(EfxTranslator.translateTemplate(deps, VERSION, template),
        EfxTranslator.translateTemplate(deps, VERSION, view));
    var rule = "---- STAGE 1a ----\nWITH ND-Root\n  ASSERT " + arrows
        + " is present AS ERROR R-X1Y-W2Z FOR BT-04-notice IN 1;";
    var rules = EfxTranslator.rewriteRules(deps, VERSION, rule, Notation.ENTITY);
    assertTrue(rules.contains(member), rules);
    assertEquals(EfxTranslator.translateRules(deps, VERSION, rule),
        EfxTranslator.translateRules(deps, VERSION, rules));
  }

  @Test
  void aBuyerSectionSelectsAllBuyersAndCanBeFilteredByTheirOwnOrganisation() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var input = retainedFixture("reference-targets.xml");
    var sections = xpath.evaluate("//efac:ChangedSection", input);
    String source = "WITH ChangedSection SELECT .internalReference[is Buyer]";
    String script = deps.bodyAtOccurrence(VERSION, source);
    assertEquals(xpath.evaluate("//cac:ContractingParty", input).stream().toList(),
        xpath.evaluate(script, sections.itemAt(0)).stream().toList());
    assertEquals(0, xpath.evaluate(script, sections.itemAt(1)).size());
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    assertEquals(Set.of("ND-Change", "ND-ChangedSection", "BT-13716-notice", "ND-ContractingParty"),
        extractor.extractDependencies(source));
    String lead = source + "[.isGroupLead].name";
    for (String expression : List.of(lead, EfxTranslator.rewriteExpression(deps, VERSION, lead, Notation.FIELD),
        EfxTranslator.rewriteExpression(deps, VERSION, lead, Notation.ENTITY))) {
      String selected = EfxTranslator.translateExpression(deps, VERSION, expression);
      assertEquals(List.of("Lead"), xpath.evaluate(selected, sections.itemAt(0)).stream()
          .map(XdmItem::getStringValue).toList());
    }
  }

  @ParameterizedTest
  @CsvSource({"Buyer,2", "Procedure,1", "NoticeResult,1", "Lot,1"})
  void changedSectionsAreValidSchematronContexts(String type, int occurrences) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var input = retainedFixture("reference-targets.xml");
    String rule = "---- STAGE 1m ----\nWITH ChangedSection.internalReference[is " + type + "]\n"
        + "  ASSERT TRUE AS ERROR R-AR0-OPR FOR BT-13716-notice IN *;";
    var fields = EfxTranslator.rewriteRules(deps, VERSION, rule, Notation.FIELD);
    for (var source : List.of(rule, fields, EfxTranslator.rewriteRules(deps, VERSION, fields, Notation.ENTITY))) {
      String sch = EfxTranslator.translateRules(deps, VERSION, source).get("static/validation-stage-1m.sch");
      var schema = processor.newDocumentBuilder().build(new StreamSource(new StringReader(sch)));
      assertEquals(java.util.Collections.nCopies(occurrences, true), assertionOutcomes(schema, "R-AR0-OPR", input));
    }
  }

  @Test
  void aReferenceWithSeveralTargetsRequiresAnAllowedTypeOrTheStoredIdentifier() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String provider = "WITH Lot SELECT .tenderingTerms.documentProviderParty";
    for (String suffix : List.of("", ".name", "[is Lot].identifier", "[at 1].name")) {
      var error = assertThrows(SymbolResolutionException.class,
          () -> EfxTranslator.translateExpression(deps, VERSION, provider + suffix));
      for (String suggestion : List.of("documentProviderParty[is Organisation]", "documentProviderParty[is Touchpoint]",
          "documentProviderParty:identifier")) {
        assertTrue(error.getMessage().contains(suggestion), error.getMessage());
      }
    }
    assertEquals("WITH ND-Lot SELECT OPT-301-Lot-DocProvider",
        EfxTranslator.rewriteExpression(deps, VERSION, provider + ":identifier", Notation.FIELD));
    assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(deps, VERSION,
        provider + ":identifier[is Touchpoint]"));
    assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(deps, VERSION,
        "WITH Tender SELECT .lotReference[is Part].identifier"));
    // The target field alone names a touchpoint. This path looks up its parent organisation first.
    String viaOrganisation = provider + "[is Organisation].touchpoints.name";
    var rewritten = EfxTranslator.rewriteExpression(deps, VERSION, viaOrganisation, Notation.FIELD);
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, viaOrganisation),
        EfxTranslator.translateExpression(deps, VERSION, rewritten));
    assertTrue(rewritten.contains("[is Organisation]"));
  }

  @Test
  void eachReferenceFieldChoosesItsOwnTarget() {
    var review = node("ND-LotReviewTerms");
    for (String id : List.of("OPT-301-Lot-ReviewOrg", "OPT-301-Lot-Mediator")) {
      var source = field(id);
      var fields = List.of(source, field(NAME));
      assertEquals(fields, resolver.resolveArrows(fields));
      assertThrows(SymbolResolutionException.class, () -> resolver.resolveArrows(List.of(review, source, field(NAME))));
      assertThrows(SymbolResolutionException.class, () -> resolver.resolveArrows(List.of(source, node(ORGANISATION))));
      var property = resolver.referenceFrom(source, field(NAME));
      assertEquals(node(ORGANISATION), property.node());
      assertEquals(ORGANISATION_ID, property.identifierField());
    }
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({
      "BT-13713-LotResult -> BT-137-Lot, LotResult.lotReference.identifier, BT-13713-LotResult -> BT-137-Lot",
      "BT-13713-LotResult -> BT-21-Lot, LotResult.lotReference.procurementScope.title, BT-13713-LotResult -> BT-21-Lot",
      "BT-13713-LotResult -> BT-137-Lot-Scheme, LotResult.lotReference.identifier@schemeName, BT-13713-LotResult -> BT-137-Lot@schemeName",
      "OPT-300-Procedure-Buyer -> BT-500-Organization-Company, Buyer.name, OPT-300-Procedure-Buyer -> BT-500-Organization-Company",
      "OPT-302-Organization -> BT-500-UBO, Organisation.ubos.familyName, OPT-302-Organization -> BT-500-UBO",
      "OPT-301-Lot-ReviewOrg -> BT-500-Organization-Company, "
          + "Lot.tenderingTerms.appealTerms.reviewOrganisation[is Organisation].name, OPT-301-Lot-ReviewOrg -> BT-500-Organization-Company",
      "OPT-301-Lot-Mediator -> BT-500-Organization-Company, "
          + "Lot.tenderingTerms.appealTerms.mediator[is Organisation].name, OPT-301-Lot-Mediator -> BT-500-Organization-Company",
      "BT-3202-Contract -> BT-720-Tender:publicationDate, Contract.tenderReferences.value:publicationDate, "
          + "BT-3202-Contract -> BT-720-Tender:publicationDate",
      "OPT-315-LotResult -> BT-3202-Contract -> BT-13714-Tender, LotResult.contractReferences.tenderReferences.lotReference:identifier, "
          + "OPT-315-LotResult -> BT-3202-Contract -> BT-13714-Tender",
      "BT-1501(c)-Contract -> BT-3202-Contract -> BT-13714-Tender -> OPT-301-Lot-AddInfo -> OPT-302-Organization -> BT-500-UBO, "
          + "ContractModification.tenderReferences.lotReference[is Lot].tenderingTerms.additionalInformationParty[is Organisation].ubos.familyName, "
          + "BT-1501(c)-Contract -> BT-3202-Contract -> BT-13714-Tender -> OPT-301-Lot-AddInfo -> OPT-302-Organization -> BT-500-UBO"
  })
  void arrowRewritesKeepTheSameAnchorAndRoute(String source, String entity, String fields) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var original = "WITH ND-Root SELECT " + source;
    var entities = EfxTranslator.rewriteExpression(deps, VERSION, original, Notation.ENTITY);
    assertEquals("WITH notice SELECT " + entity, entities);
    var canonical = EfxTranslator.rewriteExpression(deps, VERSION, entities, Notation.FIELD);
    assertEquals("WITH ND-Root SELECT " + fields, canonical);
    assertEquals(entities, EfxTranslator.rewriteExpression(deps, VERSION, canonical, Notation.ENTITY));
    var script = EfxTranslator.translateExpression(deps, VERSION, original);
    assertEquals(script, EfxTranslator.translateExpression(deps, VERSION, entities));
    assertEquals(script, EfxTranslator.translateExpression(deps, VERSION, canonical));
  }

  @ParameterizedTest
  @CsvSource({"R-MXA-BE0, ND-LocalLegalBasisNoID, localLegalBasesNoId, BT-01(f)-Procedure",
      "R-DEQ-WDO, ND-LocalLegalBasisWithID, localLegalBasesWithId, BT-01(d)-Procedure"})
  void aRuleWithAnImplicitNoticePreservesTheScopeOfItsContext(
      String ruleId, String node, String member, String field) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var original = sdkRuleBlock(ruleId);
    var expected = EfxTranslator.translateRules(deps, VERSION, original);
    for (boolean absolute : List.of(false, true)) {
      String ids = original.replace("WITH " + node, "WITH " + (absolute ? "/" : "") + node);
      String entity = original.replace("WITH " + node, "WITH " + (absolute ? "notice." : ".") + member)
          .replace("FOR " + field, "FOR .description");
      assertEquals(entity, EfxTranslator.rewriteRules(deps, VERSION, ids, Notation.ENTITY));
      assertEquals(ids, EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD));
      assertEquals(expected, EfxTranslator.translateRules(deps, VERSION, entity));
      assertEquals(expected, EfxTranslator.translateRules(deps, VERSION, ids));
    }
  }

  @ParameterizedTest
  @CsvSource({"ND-ProcedureProcurementScope, .procurementScope",
      "/ND-ProcedureProcurementScope, notice.procurementScope",
      "BT-03-notice, .formType", "/BT-03-notice, notice.formType",
      "ND-Lot, Lot", "/ND-Lot, notice.lots"})
  void standaloneAndTemplateHeadersPreserveTheScopeOfTheNoticeMember(String id, String member)
      throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ids = "WITH " + id + " SELECT " + id.replace("/", "");
    String entity = "WITH " + member + " SELECT this";
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, ids),
        EfxTranslator.translateExpression(deps, VERSION, entity));
    for (String binding : List.of("", "context:$item = ")) {
      String template = "WITH " + binding + id + "[at 1] DISPLAY Item;";
      String rewritten = "WITH " + binding + member + "[at 1] DISPLAY Item;";
      assertEquals(rewritten, EfxTranslator.rewriteTemplate(deps, VERSION, template, Notation.ENTITY));
      assertEquals(template, EfxTranslator.rewriteTemplate(deps, VERSION, rewritten, Notation.FIELD));
      assertEquals(EfxTranslator.translateTemplate(deps, VERSION, template),
          EfxTranslator.translateTemplate(deps, VERSION, rewritten));
    }
  }

  @Test
  void aRelativeArrowInTheHeaderDoesNotIntroduceAnAbsoluteReference() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var entities = EfxTranslator.rewriteExpression(deps, VERSION,
        "WITH BT-13713-LotResult -> BT-137-Lot SELECT this", Notation.ENTITY);
    assertEquals("WITH LotResult.lotReference.identifier SELECT this", entities);
    var fields = EfxTranslator.rewriteExpression(deps, VERSION, entities, Notation.FIELD);
    assertEquals("WITH BT-13713-LotResult -> BT-137-Lot SELECT BT-137-Lot", fields);
    assertEquals(entities, EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY));
  }

  @Test
  void compilesStructuralAndChainedNavigationFromTheDeclaredContext() throws Exception {
    assertEquals(List.of("competition"), evaluateEfx("WITH notice COMPUTE notice.formType"));
    assertEquals(List.of("Procurement-123"), evaluateEfx("WITH notice COMPUTE notice.procedureIdentifier"));
    assertThrows(SymbolResolutionException.class,
        () -> evaluateEfx("WITH notice COMPUTE ND-ProcedureTenderingProcess -> BT-04-notice"));
    var expected = List.of("One", "Two");
    assertEquals(expected, evaluateEfx("WITH notice COMPUTE notice.buyers.ubos.familyName"));
    assertEquals(expected, evaluateEfx("WITH notice COMPUTE " + BUYER_REFERENCE
        + " -> OPT-302-Organization -> BT-500-UBO"));
    var buyer = xpath.evaluateSingle("cac:ContractingParty[2]", notice);
    var deps = new SdkCorpusDependencyFactory(symbols);
    String local = "WITH ND-ContractingParty COMPUTE " + BUYER_REFERENCE + " -> " + NAME;
    assertEquals(List.of("Beta"), xpath.evaluate(deps.bodyAtOccurrence(VERSION, local),
        buyer).stream().map(XdmItem::getStringValue).toList());
    String absolute = "WITH notice.buyers COMPUTE notice.buyers.name";
    assertEquals(List.of("Alpha", "Beta"), xpath.evaluate(
        deps.bodyAtOccurrence(VERSION, absolute), buyer).stream().map(XdmItem::getStringValue).toList());
    assertThrows(SymbolResolutionException.class, () -> resolver.resolveArrows(List.of(node("ND-UBO"), field("BT-04-notice"))));
  }

  @Test
  void aNavigationPredicateReadsTheSourceFieldAndItsOwnLotResult() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var results = xpath.evaluate("//efac:LotResult", notice);
    assertEquals(3, results.size());
    for (String predicate : List.of("BT-142-LotResult == 'selec-w'", "this == 'LOT-0001'",
        "this == 'LOT-0001' and BT-142-LotResult == 'selec-w'")) {
      String navigation = LOT_REFERENCE + "[" + predicate + "] -> " + TITLE;
      String source = "WITH ND-LotResult COMPUTE " + navigation;
      String entity = "WITH LotResult COMPUTE " + navigation.replace("BT-142-LotResult", "LotResult.winnerChosen");
      assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.ENTITY));
      String fields = EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD);
      assertEquals(source.replace("this", LOT_REFERENCE), fields);
      String script = deps.bodyAtOccurrence(VERSION, source);
      assertEquals(script, deps.bodyAtOccurrence(VERSION, entity));
      assertEquals(script, deps.bodyAtOccurrence(VERSION, fields));
      assertEquals("Works", xpath.evaluateSingle(script, results.itemAt(1)).getStringValue());
      assertTrue(xpath.evaluate(script, results.itemAt(0)).isEmpty());
      var expected = new HashSet<>(Set.of("ND-LotResult", LOT_REFERENCE, "ND-Lot", LOT_ID, TITLE));
      if (predicate.contains("BT-142-LotResult")) {
        expected.add("BT-142-LotResult");
      }
      for (String expression : List.of(source, entity)) {
        assertEquals(expected, EfxTranslator.extractComputeDependencies(deps, VERSION, expression));
      }
    }
  }

  @Test
  void eachQualifiedOperandInAChainHasItsOwnContext() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String navigation = BUYER_REFERENCE + "[at 1][this == 'ORG-0001'] -> OPT-302-Organization"
        + "[this == 'UBO-0001'] -> BT-500-UBO";
    String source = "WITH ND-ContractingParty COMPUTE " + navigation;
    var entity = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.ENTITY);
    assertEquals("WITH Buyer COMPUTE " + navigation, entity);
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, source),
        EfxTranslator.translateExpression(deps, VERSION, entity));
    assertEquals(EfxTranslator.extractComputeDependencies(deps, VERSION, source),
        EfxTranslator.extractComputeDependencies(deps, VERSION, entity));
  }

  @Test
  void aRelativeLookupReadsOnlyTheCurrentOrganisationsReferences() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var organisations = xpath.evaluate(symbols.getAbsolutePathOfNode("ND-Organization").getScript(), notice);
    var spellings = List.of("WITH notice.organisations SELECT .ubos.familyName",
        "WITH ND-Organization SELECT OPT-302-Organization -> BT-500-UBO");
    var expected = List.of(List.of("One"), List.of("Two"), List.of());
    for (String spelling : spellings) {
      String script = deps.bodyAtOccurrence(VERSION, spelling);
      for (int i = 0; i < organisations.size(); i++) {
        assertEquals(expected.get(i), xpath.evaluate(script, organisations.itemAt(i)).stream()
            .map(XdmItem::getStringValue).toList(), spelling);
      }
    }
  }

  @Test
  void bothSpellingsCompileInTemplatesAndValidationRules() throws Exception {
    var dependencies = new SdkCorpusDependencyFactory(symbols);
    String entity = "notice.buyers.name";
    String arrow = "/" + BUYER_REFERENCE + " -> " + NAME;
    String template = """
        --- TEMPLATE notice ---
        WITH ND-Root DISPLAY ${count(notice.buyers.name)};
        --- MAIN ---
        INVOKE notice();
        """;
    for (String name : List.of("identifier", "notice", "of", "this", "Lot")) {
      String named = template.replace("TEMPLATE notice", "TEMPLATE " + name).replace("INVOKE notice", "INVOKE " + name);
      assertEquals(EfxTranslator.translateTemplate(dependencies, VERSION, named),
          EfxTranslator.translateTemplate(dependencies, VERSION, named.replace(entity, arrow)));
    }
    String rules = """
        ---- STAGE 1a ----
        WITH ND-Root
            ASSERT notice.buyers.name is present AS ERROR R-K7P-M2Q FOR BT-500-Organization-Company IN 1;
        """;
    assertEquals(EfxTranslator.translateRules(dependencies, VERSION, rules),
        EfxTranslator.translateRules(dependencies, VERSION, rules.replace(entity, arrow)));
  }

  @Test
  void selectingABuyerBeforeFollowingItsIdentityDiffersFromSelectingAName() throws Exception {
    String root = "WITH ND-Root COMPUTE ";
    String arrow = BUYER_REFERENCE + " -> " + NAME;
    checkRewrite("WITH notice COMPUTE Buyer.name", root + arrow, notice, List.of("Alpha", "Beta"));
    checkRewrite("WITH notice COMPUTE Buyer.name[at 1]", root + arrow + "[at 1]", notice, List.of("Alpha"));
    checkRewrite("WITH notice COMPUTE Buyer[at 1].name", root + "Buyer[at 1].name",
        notice, List.of());
    checkRewrite("WITH notice COMPUTE Buyer[at 3].name", root + "Buyer[at 3].name",
        notice, List.of("Alpha"));
    var second = xpath.evaluateSingle("cac:ContractingParty[2]", notice);
    checkRewriteAtOccurrence("WITH Buyer COMPUTE .name", "WITH ND-ContractingParty COMPUTE " + arrow,
        second, List.of("Beta"));
    checkRewrite("WITH notice COMPUTE Buyer[.buyerLegalType == 'body-pl'].name",
        root + "Buyer[BT-11-Procedure-Buyer == 'body-pl'].name",
        notice, List.of("Beta"));
    checkRewrite("WITH notice COMPUTE for context:$buyer in Buyer return $buyer.name",
        root + "for context:$buyer in ND-ContractingParty return $buyer::" + arrow,
        notice, List.of("Beta", "Alpha", "Beta"));
    for (String expression : List.of("for context:$n in notice return $n.buyers[at 3].name",
        "for context:$n in ND-Root return $n.buyers[at 3].name")) {
      assertEquals(List.of("Alpha"), evaluateEfx(root + expression), expression);
    }
  }

  private static void checkRewrite(String entity, String identifiers, XdmItem document, List<String> expected)
      throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    checkBothNotations(deps, entity, identifiers);
    for (String expression : List.of(entity, identifiers)) {
      var script = EfxTranslator.translateExpression(deps, VERSION, expression);
      assertEquals(expected, xpath.evaluate(script, document).stream().map(XdmItem::getStringValue).toList(), expression);
    }
  }

  private static void checkBothNotations(SdkCorpusDependencyFactory deps, String entity, String identifiers)
      throws Exception {
    assertEquals(identifiers, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, identifiers, Notation.ENTITY));
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, identifiers),
        EfxTranslator.translateExpression(deps, VERSION, entity), entity);
  }

  private static void checkRewriteAtOccurrence(String entity, String identifiers, XdmItem item, List<String> expected)
      throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    checkBothNotations(deps, entity, identifiers);
    for (String expression : List.of(entity, identifiers)) {
      String script = deps.bodyAtOccurrence(VERSION, expression);
      assertEquals(expected, xpath.evaluate(script, item).stream().map(XdmItem::getStringValue).toList(), expression);
    }
  }

  /** Moving a predicate can change XPath syntax. Compare the selected values and
   * require the reverse pass to recover the exact field expression. */
  private static void checkFieldPredicate(String fields, String entity, XdmItem item, List<String> expected)
      throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    assertEquals(entity, deps.simplifyExpression(VERSION, fields, Notation.ENTITY));
    assertEquals(fields, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    assertEquals(fields, deps.simplifyExpression(VERSION, entity, Notation.FIELD));
    for (String expression : List.of(fields, entity)) {
      var script = deps.bodyAtOccurrence(VERSION, expression);
      assertEquals(expected, xpath.evaluate(script, item).stream().map(XdmItem::getStringValue).toList(), expression);
    }
  }

  @Test
  void nestedOrganisationContextKeepsTheSelectedOccurrence() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var organisations = xpath.evaluate(symbols.getAbsolutePathOfNode("ND-Organization").getScript(), notice);
    for (var org : organisations) {
      for (String selection : List.of("WITH ND-Organization SELECT ND-Organization",
          "WITH notice.organisations SELECT this")) {
        assertEquals(List.of(org), xpath.evaluate(deps.bodyAtOccurrence(VERSION, selection), org)
            .stream().toList(), selection);
      }
    }
    String ids = "WITH /ND-Organization DISPLAY Organisations;\n  WITH ND-Organization DISPLAY ${" + NAME + "};";
    String entity = "WITH notice.organisations DISPLAY Organisations;\n  WITH this DISPLAY ${.name};";
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
  }

  @ParameterizedTest
  @CsvSource({"EconomicOperator,BuyerOrganisation,1", "BuyerOrganisation,EconomicOperator,0 1"})
  void siblingRolesAreCheckedOnTheSameOrganisation(String outer, String inner, String expected) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var entity = "WITH " + outer + " COMPUTE count(" + inner + ")";
    var fields = "WITH ND-Organization[is " + outer + "] COMPUTE count(ND-Organization[is " + inner + "])";
    // Alpha is only a buyer. Beta is both a buyer and an economic operator.
    assertEquals(List.of(expected.split(" ")), evaluateEfx(entity));
    assertEquals(fields, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    for (var source : List.of(entity, fields)) {
      var rewritten = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.ENTITY);
      assertEquals(entity, rewritten);
      assertEquals(entity, deps.simplifyExpression(VERSION, source, Notation.ENTITY));
      assertEquals(EfxTranslator.translateExpression(deps, VERSION, source),
          EfxTranslator.translateExpression(deps, VERSION, rewritten));
      assertEquals(EfxTranslator.extractComputeDependencies(deps, VERSION, source),
          EfxTranslator.extractComputeDependencies(deps, VERSION, rewritten));
    }
    var invalid = "WITH " + outer + " COMPUTE count(this[is " + inner + "])";
    var ex = assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.translateExpression(deps, VERSION, invalid));
    assertEquals(SymbolResolutionException.ErrorCode.INVALID_ROLE_FILTER, ex.getErrorCode());
  }

  @Test
  void siblingRoleReferencesKeepTheirMembersAndScope() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var source = "WITH EconomicOperator SELECT BuyerOrganisation.name";
    var explicit = "WITH EconomicOperator SELECT ND-Organization[is BuyerOrganisation]";
    var rewritten = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.ENTITY);
    assertEquals(source, rewritten);
    assertEquals(List.of("Beta"), evaluateEfx(rewritten));
    assertEquals("WITH EconomicOperator SELECT BuyerOrganisation",
        EfxTranslator.rewriteExpression(deps, VERSION, explicit, Notation.ENTITY));
    assertEquals(List.of("2"), evaluateEfx("WITH EconomicOperator COMPUTE count(notice.organisations[is BuyerOrganisation])"));
  }

  @Test
  void aSiblingRoleAfterAnotherQualifierRetainsTheOriginalNodeType() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String selection : List.of("[at 1]", "[TRUE]")) {
      var source = "WITH EconomicOperator SELECT ND-Organization" + selection + "[is BuyerOrganisation]";
      var rewritten = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.ENTITY);
      assertEquals("WITH EconomicOperator SELECT Organisation" + selection + "[is BuyerOrganisation]", rewritten);
      assertEquals(EfxTranslator.translateExpression(deps, VERSION, source),
          EfxTranslator.translateExpression(deps, VERSION, rewritten));
      assertEquals(EfxTranslator.extractComputeDependencies(deps, VERSION, source),
          EfxTranslator.extractComputeDependencies(deps, VERSION, rewritten));
    }
  }

  @Test
  void choosingAReferenceTargetKeepsTheCurrentOccurrenceSpelling() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var entity = "WITH Tender.lotReference[is Lot] SELECT this";
    var fields = EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD);
    assertEquals("WITH Tender.lotReference[is Lot] SELECT ND-Lot", fields);
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY));
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, entity),
        EfxTranslator.translateExpression(deps, VERSION, fields));
  }

  @Test
  void templatesAndRulesCanTestAnotherRoleOfTheCurrentOrganisation() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String view = "WITH EconomicOperator DISPLAY ${count(BuyerOrganisation)};";
    String rules = "---- STAGE 1a ----\nWITH EconomicOperator\n"
        + "  ASSERT BuyerOrganisation is present AS ERROR R-X1Y-W2Z FOR .identifier IN 1;";
    var fields = EfxTranslator.rewriteRules(deps, VERSION, rules, Notation.FIELD);
    var template = EfxTranslator.rewriteTemplate(deps, VERSION, view, Notation.FIELD);
    assertEquals(view, EfxTranslator.rewriteTemplate(deps, VERSION, template, Notation.ENTITY));
    assertEquals(rules, EfxTranslator.rewriteRules(deps, VERSION, fields, Notation.ENTITY));
    assertEquals(EfxTranslator.translateTemplate(deps, VERSION, view),
        EfxTranslator.translateTemplate(deps, VERSION, template));
    assertEquals(EfxTranslator.translateRules(deps, VERSION, rules),
        EfxTranslator.translateRules(deps, VERSION, fields));
    var extractor = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    assertEquals(extractor.extractDependencyGraph(rules).toJson(), extractor.extractDependencyGraph(fields).toJson());
  }

  @Test
  void subtypeAnchorsHaveTheSameMeaningAsExplicitRoleFilters() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    for (var type : List.of("BuyerOrganisation", "EconomicOperator")) {
      for (var expression : List.of("count(%)", "%.name", "%[at 1].identifier",
          "for context:$org in % return $org.name")) {
        String source = "WITH notice COMPUTE " + expression;
        String implicit = source.replace("%", type);
        String explicit = source.replace("%", "Organisation[is " + type + "]");
        String identifiers = EfxTranslator.rewriteExpression(deps, VERSION, implicit, Notation.FIELD);
        if (expression.startsWith("%")) {
          String header = expression.startsWith("%[") ? "WITH ND-Root" : "WITH notice";
          assertEquals(implicit.replace("WITH notice", header), identifiers);
        } else {
          assertTrue(identifiers.contains("ND-Organization[is " + type + "]"), identifiers);
        }
        assertEquals(implicit, EfxTranslator.rewriteExpression(deps, VERSION, identifiers, Notation.ENTITY));
        for (String equivalent : List.of(explicit, identifiers)) {
          assertEquals(EfxTranslator.translateExpression(deps, VERSION, equivalent),
              EfxTranslator.translateExpression(deps, VERSION, implicit), implicit);
          assertEquals(extractor.extractDependencies(equivalent), extractor.extractDependencies(implicit), equivalent);
        }
      }
    }
    assertEquals(List.of("3"), evaluateEfx("WITH notice COMPUTE count(Organisation)"));
    assertEquals(List.of("2"), evaluateEfx("WITH notice COMPUTE count(BuyerOrganisation)"));
    assertEquals(List.of("1"), evaluateEfx("WITH notice COMPUTE count(EconomicOperator)"));
    assertEquals(List.of("Alpha", "Beta"), evaluateEfx("WITH notice COMPUTE BuyerOrganisation.name"));
    assertEquals(List.of("Beta"), evaluateEfx("WITH notice COMPUTE EconomicOperator.name"));
    assertEquals(List.of(), evaluateEfx("WITH notice SELECT BuyerOrganisation[of 'ORG-0003'].name"));
  }

  @Test
  void anUnqualifiedFieldMustNotGainABuyerFilterInValidation() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var fixture = Files.readString(Path.of(this.getClass().getResource("SdkBusinessEntityResolverTest/notice.xml").toURI()));
    String flag = "<efbc:GroupLeadIndicator>true</efbc:GroupLeadIndicator>";
    // Both ORG-0001 and ORG-0003 have the flag. Only the former is a buyer.
    var document = processor.newDocumentBuilder().build(new StreamSource(new StringReader(
        fixture.replaceFirst("<efac:Organization>", "<efac:Organization>" + flag)
            .replace("<efac:Organization><efac:Company>", "<efac:Organization>" + flag + "<efac:Company>"))));
    String fields = this.sdkAssertion("R-LYL-6W2");
    String entity = EfxTranslator.rewriteRules(deps, VERSION, fields, Notation.ENTITY);
    assertTrue(entity.contains("Organisation.identifier[OPP-050-Organization == TRUE]"), entity);
    String canonical = EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD);
    assertEquals(fields, canonical);
    String buyers = entity.replace("Organisation.identifier[OPP-050-Organization == TRUE]",
        "BuyerOrganisation[.isGroupLead]");
    assertNotEquals(entity, buyers);
    for (String source : List.of(fields, entity, canonical, buyers)) {
      var scheme = EfxTranslator.translateRules(deps, VERSION, source).get("static/validation-stage-5-1.sch");
      var schema = processor.newDocumentBuilder().build(new StreamSource(new StringReader(scheme)));
      assertEquals(List.of(source.equals(buyers)), assertionOutcomes(schema, "R-LYL-6W2", document));
    }
  }

  @Test
  void subtypeSelectionAppliesInTemplatesRulesAndTheirDependencies() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String view = "WITH BuyerOrganisation DISPLAY ${.isGroupLead is present};";
    String rules = "---- STAGE 1m ----\nWITH BuyerOrganisation\n"
        + "  ASSERT .isGroupLead AS ERROR R-AR0-OPR FOR .isGroupLead IN *;";
    String fields = EfxTranslator.rewriteRules(deps, VERSION, rules, Notation.FIELD);
    String template = EfxTranslator.rewriteTemplate(deps, VERSION, view, Notation.FIELD);
    assertTrue(fields.contains("WITH ND-Organization[is BuyerOrganisation]"), fields);
    assertTrue(template.contains("WITH ND-Organization[is BuyerOrganisation]"), template);
    assertEquals(view, EfxTranslator.rewriteTemplate(deps, VERSION, template, Notation.ENTITY));
    assertEquals(rules, EfxTranslator.rewriteRules(deps, VERSION, fields, Notation.ENTITY));
    assertEquals(EfxTranslator.translateRules(deps, VERSION, fields), EfxTranslator.translateRules(deps, VERSION, rules));
    assertEquals(EfxTranslator.translateTemplate(deps, VERSION, template), EfxTranslator.translateTemplate(deps, VERSION, view));
    var extractor = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    assertEquals(extractor.extractDependencyGraph(fields).toJson(), extractor.extractDependencyGraph(rules).toJson());
  }

  @Test
  void pairedFieldsHaveTheSameDateTimeAndDependenciesInBothNotations() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    for (String member : List.of("dispatchDate", "dispatchTime")) {
      String entity = "WITH notice COMPUTE ." + member + ":dateTime";
      String fields = EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD);
      assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY));
      assertEquals(EfxTranslator.translateExpression(deps, VERSION, fields),
          EfxTranslator.translateExpression(deps, VERSION, entity));
      assertEquals(Set.of("BT-05(a)-notice", "BT-05(b)-notice"), extractor.extractDependencies(entity));
    }
  }

  @Test
  void anchoredRoleFieldsReadMatchingOrganisationOccurrencesInDocumentOrder() throws Exception {
    String flag = "WITH notice SELECT BuyerOrganisation.isAcquiringCpb";
    // A field alone would lose the implicit role filter.
    checkRewrite(flag, flag,
        notice, List.of("false", "true"));
    for (int index : List.of(1, 2)) {
      checkRewrite("WITH notice SELECT BuyerOrganisation[at " + index + "].isAcquiringCpb",
          "WITH ND-Root SELECT BuyerOrganisation[at " + index + "].isAcquiringCpb",
          notice, List.of(index == 1 ? "false" : "true"));
    }
    checkRewrite("WITH notice SELECT BuyerOrganisation[of 'ORG-0002'].isAcquiringCpb",
        "WITH ND-Root SELECT BuyerOrganisation[of 'ORG-0002'].isAcquiringCpb", notice, List.of("true"));
    var deps = new SdkCorpusDependencyFactory(symbols);
    // A filtered header selects the occurrences for which to evaluate the body.
    String header = "WITH BuyerOrganisation.isAcquiringCpb SELECT ";
    for (String operand : List.of("this", "this.BuyerOrganisation.name")) {
      var expression = header + operand;
      var fields = EfxTranslator.rewriteExpression(deps, VERSION, expression, Notation.FIELD);
      assertTrue(fields.startsWith(header), fields);
      var expected = operand.equals("this") ? List.of("false", "true") : List.of("Alpha", "Beta");
      for (String source : List.of(expression, fields)) {
        var path = EfxTranslator.translateExpression(deps, VERSION, source);
        assertEquals(expected, xpath.evaluate(path, notice).stream().map(XdmItem::getStringValue).toList(), source);
      }
    }
    // A flag on an organisation cannot recover which buyer referred to it.
    assertEquals(SymbolResolutionException.ErrorCode.INVALID_STRUCTURAL_PARENT,
        assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(deps, VERSION,
            "WITH BuyerOrganisation.isAcquiringCpb SELECT this.Buyer.buyerLegalType")).getErrorCode());
    String viaBuyer = EfxTranslator.translateExpression(deps, VERSION, "WITH notice SELECT Buyer.isAcquiringCpb");
    assertEquals(List.of("false", "true"),
        xpath.evaluate(viaBuyer, notice).stream().map(XdmItem::getStringValue).toList());
    assertEquals(List.of(DataElement.field("OPP-052-Organization")), resolver.resolveAnchor("BuyerOrganisation", List.of("isAcquiringCpb")).fieldNotation());
    assertThrows(SymbolResolutionException.class,
        () -> resolver.resolveAnchor("BuyerOrganisation", List.of("entityActivity")));
    assertEquals("WITH notice COMPUTE BT-165-Organization-Company", EfxTranslator.rewriteExpression(deps, VERSION,
        "WITH ND-Root COMPUTE BT-165-Organization-Company", Notation.ENTITY));
  }

  @Test
  void anUnboundNodeCanSelectItsCurrentOccurrence() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String context = "WITH ND-OptionsAndRenewals SELECT ";
    String ids = context + "ND-OptionsAndRenewals";
    String absolute = context + "/ND-OptionsAndRenewals";
    String entity = context + "this";
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    assertEquals(absolute, EfxTranslator.rewriteExpression(deps, VERSION, absolute, Notation.ENTITY));

    var document = processor.newDocumentBuilder().build(new StreamSource(new StringReader("""
        <notice xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
          <cac:ProcurementProjectLot><cbc:ID schemeName="Lot">LOT-0001</cbc:ID>
            <cac:ProcurementProject><cac:ContractExtension/></cac:ProcurementProject></cac:ProcurementProjectLot>
          <cac:ProcurementProjectLot><cbc:ID schemeName="Lot">LOT-0002</cbc:ID>
            <cac:ProcurementProject><cac:ContractExtension/></cac:ProcurementProject></cac:ProcurementProjectLot>
        </notice>""")));
    var options = xpath.evaluate("//cac:ContractExtension", document);
    assertEquals(2, options.size());
    for (var selected : options) {
      for (var relative : List.of(ids, entity)) {
        var path = deps.bodyAtOccurrence(VERSION, relative);
        assertEquals(List.of(selected), xpath.evaluate(path, selected).stream().toList());
      }
      assertEquals(options.stream().toList(), xpath.evaluate(
          EfxTranslator.translateExpression(deps, VERSION, absolute), selected).stream().toList());
    }

    String outer = "WITH /ND-OptionsAndRenewals[BT-54-Lot is present] DISPLAY options;\n  WITH ";
    String line = " DISPLAY description;";
    assertEquals(outer.replace("BT-54-Lot", "Lot.procurementScope.optionsDescription") + "this" + line, EfxTranslator.rewriteTemplate(deps, VERSION,
        outer + "ND-OptionsAndRenewals" + line, Notation.ENTITY));
    assertEquals(outer + "ND-OptionsAndRenewals" + line, EfxTranslator.rewriteTemplate(deps, VERSION,
        outer + "this" + line, Notation.FIELD));
  }

  @Test
  void auctionRulesKeepLocalLanguagesAndCanReadTheNoticeLanguage() throws Exception {
    var document = processor.newDocumentBuilder().build(new StreamSource(new StringReader("""
        <notice xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
          <cbc:NoticeLanguageCode>ENG</cbc:NoticeLanguageCode>
          <cac:ProcurementProjectLot><cbc:ID schemeName="Lot">LOT-0001</cbc:ID><cac:TenderingProcess>
            <cac:AuctionTerms><cbc:Description languageID="ENG">First</cbc:Description></cac:AuctionTerms>
          </cac:TenderingProcess></cac:ProcurementProjectLot>
          <cac:ProcurementProjectLot><cbc:ID schemeName="Lot">LOT-0002</cbc:ID><cac:TenderingProcess>
            <cac:AuctionTerms><cbc:Description languageID="ENG">Second</cbc:Description>
              <cbc:Description languageID="ENG">Duplicate</cbc:Description></cac:AuctionTerms>
          </cac:TenderingProcess></cac:ProcurementProjectLot>
        </notice>""")));
    var auctions = xpath.evaluate("//cac:AuctionTerms", document);
    assertEquals(2, auctions.size());
    var deps = new SdkCorpusDependencyFactory(symbols);
    String context = "WITH ND-AuctionTerms COMPUTE ";
    String local = context + "BT-122-Lot-Language has no duplicates";
    String official = context + "BT-702(a)-notice";
    String entity = context + "this.LotTenderingProcess.Lot.Notice.officialLanguages";
    String languages = context + "Lot.tenderingProcess.auctionDescription@languageID has no duplicates";
    assertEquals(languages, EfxTranslator.rewriteExpression(deps, VERSION, local, Notation.ENTITY));
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, official, Notation.ENTITY));
    for (int i = 0; i < auctions.size(); i++) {
      var auction = auctions.itemAt(i);
      checkRewriteAtOccurrence(entity, official, auction, List.of("ENG"));
      checkRewriteAtOccurrence(context + "notice.officialLanguages", context + "/BT-702(a)-notice", auction, List.of("ENG"));
      checkRewriteAtOccurrence(languages, context + "BT-122-Lot@languageID has no duplicates", auction, List.of(Boolean.toString(i == 0)));
      assertEquals("ENG", xpath.evaluateSingle(deps.bodyAtOccurrence(VERSION, official), auction).getStringValue());
      assertEquals(Boolean.toString(i == 0),
          xpath.evaluateSingle(deps.bodyAtOccurrence(VERSION, local), auction).getStringValue());
    }
  }

  @Test
  void rewritesOnlyTheUnqualifiedDefaultDisplayOfTheCurrentField() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ids = "WITH /BT-720-Tender-Currency DISPLAY ${BT-720-Tender-Currency} #{{BT-720-Tender-Currency}};";
    String entity = "WITH notice.result.tenders.value@currencyID DISPLAY $value #value;";
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION,
        EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD), Notation.ENTITY));
    assertEquals(EfxTranslator.translateTemplate(deps, VERSION, ids), EfxTranslator.translateTemplate(deps, VERSION, entity));
    String formatted = "WITH /BT-720-Tender DISPLAY ${BT-720-Tender|2};";
    String formattedEntity = "WITH notice.result.tenders.value DISPLAY ${this|2};";
    assertEquals(formattedEntity, EfxTranslator.rewriteTemplate(deps, VERSION, formatted, Notation.ENTITY));
    assertEquals(formatted, EfxTranslator.rewriteTemplate(deps, VERSION, formattedEntity, Notation.FIELD));
  }

  @Test
  void rewritesOperandsRegardlessOfTheSurroundingExpression() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String pattern : List.of("%", "(%)", "% + 1", "% >= 0", "(% >= 0) and TRUE",
        "if TRUE then % else 1", "[%, 1]", "some number:$n in [%] satisfies $n >= 0",
        "for number:$n in [%] return $n", "%:rawValue")) {
      String ids = "WITH ND-Root COMPUTE " + pattern.replace("%", "/BT-31-Procedure");
      String entity = "WITH notice COMPUTE " + pattern.replace("%", "notice.lotsMaximumAllowed");
      assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, ids, Notation.ENTITY));
      assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
      assertEquals(evaluateEfx(ids), evaluateEfx(entity), pattern);
    }
    checkRewrite("WITH notice COMPUTE count(Organisation.name[TRUE])",
        "WITH ND-Root COMPUTE count(" + NAME + "[TRUE])", notice, List.of("4"));
    checkRewrite("WITH notice COMPUTE for context:$n in this, context:$org in $n.organisations "
        + "return count($org.name)",
        "WITH ND-Root COMPUTE for context:$n in ND-Root, context:$org in $n::ND-Organization "
        + "return count($org::" + NAME + ")", notice, List.of("1", "1", "2"));
  }

  @Test
  void aSelectorCanUseAContextVariableAlreadyInScope() throws Exception {
    // Standalone parameters are values. Supply the enclosing context as a template line would.
    var deps = new SdkCorpusDependencyFactory(symbols);
    var script = deps.createScriptGenerator(VERSION, "", EfxTranslatorOptions.DEFAULT);
    var translator = new EfxExpressionTranslatorV2(symbols, script, ThrowingErrorListener.INSTANCE, translation -> {
      var lot = new Context.NodeContext("ND-Lot", symbols.getAbsolutePathOfNode("ND-Lot"));
      var variable = new Variable("lot", lot.absolutePath().asScalar(), script.composeVariableReference("lot", NodePath.class));
      translation.stack().declareIdentifier(variable);
      translation.efxContext().declareContextVariable(variable, lot);
      return new EfxExpressionVisitor(translation);
    });
    assertEquals("(/*)/($lot)", translator.translateExpression("WITH notice SELECT $lot"));
    assertEquals("($lot)/(cbc:ID)", translator.translateExpression("WITH $lot SELECT .identifier"));
  }

  @Test
  void rewritesAParameterisedSelectorWithoutEvaluatingItsParameters() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ids = "WITH ND-Root, text:$key SELECT " + NAME + "[" + ORGANISATION_ID + " == $key]@languageID;";
    String entity = "WITH notice, text:$key SELECT Organisation[of $key].name@languageID;";
    assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    var expanded = EfxTranslator.rewriteExpression(deps, VERSION, ids, Notation.ENTITY);
    assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, expanded, Notation.FIELD));
    var attributes = xpath.evaluate("//cbc:Name[. = ('Unrelated', 'Trois')]/@languageID", notice);
    for (String source : List.of(ids, entity, expanded)) {
      var script = EfxTranslator.translateExpression(deps, VERSION, source, "'ORG-0003'");
      assertEquals(attributes.stream().toList(), xpath.evaluate(script, notice).stream().toList());
    }
    var buyerNames = BUYER_REFERENCE + " -> " + NAME;
    checkRewrite("WITH notice SELECT Buyer.name@languageID",
        "WITH ND-Root SELECT " + buyerNames + "@languageID", notice, List.of("ENG", "ENG"));
    var nodeAttribute = EfxTranslator.translateExpression(deps, VERSION,
        "WITH notice SELECT notice.organisations@languageID");
    assertTrue(nodeAttribute.endsWith("/@languageID)"), nodeAttribute);
    assertEquals(0, xpath.evaluate(nodeAttribute, notice).size());
  }

  @Test
  void anAnchorAndItsNoticePathHaveOneCanonicalSpelling() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String member : List.of("Lot.identifier", "LotResult.lotReference:identifier[of 'LOT-0002']",
        "Organisation.name", "Buyer.name", "BuyerOrganisation[of 'ORG-0002'].isAcquiringCpb")) {
      String source = "WITH notice SELECT " + member;
      String fields = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.FIELD);
      String entity = EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY);
      assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.ENTITY), source);
      assertEquals(fields, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD), source);
      assertEquals(EfxTranslator.translateExpression(deps, VERSION, source),
          EfxTranslator.translateExpression(deps, VERSION, fields), source);
    }
  }

  @Test
  void theNoticeAnchorAndCurrentNoticeAlwaysSelectTheSameLots() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var lots = xpath.evaluate(symbols.getAbsolutePathOfNode("ND-Lot").getScript(), notice);
    var expected = xpath.evaluate(symbols.getAbsolutePathOfField(LOT_ID).getScript(), notice).stream().toList();
    assertEquals(2, expected.size());
    String byType = "WITH Lot SELECT Notice.lots.identifier";
    String byRoot = "WITH Lot SELECT notice.lots.identifier";
    String ids = "WITH ND-Lot SELECT /BT-137-Lot";
    for (var source : List.of(byType, byRoot, ids)) {
      var script = deps.bodyAtOccurrence(VERSION, source);
      assertEquals(symbols.getAbsolutePathOfField(LOT_ID).getScript(), script);
      for (var lot : lots) {
        assertEquals(expected, xpath.evaluate(script, lot).stream().toList());
      }
      assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.FIELD));
      assertEquals(byRoot, EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.ENTITY));
    }
    for (var root : List.of("Notice", "notice")) {
      String indexed = "WITH Lot SELECT " + root + ".lots[at 2].identifier";
      String script = EfxTranslator.translateExpression(deps, VERSION, indexed);
      assertEquals(List.of(expected.getLast()), xpath.evaluate(script, lots.itemAt(0)).stream().toList());
      assertEquals("WITH ND-Lot SELECT " + root + ".lots[at 2].identifier",
          EfxTranslator.rewriteExpression(deps, VERSION, indexed, Notation.FIELD));
      assertThrows(TypeMismatchException.class, () -> EfxTranslator.translateExpression(deps, VERSION,
          "WITH Lot COMPUTE " + root + ".lots.identifier == 'LOT-0002'"));
      assertEquals(List.of("2"), evaluateEfx("WITH notice COMPUTE count(Lot[count(" + root + ".lots.identifier) == 2])"));
    }
  }

  @Test
  void bothNoticeSpellingsKeepAbsoluteSelectionsInRulesAndTemplates() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String rules = """
        --- STAGE 1a ---
        WITH ND-Lot
          ASSERT count(/BT-137-Lot) == 2 AS ERROR R-K7P-M2Q FOR BT-137-Lot IN 1;
        """;
    String template = """
        WITH ND-Lot DISPLAY ${count(/BT-137-Lot)};
          WITH /ND-Lot DISPLAY ${BT-137-Lot};
        """;
    for (var root : List.of("Notice", "notice")) {
      var rule = rules.replace("/BT-137-Lot", root + ".lots.identifier");
      var view = template.replace("/BT-137-Lot", root + ".lots.identifier").replace("/ND-Lot", root + ".lots");
      assertEquals(rules, EfxTranslator.rewriteRules(deps, VERSION, rule, Notation.FIELD));
      assertEquals(template, EfxTranslator.rewriteTemplate(deps, VERSION, view, Notation.FIELD));
      assertEquals(EfxTranslator.translateRules(deps, VERSION, rules), EfxTranslator.translateRules(deps, VERSION, rule));
      assertEquals(EfxTranslator.translateTemplate(deps, VERSION, template), EfxTranslator.translateTemplate(deps, VERSION, view));
    }
  }

  @Test
  void anOrganisationSelectsItsOwnTouchpointsFromOneTouchpoint() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var points = xpath.evaluate(symbols.getAbsolutePathOfNode("ND-Touchpoint").getScript(), notice);
    assertEquals(4, points.size());
    var current = points.itemAt(2);
    var expected = xpath.evaluate("../efac:TouchPoint/cac:PartyIdentification/cbc:ID", current).stream().toList();
    assertEquals(2, expected.size());
    String entity = "WITH Touchpoint SELECT Organisation.touchpoints.identifier";
    var allTouchpoints = deps.bodyAtOccurrence(VERSION, entity);
    for (var source : List.of(entity, "WITH Touchpoint SELECT this.Organisation.touchpoints.identifier")) {
      var script = deps.bodyAtOccurrence(VERSION, source);
      assertEquals(expected, xpath.evaluate(script, current).stream().toList(), source);
      assertEquals(allTouchpoints, script);
      String rewrite = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.FIELD);
      assertFalse(rewrite.contains("->"), rewrite);
      assertEquals(script, deps.bodyAtOccurrence(VERSION, rewrite));
    }
    String local = "WITH ND-Touchpoint SELECT OPT-201-Organization-TouchPoint";
    var rewritten = EfxTranslator.rewriteExpression(deps, VERSION, local, Notation.ENTITY);
    assertEquals(List.of(expected.getFirst()), xpath.evaluate(
        deps.bodyAtOccurrence(VERSION, rewritten), current).stream().toList());
  }

  @Test
  void followingAReferencePreservesTheOuterLookupKey() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var results = xpath.evaluate(symbols.getAbsolutePathOfNode("ND-LotResult").getScript(), notice);
    var expected = List.of(List.of("LOT-0002"), List.of("LOT-0001"), List.of("LOT-0002"));
    var path = "notice.result.lotResults[of .identifier].lotReference.identifier";
    for (String operation : List.of("COMPUTE", "SELECT")) {
      var source = "WITH LotResult " + operation + " " + path;
      var fields = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.FIELD);
      // Selecting the stored lot ID can match several results. They refer to the same physical lot.
      var arrow = "WITH ND-LotResult " + operation + " /BT-13713-LotResult[of BT-13713-LotResult] -> BT-137-Lot";
      for (String expression : List.of(source, fields, arrow)) {
        assertEquals(expected, valuesPerContext(expression, results), expression);
        var standalone = EfxTranslator.translateExpression(deps, VERSION, expression);
        var ids = operation.equals("COMPUTE") ? List.of("LOT-0002", "LOT-0001", "LOT-0002") : List.of("LOT-0001", "LOT-0002");
        assertEquals(ids, valuesAt(standalone, notice.getRoot()), expression);
      }
    }
    // The full lookup and the two steps with an explicit binding must reach the same lots.
    assertEquals(expected, valuesPerContext("WITH ND-LotResult COMPUTE "
        + "for context:$r in /ND-LotResult[of OPT-322-LotResult] return $r::BT-13713-LotResult -> BT-137-Lot", results));
  }

  @Test
  void templateValuesAndAssertionsKeepTheLotResultAsTheLookupContext() throws Exception {
    var path = "notice.result.lotResults[of .identifier].lotReference.identifier";
    var display = display("WITH LotResult DISPLAY ${" + path + "};");
    var results = xpath.evaluate(symbols.getAbsolutePathOfNode("ND-LotResult").getScript(), notice);
    for (var result : results) {
      assertEquals(List.of(xpath.evaluateSingle("efac:TenderLot/cbc:ID", result).getStringValue()),
          readings(display.value, result));
    }
    var rules = "---- STAGE 1a ----\nWITH LotResult ASSERT 'LOT-0001' in " + path
        + " AS ERROR R-X1Y-W2Z FOR .identifier IN 1;";
    var files = EfxTranslator.translateRules(new SdkCorpusDependencyFactory(symbols), VERSION, rules);
    var schema = processor.newDocumentBuilder().build(new StreamSource(
        new StringReader(files.get("static/validation-stage-1a-1.sch"))));
    assertEquals(List.of(false, true, false), assertionOutcomes(schema, "R-X1Y-W2Z"));
  }

  @Test
  void aLookupInsideAMatchPredicateKeepsTheCandidateAsItsContext() throws Exception {
    var checked = "notice.result.lotResults['LOT-0001' in notice.result.lotResults[of .identifier].lotReference.identifier]";
    var matches = List.of("LOT-0001");
    assertEquals(matches, matchRuleContext(checked + ".lotReference", "cac:ProcurementProjectLot", "cbc:ID"));
    assertEquals(matches, dictionaryLookup("LET $entries INDEX " + checked
        + ".lotReference.identifier BY 'lot';\nWITH notice DISPLAY ${$entries[of 'lot']};"));
  }

  @Test
  void absoluteFieldArrowsSelectTheSameLotsInLoopsAndMatchPatterns() throws Exception {
    // The results point to lot 2, lot 1 and lot 2. A path selects each lot once in document order.
    String arrow = "/BT-13713-LotResult -> BT-137-Lot";
    var expected = List.of("LOT-0001", "LOT-0002");
    assertEquals(expected, matchRuleContext(arrow, "cac:ProcurementProjectLot/cbc:ID", "."));
    assertEquals(expected, dictionaryLookup("LET $entries INDEX " + arrow
        + " BY 'lot';\nWITH notice DISPLAY ${$entries[of 'lot']};"));
    var loop = display("WITH " + arrow + " DISPLAY lot;").loops.getFirst();
    assertEquals(expected, readings(loop.path(), notice));
    assertEquals(List.of("2"), evaluateEfx("WITH notice COMPUTE count(" + arrow + ")"));
    assertEquals(List.of("LOT-0001"), evaluateEfx("WITH notice COMPUTE " + arrow + "[at 1]"));
  }

  @Test
  void aReferenceIsReadFromEveryChildOfTheSelectedAnchor() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var current = xpath.evaluateSingle("(" + symbols.getAbsolutePathOfNode("ND-LotResult").getScript() + ")[1]", notice);
    var expected = xpath.evaluate("../efac:LotResult/efac:TenderLot/cbc:ID", current).stream().toList();
    assertEquals(3, expected.size());
    String source = "WITH LotResult SELECT NoticeResult.lotResults.lotReference:identifier";
    var script = EfxTranslator.translateExpression(deps, VERSION, source);
    assertEquals(expected, xpath.evaluate(script, current).stream().toList());
    var ids = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.FIELD);
    assertEquals(script, EfxTranslator.translateExpression(deps, VERSION, ids));
    String follow = "WITH LotResult SELECT NoticeResult.lotResults.lotReference.identifier";
    var rewritten = EfxTranslator.rewriteExpression(deps, VERSION, follow, Notation.FIELD);
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, follow),
        EfxTranslator.translateExpression(deps, VERSION, rewritten));
    assertEquals(List.of("LOT-0001", "LOT-0002"), xpath.evaluate(
        EfxTranslator.translateExpression(deps, VERSION, follow), current).stream().map(XdmItem::getStringValue).toList());
  }

  @Test
  void absoluteReferencesAlwaysStartAtTheNotice() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String root = symbols.getAbsolutePathOfNode(symbols.getRootNodeId()).getScript();
    for (String source : List.of("WITH ND-Lot SELECT /ND-Root", "WITH notice.lots SELECT notice", "WITH Lot SELECT Notice")) {
      assertEquals(root, deps.bodyAtOccurrence(VERSION, source), source);
      var fields = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.FIELD);
      assertEquals(root, deps.bodyAtOccurrence(VERSION, fields), fields);
    }
    for (String source : List.of("WITH ND-Lot SELECT /ND-Organization",
        "WITH notice.lots SELECT notice.organisations")) {
      assertEquals(symbols.getAbsolutePathOfNode("ND-Organization").getScript(),
          deps.bodyAtOccurrence(VERSION, source), source);
    }
    for (String source : List.of("WITH ND-Lot SELECT /" + NAME,
        "WITH notice.lots SELECT notice.organisations.name")) {
      assertEquals(symbols.getAbsolutePathOfField(NAME).getScript(),
          deps.bodyAtOccurrence(VERSION, source), source);
    }
    assertEquals(symbols.getRelativePathOfNode("ND-Organization", "ND-Lot").getScript(),
        deps.bodyAtOccurrence(VERSION, "WITH notice.lots SELECT Organisation"));
    assertEquals(symbols.getRelativePathOfField(NAME, "ND-Lot").getScript(),
        deps.bodyAtOccurrence(VERSION, "WITH notice.lots SELECT Organisation.name"));
    assertEquals(symbols.getRelativePathOfField("BT-137-Lot", "ND-Lot").getScript(),
        deps.bodyAtOccurrence(VERSION, "WITH notice.lots SELECT .identifier"));
  }

  @Test
  void keepsLocalAndAbsoluteReferencesDistinctInStandaloneSelections() throws Exception {
    var second = xpath.evaluateSingle("cac:ContractingParty[2]", notice);
    checkRewriteAtOccurrence("WITH Buyer SELECT notice.organisations[of this:identifier].name",
        "WITH ND-ContractingParty SELECT notice.organisations[of " + BUYER_REFERENCE + "].name",
        second, List.of("Beta"));
    checkRewrite("WITH notice SELECT Organisation[at count(Organisation)].name",
        "WITH ND-Root SELECT Organisation[at count(ND-Organization)].name",
        notice, List.of("Unrelated", "Trois"));
    checkRewrite("WITH notice SELECT Organisation[.name is present][at 1].name",
        "WITH ND-Root SELECT Organisation[" + NAME + " is present][at 1].name",
        notice, List.of("Alpha"));
    checkRewrite("WITH notice SELECT Organisation.name", "WITH ND-Root SELECT " + NAME,
        notice, List.of("Alpha", "Beta", "Unrelated", "Trois"));
    var deps = new SdkCorpusDependencyFactory(symbols);
    String prefix = "WITH ND-Root COMPUTE if '😀 ND-Organization' == '' then 0 else // keep BT-31-Procedure\r\n ";
    String ids = prefix + "count(ND-Organization)";
    String entity = prefix.replace("WITH ND-Root", "WITH notice") + "count(Organisation)";
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    String freeVariable = "WITH ND-Root COMPUTE count($external.name) + count(ND-Organization)";
    assertEquals("WITH notice COMPUTE count($external.name) + count(Organisation)",
        EfxTranslator.rewriteExpression(deps, VERSION, freeVariable, Notation.ENTITY));
  }

  @Test
  void selectsMembersByTheirSdkIdentityInTheSurroundingContext() throws Exception {
    String root = "WITH ND-Root COMPUTE ";
    String organisation = "Organisation";
    String byId = "[of 'ORG-0002']";
    checkFieldPredicate(root + NAME + "[" + ORGANISATION_ID + " == 'ORG-0002']",
        "WITH notice COMPUTE " + organisation + byId + ".name", notice, List.of("Beta"));
    checkRewrite("WITH notice COMPUTE for context:$org in " + organisation + byId + " return $org.name",
        root + "for context:$org in ND-Organization" + byId + " return $org::" + NAME, notice, List.of("Beta"));
    assertEquals(List.of(), evaluateEfx(root + organisation + "[at 1]" + byId + ".name"));
    assertEquals(List.of(), evaluateEfx(root + organisation + "[of 'missing'].name"));
    assertEquals(List.of("Beta"), evaluateEfx(root + "notice.buyers" + byId + ".name"));
    assertEquals(List.of("Beta"), evaluateEfx("WITH ND-Organization" + byId + " COMPUTE " + NAME));
    var buyer = xpath.evaluateSingle("cac:ContractingParty[2]", notice);
    checkRewriteAtOccurrence("WITH Buyer COMPUTE notice.organisations[of this:identifier].name",
        "WITH ND-ContractingParty COMPUTE notice.organisations[of " + BUYER_REFERENCE + "].name",
        buyer, List.of("Beta"));
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String subject : List.of("notice", "notice.organisations.name", "'text'")) {
      var error = assertThrows(SymbolResolutionException.class,
          () -> EfxTranslator.translateExpression(deps, VERSION, root + subject + byId));
      assertEquals(SymbolResolutionException.ErrorCode.NO_INSTANCE_IDENTIFIER, error.getErrorCode());
      assertTrue(error.getMessage().contains("line 1:"), error.getMessage());
    }
    for (String invalid : List.of("1", "['ORG-0001', 'ORG-0002']")) {
      assertThrows(TypeMismatchException.class,
          () -> EfxTranslator.translateExpression(deps, VERSION, root + organisation + "[of " + invalid + "].name"));
    }
  }

  @Test
  void lookupAndFieldPredicateDependOnTheSameRepeatableLot() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var entity = "WITH notice COMPUTE Lot[of 'LOT-0002'].procurementScope.title";
    var fields = "WITH ND-Root COMPUTE BT-21-Lot[BT-137-Lot == 'LOT-0002']";
    assertEquals(fields, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    var expected = Set.of("ND-Lot", LOT_ID, TITLE);
    for (var expression : List.of(entity, fields, EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY))) {
      assertEquals(expected, EfxTranslator.extractComputeDependencies(deps, VERSION, expression), expression);
    }
  }

  @Test
  void selectingATenderByIdToReadItsCurrencyDoesNotReadTheAmount() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var entity = "WITH notice COMPUTE Tender[of 'TEN-0002'].value@currencyID";
    var fields = "WITH ND-Root COMPUTE BT-720-Tender[OPT-321-Tender == 'TEN-0002']@currencyID";
    assertEquals(fields, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    var expected = Set.of("ND-LotTender", "OPT-321-Tender", "BT-720-Tender-Currency");
    for (var expression : List.of(entity, fields, EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY))) {
      assertEquals(expected, EfxTranslator.extractComputeDependencies(deps, VERSION, expression), expression);
    }
    assertEquals(Set.of("ND-LotTender", "BT-720-Tender", "BT-720-Tender-Currency"),
        EfxTranslator.extractComputeDependencies(deps, VERSION, "WITH notice COMPUTE Tender.value[this > 100]@currencyID"));
  }

  @Test
  void anUnboundAttributeInAPredicateDependsOnItsFieldEvenWhenTheSubjectIsImplicit() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var expected = Set.of("ND-LotTender", "BT-720-Tender", "BT-720-Tender-Currency");
    for (var subject : List.of("", "this")) {
      var expression = "WITH notice COMPUTE Tender.value[" + subject + "@currencyCodeListVersionID is present]@currencyID";
      assertEquals(expected, EfxTranslator.extractComputeDependencies(deps, VERSION, expression), expression);
    }
    assertEquals(Set.of("ND-LotTender", "BT-720-Tender-Currency"),
        EfxTranslator.extractComputeDependencies(deps, VERSION, "WITH notice COMPUTE Tender.value[@currencyID == 'EUR']@currencyID"));
  }

  @Test
  void aCurrencyCheckByTenderIdHasTheSameTriggersInBothNotations() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var entity = "---- STAGE 1a ----\nWITH notice\n"
        + "  ASSERT Tender[of 'TEN-0002'].value@currencyID is present AS ERROR R-X1Y-W2Z FOR BT-04-notice IN 1;";
    for (var rules : List.of(entity, EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD))) {
      var graph = EfxTranslator.extractValidationDependencies(deps, VERSION, rules);
      var rule = graph.getOrCreateFieldEntry("BT-04-notice").getAssertDependencies().getFirst();
      assertEquals(Set.of("ND-LotTender"), rule.getNodes());
      assertEquals(Set.of("OPT-321-Tender", "BT-720-Tender-Currency"), rule.getFields());
      assertEquals(Set.of("BT-04-notice"), graph.getOrCreateFieldEntry("BT-720-Tender-Currency").getRequiredByAssertFields());
      assertTrue(graph.getFieldEntries().stream().noneMatch(entry -> "BT-720-Tender".equals(entry.getId())));
    }
  }

  @Test
  void dependenciesIncludeAllRepeatableAncestorsOfFieldsAndNodes() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    assertEquals(Set.of("ND-TenderingParty", "ND-Tenderer", "OPT-170-Tenderer"),
        EfxTranslator.extractComputeDependencies(deps, VERSION, "WITH ND-Root SELECT OPT-170-Tenderer"));
    assertEquals(Set.of("ND-TenderingParty", "ND-Tenderer"),
        EfxTranslator.extractComputeDependencies(deps, VERSION, "WITH notice COMPUTE count(Tenderer)"));
    assertEquals(Set.of("ND-ReviewStatus", "BT-799-ReviewBody"),
        EfxTranslator.extractComputeDependencies(deps, VERSION, "WITH ND-Root SELECT BT-799-ReviewBody"));
    assertEquals(Set.of("ND-LotTender", "BT-720-Tender-Currency"),
        EfxTranslator.extractComputeDependencies(deps, VERSION, "WITH notice SELECT Tender.value@currencyID"));
  }

  @Test
  void bothReviewBodySpellingsDependOnTheRepeatableReviewStatus() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var entity = "notice.reviewStatuses.reviewBody[of 'ORG-0001'].type";
    var fields = "/BT-799-ReviewBody[BT-807-Review == 'ORG-0001']";
    var expected = Set.of("BT-799-ReviewBody", "BT-807-Review", "ND-ReviewStatus");
    for (var member : List.of(entity, fields)) {
      for (var operation : List.of("COMPUTE", "SELECT")) {
        assertEquals(expected, EfxTranslator.extractComputeDependencies(deps, VERSION,
            "WITH notice " + operation + " " + member));
      }
      var rules = "---- STAGE 1a ----\nWITH notice\n  ASSERT " + member
          + " is present AS ERROR R-X1Y-W2Z FOR BT-04-notice IN 1;";
      var graph = EfxTranslator.extractValidationDependencies(deps, VERSION, rules);
      var test = graph.getOrCreateFieldEntry("BT-04-notice").getAssertDependencies().getFirst();
      assertEquals(Set.of("BT-799-ReviewBody", "BT-807-Review"), test.getFields());
      assertEquals(Set.of("ND-ReviewStatus"), test.getNodes());
      assertEquals(Set.of("BT-04-notice"), graph.getOrCreateNodeEntry("ND-ReviewStatus").getRequiredByAssertFields());
      assertTrue(graph.getNodeEntries().stream().noneMatch(entry -> "ND-AppealProcessingParty".equals(entry.getId())));
    }
  }

  @Test
  void aRepeatableAncestorCanTriggerValidationInBothNotations() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var entity = "---- STAGE 1a ----\nWITH notice\n"
        + "  ASSERT Lot[of 'LOT-0002'].procurementScope.title is present AS ERROR R-X1Y-W2Z FOR BT-04-notice IN 1;";
    var fields = EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD);
    for (var rules : List.of(entity, fields)) {
      var graph = EfxTranslator.extractValidationDependencies(deps, VERSION, rules);
      var rule = graph.getOrCreateFieldEntry("BT-04-notice").getAssertDependencies().getFirst();
      assertEquals(Set.of("ND-Lot"), rule.getNodes());
      assertEquals(Set.of(LOT_ID, TITLE), rule.getFields());
      assertEquals(Set.of("BT-04-notice"), graph.getOrCreateNodeEntry("ND-Lot").getRequiredByAssertFields());
    }
  }

  @ParameterizedTest
  @CsvSource({"Lot.identifier, BT-137-Lot", "Tender.value@currencyID, BT-720-Tender-Currency"})
  void semanticAssertionsDependOnTheSameGroupsAsTheirExplicitTests(String subject, String field) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var extractor = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    var group = symbols.getParentNodeOfField(field);
    for (var name : List.of(subject, field)) {
      var rule = "---- STAGE 1a ----\nWITH notice\n"
          + "  ASSERT IS NOT EMPTY AS ERROR R-X1Y-W2Z FOR " + name + " IN 1;";
      var explicit = rule.replace("IS NOT EMPTY", name + " is present");
      assertEquals(EfxTranslator.translateRules(deps, VERSION, explicit), EfxTranslator.translateRules(deps, VERSION, rule));
      var graph = extractor.extractDependencyGraph(rule);
      assertEquals(extractor.extractDependencyGraph(explicit).toJson(), graph.toJson());
      var test = graph.getOrCreateFieldEntry(field).getAssertDependencies().getFirst();
      assertTrue(test.getFields().isEmpty());
      assertEquals(Set.of(group), test.getNodes());
      assertEquals(Set.of(field), graph.getOrCreateNodeEntry(group).getRequiredByAssertFields());
    }
  }

  @Test
  void semanticAssertionsKeepEnclosingGroupsWhenTheSubjectIsANodeOrField() {
    var extractor = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    var rules = """
        ---- STAGE 1a ----
        WITH ND-Root
          WHEN TRUE ASSERT IS NOT PRESENT AS ERROR R-AAA-AAA FOR OPT-170-Tenderer IN 1;
          OTHERWISE ASSERT NOT REPEATED AS ERROR R-AAA-BBB FOR ND-Tenderer IN 1;
        """;
    var explicit = rules.replace("IS NOT PRESENT", "OPT-170-Tenderer is not present")
        .replace("NOT REPEATED", "count(ND-Tenderer) < 2");
    var graph = extractor.extractDependencyGraph(rules);
    assertEquals(extractor.extractDependencyGraph(explicit).toJson(), graph.toJson());
    var field = graph.getOrCreateFieldEntry("OPT-170-Tenderer").getAssertDependencies().getFirst();
    assertEquals(Set.of("ND-TenderingParty", "ND-Tenderer"), field.getNodes());
    var node = graph.getOrCreateNodeEntry("ND-Tenderer").getAssertDependencies().getFirst();
    assertEquals(Set.of("ND-TenderingParty"), node.getNodes());
  }

  @Test
  void anExplicitTestOrViaDoesNotReadTheDiagnosticTargetByDefault() {
    var extractor = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    for (var assertion : List.of("TRUE", "NOT MODIFIED VIA TRUE")) {
      var rules = "---- STAGE 1a ----\nWITH notice\n"
          + "  ASSERT " + assertion + " AS ERROR R-X1Y-W2Z FOR Lot.identifier IN 1;";
      var graph = extractor.extractDependencyGraph(rules);
      assertTrue(graph.getFieldEntries().isEmpty());
      assertTrue(graph.getNodeEntries().isEmpty());
    }
  }

  @Test
  void aSemanticAssertionOnALinkedFieldReadsTheSourceAndTheLink() {
    var extractor = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    var rules = "---- STAGE 1a ----\nWITH notice\n"
        + "  ASSERT NOT REPEATED AS ERROR R-X1Y-W2Z FOR Tender.value:publicationDate IN 1;";
    var explicit = rules.replace("NOT REPEATED", "count(Tender.value:publicationDate) < 2");
    var graph = extractor.extractDependencyGraph(rules);
    assertEquals(extractor.extractDependencyGraph(explicit).toJson(), graph.toJson());
    var test = graph.getOrCreateFieldEntry("BT-198-notice").getAssertDependencies().getFirst();
    assertEquals(Set.of("BT-720-Tender"), test.getFields());
    assertEquals(Set.of("ND-LotTender"), test.getNodes());
  }

  @Test
  void aRuleCheckingItsOwnFieldStillDependsOnTheRepeatableGroup() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var rules = "---- STAGE 1a ----\nWITH BT-137-Lot\n"
        + "  ASSERT this is present AS ERROR R-X1Y-W2Z FOR BT-137-Lot IN 1;";
    var graph = EfxTranslator.extractValidationDependencies(deps, VERSION, rules);
    var rule = graph.getOrCreateFieldEntry(LOT_ID).getAssertDependencies().getFirst();
    assertTrue(rule.getFields().isEmpty());
    assertEquals(Set.of("ND-Lot"), rule.getNodes());
    assertEquals(Set.of(LOT_ID), graph.getOrCreateNodeEntry("ND-Lot").getRequiredByAssertFields());
  }

  @Test
  void anInferredNodeCannotDependOnItself() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var rules = "---- STAGE 1a ----\nWITH notice\n"
        + "  ASSERT OPT-170-Tenderer is present AS ERROR R-X1Y-W2Z FOR ND-Tenderer IN 1;";
    var graph = EfxTranslator.extractValidationDependencies(deps, VERSION, rules);
    var target = graph.getOrCreateNodeEntry("ND-Tenderer");
    assertEquals(Set.of("ND-TenderingParty"), target.getAssertDependencies().getFirst().getNodes());
    assertTrue(target.getRequiredByAssertNodes().isEmpty());
    assertEquals(Set.of("ND-Tenderer"), graph.getOrCreateNodeEntry("ND-TenderingParty").getRequiredByAssertNodes());
  }

  @Test
  void aKeyOnAStoredReferenceKeepsTheMatchingFieldsInOrder() throws Exception {
    var expected = List.of("LOT-0002", "LOT-0002");
    String key = "[of 'LOT-0002']";
    String source = "WITH notice COMPUTE LotResult.lotReference:identifier" + key;
    assertEquals(expected, evaluateEfx(source));
    assertEquals(expected, evaluateEfx("WITH ND-Root COMPUTE " + LOT_REFERENCE + key));
    assertEquals(expected, evaluateEfx(source.replace(key, "[this == 'LOT-0002']")));
    assertThrows(SymbolResolutionException.class, () -> evaluateEfx(source + ".identifier"));
    assertEquals(List.of("LOT-0001"), evaluateEfx(source.replace("LOT-0002", "LOT-0001")));
    assertEquals(List.of(), evaluateEfx(source.replace("LOT-0002", "missing")));
    assertEquals(List.of("LOT-0002"), evaluateEfx(source.replace(key, "[at 3]" + key)));
    assertEquals(List.of(), evaluateEfx(source.replace(key, "[at 2]" + key)));
    assertEquals(List.of("LOT-0002"), evaluateEfx(source.replace(key, key + "[at 2]")));
    // Two matching references on one contract are still two field occurrences.
    assertEquals(List.of("TEN-0002", "TEN-0002"),
        evaluateEfx("WITH notice COMPUTE Contract.tenderReferences:identifier[of 'TEN-0002']"));
    assertEquals(List.of("RES-0001", "RES-0003"), evaluateEfx(
        "WITH notice COMPUTE LotResult[.lotReference:identifier == 'LOT-0002'].identifier"));
    assertEquals(List.of("2"), evaluateEfx("WITH notice COMPUTE count(ContractSignatory[of 'ORG-0003'])"));
    assertEquals(List.of("2"), evaluateEfx("WITH notice COMPUTE count(Buyer[of 'ORG-0002'])"));
    assertEquals(expected, evaluateEfx("WITH notice COMPUTE for context:$r in LotResult.lotReference:identifier"
        + key + " return $r"));
  }

  @Test
  void aLookupPreservesTheIndividualReferenceFieldsInDocumentOrder() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var references = xpath.evaluate(symbols.getAbsolutePathOfField(LOT_REFERENCE).getScript(), notice);
    var expected = List.of(references.itemAt(0), references.itemAt(2));
    for (var field : List.of("LotResult.lotReference:identifier", LOT_REFERENCE)) {
      var source = "WITH notice SELECT " + field + "[of 'LOT-0002']";
      var path = EfxTranslator.translateExpression(deps, VERSION, source);
      assertEquals(expected, xpath.evaluate(path, notice).stream().toList(), source);
    }
    // A reference to a missing organisation is still stored on the buyer.
    assertEquals(List.of("ORG-9999"), evaluateEfx("WITH notice COMPUTE Buyer:identifier[of 'ORG-9999']"));
  }

  @Test
  void aStoredReferenceLookupReadsItsKeyInTheSurroundingContext() throws Exception {
    var expected = List.of("LOT-0002", "LOT-0002");
    assertEquals(List.of("LOT-0001", "LOT-0002", "LOT-0002"), evaluateEfx("WITH notice COMPUTE "
        + "for context:$lot in Lot return LotResult.lotReference:identifier[of $lot.identifier]"));
    var deps = new SdkCorpusDependencyFactory(symbols);
    var lot = xpath.evaluateSingle("(" + symbols.getAbsolutePathOfNode("ND-Lot").getScript() + ")[2]", notice);
    checkRewriteAtOccurrence("WITH Lot COMPUTE notice.result.lotResults.lotReference:identifier[of .identifier]",
        "WITH ND-Lot COMPUTE /BT-13713-LotResult[of BT-137-Lot]", lot, expected);
    var title = xpath.evaluateSingle("(" + symbols.getAbsolutePathOfField(TITLE).getScript() + ")[2]", notice);
    var script = deps.bodyAtOccurrence(VERSION,
        "WITH Lot.procurementScope.title COMPUTE LotResult.lotReference:identifier[of this.LotProcurementScope.Lot.identifier]");
    assertEquals(expected, xpath.evaluate(script, title).stream().map(XdmItem::getStringValue).toList());
    var organisationName = xpath.evaluateSingle("(" + symbols.getAbsolutePathOfField(NAME).getScript() + ")[2]", notice);
    var buyers = deps.bodyAtOccurrence(VERSION, "WITH Organisation.name COMPUTE count(Buyer[of .Organisation.identifier])");
    assertEquals("2", xpath.evaluateSingle(buyers, organisationName).getStringValue());
  }

  @Test
  void selectingByKeyOnOneReferenceCannotReadAnotherReferenceOfItsOwner() throws Exception {
    var document = processor.newDocumentBuilder().build(new StreamSource(new StringReader(
        Files.readString(Path.of(this.getClass().getResource("SdkBusinessEntityResolverTest/notice.xml").toURI()))
            .replaceFirst("TEN-0002", "TEN-0001"))));
    var fields = xpath.evaluate("//efac:SettledContract/efac:LotTender/cbc:ID", document);
    String source = "WITH Contract.tenderReferences:identifier SELECT this[of 'TEN-0002']";
    var deps = new SdkCorpusDependencyFactory(symbols);
    var script = deps.bodyAtOccurrence(VERSION, source);
    assertEquals(0, xpath.evaluate(script, fields.itemAt(0)).size());
    assertEquals(1, xpath.evaluate(script, fields.itemAt(1)).size());
  }

  @Test
  void aKeyOnAStoredIdentifierKeepsTheFieldInRuleAndTemplateContexts() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String reference = "LotResult.lotReference:identifier[of 'LOT-0002']";
    var referencePath = symbols.getAbsolutePathOfField(LOT_REFERENCE).getScript();
    for (String selection : List.of(reference, LOT_REFERENCE + "[of 'LOT-0002']")) {
      assertEquals(List.of("LOT-0002", "LOT-0002"), matchRuleContext(selection, referencePath, "."));
      var third = selection.replace("[of", "[at 3][of");
      assertEquals(List.of("LOT-0002"), matchRuleContext(third, referencePath, "."));
      assertEquals(Set.of("ND-LotResult", LOT_REFERENCE),
          EfxTranslator.extractComputeDependencies(deps, VERSION, "WITH notice COMPUTE " + selection));
    }
    var thirdResult = reference.replace("[of", "[at 3][of");
    assertEquals(List.of("LOT-0002"), dictionaryLookup("LET $entries INDEX " + thirdResult
        + " BY 'buyer';\nWITH notice DISPLAY ${$entries[of 'buyer']};"));
    String line = "WITH " + reference + " DISPLAY ${this is present};";
    String ids = EfxTranslator.rewriteTemplate(deps, VERSION, line, Notation.FIELD);
    assertEquals(EfxTranslator.translateTemplate(deps, VERSION, line), EfxTranslator.translateTemplate(deps, VERSION, ids));
    assertTrue(ids.contains(LOT_REFERENCE + "[of 'LOT-0002']"));
    var expression = "WITH notice COMPUTE " + reference + "[this == 'LOT-0002']";
    assertEquals(List.of("LOT-0002", "LOT-0002"), evaluateEfx(expression));
    assertEquals(Set.of("ND-LotResult", LOT_REFERENCE), EfxTranslator.extractComputeDependencies(deps, VERSION, expression));
  }

  @Test
  void rejectsConflictingIdentityBindingsOnOnePhysicalNode() throws Exception {
    var version = new SdkVersion(VERSION);
    var nodes = SdkRepositoryFactory.getSdkNodeRepository(version, corpus.getSdkRoot());
    var fields = SdkRepositoryFactory.getSdkFieldRepository(version, corpus.getSdkRoot(), nodes);
    var types = SdkRepositoryFactory.getSdkDataTypeRepository(version, corpus.getSdkRoot());
    var json = new ObjectMapper();
    var entities = SdkRepositoryFactory.getSdkBusinessEntityRepositoryFromJson(version, json.readTree("""
        {"hierarchy":[{"id":"Notice","nodeId":"ND-Root"},
          {"id":"A","instanceIdentifier":{"identifierFieldId":"OPT-321-Tender"}},
          {"id":"B","instanceIdentifier":{"identifierFieldId":"BT-13714-Tender"}}]}
        """), json.readTree("""
        {"properties":[{"entityId":"Notice","name":"a","entityType":"A"},
                       {"entityId":"Notice","name":"b","entityType":"B"}]}
        """), json.readTree("""
        {"id":"Notice","properties":[{"name":"a","type":"entity","nodeId":"ND-LotTender"},
                                    {"name":"b","type":"entity","nodeId":"ND-LotTender"}]}
        """), fields, nodes);
    var deps = new SdkCorpusDependencyFactory(
        new SdkSymbolResolver(nodes, fields, Map.of(), null, types, entities));
    for (String subject : List.of("notice.a", "notice.b", "ND-LotTender")) {
      var error = assertThrows(SymbolResolutionException.class,
          () -> EfxTranslator.translateExpression(deps, VERSION, "WITH notice COMPUTE " + subject + "[of 'id']"));
      assertEquals(SymbolResolutionException.ErrorCode.NO_INSTANCE_IDENTIFIER, error.getErrorCode());
    }
  }

  @Test
  void shortensOnlyAnEqualityOnTheLocalIdentity() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String root = "WITH ND-Root COMPUTE ";
    String org = "Organisation";
    String field = ORGANISATION_ID;
    var identifier = root + NAME + "[" + field + " == $id]:preferredLanguageText";
    var entity = "WITH notice COMPUTE " + org + "[of $id].name:preferredLanguageText";
    for (String original : List.of(root + org + "[.identifier == $id].name:preferredLanguageText",
        entity, identifier)) {
      assertEquals(entity, deps.simplifyExpression(VERSION, original, Notation.ENTITY));
      assertEquals(identifier, deps.simplifyExpression(VERSION, original, Notation.FIELD));
    }
    assertEquals(identifier, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    for (String predicate : List.of(".identifier == .identifier", ".identifier in ['ORG-0002']",
        ".identifier == 'ORG-0002' and TRUE", ".identifier != 'ORG-0002'")) {
      var original = "WITH notice COMPUTE " + org + "[" + predicate + "].name";
      assertEquals(original, deps.simplifyExpression(VERSION, original, Notation.ENTITY));
    }
    String inherited = "WITH notice COMPUTE notice.buyers[.identifier == 'ORG-0002'].name";
    assertEquals(inherited, deps.simplifyExpression(VERSION, inherited, Notation.ENTITY));
    var extractor = new EfxComputeDependencyExtractor(symbols, null);
    for (String collection : List.of(org, "ND-Organization")) {
      assertEquals(Set.of("ND-Organization", field),
          extractor.extractDependencies(root + collection + "[of 'ORG-0002']"));
    }
    assertEquals(Set.of("ND-Organization", field, NAME),
        extractor.extractDependencies(root + org + "[of 'ORG-0002'].name"));
  }

  @Test
  void readsNoticePropertiesFromTheSelectedSingletonScope() throws Exception {
    String field = "OPP-040-Procedure";
    var scope = xpath.evaluateSingle("cac:ProcurementProject", notice);
    checkRewriteAtOccurrence("WITH notice.procurementScope SELECT this.Notice.transportServiceType",
        "WITH /ND-ProcedureProcurementScope SELECT " + field, scope, List.of("bus-s", "other"));

    // Inside one transport-service entry, reading through Notice would also select its sibling.
    assertFalse(resolver.canReadFromNotice(node("ND-ProcedureTransportServiceType"), field(field)));
  }

  @Test
  void liftsAFieldPredicateOnlyAcrossAProvenPhysicalRoute() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String context = "WITH ND-ContractingParty COMPUTE ";
    String original = context + "BT-21-Lot[BT-137-Lot == 'LOT-0002']";
    String entity = "WITH Buyer COMPUTE this.Notice.lots[of 'LOT-0002'].procurementScope.title";
    var buyer = xpath.evaluateSingle("cac:ContractingParty[2]", notice);
    checkFieldPredicate(original, entity, buyer, List.of("Supplies"));
    var rewritten = EfxTranslator.rewriteExpression(deps, VERSION, original, Notation.ENTITY);
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, original),
        EfxTranslator.translateExpression(deps, VERSION, rewritten));
    assertFalse(resolver.canReadFieldFromNotice(node("ND-Company"), NAME));
  }

  @Test
  void movingAPredicateKeepsTheEnclosingResultUnlessTheFieldIsAbsolute() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var context = xpath.evaluateSingle("//efac:LotResult/efac:LotTender/cbc:ID", retainedFixture("repeated-results.xml"));
    // Both results contain T1. Only the first result contains the current reference.
    for (boolean absolute : List.of(false, true)) {
      String fields = "WITH OPT-320-LotResult COMPUTE " + (absolute ? "/" : "");
      String original = fields + "BT-13714-Tender[OPT-321-Tender == 'T1']";

      String entity = "WITH LotResult.tenderReferences:identifier COMPUTE "
          + (absolute ? "notice.result" : "this.LotResult.NoticeResult") + ".tenders[of 'T1'].lotReference:identifier";
      var expected = absolute ? List.of("L1", "L2") : List.of("L1");
      checkFieldPredicate(original, entity, context, expected);
    }
  }

  @Test
  void filtersOrganisationsByTheirTouchpointsBeforeReadingTheirNames() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String root = "WITH ND-Root COMPUTE ";
    String touchpoint = "OPT-201-Organization-TouchPoint";
    for (String id : List.of("TPO-shared", "TPO-only", "missing")) {
      String key = "'" + id + "'";
      String original = root + NAME + "[" + key + " in " + touchpoint + "]";
      String entity = "WITH notice COMPUTE Organisation[" + key + " in .touchpoints.identifier].name";
      var expected = switch (id) {
        case "TPO-shared" -> List.of("Alpha", "Beta");
        case "TPO-only" -> List.of("Beta");
        default -> List.<String>of();
      };
      assertEquals(expected, evaluateEfx(original));
      assertEquals(EfxTranslator.translateExpression(deps, VERSION, original),
          EfxTranslator.translateExpression(deps, VERSION,
              EfxTranslator.rewriteExpression(deps, VERSION, original, Notation.ENTITY)));
      checkFieldPredicate(original, entity, notice, expected);
      assertEquals(original, deps.simplifyExpression(VERSION, original, Notation.FIELD));
      String mixed = original.replace(NAME, "notice.organisations.name");
      assertEquals(entity.replace("Organisation[", "notice.organisations["), deps.simplifyExpression(VERSION, mixed, Notation.ENTITY));
      checkFieldPredicate(original.replace(NAME, "/" + NAME),
          entity.replace("Organisation[", "notice.organisations["), notice, expected);
    }
    String local = "WITH ND-Company COMPUTE " + NAME + "['TPO-shared' in " + touchpoint + "]";
    var localEntity = local.replace(NAME, "Organisation.name").replace(touchpoint, "this.Organisation.touchpoints.identifier");
    var secondCompany = xpath.evaluateSingle("(//efac:Company)[2]", notice);
    checkRewriteAtOccurrence(localEntity, local, secondCompany, List.of("Beta"));
    // A name of an individual touchpoint reads only that touchpoint's identifier.
    assertFalse(resolver.canFilterByMember(new EntityReference(List.of(), List.of("organisations")),
        "BT-500-Organization-TouchPoint", touchpoint));
    for (String condition : List.of(NAME + " in " + touchpoint, "$id in /" + touchpoint, "$id not in " + touchpoint,
        "$id in " + touchpoint + " and TRUE")) {
      String source = root + NAME + "[" + condition + "]";
      String entity = deps.simplifyExpression(VERSION, source, Notation.ENTITY);
      assertTrue(entity.startsWith("WITH notice COMPUTE Organisation.name["), entity);
      assertEquals(source, deps.simplifyExpression(VERSION, entity, Notation.FIELD));
    }
  }

  @Test
  void restoresTheFieldPredicatesOfAViewWithoutChangingItsTextOrFormatting() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String start = "--- TEMPLATE names ---\r\nLET text:$id;\r\nWITH ";
    String end = "; // preserve the comment\r\n--- MAIN ---\r\nINVOKE names('ORG-0002');";
    String fields = start + "ND-Root DISPLAY ${" + NAME + "[" + ORGANISATION_ID + " == $id]:preferredLanguageText}"
        + " - ${" + NAME + "[$id  in OPT-201-Organization-TouchPoint]:preferredLanguageText}" + end;
    String entity = start + "notice DISPLAY ${Organisation[of $id].name:preferredLanguageText}"
        + " - ${Organisation[$id  in .touchpoints.identifier].name:preferredLanguageText}" + end;
    assertEquals(entity, deps.simplifyTemplate(VERSION, fields, Notation.ENTITY));
    assertEquals(fields, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
    assertEquals(fields, deps.simplifyTemplate(VERSION, entity, Notation.FIELD));
  }

  @Test
  void aKeyOrMembershipConditionMustKeepItsOriginalContext() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String selection : List.of(
        "Organisation[at 1][of 'ORG-0002'].name",
        "Organisation[of 'ORG-0002'][at 1].name",
        "Organisation[.identifier in .touchpoints.identifier].name",
        "Organisation['TPO-only' not in .touchpoints.identifier].name",
        "Organisation['TPO-only' in .touchpoints.identifier and TRUE].name",
        "Buyer[of 'ORG-0002'].name",
        "BuyerOrganisation[of 'ORG-0002'].name")) {
      String source = "WITH notice COMPUTE " + selection;
      String fields = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.FIELD);
      assertTrue(fields.contains(selection.substring(0, selection.indexOf('[') + 1)), fields);
      assertEquals(evaluateEfx(source), evaluateEfx(fields), fields);
    }
  }

  @Test
  void aFieldCanHaveSeveralOccurrencesUnderTheSelectedKey() throws Exception {
    checkFieldPredicate("WITH ND-Root COMPUTE " + NAME + "[" + ORGANISATION_ID + " == 'ORG-0003']",
        "WITH notice COMPUTE Organisation[of 'ORG-0003'].name", notice, List.of("Unrelated", "Trois"));
    checkFieldPredicate("WITH ND-Root COMPUTE " + NAME + "[" + ORGANISATION_ID + " == 'missing']",
        "WITH notice COMPUTE Organisation[of 'missing'].name", notice, List.of());
  }

  @Test
  void rewritesMembershipInARuleWithoutChangingItsDiagnosticSubject() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String start = "---- STAGE 1a ----\r\nWITH ";
    String end = ") == 2 AS ERROR R-K7P-M2Q FOR " + NAME + " IN 1;";
    String condition = "'TPO-shared'  in ";
    String touchpoint = "OPT-201-Organization-TouchPoint";
    String source = start + "ND-Root\r\n ASSERT count(" + NAME + "[" + condition + touchpoint + "]" + end;
    String entity = start + "notice\r\n ASSERT count(Organisation[" + condition + ".touchpoints.identifier].name" + end.replace(NAME, "Organisation.name");
    assertEquals(entity, deps.simplifyRules(VERSION, source, Notation.ENTITY));
    assertEquals(source, deps.simplifyRules(VERSION, entity, Notation.FIELD));
    var ids = EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD);
    assertEquals(source, ids);
    assertEquals(entity, deps.simplifyRules(VERSION, ids, Notation.ENTITY));
  }

  @Test
  void submissionDeadlineTimeIsLocalToTheSelectedLotTenderingProcess() throws Exception {
    assertFalse(resolver.canReadFromNotice(field("BT-131(d)-Lot"), field("BT-131(t)-Lot")));
    String ids = "WITH BT-131(d)-Lot SELECT BT-131(t)-Lot";
    String entity = "WITH Lot.tenderingProcess.submissionDeadlineDate SELECT Lot.tenderingProcess.submissionDeadlineTime";
    var dates = xpath.evaluate(symbols.getAbsolutePathOfField("BT-131(d)-Lot").getScript(), notice);
    assertEquals(2, dates.size());
    checkRewriteAtOccurrence(entity, ids, dates.itemAt(0), List.of("09:00:00"));
    checkRewriteAtOccurrence(entity, ids, dates.itemAt(1), List.of("14:30:00"));
  }

  private static XdmNode companyNotice() throws Exception {
    return processor.newDocumentBuilder().build(new StreamSource(SdkBusinessEntityResolverTest.class
        .getResource("SdkBusinessEntityResolverTest/company-context.xml").toExternalForm()));
  }

  @Test
  void recognisesRoleMembershipOnlyForTheCurrentKeyAndCompleteSourceSet() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String start = "WITH ND-Root SELECT ND-Organization[";
    String source = start + "OPT-200-Organization-Company in OPT-300-Procedure-Buyer]";
    String entity = "WITH notice SELECT BuyerOrganisation";
    assertEquals(entity, deps.simplifyExpression(VERSION, source, Notation.ENTITY));
    assertEquals(start + "is BuyerOrganisation]", deps.simplifyExpression(VERSION, entity, Notation.FIELD));
    String key = "OPT-200-Organization-Company";
    String allOperators = start + key + " in /OPT-300-Tenderer or (" + key
        + " in /OPT-301-Tenderer-SubCont or " + key + " in /BT-808-Review)]";
    assertEquals("WITH notice SELECT EconomicOperator",
        deps.simplifyExpression(VERSION, allOperators, Notation.ENTITY));
    for (String partial : List.of("$another in OPT-300-Procedure-Buyer",
        "OPT-200-Organization-Company in OPT-300-Tenderer",
        "OPT-200-Organization-Company in OPT-300-Tenderer[OPT-300-Tenderer == 'ORG-0001']")) {
      assertFalse(deps.simplifyExpression(VERSION, start + partial + "]", Notation.ENTITY).contains("[is "));
    }

    String view = "WITH ND-Organization, text:$saved = OPT-200-Organization-Company DISPLAY Org;\n"
        + "  WITH ND-Organization DISPLAY Roles;\n"
        + "    WITH ND-Organization[$saved in OPT-300-Procedure-Buyer] DISPLAY Buyer;\n"
        + "      WITH OPP-050-Organization DISPLAY Flag;";
    String rewritten = deps.simplifyTemplate(VERSION, view, Notation.ENTITY);
    assertTrue(rewritten.contains("WITH this[is BuyerOrganisation]"), rewritten);
    assertTrue(rewritten.contains("WITH .isGroupLead"), rewritten);
    var previousSpelling = rewritten.replace("[is BuyerOrganisation]", "[$saved in this.Notice.buyers:identifier]")
        .replace("WITH .isGroupLead", "WITH OPP-050-Organization");
    assertEquals(rewritten, deps.simplifyTemplate(VERSION, previousSpelling, Notation.ENTITY));
    String ids = deps.simplifyTemplate(VERSION, rewritten, Notation.FIELD);
    assertEquals(rewritten, deps.simplifyTemplate(VERSION, ids, Notation.ENTITY));
    for (String detached : List.of(view.replace("WITH ND-Organization DISPLAY Roles", "WITH /ND-Organization DISPLAY Roles"),
        view.replace("WITH ND-Organization[$saved", "WITH /ND-Organization[$saved"),
        view.replace("= OPT-200-Organization-Company", "= 'ORG-0001'"))) {
      assertFalse(deps.simplifyTemplate(VERSION, detached, Notation.ENTITY).contains("[is "));
    }
  }

  @Test
  void simplificationPreservesBooleanConditionsInExpressionsRulesAndViews() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String membership = "(OPT-200-Organization-Company in OPT-300-Procedure-Buyer)";
    String dps = "(some text:$x in BT-766-Lot satisfies $x == 'dps-nlist')";
    String flag = "(OPP-052-Organization is not present)";
    for (String condition : List.of(membership + " and " + flag, flag + " and " + membership,
        membership + " and " + dps + " and " + flag, flag + " and (" + membership + " and " + dps + ")",
        membership + " and (1 / 0 > 0) and " + flag, membership + " or " + flag)) {
      String source = "WITH ND-Organization COMPUTE " + condition;
      String entity = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.ENTITY);
      assertEquals(entity, deps.simplifyExpression(VERSION, source, Notation.ENTITY));
      assertEquals(entity, deps.simplifyExpression(VERSION, entity, Notation.ENTITY));
      assertEquals(source, deps.simplifyExpression(VERSION, entity, Notation.FIELD));
    }

    String rule = this.sdkAssertion("R-Z58-QIX");
    String entity = deps.simplifyRules(VERSION, rule, Notation.ENTITY);
    assertEquals(EfxTranslator.rewriteRules(deps, VERSION, rule, Notation.ENTITY), entity);
    var original = EfxTranslator.translateRules(deps, VERSION, rule);
    assertEquals(original, EfxTranslator.translateRules(deps, VERSION, entity));
    String ids = deps.simplifyRules(VERSION, entity, Notation.FIELD);
    assertEquals(original, EfxTranslator.translateRules(deps, VERSION, ids));

    String view = "WITH ND-Organization WHEN " + membership + " and " + dps + " and " + flag + " DISPLAY Buyer;";
    assertEquals(EfxTranslator.rewriteTemplate(deps, VERSION, view, Notation.ENTITY),
        deps.simplifyTemplate(VERSION, view, Notation.ENTITY));
  }

  @ParameterizedTest
  @CsvSource({"R-MGI-GKJ,25", "R-7PV-ABU,E6"})
  void partialMembershipKeepsTheOriginalMarketFlagRead(String ruleId, String subtype) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var resources = Path.of(this.getClass().getResource("SdkBusinessEntityResolverTest").toURI());
    var document = processor.newDocumentBuilder().build(new StreamSource(resources.resolve("regulated-market.xml").toFile()));
    String original = this.sdkAssertion(ruleId);
    String fixture = Files.readString(resources.resolve("regulated-market-rule.efx"));
    String entity = fixture.substring(0, fixture.lastIndexOf("\n    IN ")).replace("R-MGI-GKJ", ruleId)
        + original.substring(original.lastIndexOf("\n    IN "));
    assertEquals(entity, deps.simplifyRules(VERSION, original, Notation.ENTITY));
    String canonical = deps.simplifyRules(VERSION, entity, Notation.FIELD);
    assertEquals(original, canonical);
    assertEquals(EfxTranslator.translateRules(deps, VERSION, original),
        EfxTranslator.translateRules(deps, VERSION, entity));

    String guard = "(.identifier in notice.result.tenderingParties.subContractors:identifier) or "
        + "(.identifier in notice.result.tenderingParties.tenderers:identifier)";
    assertTrue(entity.contains(guard));
    String broader = entity.replace(guard, "this[is EconomicOperator] is present");
    for (String source : List.of(original, entity, canonical, broader)) {
      var generated = EfxTranslator.translateRules(deps, VERSION, source).get("dynamic/validation-stage-4-" + subtype + ".sch");
      var schema = processor.newDocumentBuilder().build(new StreamSource(new StringReader(generated)));
      assertEquals("ND-Organization_BT-633-Organization",
          xpath.evaluateSingle("//*[@id='" + ruleId + "']/@diagnostics", schema).getStringValue());
      // The fifth organisation is exclusively a review applicant. Only the broader guard admits it.
      assertEquals(List.of(false, true, true, false, source.equals(broader), false, true, true),
          assertionOutcomes(schema, ruleId, document), source);
    }
  }

  private String sdkAssertion(String ruleId) throws Exception {
    String rules = Files.readString(corpus.getRulesFile());
    int assertion = rules.indexOf("AS ERROR " + ruleId);
    assertTrue(assertion >= 0);
    // Take the SDK stage, context and individual assertion without the other rules in this group.
    int stage = rules.lastIndexOf("--- STAGE ", assertion);
    int with = rules.lastIndexOf("\nWITH ", assertion);
    return rules.substring(stage, rules.indexOf('\n', stage))
        + rules.substring(with, rules.indexOf('\n', with + 1))
        + rules.substring(rules.lastIndexOf("\n  WHEN ", assertion), rules.indexOf(';', assertion) + 1) + "\n";
  }

  @Test
  void aNonemptyIteratorDoesNotIntroduceARoleFilter() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String loop = "for text:$party in OPT-210-Tenderer[$saved in OPT-300-Tenderer] return $party";
    String source = "WITH ND-Organization, text:$saved = OPT-200-Organization-Company, text*:$matches = distinct-values("
        + loop + ") DISPLAY Org;\n  WITH ND-Organization DISPLAY Roles;\n"
        + "    WITH BT-746-Organization[count($matches) > 0] DISPLAY Listed;";
    String entity = deps.simplifyTemplate(VERSION, source, Notation.ENTITY);
    assertFalse(entity.contains("[is EconomicOperator]"), entity);
    String ids = deps.simplifyTemplate(VERSION, entity, Notation.FIELD);
    assertEquals(entity, deps.simplifyTemplate(VERSION, ids, Notation.ENTITY));

    var input = processor.newDocumentBuilder().build(new StreamSource(
        this.getClass().getResource("SdkBusinessEntityResolverTest/regulated-market.xml").toExternalForm()));
    // The first two tenderers share their ID. Select the actual flag nodes for all four tenderer occurrences.
    var expected = xpath.evaluate("//efac:Organization[position() = (1, 2, 7, 8)]/efbc:ListedOnRegulatedMarketIndicator", input);
    for (String view : List.of(source, entity, ids)) {
      var loops = display(view).loops;
      var outer = loops.stream().filter(l -> l.arguments().stream()
          .anyMatch(a -> a.getName().equals("saved") && !a.getValue().equals("$saved"))).findFirst().orElseThrow();
      var guarded = loops.stream().filter(l -> l.path().getScript().contains("count($matches)")).findFirst().orElseThrow();
      var query = new StringBuilder("(").append(outer.path().getScript()).append(") ! (");
      for (var binding : outer.arguments()) {
        query.append("let $").append(binding.getName()).append(" := ").append(binding.getValue()).append(' ');
      }
      var evaluate = noticeQueryCompiler().compile(query.append("return ").append(guarded.path().getScript()).append(')').toString()).load();
      evaluate.setContextItem(input);
      assertEquals(expected.stream().toList(), evaluate.evaluate().stream().toList(), view);
    }
  }

  @Test
  void excludingTenderersDoesNotIntroduceARoleFilter() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String rule = "R-5OY-W8A";
    String source = this.sdkAssertion(rule);
    var resources = Path.of(this.getClass().getResource("SdkBusinessEntityResolverTest").toURI());
    String expected = Files.readString(resources.resolve("beneficial-owner-rule.efx"));
    String entity = deps.simplifyRules(VERSION, source, Notation.ENTITY);
    assertEquals(expected, entity);
    String ids = deps.simplifyRules(VERSION, entity, Notation.FIELD);
    assertEquals(source, ids);
    assertEquals(EfxTranslator.translateRules(deps, VERSION, source),
        EfxTranslator.translateRules(deps, VERSION, entity));
    assertEquals(entity, deps.simplifyRules(VERSION, ids, Notation.ENTITY));

    var document = processor.newDocumentBuilder().build(new StreamSource(resources.resolve("regulated-market.xml").toFile()));
    // Excluding all economic operators would let the unlisted review applicant keep a UBO.
    String broader = entity.substring(0, entity.indexOf("WHEN ") + 5)
        + "this[is EconomicOperator] is not present" + entity.substring(entity.indexOf(" or (.isNaturalPerson"));
    for (String form : List.of(source, entity, ids, broader)) {
      var generated = EfxTranslator.translateRules(deps, VERSION, form).get("dynamic/validation-stage-4-25.sch");
      var schema = processor.newDocumentBuilder().build(new StreamSource(new StringReader(generated)));
      assertEquals("ND-Organization_OPT-302-Organization",
          xpath.evaluateSingle("//*[@id='" + rule + "']/@diagnostics", schema).getStringValue());
      assertEquals(List.of(false, true, false, false, form.equals(broader), false, false, true),
          assertionOutcomes(schema, rule, document), form);
    }
  }

  @Test
  void simplificationDoesNotInferRolesFromLogicalAlternatives() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String key = "OPT-200-Organization-Company";
    String source = key + " in /OPT-300-Tenderer";
    String flag = "BT-746-Organization == TRUE";
    for (String condition : List.of(source + " and " + flag, "not(" + source + ") or " + flag,
        "(" + key + " not in /OPT-300-Tenderer and " + key + " not in /OPT-301-Tenderer-SubCont) or " + flag,
        source + " and BT-746-Organization is present")) {
      String expression = "WITH ND-Organization COMPUTE " + condition;
      String entity = deps.simplifyExpression(VERSION, expression, Notation.ENTITY);
      assertFalse(entity.contains("[is EconomicOperator]"), entity);
      assertEquals(EfxTranslator.rewriteExpression(deps, VERSION, expression, Notation.ENTITY), entity);
      assertEquals(EfxTranslator.translateExpression(deps, VERSION, expression),
          EfxTranslator.translateExpression(deps, VERSION, entity));
    }
  }

  @Test
  void simplificationPreservesAnExplicitRoleAndItsFollowingPredicate() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String entity = "WITH Organisation COMPUTE this[is BuyerOrganisation][.isAcquiringCpb is not present] is present";
    String fields = "WITH ND-Organization COMPUTE ND-Organization[is BuyerOrganisation]"
        + "[OPP-052-Organization is not present] is present";
    assertEquals(entity, deps.simplifyExpression(VERSION, entity, Notation.ENTITY));
    assertEquals(fields, deps.simplifyExpression(VERSION, entity, Notation.FIELD));
    assertEquals(entity, deps.simplifyExpression(VERSION, fields, Notation.ENTITY));
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, entity),
        EfxTranslator.translateExpression(deps, VERSION, fields));
  }

  @Test
  void aLaterSiblingRoleKeepsTheOriginalMembershipCondition() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String selection = "ND-Organization[OPT-200-Organization-Company in OPT-300-Procedure-Buyer][is EconomicOperator]";
    String expression = deps.simplifyExpression(VERSION, "WITH ND-Root SELECT " + selection, Notation.ENTITY);
    assertTrue(expression.contains(" in "), expression);
    assertTrue(expression.contains("[is EconomicOperator]"), expression);
    var root = xpath.evaluateSingle("/*", companyNotice());
    assertEquals(xpath.evaluate(EfxTranslator.translateExpression(deps, VERSION, "WITH ND-Root SELECT " + selection), root).stream().toList(),
        xpath.evaluate(EfxTranslator.translateExpression(deps, VERSION, expression), root).stream().toList());
    String template = "WITH " + selection + " DISPLAY Organisation;";
    String rewritten = deps.simplifyTemplate(VERSION, template, Notation.ENTITY);
    assertTrue(rewritten.contains(" in "), rewritten);
    var identifiers = deps.simplifyTemplate(VERSION, rewritten, Notation.FIELD);
    assertEquals(rewritten, deps.simplifyTemplate(VERSION, identifiers, Notation.ENTITY));
  }

  @Test
  void roleFiltersKeepMatchingOccurrencesAndExposeTheirOwnMembers() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var root = xpath.evaluateSingle("/*", companyNotice());
    String entity = "WITH notice SELECT BuyerOrganisation.isGroupLead";
    String explicitRole = "WITH ND-Root SELECT Organisation[is BuyerOrganisation].isGroupLead";
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, explicitRole),
        EfxTranslator.translateExpression(deps, VERSION, entity));
    var flags = xpath.evaluate("//efbc:GroupLeadIndicator", root).stream().toList();
    assertEquals(2, flags.size());
    for (String source : List.of(entity, explicitRole)) {
      var script = EfxTranslator.translateExpression(deps, VERSION, source);
      assertEquals(flags, xpath.evaluate(script, root).stream().toList());
    }

    var companies = xpath.evaluate("//efac:Company", root);
    var size = deps.bodyAtOccurrence(VERSION,
        "WITH ND-Company SELECT this.Organisation[is EconomicOperator].size");
    for (var company : companies) {
      assertEquals(xpath.evaluate("efbc:CompanySizeCode", company).stream().toList(),
          xpath.evaluate(size, company).stream().toList());
    }

    String filtered = "notice.organisations[is BuyerOrganisation]";
    var matches = xpath.evaluate("//efac:Organization[efbc:GroupLeadIndicator]", root).stream().toList();
    for (String selection : List.of(filtered, "BuyerOrganisation[is BuyerOrganisation]")) {
      var script = EfxTranslator.translateExpression(deps, VERSION, "WITH notice SELECT " + selection);
      assertEquals(matches, xpath.evaluate(script, root).stream().toList());
    }
    var lead = EfxTranslator.translateExpression(deps, VERSION, "WITH notice SELECT " + filtered + "[.isGroupLead]");
    assertEquals(List.of(matches.getLast()), xpath.evaluate(lead, root).stream().toList());
    var first = EfxTranslator.translateExpression(deps, VERSION,
        "WITH notice SELECT notice.organisations[at 1][is BuyerOrganisation]");
    assertEquals(0, xpath.evaluate(first, root).size());
    var repeated = assertThrows(TypeMismatchException.class, () -> EfxTranslator.translateExpression(deps, VERSION,
        "WITH notice COMPUTE string-length(" + filtered + ".identifier)"));
    assertEquals(TypeMismatchException.ErrorCode.FIELD_MAY_REPEAT, repeated.getErrorCode());
    var scalar = EfxTranslator.translateExpression(deps, VERSION,
        "WITH notice COMPUTE string-length(notice.organisations[at 3][is BuyerOrganisation].identifier)");
    assertEquals("8", xpath.evaluateSingle(scalar, root).getStringValue());
    assertEquals(Set.of("ND-Organization", "ND-ContractingParty", BUYER_REFERENCE, ORGANISATION_ID,
        "OPP-050-Organization"), EfxTranslator.extractComputeDependencies(deps, VERSION,
            "WITH notice COMPUTE " + filtered + ".isGroupLead"));
  }

  @Test
  void roleMembershipUsesOnlySdkIdentityReferences() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String collection = "EconomicOperator";
    String ids = EfxTranslator.translateExpression(deps, VERSION, "WITH notice COMPUTE " + collection + ".identifier");
    // All three organisations occur among the notice's references. Only the second is a tenderer.
    assertEquals(List.of("ORG-0002"), xpath.evaluate(ids, notice).stream().map(XdmItem::getStringValue).toList());
    var expected = Set.of("ND-Organization", ORGANISATION_ID,
        "OPT-300-Tenderer", "OPT-301-Tenderer-SubCont", "BT-808-Review",
        "ND-Tenderer", "ND-SubContractor", "ND-TenderingParty", "ND-AppealingParty", "ND-ReviewStatus");
    assertEquals(expected, EfxTranslator.extractComputeDependencies(deps, VERSION, "WITH notice COMPUTE count(" + collection + ")"));
    String entity = "WITH notice SELECT " + collection + ".size";
    String explicitRole = "WITH ND-Root SELECT Organisation[is EconomicOperator].size";
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, explicitRole),
        EfxTranslator.translateExpression(deps, VERSION, entity));

    String variable = "WITH notice COMPUTE for context:$org in notice.organisations[is BuyerOrganisation] return $org.isGroupLead";
    String canonical = EfxTranslator.rewriteExpression(deps, VERSION, variable, Notation.FIELD);
    assertEquals(variable, EfxTranslator.rewriteExpression(deps, VERSION, canonical, Notation.ENTITY));
    for (String expression : List.of(variable, canonical)) {
      var script = EfxTranslator.translateExpression(deps, VERSION, expression);
      var root = xpath.evaluateSingle("/*", companyNotice());
      assertEquals(List.of("false", "true"), xpath.evaluate(script, root).stream().map(XdmItem::getStringValue).toList());
    }
  }

  @Test
  void aRoleFilteredContextTypesItsViewLineAndItsValidationRule() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String context = "WITH notice.organisations[is BuyerOrganisation]";
    String view = context + " DISPLAY ${.isGroupLead is present};";
    String ids = EfxTranslator.rewriteTemplate(deps, VERSION, view, Notation.FIELD);
    assertTrue(ids.contains("[is BuyerOrganisation]"));
    assertTrue(ids.contains("OPP-050-Organization"));
    assertEquals(view, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(EfxTranslator.translateTemplate(deps, VERSION, view), EfxTranslator.translateTemplate(deps, VERSION, ids));

    String rule = "---- STAGE 1m ----\n" + context
        + "\n  ASSERT .isGroupLead AS ERROR R-AR0-OPR FOR OPP-050-Organization IN *;";
    String canonical = EfxTranslator.rewriteRules(deps, VERSION, rule, Notation.FIELD);
    var root = xpath.evaluateSingle("/*", companyNotice());
    for (String source : List.of(rule, canonical)) {
      var generated = EfxTranslator.translateRules(deps, VERSION, source).get("static/validation-stage-1m.sch");
      var schema = processor.newDocumentBuilder().build(new StreamSource(new StringReader(generated)));
      var assertion = xpath.evaluateSingle("//*[@id='R-AR0-OPR']", schema);
      var contexts = xpath.evaluate(xpath.evaluateSingle("../@context", assertion).getStringValue(), root);
      assertEquals(2, contexts.size());
      String test = xpath.evaluateSingle("@test", assertion).getStringValue();
      assertEquals("false", xpath.evaluateSingle(test, contexts.itemAt(0)).getStringValue());
      assertEquals("true", xpath.evaluateSingle(test, contexts.itemAt(1)).getStringValue());
    }
  }

  @Test
  void roleFiltersRejectInvalidSubjectsAndUnknownTypesAtCompilation() {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String subject : List.of("notice.organisations.identifier", ORGANISATION_ID, "notice.lots", "'literal'")) {
      var error = assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(deps, VERSION,
          "WITH notice COMPUTE " + subject + "[is BuyerOrganisation]"));
      assertEquals(SymbolResolutionException.ErrorCode.INVALID_ROLE_FILTER, error.getErrorCode());
    }
    var unknown = assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(deps, VERSION,
        "WITH notice SELECT notice.organisations[is ImaginaryRole]"));
    assertEquals(SymbolResolutionException.ErrorCode.UNKNOWN_SYMBOL, unknown.getErrorCode());
  }

  @Test
  void aBuyerMembershipTestKeepsTheGroupLeadFlagOnTheSelectedOrganisation() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var document = companyNotice();
    String selection = "WITH ND-Root SELECT ND-Organization[OPT-200-Organization-Company in OPT-300-Procedure-Buyer]";
    String entity = EfxTranslator.rewriteExpression(deps, VERSION, selection, Notation.ENTITY);
    String canonical = EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD);
    var root = xpath.evaluateSingle("/*", document);
    var organisations = xpath.evaluate("//efac:Organization[efbc:GroupLeadIndicator]", document);
    assertEquals(2, organisations.size());
    for (String source : List.of(selection, entity, canonical)) {
      var selected = xpath.evaluate(EfxTranslator.translateExpression(deps, VERSION, source), root);
      assertEquals(organisations.stream().toList(), selected.stream().toList(), source);
    }

    String local = "WITH ND-Organization SELECT OPP-050-Organization";
    String member = EfxTranslator.rewriteExpression(deps, VERSION, local, Notation.ENTITY);
    String identifiers = EfxTranslator.rewriteExpression(deps, VERSION, member, Notation.FIELD);
    for (String source : List.of(local, member, identifiers)) {
      String script = deps.bodyAtOccurrence(VERSION, source);
      for (var org : organisations) {
        assertEquals(xpath.evaluate("efbc:GroupLeadIndicator", org).stream().toList(),
            xpath.evaluate(script, org).stream().toList(), source);
      }
    }
    var keyed = deps.bodyAtOccurrence(VERSION,
        "WITH notice.organisations SELECT BuyerOrganisation[of .identifier].isGroupLead");
    for (var org : organisations) {
      assertEquals(xpath.evaluate("efbc:GroupLeadIndicator", org).stream().map(XdmItem::getStringValue).toList(),
          xpath.evaluate(keyed, org).stream().map(XdmItem::getStringValue).toList());
    }
  }

  @Test
  void movingAPredicateRequiresTheWholeConditionToSelectTheSameFieldOccurrences() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String flag = "OPP-050-Organization == TRUE";
    String touchpoint = "'TPO-shared' in OPT-201-Organization-TouchPoint";
    for (String condition : List.of(flag + " and TRUE", "FALSE or " + flag,
        touchpoint + " and " + flag, flag + " or " + touchpoint)) {
      String source = "WITH ND-Root COMPUTE OPT-200-Organization-Company[" + condition + "]";
      String plain = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.ENTITY);
      assertEquals(plain, deps.simplifyExpression(VERSION, source, Notation.ENTITY));
      assertEquals(EfxTranslator.translateExpression(deps, VERSION, source),
          EfxTranslator.translateExpression(deps, VERSION, plain));
    }
  }

  @Test
  void aRootedIndicatorPredicateKeepsTheIdentifiersOfEachMatchingOrganisation() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String id = "OPT-200-Organization-Company";
    String flag = "OPP-050-Organization";
    var document = companyNotice();
    var root = xpath.evaluateSingle("/*", document);
    for (String value : List.of("TRUE", "FALSE")) {
      String identifiers = id + "[" + flag + " == " + value + "]";
      String entity = "Organisation.identifier[" + flag + " == " + value + "]";
      String expression = "WITH ND-Root COMPUTE count(" + identifiers + ")";
      String rewritten = "WITH notice COMPUTE count(" + entity + ")";
      assertEquals(rewritten, deps.simplifyExpression(VERSION, expression, Notation.ENTITY));
      assertEquals(expression, deps.simplifyExpression(VERSION, rewritten, Notation.FIELD));

      // Both organisations have the same ID. Compare the selected nodes, not their string values.
      var expected = xpath.evaluate("//efac:Organization[efbc:GroupLeadIndicator='" + value.toLowerCase(java.util.Locale.ROOT)
          + "']/efac:Company/cac:PartyIdentification/cbc:ID", document);
      assertEquals(1, expected.size());
      for (String selection : List.of(identifiers, entity)) {
        String script = EfxTranslator.translateExpression(deps, VERSION, "WITH ND-Root SELECT " + selection);
        assertEquals(expected.stream().toList(), xpath.evaluate(script, root).stream().toList());
      }
    }

    String local = "WITH ND-Organization COMPUTE count(" + id + "[" + flag + " == TRUE])";
    assertEquals("WITH Organisation COMPUTE count(.identifier[OPP-050-Organization == TRUE])",
        deps.simplifyExpression(VERSION, local, Notation.ENTITY));
  }

  @Test
  void companyReadsSelectTheSameNodesAsMembersOfTheContainingOrganisation() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var document = companyNotice();
    var companies = xpath.evaluate(symbols.getAbsolutePathOfNode("ND-Company").getScript(), document);
    assertEquals(3, companies.size());
    var organisation = deps.bodyAtOccurrence(VERSION, "WITH ND-Company SELECT ND-Organization");
    for (var company : companies) {
      assertEquals(List.of(((XdmNode) company).getParent()), xpath.evaluate(organisation, company).stream().toList());
    }
    var properties = Map.of("OPT-200-Organization-Company", "identifier", NAME, "name",
        NAME + "-Language", "name@languageID", STREET, "address.addressLine1",
        "BT-510(b)-Organization-Company", "address.addressLine2", "BT-513-Organization-Company", "address.town",
        "BT-514-Organization-Company", "address.country", "OPT-201-Organization-TouchPoint", "touchpoints.identifier");
    for (var member : properties.entrySet()) {
      String identifiers = "WITH ND-Company SELECT " + member.getKey();
      // Touchpoints must still be those of the selected organisation.
      String ownerName = member.getValue().equals("touchpoints.identifier") ? "this.Organisation" : "Organisation";
      String entity = "WITH ND-Company SELECT " + ownerName + "." + member.getValue();
      assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, identifiers, Notation.ENTITY));
      String canonical = member.getKey().equals(NAME + "-Language") ? "WITH ND-Company SELECT " + NAME + "@languageID" : identifiers;
      assertEquals(canonical, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
      assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, canonical, Notation.ENTITY));
      var local = deps.bodyAtOccurrence(VERSION, identifiers);
      var throughOwner = deps.bodyAtOccurrence(VERSION, entity);
      var fromOwner = deps.bodyAtOccurrence(VERSION, "WITH notice.organisations SELECT ." + member.getValue());
      for (var company : companies) {
        var owner = ((XdmNode) company).getParent();
        var expected = xpath.evaluate(fromOwner, owner).stream().toList();
        assertEquals(expected, xpath.evaluate(local, company).stream().toList(), identifiers);
        assertEquals(expected, xpath.evaluate(throughOwner, company).stream().toList(), entity);
      }
      assertTrue(xpath.evaluate(local, companies.itemAt(1)).size() > 0, member.getValue());
    }
    String size = "WITH ND-Company SELECT BT-165-Organization-Company";
    assertEquals("WITH ND-Company SELECT BT-165-Organization-Company", EfxTranslator.rewriteExpression(deps, VERSION, size, Notation.ENTITY));
    assertEquals(SymbolResolutionException.ErrorCode.INVALID_STRUCTURAL_PARENT, assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.translateExpression(deps, VERSION, "WITH ND-Company SELECT this.EconomicOperator.size")).getErrorCode());
    var byKey = deps.bodyAtOccurrence(VERSION, "WITH ND-Company SELECT notice.organisations[of 'ORG-0001'].name");
    var localName = deps.bodyAtOccurrence(VERSION, "WITH ND-Company SELECT " + NAME);
    var first = companies.itemAt(1);
    assertEquals(List.of("First", "Premier"), xpath.evaluate(localName, first).stream().map(XdmItem::getStringValue).toList());
    assertEquals(List.of("First", "Premier", "Second"), xpath.evaluate(byKey, first).stream().map(XdmItem::getStringValue).toList());
  }

  @ParameterizedTest
  @CsvSource({
      "R-PFU-0U1,ND-LotTenderOriginCountry,BT-191-Tender,Tender.originCountries,notice.result.tenders.originCountries,",
      "R-VUI-M9B,ND-SubcontractingIndication,BT-651-Lot,Lot.tenderingTerms.subcontractingIndications,notice.lots.tenderingTerms.subcontractingIndications,",
      "R-A4X-NTN,ND-UBONationality,BT-706-UBO,UBO.nationality,notice.ubos.nationality,",
      "R-KXV-0IT,ND-AppealRemedy,BT-792-Review,ReviewStatus.remedyTypes,notice.reviewStatuses.remedyTypes,",
      "R-KEY-3G1,ND-SubContractorTakerReference,OPT-301-Tenderer-MainCont,SubContractor.mainContractors:identifier,notice.result.tenderingParties.subContractors.mainContractors:identifier,OPT-300-Tenderer",
      "R-2A0-WBV,ND-LotResultTenderReference,OPT-320-LotResult,LotResult.tenderReferences:identifier,notice.result.lotResults.tenderReferences:identifier,OPT-321-Tender"
  })
  void presenceRulesReadEachRepeatedContainersOwnField(String ruleId, String node, String field,
      String member, String collection, String targetIdentifierField) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String original = Files.readString(corpus.getRulesFile().resolveSibling("stage-1m.efx"));
    String entity = EfxTranslator.rewriteRules(deps, VERSION, original, Notation.ENTITY);
    String canonical = EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD);
    assertEquals(entity, EfxTranslator.rewriteRules(deps, VERSION, canonical, Notation.ENTITY));
    // FOR names the field. The assertionStart must read it from this particular occurrence.
    String assertionStart = "WITH " + node + "\n  ASSERT ";
    String local = assertionStart + field + " is present";
    assertTrue(entity.contains(local + "\n    AS ERROR " + ruleId + "\n    FOR " + member + "\n"), ruleId);
    String anchored = entity.replace(local, assertionStart + member + " is present");
    String broader = entity.replace(local, assertionStart + collection + " is present");
    var document = processor.newDocumentBuilder().build(new StreamSource(this.getClass().getResource(
        "SdkBusinessEntityResolverTest/repeated-field-contexts.xml").toExternalForm()));
    var wrappers = xpath.evaluate(symbols.getAbsolutePathOfNode(node).getScript(), document).stream().toList();
    if (targetIdentifierField != null) {
      var references = xpath.evaluate(symbols.getAbsolutePathOfField(field).getScript(), document)
          .stream().map(XdmItem::getStringValue).toList();
      var targets = xpath.evaluate(symbols.getAbsolutePathOfField(targetIdentifierField).getScript(), document)
          .stream().map(XdmItem::getStringValue).toList();
      assertEquals(2, references.size());
      assertTrue(targets.contains(references.getFirst()));
      assertFalse(targets.contains(references.getLast()));
    }
    for (String source : List.of(original, entity, canonical, anchored, broader)) {
      var generated = EfxTranslator.translateRules(deps, VERSION, source).get("static/validation-stage-1m.sch");
      var schema = processor.newDocumentBuilder().build(new StreamSource(new StringReader(generated)));
      var assertion = xpath.evaluateSingle("//*[@id='" + ruleId + "']", schema);
      assertEquals(node + "_" + field, xpath.evaluateSingle("@diagnostics", assertion).getStringValue());
      String context = xpath.evaluateSingle("../@context", assertion).getStringValue();
      assertEquals(wrappers, xpath.evaluate(context, document).stream().toList());
      // The second occurrence has no field. For ID references the third contains an unmatched ID.
      boolean emptyOccurrencePasses = source.equals(anchored) || source.equals(broader);
      var expected = targetIdentifierField != null ? List.of(true, emptyOccurrencePasses, true)
          : List.of(true, emptyOccurrencePasses);
      assertEquals(expected, assertionOutcomes(schema, ruleId, document), ruleId);
    }
  }

  @Test
  void winningCompaniesSharingAnIdentifierMustEachProvideTheirOwnSize() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String original = Files.readString(corpus.getRulesFile().resolveSibling("stage-4m.efx"));
    String entity = EfxTranslator.rewriteRules(deps, VERSION, original, Notation.ENTITY);
    String canonical = EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD);
    assertEquals(entity, EfxTranslator.rewriteRules(deps, VERSION, canonical, Notation.ENTITY));

    var document = companyNotice();
    for (String source : List.of(original, entity, canonical)) {
      var generated = EfxTranslator.translateRules(deps, VERSION, source);
      var schema = processor.newDocumentBuilder().build(new StreamSource(
          new StringReader(generated.get("dynamic/validation-stage-4m-29.sch"))));
      var assertion = xpath.evaluateSingle("//*[@id='R-VSP-FAU']", schema);
      assertEquals("ND-Company_BT-165-Organization-Company", xpath.evaluateSingle("@diagnostics", assertion).getStringValue());

      // Evaluate the SDK's winning-party and organisation bindings in declaration order.
      var query = new StringBuilder();
      for (var binding : xpath.evaluate("/*/*:let", schema)) {
        query.append("let $").append(xpath.evaluateSingle("@name", binding).getStringValue())
            .append(" := ").append(xpath.evaluateSingle("@value", binding).getStringValue()).append("\n");
      }
      query.append("return ").append(xpath.evaluateSingle("../@context", assertion).getStringValue())
          .append(" ! (").append(xpath.evaluateSingle("@test", assertion).getStringValue()).append(")");
      var check = noticeQueryCompiler().compile(query.toString()).load();
      check.setContextItem(document);
      // The first company has no winning ID. The two winning companies share ORG-0001.
      assertEquals(List.of("true", "true", "false"), check.evaluate().stream().map(XdmItem::getStringValue).toList());
    }
  }

  @Test
  void theProcedureOwnsTheRelaunchIndicator() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    assertEquals(List.of("notice.procedure"), symbols.getEntityNotationsOfNode("ND-ProcedureTenderingProcess"));
    assertEquals(List.of("notice.procedure.isProcedureRelaunch"), symbols.getEntityNotationsOfField("BT-634-Procedure"));
    assertNull(symbols.getTypeOfEntityProperty("notice.tenderingProcess"));
    assertThrows(SymbolResolutionException.class, () -> symbols.getAnchorNodeOfEntity("ProcedureTenderingProcess"));
    assertEquals("WITH Procedure SELECT .isProcedureRelaunch", EfxTranslator.rewriteExpression(deps, VERSION,
        "WITH ND-ProcedureTenderingProcess SELECT BT-634-Procedure", Notation.ENTITY));
    String withinExtension = "WITH ND-ProcedureTenderingProcessExtension SELECT ";
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, withinExtension + "BT-634-Procedure"),
        EfxTranslator.translateExpression(deps, VERSION, withinExtension + "this.Procedure.isProcedureRelaunch"));
  }

  @Test
  void tenderingProcessesKeepTheirPropertiesWithoutTheEmptyBaseType() {
    assertThrows(SymbolResolutionException.class, () -> symbols.getPropertiesOfEntity("TenderingProcess"));
    assertNull(symbols.getBaseEntity("PartTenderingProcess"));
    assertEquals("PartTenderingProcess", symbols.getBaseEntity("LotTenderingProcess"));
    assertEquals("PartTenderingProcess", symbols.getTypeOfEntityProperty("notice.parts.tenderingProcess").entityType());
    assertEquals("LotTenderingProcess", symbols.getTypeOfEntityProperty("notice.lots.tenderingProcess").entityType());
    assertEquals(field("BT-634-Lot"),
        symbols.getDataElementOfEntityProperty("notice.lots.tenderingProcess.isProcedureRelaunch"));
  }

  @Test
  void lotsAndPartsHaveOnePathToTheirAppealTerms() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String type : List.of("Lot", "Part")) {
      String path = type.equals("Lot") ? "notice.lots" : "notice.parts";
      String terms = path + ".tenderingTerms.appealTerms";
      assertNull(symbols.getTypeOfEntityProperty(path + ".appealTerms"));
      assertEquals(List.of(terms), symbols.getEntityNotationsOfNode("ND-" + type + "ReviewTerms"));
      assertEquals(List.of(terms + ".mediator"), symbols.getEntityNotationsOfField("OPT-301-" + type + "-Mediator"));
      String field = "WITH ND-" + type + "TenderingTerms SELECT OPT-301-" + type + "-Mediator";
      String entity = "WITH " + type + ".tenderingTerms SELECT .appealTerms.mediator:identifier";
      assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, field, Notation.ENTITY));
      assertEquals(field, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    }
    assertNull(symbols.getTypeOfEntityProperty("notice.parts.tenderingTerms.appealTerms.reviewDeadlineDescription"));
    assertEquals("cbc:Description", deps.bodyAtOccurrence(VERSION,
        "WITH ND-ReviewPresentationPeriod SELECT this.LotAppealTerms.reviewDeadlineDescription"));
  }

  @Test
  void aRuleOnAnOptionalCompanySkipsOrganisationsWithoutACompany() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String id = "OPT-200-Organization-Company";
    String rule = "---- STAGE 1m ----\nWITH ND-Company\n  ASSERT " + id + " is present AS ERROR R-AR0-OPR FOR " + id + " IN *;";
    var document = companyNotice();
    String entity = EfxTranslator.rewriteRules(deps, VERSION, rule, Notation.ENTITY);
    String canonical = EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD);
    assertEquals(entity, EfxTranslator.rewriteRules(deps, VERSION, canonical, Notation.ENTITY));
    for (var source : List.of(rule, entity, canonical)) {
      var schema = EfxTranslator.translateRules(deps, VERSION, source).get("static/validation-stage-1m.sch");
      var xml = processor.newDocumentBuilder().build(new StreamSource(new StringReader(schema)));
      assertEquals(List.of(false, true, true), assertionOutcomes(xml, "R-AR0-OPR", document));
    }
    String broader = "---- STAGE 1m ----\nWITH notice.organisations\n  ASSERT .identifier is present AS ERROR R-AR0-OPR FOR " + id + " IN *;";
    var schema = EfxTranslator.translateRules(deps, VERSION, broader).get("static/validation-stage-1m.sch");
    var xml = processor.newDocumentBuilder().build(new StreamSource(new StringReader(schema)));
    assertEquals(List.of(false, false, true, true), assertionOutcomes(xml, "R-AR0-OPR", document));
  }

  private static XdmNode vehicleGroupNotice() throws Exception {
    return processor.newDocumentBuilder().build(new StreamSource(SdkBusinessEntityResolverTest.class
        .getResource("SdkBusinessEntityResolverTest/cvd-groups.xml").toExternalForm()));
  }

  private static List<List<String>> valuesPerContext(String expression, Iterable<XdmItem> contexts) throws Exception {
    var script = new SdkCorpusDependencyFactory(symbols).bodyAtOccurrence(VERSION, expression);
    var values = new ArrayList<List<String>>();
    for (var context : contexts) {
      values.add(xpath.evaluate(script, context).stream().map(XdmItem::getStringValue).toList());
    }
    return values;
  }

  @Test
  void vehicleCategoryReadsPreserveTheContractTypeGroupsWithinEachLotResult() throws Exception {
    var document = vehicleGroupNotice();
    var lots = xpath.evaluate(symbols.getAbsolutePathOfNode("ND-LotResult").getScript(), document);
    var groups = xpath.evaluate(symbols.getAbsolutePathOfNode("ND-StrategicProcurementInformationLotResult").getScript(), document);
    var contractTypes = List.of("oth-serv-contr", "veh-acq");
    var categories = List.of("n2-n3", "n2-n3", "m3");
    assertEquals(List.of(contractTypes, contractTypes),
        valuesPerContext("WITH notice.result.lotResults SELECT .cvdContractTypes", lots));
    assertEquals(List.of(contractTypes, contractTypes, contractTypes, contractTypes), valuesPerContext(
        "WITH ND-StrategicProcurementInformationLotResult SELECT LotResult.cvdContractTypes", groups));
    assertEquals(List.of(categories, categories),
        valuesPerContext("WITH notice.result.lotResults SELECT .vehicleProcurementDetails.categoryCode", lots));

    var expected = Map.of("BT-735-LotResult", List.of(List.of("oth-serv-contr"), List.of("veh-acq"),
            List.of("oth-serv-contr"), List.of("veh-acq")),
        "BT-723-LotResult", List.of(List.of("n2-n3"), List.of("n2-n3", "m3"), List.of("n2-n3", "n2-n3"), List.of("m3")));
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (var field : expected.entrySet()) {
      String source = "WITH ND-StrategicProcurementInformationLotResult SELECT " + field.getKey();
      String entity = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.ENTITY);
      String canonical = EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD);
      assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, canonical, Notation.ENTITY));
      for (String expression : List.of(source, entity, canonical)) {
        assertEquals(field.getValue(), valuesPerContext(expression, groups), expression);
      }
    }
  }

  @Test
  void vehicleCategoryUniquenessIsCheckedOncePerContractTypeGroup() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var document = vehicleGroupNotice();
    String rule = """
        --- STAGE 5 ---
        WITH ND-StrategicProcurementInformationLotResult
          ASSERT count(BT-723-LotResult) == count(distinct-values(BT-723-LotResult))
            AS ERROR R-C19-KO9 FOR BT-723-LotResult IN 29;
        """;
    String entity = EfxTranslator.rewriteRules(deps, VERSION, rule, Notation.ENTITY);
    String canonical = EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD);
    assertEquals(entity, EfxTranslator.rewriteRules(deps, VERSION, canonical, Notation.ENTITY));
    for (String source : List.of(rule, entity, canonical)) {
      var schema = EfxTranslator.translateRules(deps, VERSION, source).get("static/validation-stage-5-29.sch");
      var xml = processor.newDocumentBuilder().build(new StreamSource(new StringReader(schema)));
      assertEquals(List.of(true, true, false, true), assertionOutcomes(xml, "R-C19-KO9", document));
    }
    var lots = xpath.evaluate(symbols.getAbsolutePathOfNode("ND-LotResult").getScript(), document);
    assertEquals(List.of(List.of("false"), List.of("false")), valuesPerContext(
        "WITH notice.result.lotResults COMPUTE .vehicleProcurementDetails.categoryCode has no duplicates", lots));
  }

  @Test
  void organisationMembershipReadsTendererIdsFromTheSameExtension() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ids = "WITH ND-Organization COMPUTE OPT-200-Organization-Company in OPT-300-Tenderer";
    String entity = "WITH Organisation COMPUTE .identifier in Tenderer:identifier";
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    String absolute = "WITH Organisation COMPUTE .identifier in notice.result.tenderingParties.tenderers:identifier";
    String absoluteIds = "WITH ND-Organization COMPUTE OPT-200-Organization-Company in /OPT-300-Tenderer";
    assertEquals(absoluteIds, EfxTranslator.rewriteExpression(deps, VERSION, absolute, Notation.FIELD));
    assertEquals(absolute, EfxTranslator.rewriteExpression(deps, VERSION, absoluteIds, Notation.ENTITY));
    var organisations = xpath.evaluate(symbols.getAbsolutePathOfNode("ND-Organization").getScript(), notice);
    for (String source : List.of(ids, entity, absoluteIds, absolute)) {
      var compiled = deps.bodyAtOccurrence(VERSION, source);
      var matches = new ArrayList<String>();
      for (var org : organisations) {
        matches.add(xpath.evaluateSingle(compiled, org).getStringValue());
      }
      assertEquals(List.of("false", "true", "false"), matches);
    }
  }

  @Test
  void filtersContractsWithinTheDeclaredNoticeResult() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String original = "WITH ND-NoticeResult COMPUTE OPT-316-Contract['TEN-0002' in BT-3202-Contract]:rawValue";
    String entity = "WITH NoticeResult COMPUTE .contracts['TEN-0002' in .tenderReferences:identifier].identifier:rawValue";
    var result = xpath.evaluateSingle(symbols.getAbsolutePathOfNode("ND-NoticeResult").getScript(), notice);
    checkFieldPredicate(original, entity, result, List.of("CON-0001"));
    assertEquals(List.of("CON-0001"), xpath.evaluate(EfxTranslator.translateExpression(deps, VERSION, original), result)
        .stream().map(XdmItem::getStringValue).toList());
    // The SDK allows a single notice result, so every selected lot result sees the same contracts.
    assertTrue(resolver.canReadFieldFromNotice(node("ND-LotResult"), "OPT-316-Contract"));
  }

  @Test
  void ruleContextsSelectTheSameLotByIdentityInBothNotations() throws Exception {
    for (String selection : List.of("ND-Lot", "notice.lots")) {
      assertEquals(List.of("LOT-0002"), matchRuleContext(selection + "[of 'LOT-0002']",
          "cac:ProcurementProjectLot", "cbc:ID"));
      assertEquals(List.of("PAR-0001"), matchRuleContext("EVERY " + selection + "[of 'PAR-0001']",
          "cac:ProcurementProjectLot", "cbc:ID"));
    }
    var deps = new SdkCorpusDependencyFactory(symbols);
    String source = "---- STAGE 1a ----\nWITH ND-Lot[BT-137-Lot == 'LOT-0002']\n"
        + " ASSERT TRUE AS ERROR R-K7P-M2Q FOR " + NAME + " IN 1;";
    for (var notation : Notation.values()) {
      String rewritten = deps.simplifyRules(VERSION, source, notation);
      assertTrue(rewritten.contains("[of 'LOT-0002']"));
      var graph = new EfxValidationDependencyExtractor(symbols, null).extractDependencyGraph(rewritten);
      assertTrue(graph.getFieldEntries().stream().anyMatch(field -> field.getId().equals("BT-137-Lot")));
    }
  }

  @Test
  void foldingOneOwnerReadKeepsTheBindingNeededByAnotherRead() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ids = """
        WITH context:$efxOwner1 = /ND-ContractingParty DISPLAY buyer;
          WITH .address DISPLAY ${$efxOwner1::BT-11-Procedure-Buyer};
          WITH ND-BuyerLegalType DISPLAY ${$efxOwner1::BT-11-Procedure-Buyer};
        """;
    String entity = """
        WITH context:$efxOwner1 = notice.buyers DISPLAY buyer;
          WITH .address DISPLAY ${.Buyer.buyerLegalType};
          WITH ND-BuyerLegalType DISPLAY ${$efxOwner1.buyerLegalType};
        """;
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    String canonical = EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD);
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, canonical, Notation.ENTITY));
  }

  @Test
  void inheritedAddressRetainsTheBuyerIterationThatSelectedIt() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String entity = """
        WITH notice.buyers DISPLAY buyer;
          WITH .address DISPLAY ${.Buyer.buyerLegalType};
        """;
    String ids = EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD);
    assertTrue(ids.contains("context:$efxOwner1 = notice.buyers"), ids);
    assertTrue(ids.contains("$efxOwner1::BT-11-Procedure-Buyer"), ids);
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    for (String view : List.of(entity, ids)) {
      var compiled = display(view);
      // The buyer binding is initialized in the outer loop and passed to the address loop.
      var outer = compiled.loops.stream().filter(loop -> loop.arguments().stream().anyMatch(a -> a.getValue().equals("."))).findFirst().orElseThrow();
      var inner = compiled.loops.stream().filter(loop -> loop.arguments().stream().anyMatch(a -> a.getValue().equals("$efxOwner1"))).findFirst().orElseThrow();
      var parameter = outer.arguments().iterator().next();
      var input = processor.newDocumentBuilder().build(new StreamSource(
          this.getClass().getResource("SdkBusinessEntityResolverTest/buyer-owners.xml").toExternalForm()));
      var query = noticeQueryCompiler().compile("(" + outer.path().getScript() + ") ! (let $" + parameter.getName()
          + " := " + parameter.getValue() + " return (" + inner.path().getScript() + ") ! (" + compiled.value.getScript() + "))").load();
      query.setContextItem(input);
      assertEquals(List.of("body-pl", "la"), query.evaluate().stream().map(XdmItem::getStringValue).toList());
    }
    assertEquals(EfxTranslator.translateTemplate(deps, VERSION, entity),
        EfxTranslator.translateTemplate(deps, VERSION, entity.replace(".Buyer.", "this.Buyer.")));
    assertEquals(SymbolResolutionException.ErrorCode.INVALID_STRUCTURAL_PARENT,
        assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateTemplate(deps, VERSION,
            entity.replace(".Buyer.", ".Notice."))).getErrorCode());
    String explicit = entity.replace("WITH notice.buyers", "WITH context:$buyer = notice.buyers");
    String explicitIds = EfxTranslator.rewriteTemplate(deps, VERSION, explicit, Notation.FIELD);
    assertTrue(explicitIds.contains("$buyer::BT-11-Procedure-Buyer"), explicitIds);
    assertEquals(explicit, EfxTranslator.rewriteTemplate(deps, VERSION, explicitIds, Notation.ENTITY));
    var fromVariable = explicit.replace("WITH .address", "WITH context:$addr = $buyer.address")
        .replace("${.Buyer.", "${$addr.Buyer.");
    var variableIds = EfxTranslator.rewriteTemplate(deps, VERSION, fromVariable, Notation.FIELD);
    assertTrue(variableIds.contains("$buyer::BT-11-Procedure-Buyer"), variableIds);
    assertEquals(display(explicit).value.getScript(), display(fromVariable).value.getScript());
    assertEquals(EfxTranslator.translateTemplate(deps, VERSION, entity),
        EfxTranslator.translateTemplate(deps, VERSION, entity.replace("notice.buyers", "/ND-ContractingParty")));
    for (String selection : List.of("notice.buyers.address", "ND-CompanyAddress")) {
      var detached = entity.replace("WITH .address", "WITH " + selection);
      assertEquals(SymbolResolutionException.ErrorCode.INVALID_STRUCTURAL_PARENT,
          assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateTemplate(deps, VERSION, detached)).getErrorCode());
    }
    String ownerLine = """
        WITH notice.buyers DISPLAY buyer;
          WITH .address DISPLAY address;
            WITH .Buyer DISPLAY ${.buyerLegalType};
        """;
    String ownerIds = EfxTranslator.rewriteTemplate(deps, VERSION, ownerLine, Notation.FIELD);
    assertTrue(ownerIds.contains("WITH $efxOwner1::ND-ContractingParty"), ownerIds);
    assertEquals(ownerLine, EfxTranslator.rewriteTemplate(deps, VERSION, ownerIds, Notation.ENTITY));
    var collision = entity.replace("notice.buyers DISPLAY", "notice.buyers, text:$efxOwner1 = 'label' DISPLAY");
    var collisionIds = EfxTranslator.rewriteTemplate(deps, VERSION, collision, Notation.FIELD);
    assertTrue(collisionIds.contains("context:$efxOwner2"), collisionIds);
    assertEquals(collision, EfxTranslator.rewriteTemplate(deps, VERSION, collisionIds, Notation.ENTITY));

  }

  @Test
  void inheritedOwnerSurvivesFiltersAndFurtherLookups() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String start = "WITH notice.buyers DISPLAY buyer;\n  WITH .address";
    for (String line : List.of(
        "[.Buyer.buyerLegalType is present] DISPLAY address;",
        "[.Buyer.name is present] DISPLAY address;",
        " DISPLAY ${.Buyer.name};",
        " DISPLAY ${.Buyer.identifier};",
        " DISPLAY ${.Buyer.address is present};",
        " DISPLAY address;\n    WITH this DISPLAY ${.Buyer.name};",
        " DISPLAY address;\n    WITH .Buyer DISPLAY buyer;\n      WITH .address DISPLAY ${.Buyer.name};")) {
      String source = start + line;
      var ids = EfxTranslator.rewriteTemplate(deps, VERSION, source, Notation.FIELD);
      assertFalse(ids.contains("-> ND-"), ids);
      assertEquals(EfxTranslator.translateTemplate(deps, VERSION, source),
          EfxTranslator.translateTemplate(deps, VERSION, ids), ids);
      assertEquals(source, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY), ids);
    }
  }

  private XdmItem sharedBuyerNotice() throws Exception {
    var input = processor.newDocumentBuilder().build(new StreamSource(
        this.getClass().getResource("SdkBusinessEntityResolverTest/buyer-owners.xml").toExternalForm()));
    return xpath.evaluateSingle("/*", input);
  }

  @Test
  void aPredicateAfterAnArrowCanReadTheOccurrenceThatSuppliedTheName() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (var operation : List.of("COMPUTE", "SELECT")) {
      for (var predicate : List.of("[this.Buyer:identifier == 'ORG-0001']", "[.Buyer:identifier == 'ORG-0001']")) {
        var entity = "WITH Buyer " + operation + " .name" + predicate;
        var fields = "WITH ND-ContractingParty " + operation + " " + BUYER_REFERENCE + " -> " + NAME + predicate;
        assertEquals(fields, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
        var back = EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY);
        var script = EfxTranslator.translateExpression(deps, VERSION, entity);
        assertEquals(List.of("Alpha"), valuesAt(script, notice));
        for (var source : List.of(fields, back)) {
          assertEquals(script, EfxTranslator.translateExpression(deps, VERSION, source));
          assertEquals(EfxTranslator.extractComputeDependencies(deps, VERSION, entity),
              EfxTranslator.extractComputeDependencies(deps, VERSION, source));
        }
      }
    }
  }

  @Test
  void sharedOrganisationNamesAreFilteredByTheActualTenderer() throws Exception {
    // The same organisation leads the first party and is a non-leader in the second.
    var document = retainedFixture("repeated-references.xml");
    checkRewrite("WITH Tenderer COMPUTE count(.name[this.Tenderer.isLeader == TRUE])",
        "WITH ND-Tenderer COMPUTE count(OPT-300-Tenderer -> " + NAME + "[this.Tenderer.isLeader == TRUE])",
        document, List.of("1", "0", "1"));
  }

  @ParameterizedTest
  @CsvSource({
      "ContractModification, .identifier, this.ContractModification, BT-1501(c)-Contract -> OPT-316-Contract",
      "notice.contractModifications.signatories, .name, this.ContractSignatory, OPT-300-Contract-Signatory -> BT-500-Organization-Company",
      "notice.result.contracts.signatories, .name, this.ContractSignatory, OPT-300-Contract-Signatory -> BT-500-Organization-Company",
      "Buyer, .name@languageID, this.Buyer, OPT-300-Procedure-Buyer -> BT-500-Organization-Company@languageID"
  })
  void inheritedOwnerSurvivesTheFieldRewrite(String context, String member, String owner, String arrow)
      throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var entity = "WITH " + context + " COMPUTE " + member + "[" + owner + ":identifier is present]";
    var fields = EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD);
    assertTrue(fields.contains(arrow), fields);
    var script = EfxTranslator.translateExpression(deps, VERSION, entity);
    var reads = EfxTranslator.extractComputeDependencies(deps, VERSION, entity);
    for (var source : List.of(fields, EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY))) {
      assertEquals(script, EfxTranslator.translateExpression(deps, VERSION, source));
      assertEquals(reads, EfxTranslator.extractComputeDependencies(deps, VERSION, source));
    }
  }

  @Test
  void aFieldIteratorRetainsTheOwnerBoundByTheSourceIterator() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var entity = "WITH notice COMPUTE for context:$b in Buyer, context:$name in $b.name return $name.Buyer.buyerLegalType";
    var fields = "WITH ND-Root COMPUTE for context:$b in ND-ContractingParty, context:$name in $b::"
        + BUYER_REFERENCE + " -> " + NAME + " return $name.Buyer.buyerLegalType";
    var expected = EfxTranslator.translateExpression(deps, VERSION, entity);
    assertEquals(List.of("body-pl"), valuesAt(expected, notice));
    assertEquals(expected, EfxTranslator.translateExpression(deps, VERSION, fields));
    assertEquals(expected, EfxTranslator.translateExpression(deps, VERSION,
        EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY)));
  }

  @Test
  void anArrowKeepsThePhysicalOwnerAndRejectsAnUnrelatedSource() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var arrow = BUYER_REFERENCE + " -> " + NAME;
    assertEquals(List.of("Alpha"), evaluateEfx("WITH Buyer COMPUTE " + arrow
        + "[.Organisation.identifier == 'ORG-0001']"));
    for (String path : List.of("/" + arrow, NAME, "OPT-300-Tenderer -> " + NAME,
        "OPT-300-Procedure-SProvider -> " + NAME)) {
      var source = "WITH Buyer COMPUTE " + path + "[this.Buyer:identifier == 'ORG-0001']";
      assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(deps, VERSION, source), source);
    }
  }

  @Test
  void aBuyerPredicateKeepsItsOwnerInRulesAndTemplates() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var member = ".name[this.Buyer:identifier == 'ORG-0001']";
    var template = "WITH Buyer DISPLAY ${" + member + "};";
    var fields = EfxTranslator.rewriteTemplate(deps, VERSION, template, Notation.FIELD);
    assertEquals(template, EfxTranslator.rewriteTemplate(deps, VERSION, fields, Notation.ENTITY));
    assertEquals(EfxTranslator.translateTemplate(deps, VERSION, template),
        EfxTranslator.translateTemplate(deps, VERSION, fields));
    var rule = "---- STAGE 1a ----\nWITH Buyer\n  ASSERT " + member
        + " is present AS ERROR R-X1Y-W2Z FOR .name IN 1;";
    var ids = EfxTranslator.rewriteRules(deps, VERSION, rule, Notation.FIELD);
    assertEquals(EfxTranslator.translateRules(deps, VERSION, rule), EfxTranslator.translateRules(deps, VERSION, ids));
    assertEquals(EfxTranslator.extractValidationDependencies(deps, VERSION, rule).toJson(),
        EfxTranslator.extractValidationDependencies(deps, VERSION, ids).toJson());
  }

  @Test
  void anAddressFilterCanReadItsUnnamedBuyer() throws Exception {
    var root = this.sharedBuyerNotice();
    var buyers = xpath.evaluate("cac:ContractingParty", root);
    String condition = "[.Buyer.buyerLegalType == 'la']";
    String entity = ".address" + condition;
    // Keep the address and its buyer together. An arrow cannot target an address node.
    for (int i = 0; i < 2; i++) {
      checkRewriteAtOccurrence("WITH Buyer COMPUTE count(" + entity + ")",
          "WITH Buyer COMPUTE count(" + entity + ")", buyers.itemAt(i), List.of(String.valueOf(i)));
    }
    String selection = "WITH Buyer[TRUE] COMPUTE count(" + entity + ")";
    checkRewrite(selection, selection, root, List.of("0", "1"));
    checkRewrite("WITH notice COMPUTE count(Buyer[" + entity + " is present])",
        "WITH ND-Root COMPUTE count(Buyer[" + entity + " is present])", root, List.of("1"));
  }

  @Test
  void addressFilterKeepsAnIndependentBuyerVariable() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String start = "WITH context:$outer = notice.buyers DISPLAY buyer;\n"
        + "  WITH context:$inner = notice.buyers DISPLAY buyer;\n    WITH ";
    for (String selection : List.of("notice.buyers.address", "$outer.address")) {
      String source = start + selection + "[$inner.buyerLegalType is present] DISPLAY address;";
      var ids = EfxTranslator.rewriteTemplate(deps, VERSION, source, Notation.FIELD);
      assertEquals(source, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY), ids);
    }
  }

  @Test
  void inheritedOwnerFollowsTheIteratorThatSuppliedTheAddress() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var root = this.sharedBuyerNotice();
    String loop = "WITH notice COMPUTE for context:$b in notice.buyers";
    String source = loop + ", context:$a in $b.address return $a.Buyer.buyerLegalType";
    String predicate = loop + " return count($b.address[.Buyer.buyerLegalType == 'la'])";
    for (String expression : List.of(source, predicate)) {
      var ids = EfxTranslator.rewriteExpression(deps, VERSION, expression, Notation.FIELD);
      assertTrue(ids.contains("$b::BT-11-Procedure-Buyer"), ids);
      assertEquals(EfxTranslator.extractComputeDependencies(deps, VERSION, expression),
          EfxTranslator.extractComputeDependencies(deps, VERSION, ids));
      var entities = EfxTranslator.rewriteExpression(deps, VERSION, ids, Notation.ENTITY);
      for (String spelling : List.of(expression, ids, entities)) {
        var path = EfxTranslator.translateExpression(deps, VERSION, spelling);
        assertEquals(expression.equals(source) ? List.of("body-pl", "la") : List.of("0", "1"),
            xpath.evaluate(path, root).stream().map(XdmItem::getStringValue).toList(), spelling);
      }
    }
    String detached = source.replace("$b.address", "notice.buyers.address");
    assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(deps, VERSION, detached));
    assertThrows(SymbolResolutionException.class, () ->
        EfxTranslator.rewriteExpression(deps, VERSION, detached, Notation.FIELD));
  }

  @Test
  void aBuyerReferenceSelectsItsOwnContractingParty() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var ids = "WITH " + BUYER_REFERENCE + " SELECT ND-ContractingParty";
    var entity = "WITH Buyer:identifier SELECT Buyer";
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    var fields = xpath.evaluate(symbols.getAbsolutePathOfField(BUYER_REFERENCE).getScript(), notice);
    var buyers = xpath.evaluate(symbols.getAbsolutePathOfNode("ND-ContractingParty").getScript(), notice);
    assertTrue(buyers.size() > 1);
    assertEquals(buyers.size(), fields.size());
    for (String expression : List.of(ids, entity)) {
      var script = deps.bodyAtOccurrence(VERSION, expression);
      for (int i = 0; i < fields.size(); i++) {
        assertEquals(buyers.itemAt(i), xpath.evaluateSingle(script, fields.itemAt(i)));
      }
    }
  }

  @Test
  void aNestedBuyerLineEstablishesTheContextForItsMembers() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ids = """
        WITH /OPT-300-Procedure-Buyer DISPLAY buyer;
          WITH ND-ContractingParty DISPLAY ${BT-11-Procedure-Buyer};
        """;
    String entity = """
        WITH notice.buyers:identifier DISPLAY buyer;
          WITH Buyer DISPLAY ${.buyerLegalType};
        """;
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
    var input = processor.newDocumentBuilder().build(new StreamSource(
        this.getClass().getResource("SdkBusinessEntityResolverTest/buyer-owners.xml").toExternalForm()));
    for (String view : List.of(ids, entity)) {
      var compiled = display(view);
      assertEquals(2, compiled.loops.size());
      var paths = compiled.loops.stream().map(loop -> loop.path().getScript()).toList();
      var fields = paths.stream().filter(path -> path.startsWith("/")).findFirst().orElseThrow();
      var buyers = paths.stream().filter(path -> !path.startsWith("/")).findFirst().orElseThrow();
      var values = new ArrayList<String>();
      for (var field : xpath.evaluate(fields, input)) {
        for (var buyer : xpath.evaluate(buyers, field)) {
          xpath.evaluate(compiled.value.getScript(), buyer).forEach(item -> values.add(item.getStringValue()));
        }
      }
      assertEquals(List.of("body-pl", "la"), values);
    }
  }

  @Test
  void aBuyerLineReadsItsOwnOrganisationName() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String line = "WITH notice.buyers DISPLAY #{field|name|BT-500-Organization-Company}: "
        + "${.name:preferredLanguageText};";
    String arrow = BUYER_REFERENCE + " -> " + NAME;
    String ids = line.replace("notice.buyers", "/ND-ContractingParty").replace(".name:", arrow + ":");
    assertEquals(EfxTranslator.translateTemplate(deps, VERSION, ids), EfxTranslator.translateTemplate(deps, VERSION, line));
    String rules = """
        ---- STAGE 1a ----
        WITH notice.buyers
            ASSERT .name is present AS ERROR R-K7P-M2Q FOR BT-500-Organization-Company IN 1;
        """;
    assertEquals(EfxTranslator.translateRules(deps, VERSION, rules.replace("notice.buyers", "/ND-ContractingParty")
        .replace(".name", arrow)), EfxTranslator.translateRules(deps, VERSION, rules));
    for (String efx : List.of("WITH notice.buyers COMPUTE .name", "WITH /ND-ContractingParty COMPUTE " + arrow)) {
      assertEquals(Set.of("ND-ContractingParty", BUYER_REFERENCE, ORGANISATION, ORGANISATION_ID, NAME),
          EfxTranslator.extractComputeDependencies(deps, VERSION, efx));
    }
    var expected = Set.of("ND-ContractingParty", BUYER_REFERENCE, ORGANISATION, ORGANISATION_ID, NAME);
    for (String efx : List.of(
        "WITH ND-Root COMPUTE for context:$buyer in notice.buyers return $buyer.name",
        "WITH ND-Root COMPUTE notice.buyers[at 1].name")) {
      assertEquals(expected, EfxTranslator.extractComputeDependencies(deps, VERSION, efx));
    }
  }

  @Test
  void contractSignatoriesKeepThePreferredLanguagePerOrganisation() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String header = "WITH ND-SettledContract COMPUTE ";
    String key = "OPT-300-Contract-Signatory";
    // View 25 passes this key sequence to roles-and-org-names.
    String original = header + "for text:$org-id in " + key + " return " + NAME
        + "[" + ORGANISATION_ID + " == $org-id]:preferredLanguageText";
    String entity = "WITH Contract COMPUTE for context:$signatory in .signatories "
        + "return $signatory.name:preferredLanguageText";
    String identifiers = header + "for context:$signatory in ND-ContractSignatory return $signatory::"
        + key + " -> " + NAME + ":preferredLanguageText";
    assertEquals(identifiers, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, identifiers, Notation.ENTITY));
    var contract = xpath.evaluateSingle(symbols.getAbsolutePathOfNode("ND-SettledContract").getScript(), notice);
    var template = EfxTranslatorFactory.getEfxTemplateTranslator(VERSION, deps, EfxTranslatorOptions.DEFAULT);
    for (String efx : List.of(original, entity, identifiers)) {
      assertSignatoryNames(template.translateExpression(efx), contract);
    }
  }

  private static XQueryCompiler noticeQueryCompiler() {
    XQueryCompiler query = processor.newXQueryCompiler();
    notice.axisIterator(Axis.NAMESPACE).forEachRemaining(ns -> {
      if (ns.getNodeName() != null) {
        query.declareNamespace(ns.getNodeName().getLocalName(), ns.getStringValue());
      }
    });
    query.declareNamespace("efx", "urn:efx");
    return query;
  }

  private static void assertSignatoryNames(String script, XdmItem contract) throws Exception {
    var query = noticeQueryCompiler();
    // The viewer's preferred-language function with French as the sole preference.
    String preferred = "declare function efx:preferred-language-text($ref as node()*) as xs:string? "
        + "{ ($ref[@languageID='FRA'], $ref)[1]/normalize-space(text()) }; ";
    var selected = query.compile(preferred + script).load();
    selected.setContextItem(contract);
    assertEquals(List.of("Trois", "Beta", "Trois"),
        selected.evaluate().stream().map(XdmItem::getStringValue).toList(), script);
  }

  @Test
  void qualifiedIdentifierDisplaysKeepTheirFieldValueAndOptions() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var document = processor.newDocumentBuilder().build(new StreamSource(
        this.getClass().getResource("SdkBusinessEntityResolverTest/display.xml").toExternalForm()));
    var root = xpath.evaluateSingle("/*", document);
    for (String option : List.of("|no-unit", "|2 no-unit", "|no-formatting")) {
      String source = "WITH ND-Root DISPLAY ${/BT-720-Tender" + option + "};";
      String entity = EfxTranslator.rewriteTemplate(deps, VERSION, source, Notation.ENTITY);
      assertTrue(entity.contains("${notice.result.tenders.value" + option), entity);
      String ids = EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD);
      var expected = option.equals("|2 no-unit") ? List.of("-1.00", "42.50")
          : option.equals("|no-formatting") ? List.of("-1", "0042.50") : List.of("-1", "42.5");
      for (String view : List.of(source, entity, ids)) {
        var rendered = display(view);
        assertEquals(expected, readings(rendered.value, root), view);
        assertNull(rendered.label, view);
      }
    }
    for (String operand : List.of("$t::BT-720-Tender", "$t::BT-720-Tender:publicationDate")) {
      String source = "WITH context:$t = ND-LotTender DISPLAY ${" + operand + "|no-formatting};";
      String entity = EfxTranslator.rewriteTemplate(deps, VERSION, source, Notation.ENTITY);
      assertTrue(entity.contains("${$t.value"), entity);
      String canonical = EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD);
      for (String view : List.of(source, entity, canonical)) {
        var rendered = display(view);
        var select = noticeQueryCompiler().compile("let $t := (//efac:LotTender)[2] return " + rendered.value.getScript()).load();
        select.setContextItem(root);
        var values = select.evaluate().stream().map(XdmItem::getStringValue).toList();
        if (operand.endsWith("publicationDate")) {
          assertEquals(xpath.evaluate("//efbc:InformationDisclosureDate", root).stream().map(XdmItem::getStringValue).toList(), values, view);
        } else {
          assertEquals(List.of("0042.50"), values, view);
        }
        assertNull(rendered.label, view);
      }
    }
    String field = "WITH context:$t = notice.result.tenders DISPLAY ${$t.value|no-formatting};";
    String ids = EfxTranslator.rewriteTemplate(deps, VERSION, field, Notation.FIELD);
    assertTrue(ids.contains("$t::BT-720-Tender"), ids);
    assertEquals(field, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    for (String view : List.of(field, ids)) {
      var select = noticeQueryCompiler().compile("let $t := (//efac:LotTender)[2] return " + display(view).value.getScript()).load();
      select.setContextItem(root);
      assertEquals("0042.50", select.evaluateSingle().getStringValue(), view);
    }
  }

  @Test
  void formattedFieldsKeepTheirSelectedAmountCurrencyAndPrivacy() throws Exception {
    var document = processor.newDocumentBuilder().build(new StreamSource(
        SdkBusinessEntityResolverTest.class.getResource("SdkBusinessEntityResolverTest/display.xml").toExternalForm()));
    var root = xpath.evaluateSingle("/*", document);
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ids = "WITH ND-Root DISPLAY ${notice.result.tenders[at 2].value|2};";
    String entity = "WITH notice DISPLAY ${notice.result.tenders[at 2].value|2};";
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
    for (String view : List.of(ids, entity,
        "WITH /ND-Root DISPLAY ${/BT-720-Tender[at 2]|2};",
        "WITH notice DISPLAY ${(notice.result.tenders.value)[at 2]|2};",
        "WITH notice DISPLAY ${(notice.result.tenders.value[TRUE][at 2])|2};")) {
      var formatted = display(view);
      assertEquals(FieldTypes.AMOUNT, formatted.type);
      assertEquals(List.of("42.50"), readings(formatted.value, root));
      assertEquals(List.of("code|name|currency.GBP"), readings(formatted.label, root));
      assertEquals(List.of("42.5"), readings(formatted.quantity, root));
      assertEquals(List.of("false"), readings(formatted.privacy.isMasked(), root));
      var masked = display(view.replace("[at 2]", "[at 1]"));
      assertEquals(List.of("true"), readings(masked.privacy.isMasked(), root));
      var raw = display(view.replace("|2", "|no-formatting"));
      assertEquals(List.of("0042.50"), readings(raw.value, root));
      assertNull(raw.label);
    }
    for (String field : List.of("/BT-720-Tender", "notice.result.tenders.value")) {
      assertEquals(InvalidUsageException.ErrorCode.UNIT_FOR_LIST,
          assertThrows(InvalidUsageException.class,
              () -> display("WITH notice DISPLAY ${" + field + "};")).getErrorCode());
    }
    String indicator = "WITH notice DISPLAY #{{notice.result.tenders.isVariant}};";
    String indicatorIds = EfxTranslator.rewriteTemplate(deps, VERSION, indicator, Notation.FIELD);
    assertEquals("WITH ND-Root DISPLAY #{{/BT-193-Tender}};", indicatorIds);
    assertEquals(indicator, EfxTranslator.rewriteTemplate(deps, VERSION, indicatorIds, Notation.ENTITY));
    for (String view : List.of(indicator, indicatorIds)) {
      assertEquals(List.of("indicator|when-true|BT-193-Tender", "indicator|when-false|BT-193-Tender"),
          readings(display(view).label, root));
    }
    var selectedUnit = display("WITH notice DISPLAY #{{/BT-720-Tender-Currency[at 2]}};");
    assertEquals(List.of("code|name|currency.GBP"), readings(selectedUnit.label, root));
    assertEquals(List.of("42.5"), readings(selectedUnit.quantity, root));
  }

  @Test
  void attributesReuseTheirFieldPropertyAndKeepTheirOwnSdkIdentity() throws Exception {
    var document = processor.newDocumentBuilder().build(new StreamSource(
        SdkBusinessEntityResolverTest.class.getResource("SdkBusinessEntityResolverTest/display.xml").toExternalForm()));
    var root = xpath.evaluateSingle("/*", document);
    checkRewrite("WITH notice COMPUTE Buyer.name@languageID",
        "WITH ND-Root COMPUTE " + BUYER_REFERENCE + " -> " + NAME + "@languageID",
        notice, List.of("ENG", "ENG"));
    String attribute = "notice.result.tenders.value@currencyID";
    String id = "BT-720-Tender-Currency";
    checkRewrite("WITH notice COMPUTE Tender.value@currencyID", "WITH ND-Root COMPUTE BT-720-Tender@currencyID", root, List.of("EUR", "GBP"));
    checkRewrite("WITH notice COMPUTE Tender[at 2].value@currencyID",
        "WITH ND-Root COMPUTE Tender[at 2].value@currencyID", root, List.of("GBP"));
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String pattern : List.of("#{field|name|%}", "#{name|%}")) {
      String entity = "WITH notice DISPLAY " + pattern.replace("%", attribute) + ";";
      String identifiers = "WITH ND-Root DISPLAY " + pattern.replace("%", id) + ";";
      assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, identifiers, Notation.ENTITY));
      assertEquals(identifiers, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
      assertEquals(EfxTranslator.translateTemplate(deps, VERSION, identifiers), EfxTranslator.translateTemplate(deps, VERSION, entity));
    }
    assertEquals("BT-137-Lot-Scheme", resolver.resolveAnchor("Lot", List.of("identifier@schemeName")).symbol());
    var selectedUnit = display("WITH notice DISPLAY #{{notice.result.tenders.value@currencyID[at 2]}};");
    assertEquals(List.of("code|name|currency.GBP"), readings(selectedUnit.label, root));
    assertEquals(List.of("42.5"), readings(selectedUnit.quantity, root));
    String rule = "---- STAGE 1a ----\nWITH ND-LotTender ASSERT IS NOT EMPTY AS ERROR R-K7P-M2Q FOR ";
    assertEquals(EfxTranslator.translateRules(deps, VERSION, rule + id + " IN 1;"),
        EfxTranslator.translateRules(deps, VERSION, rule + ".value@currencyID IN 1;"));
    var absolute = rule + attribute + " IN 1;";
    assertEquals(EfxTranslator.translateRules(deps, VERSION, absolute.replace("IS NOT EMPTY", attribute + " is present")),
        EfxTranslator.translateRules(deps, VERSION, absolute));
    assertTrue(evaluateEfx("WITH notice COMPUTE notice.result.tenders.value@currencyId").isEmpty());
    assertTrue(evaluateEfx("WITH notice COMPUTE notice.result.tenders@currencyID").isEmpty());
    for (String field : List.of(attribute, "LotResult.lotReference:identifier@schemeName")) {
      String invalid = "WITH notice COMPUTE " + field + ".name";
      var error = assertThrows(ParseCancellationException.class,
          () -> EfxTranslator.translateExpression(deps, VERSION, invalid), invalid);
      assertTrue(error.getMessage().contains("line 1:" + invalid.lastIndexOf(".name") + " "), error.getMessage());
    }
  }

  @Test
  void onlyTheTenderValuesSelectedByAllQualifiersAreCheckedForMasking() throws Exception {
    var document = processor.newDocumentBuilder().build(new StreamSource(
        SdkBusinessEntityResolverTest.class.getResource("SdkBusinessEntityResolverTest/display.xml").toExternalForm()));
    var root = xpath.evaluateSingle("/*", document);
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String line : List.of("UNLESS MASKED % DISPLAY Amount: withheld;",
        "WHEN MASKED % DISPLAY Amount OTHERWISE DISPLAY Amount: disclosed;")) {
      String field = "WITH ND-Root " + line.replace("%",
          "/BT-720-Tender[TRUE][at 1], /BT-720-Tender[TRUE][at 2]");
      String entity = "WITH notice " + line.replace("%",
          "notice.result.tenders.value[TRUE][at 1], notice.result.tenders.value[TRUE][at 2]");
      assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, field, Notation.ENTITY));
      assertEquals(field, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
      for (String view : List.of(field, entity)) {
        var fields = display(view).nondisclosed;
        assertEquals(2, fields.size());
        assertEquals(List.of("true"), readings(fields.getFirst().isMasked(), root));
        assertEquals(List.of("false"), readings(fields.getLast().isMasked(), root));
      }
    }
    for (String property : List.of("isMasked", "isWithheld", "wasWithheld", "isDisclosed")) {
      String suffix = "[TRUE][at 1]:" + property;
      checkRewrite("WITH notice COMPUTE Tender.value" + suffix,
          "WITH ND-Root COMPUTE BT-720-Tender" + suffix, root,
          List.of(Boolean.toString(!property.equals("isDisclosed"))));
    }
  }

  @Test
  void qualifiersSelectTheSourceBeforeTheLinkAndTheLinkedFieldAfterIt() throws Exception {
    var document = processor.newDocumentBuilder().build(new StreamSource(
        SdkBusinessEntityResolverTest.class.getResource("SdkBusinessEntityResolverTest/display.xml").toExternalForm()));
    var root = xpath.evaluateSingle("/*", document);
    String entity = "WITH notice COMPUTE Tender.value";
    String ids = "WITH ND-Root COMPUTE BT-720-Tender";
    // Two tenders share one publication date. There is no third tender or second date.
    for (var suffix : List.of("[at 2]:publicationDate", "[at 2]:publicationDate[at 1]")) {
      checkRewrite(entity + suffix, ids + suffix, root, List.of("2099-12-01"));
    }
    for (var suffix : List.of("[at 3]:publicationDate", "[at 2]:publicationDate[at 2]", "[FALSE]:publicationDate")) {
      checkRewrite(entity + suffix, ids + suffix, root, List.of());
    }
    String suffix = "[at 2]:justificationDescription[at 1]@languageID:rawValue";
    checkRewrite(entity + suffix, ids + suffix, root, List.of("ENG"));
    var compute = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    for (var source : List.of(entity, ids)) {
      assertEquals(Set.of("ND-LotTender", "BT-720-Tender", "BT-198-notice"),
          compute.extractDependencies(source + "[at 2]:publicationDate[at 1]"));
    }
  }

  @Test
  void rewritesPrivacyOnTheSelectedTenderAndItsLinkedFields() throws Exception {
    var document = processor.newDocumentBuilder().build(new StreamSource(
        SdkBusinessEntityResolverTest.class.getResource("SdkBusinessEntityResolverTest/display.xml").toExternalForm()));
    var root = xpath.evaluateSingle("/*", document);
    for (int position : List.of(1, 2)) {
      String entity = "WITH notice COMPUTE Tender[at " + position + "].value:";
      String ids = "WITH ND-Root COMPUTE Tender[at " + position + "].value:";
      checkRewrite(entity + "isMasked", ids + "isMasked", root, List.of(Boolean.toString(position == 1)));
      for (String property : List.of("wasWithheld", "isWithheld")) {
        checkRewrite(entity + property, ids + property, root, List.of("true"));
      }
      checkRewrite(entity + "isDisclosed", ids + "isDisclosed", root, List.of("false"));
      checkRewrite(entity + "publicationDate", ids + "publicationDate", root, List.of("2099-12-01"));
      checkRewrite(entity + "justificationCode", ids + "justificationCode", root, List.of("sen-info"));
      checkRewrite(entity + "justificationDescription:rawValue", ids + "justificationDescription:rawValue",
          root, List.of("Commercial terms"));
    }
    checkRewrite("WITH notice COMPUTE Tender.value[at 2]:isMasked",
        "WITH ND-Root COMPUTE BT-720-Tender[at 2]:isMasked", root, List.of("false"));
    var deps = new SdkCorpusDependencyFactory(symbols);
    checkRewrite("WITH notice COMPUTE Tender.value:justificationCode:isWithholdable",
        "WITH ND-Root COMPUTE BT-720-Tender:justificationCode:isWithholdable", root, List.of("false"));
    for (String field : List.of("BT-720-Tender", "notice.result.tenders.value")) {
      for (String property : List.of("privacyCode", "isWithholdable")) {
        assertThrows(ParseCancellationException.class, () -> EfxTranslator.translateExpression(deps, VERSION,
            "WITH ND-Root COMPUTE " + field + "[at 1]:" + property));
      }
      for (String property : List.of("privacyCode", "isMasked", "isDisclosed", "wasWithheld", "isWithheld")) {
        var expression = "WITH ND-Root COMPUTE " + field + ":publicationDate:" + property;
        assertEquals(InvalidUsageException.ErrorCode.FIELD_NOT_WITHHOLDABLE,
            assertThrows(InvalidUsageException.class,
                () -> EfxTranslator.translateExpression(deps, VERSION, expression), expression).getErrorCode());
      }
    }
    for (String line : List.of("UNLESS MASKED % DISPLAY Amount: withheld;",
        "WHEN MASKED % DISPLAY Amount OTHERWISE DISPLAY Amount: disclosed;")) {
      String plain = "WITH ND-Root " + line.replace("%", "/BT-720-Tender[at 1]");
      String named = "WITH notice " + line.replace("%", "notice.result.tenders.value[at 1]");
      assertEquals(named, EfxTranslator.rewriteTemplate(deps, VERSION, plain, Notation.ENTITY));
      assertEquals(plain, EfxTranslator.rewriteTemplate(deps, VERSION, named, Notation.FIELD));
      assertEquals(EfxTranslator.translateTemplate(deps, VERSION, plain), EfxTranslator.translateTemplate(deps, VERSION, named));

      String ids = "WITH ND-Root " + line.replace("%",
          "notice.result.tenders[at 1].value, notice.result.tenders[at 2].value");
      String entity = "WITH notice " + line.replace("%",
          "notice.result.tenders[at 1].value, notice.result.tenders[at 2].value");
      assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
      assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
      for (String view : List.of(ids, entity)) {
        var fields = display(view).nondisclosed;
        assertEquals(2, fields.size());
        assertEquals(List.of("true"), readings(fields.getFirst().isMasked(), root));
        assertEquals(List.of("false"), readings(fields.getLast().isMasked(), root));
      }
    }
  }

  @ParameterizedTest
  @CsvSource({
      "field,BT-720-Tender", "node,ND-Lot", "field,notice.result.tenders.value",
      "code,notice.lots", "code,currency.eur", "indicator,BT-193-Tender",
      "field,notice.123", "node,this.123", "indicator,this.value"
  })
  void aComputedAssetTypeKeepsTheAssetIdLiteral(String type, String id) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String label = "#{${'" + type + "'}|name|" + id + "}";
    String ids = "WITH ND-Root DISPLAY " + label + ";";
    String entity = "WITH notice DISPLAY " + label + ";";
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
    assertEquals(List.of(type + "|name|" + id), readings(display(entity).labelKey, notice));
  }

  @Test
  void delimitersAndSpacesNeedAnExpressionInTheLiteralPart() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String id : List.of("currency .EUR", "currency. EUR", "a  .  b", "a\tb",
        "Item_42: Δοκιμή/ö", "a|b", "BT-67 (a)", "`two words`", "x;y", "a{b", "x;y{z")) {
      String raw = "WITH notice DISPLAY #{auxiliary|text|" + id + "};";
      assertThrows(ParseCancellationException.class, () -> display(raw), id);
      assertThrows(ParseCancellationException.class,
          () -> EfxTranslator.rewriteTemplate(deps, VERSION, raw, Notation.FIELD), id);
      String label = "#{auxiliary | text | \t${'" + id.replace("'", "\\'") + "'}  }";
      String entity = "WITH notice DISPLAY " + label + ";";
      String fields = "WITH ND-Root DISPLAY " + label + ";";
      assertEquals(List.of("auxiliary|text|" + id), readings(display(entity).labelKey, notice), id);
      assertEquals(fields, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
      assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, fields, Notation.ENTITY));
    }
  }

  @Test
  void aLiteralIdPreservesItsSpellingAndIgnoresOnlySurroundingSpaces() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String id : List.of("row2", "16", "2.3/4", "O'Brien", "a'b\"c", "$", "$x",
        "(notice.result.tenders.value)", "price[", "x.", ".x", "x..y", "x--y", "a@b", "-x", "x-",
        "a.-b", "a-.b", "BT-67(aa)", "BT-67(A)", "BT-67(a)-Lot", "BT-67(a)", "BT-67(b)", "_", "A_0-9.Z.a-b.12-xyz",
        "ND-Lot", "notice.lots", "Lot.identifier", "name", "field", "node", "indicator", "notice",
        "identifier", "justificationCode", "publicationDate", "justificationDescription")) {
      String label = "#{auxiliary | text | \t" + id + "  ;${2}};";
      String entity = "WITH notice DISPLAY " + label;
      String fields = "WITH ND-Root DISPLAY " + label;
      assertEquals(List.of("auxiliary|text|" + id), readings(display(entity).labelKey, notice), id);
      assertEquals(fields, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD), id);
      assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, fields, Notation.ENTITY), id);
    }
  }

  @Test
  void literalIdErrorsDistinguishAccidentalSpacesFromTextThatNeedsAnExpression() {
    var spaced = assertThrows(ParseCancellationException.class,
        () -> display("WITH notice DISPLAY #{code|name|currency .EUR};"));
    assertTrue(spaced.getMessage().contains("spaces"), spaced.getMessage());
    var missingSeparator = assertThrows(ParseCancellationException.class,
        () -> display("WITH notice DISPLAY #{code|name|currency.EUR ${2}};"));
    assertTrue(missingSeparator.getMessage().contains("semicolon before the pluraliser"), missingSeparator.getMessage());
    var partialKey = assertThrows(ParseCancellationException.class,
        () -> display("WITH notice DISPLAY #{code|name|currency${'EUR'}};"));
    assertTrue(partialKey.getMessage().contains("whole ID in one expression block"), partialKey.getMessage());
    for (String id : List.of("Item 42", "two words", "a b")) {
      var failure = assertThrows(ParseCancellationException.class,
          () -> display("WITH notice DISPLAY #{auxiliary|text|" + id + "};"));
      assertTrue(failure.getMessage().contains("${'Item 42'}"), failure.getMessage());
    }
  }

  @Test
  void literalAssetIdsEndAtThePluraliserOrClosingBrace() throws Exception {
    assertEquals(List.of("notice|name|16"),
        readings(display("WITH notice DISPLAY #{notice|name|16};").labelKey, notice));
    assertEquals(List.of("business-entity|name|Lot"),
        readings(display("WITH notice DISPLAY #{business-entity|name|Lot};").labelKey, notice));
    assertEquals(List.of("field|name|(notice.result.tenders.value)"),
        readings(display("WITH notice DISPLAY #{${'field'}|name|${'(notice.result.tenders.value)'}};").labelKey, notice));
    assertEquals(List.of("auxiliary|text|row2"),
        readings(display("WITH notice DISPLAY #{auxiliary|${'text'}|row2 ;${2}};").labelKey, notice));
    assertEquals(List.of("code|name|currency.EUR"),
        readings(display("WITH notice DISPLAY #{${'code'}|${'name'}| ${concat('currency.', 'EUR')} };").labelKey, notice));
    for (String invalid : List.of("#{auxiliary|text|}", "#{code|name|   ;${1}}", "#{code|name|${1 + }}")) {
      assertThrows(ParseCancellationException.class, () -> display("WITH notice DISPLAY " + invalid + ";"), invalid);
    }
  }

  @Test
  void explicitDataElementLabelsCheckTheKindInBothNotations() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var invalid = Map.of(
        "field|name|ND-Lot", InvalidUsageException.ErrorCode.LABEL_REQUIRES_FIELD,
        "field|name|.procurementScope", InvalidUsageException.ErrorCode.LABEL_REQUIRES_FIELD,
        "indicator|when-true|ND-Lot", InvalidUsageException.ErrorCode.LABEL_REQUIRES_FIELD,
        "indicator|when-true|this", InvalidUsageException.ErrorCode.LABEL_REQUIRES_FIELD,
        "node|name|BT-137-Lot", InvalidUsageException.ErrorCode.LABEL_REQUIRES_NODE,
        "node|name|.identifier", InvalidUsageException.ErrorCode.LABEL_REQUIRES_NODE,
        "indicator|when-false|BT-137-Lot", InvalidUsageException.ErrorCode.LABEL_REQUIRES_INDICATOR,
        "indicator|when-true|.identifier", InvalidUsageException.ErrorCode.LABEL_REQUIRES_INDICATOR);
    for (var entry : invalid.entrySet()) {
      var template = "WITH Lot DISPLAY #{" + entry.getKey() + "};";
      assertEquals(entry.getValue(),
          assertThrows(InvalidUsageException.class, () -> display(template), template).getErrorCode());
      for (var notation : Notation.values()) {
        assertEquals(entry.getValue(), assertThrows(InvalidUsageException.class,
            () -> EfxTranslator.rewriteTemplate(deps, VERSION, template, notation), template).getErrorCode());
      }
    }
  }

  @Test
  void relativeLabelMentionsUseTheCurrentOccurrence() throws Exception {
    for (String context : List.of("Lot", "Part")) {
      String prefix = "WITH " + context + " DISPLAY ";
      assertEquals(List.of("field|name|BT-137-" + context),
          readings(display(prefix + "#{field|name|.identifier};").labelKey, notice));
      assertEquals(List.of("node|name|ND-" + context + "ProcurementScope"),
          readings(display(prefix + "#{node|name|.procurementScope};").labelKey, notice));
    }
  }

  @Test
  void codeLabelsPreserveTheLiteralAssetId() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String id : List.of("currency.EUR", "cpv.45000000", "legal-basis-1.32014L0024",
        "corporate-body.BEREC_OFFICE", "buyer-legal-type.body-pl", "notice.lots", "notice.123", "Buyer.buyerLegalType",
        "this.123", "notice.lots.123.A", "field.123", "node.123", "indicator.123")) {
      String label = "#{code | name | " + id + "}";
      String entity = "WITH notice DISPLAY " + label + ";";
      String ids = "WITH ND-Root DISPLAY " + label + ";";
      assertEquals(List.of("code|name|" + id), readings(display(entity).labelKey, notice));
      assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
      assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    }
  }

  @Test
  void aComputedAssetIdCanSupplyCodeTextContainingPunctuation() throws Exception {
    String source = "WITH notice DISPLAY #{code | name | ${'list.A/B + 2'}};";
    assertEquals(List.of("code|name|list.A/B + 2"), readings(display(source).labelKey, notice));
  }

  @Test
  void labelSeparatorsDoNotChangeTheAssetOrTheReference() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String prefix : List.of("name", "field | name", "field | ${'name'}")) {
      String entity = "WITH notice DISPLAY #{" + prefix + " | notice.result.tenders.value};";
      String ids = "WITH ND-Root DISPLAY #{" + prefix + " | BT-720-Tender};";
      assertEquals(List.of("field|name|BT-720-Tender"), readings(display(entity).labelKey, notice));
      assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
      assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    }
    assertThrows(ParseCancellationException.class, () -> display("WITH notice DISPLAY #{notice.123};"));
  }

  @Test
  void explicitIndicatorLabelsUseTheFieldIdInBothNotations() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String labelType : List.of("when-true", "when-false")) {
      String key = "indicator|" + labelType + "|BT-193-Tender";
      String ids = "WITH ND-Root DISPLAY #{" + key + "};";
      String entity = "WITH notice DISPLAY #{indicator|" + labelType + "|notice.result.tenders.isVariant};";
      assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
      assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
      assertEquals(List.of(key), readings(display(entity).labelKey, notice));
      assertEquals(EfxTranslator.translateTemplate(deps, VERSION, ids),
          EfxTranslator.translateTemplate(deps, VERSION, entity));
    }
  }

  @Test
  void staticLabelsNameTheSameSdkAssetAcrossNotations() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String label : List.of("#{field|name|%}", "#{name|%}", "#{field|${'name'}|%}")) {
      String ids = "WITH ND-Root DISPLAY " + label.replace("%", "BT-720-Tender") + ";";
      String entity = "WITH notice DISPLAY " + label.replace("%", "notice.result.tenders.value") + ";";
      assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
      assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
      assertEquals(EfxTranslator.translateTemplate(deps, VERSION, ids), EfxTranslator.translateTemplate(deps, VERSION, entity));
    }
    String flag = "WITH notice DISPLAY #{field|name|notice.buyers.isAcquiringCpb};";
    String flagIds = "WITH ND-Root DISPLAY #{field|name|OPP-052-Organization};";
    assertEquals(flag, EfxTranslator.rewriteTemplate(deps, VERSION, flagIds, Notation.ENTITY));
    assertEquals(flagIds, EfxTranslator.rewriteTemplate(deps, VERSION, flag, Notation.FIELD));
    String ids = "WITH ND-Root DISPLAY #{node|name|ND-Lot}: #{auxiliary|name|notice.lots};";
    String entity = "WITH notice DISPLAY #{node|name|notice.lots}: #{auxiliary|name|notice.lots};";
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
    String rule = "---- STAGE 1a ----\nWITH ND-Lot ASSERT IS NOT EMPTY AS ERROR R-K7P-M2Q FOR BT-137-Lot IN 1;";
    var absolute = rule.replace("FOR BT-137-Lot", "FOR notice.lots.identifier");
    assertEquals(EfxTranslator.translateRules(deps, VERSION, absolute.replace("IS NOT EMPTY", "notice.lots.identifier is present")),
        EfxTranslator.translateRules(deps, VERSION, absolute));
    assertEquals(EfxTranslator.translateRules(deps, VERSION, rule),
        EfxTranslator.translateRules(deps, VERSION, rule.replace("FOR BT-137-Lot", "FOR Lot.identifier")));
    for (String label : List.of("#{name|Lot}", "#{name|ND-Lot}")) {
      assertEquals(InvalidUsageException.ErrorCode.LABEL_REQUIRES_FIELD,
          assertThrows(InvalidUsageException.class, () -> EfxTranslator.translateTemplate(deps, VERSION,
              "WITH notice DISPLAY " + label + ";")).getErrorCode());
    }
    String code = "WITH notice DISPLAY #{code|name|Lot.identifier};";
    assertEquals("WITH ND-Root DISPLAY #{code|name|Lot.identifier};",
        EfxTranslator.rewriteTemplate(deps, VERSION, code, Notation.FIELD));
    String anchored = "WITH notice DISPLAY #{name|Lot.identifier};";
    assertEquals("WITH ND-Root DISPLAY #{name|BT-137-Lot};",
        EfxTranslator.rewriteTemplate(deps, VERSION, anchored, Notation.FIELD));

  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "WITH ND-Lot DISPLAY #{{BT-27-Lot-Currency}}; | WITH notice.lots DISPLAY #{{.procurementScope.estimatedValue@currencyID}};",
      "WITH ND-LotDuration DISPLAY #{{BT-36-Lot-Unit}}; | WITH notice.lots.procurementScope.duration DISPLAY #{{.period@unitCode}};",
      "WITH context:$lot = ND-Lot DISPLAY #{{$lot::BT-27-Lot-Currency}}; | WITH context:$lot = notice.lots DISPLAY #{{$lot.procurementScope.estimatedValue@currencyID}};",
      "WITH ND-Root DISPLAY #{{BT-27-Lot-Currency[at 1]}}; | WITH notice DISPLAY #{{Lot.procurementScope.estimatedValue@currencyID[at 1]}};"
  })
  void unitLabelsUseTheSameQuantityInBothNotations(String original, String entity) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String canonical = EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD);
    String expected = EfxTranslator.translateTemplate(deps, VERSION, original);
    assertEquals(expected, EfxTranslator.translateTemplate(deps, VERSION, entity));
    assertEquals(expected, EfxTranslator.translateTemplate(deps, VERSION, canonical));
  }

  @Test
  void indirectLabelsFollowThePathAndKeepTheirPluraliserAndStaticKeys() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String source = "WITH ND-Root DISPLAY #{{BT-11-Procedure-Buyer};${count(ND-Organization)}};";
    String entity = "WITH notice DISPLAY #{{Buyer.buyerLegalType};${count(Organisation)}};";
    String ids = "WITH ND-Root DISPLAY #{{BT-11-Procedure-Buyer};${count(ND-Organization)}};";
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, source, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
    for (String view : List.of(source, entity, ids)) {
      var block = display(view);
      assertEquals(List.of("code|name|buyer-legal-type.body-pl"), readings(block.label, notice));
      assertEquals(List.of("3"), readings(block.quantity, notice));
    }
    String local = "WITH context:$buyer = notice.buyers DISPLAY #{{$buyer.buyerLegalType}};";
    String localIds = EfxTranslator.rewriteTemplate(deps, VERSION, local, Notation.FIELD);
    assertTrue(localIds.contains("#{{$buyer::BT-11-Procedure-Buyer}}"), localIds);
    assertEquals(local, EfxTranslator.rewriteTemplate(deps, VERSION, localIds, Notation.ENTITY));
    var indexed = display("WITH notice DISPLAY #{{notice.buyers[at count([1, 2])].buyerLegalType}};");
    assertEquals(List.of("code|name|buyer-legal-type.body-pl"), readings(indexed.label, notice));
    var language = display("WITH notice DISPLAY ${notice.buyers.name:rawValue};");
    assertEquals(List.of("Alpha", "Beta"), readings(language.value, notice));
    String staticLabels = "WITH notice DISPLAY #{notice|name|cn-standard}: #{code|name|currency.eur};";
    assertEquals(staticLabels, EfxTranslator.rewriteTemplate(deps, VERSION, staticLabels, Notation.ENTITY));
    assertThrows(TypeMismatchException.class, () -> display("WITH notice DISPLAY #{{notice.buyers}};"));
  }

  private static List<String> readings(Expression expression, XdmItem item) throws Exception {
    return xpath.evaluate(expression.getScript(), item).stream().map(XdmItem::getStringValue).toList();
  }

  @Test
  void dictionaryKeysReadEachIndexedLotFieldInItsOwnContext() throws Exception {
    String body = ";\nWITH notice DISPLAY ${$entries[of 'LOT-0002']};";
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (var index : List.of("Lot.identifier", "Lot.procurementScope.title")) {
      boolean indexesTitle = index.endsWith(".title");
      String physical = indexesTitle ? TITLE : LOT_ID;
      String source = "LET $entries INDEX " + physical + " BY BT-137-Lot" + body;
      String entity = "LET $entries INDEX " + index + " BY " + (indexesTitle ? "Lot.identifier" : "this") + body;
      String ids = source.replace("WITH notice", "WITH ND-Root");
      assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, source, Notation.ENTITY));
      assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
      assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
      for (String view : List.of(source, entity, ids)) {
        assertEquals(List.of(indexesTitle ? "Supplies" : "LOT-0002"), dictionaryLookup(view), view);
      }
    }
    String key = "concat(BT-137-Lot, '-', string(count(/ND-Organization)))";
    String source = "LET $entries INDEX BT-21-Lot BY " + key + body.replace("LOT-0002", "LOT-0002-3");
    String entity = source.replace("BT-21-Lot", "Lot.procurementScope.title")
        .replace("/ND-Organization", "notice.organisations").replace("concat(BT-137-Lot", "concat(Lot.identifier");
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, source, Notation.ENTITY));
    String ids = EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD);
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    for (String view : List.of(source, entity, ids)) {
      assertEquals(List.of("Supplies"), dictionaryLookup(view), view);
    }
  }

  @Test
  void aDictionaryKeySelectsValuesBeforeAnIndexSelectsAPosition() throws Exception {
    for (String field : List.of("Lot.identifier", "BT-137-Lot")) {
      String template = "LET $entries INDEX " + field + " BY 'lot';\nWITH ND-Root DISPLAY ${$entries%s};";
      assertEquals(List.of("LOT-0001", "LOT-0002"), dictionaryLookup(template.formatted("[of 'lot']")));
      assertEquals(List.of("LOT-0002"), dictionaryLookup(template.formatted("[of 'lot'][at 2]")));
      assertEquals(List.of(), dictionaryLookup(template.formatted("[of 'absent']")));
    }
  }

  @Test
  void dictionaryMatchesFilteredFieldIdentifiersDirectly() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String selection = "BT-137-Lot[BT-137-Lot == 'LOT-0002']";
    String expected = deps.bodyAtOccurrence(VERSION, "WITH ND-Root SELECT /" + selection);
    for (String index : List.of(selection, "/" + selection)) {
      String view = "LET $entries INDEX " + index + " BY 'lot';\nWITH ND-Root DISPLAY ${$entries[of 'lot']};";
      assertEquals(expected, display(view).match.getScript());
      assertEquals(List.of("LOT-0002"), dictionaryLookup(view));
    }
  }

  @Test
  void dictionaryMatchesSelectedNodesOnceIncludingAcrossReferences() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String template = "LET $entries INDEX %s BY 'buyer';\nWITH notice DISPLAY ${$entries[of 'buyer']};";
    // Buyers point to a missing organisation, Beta, Alpha and Beta. A key indexes physical
    // name elements once, in document order. A position selects from the matching name fields in that order.
    for (var example : Map.of("notice.buyers.name", List.of("Alpha", "Beta"),
        "notice.buyers.name[at 2]", List.of("Beta"),
        "notice.organisations[of 'ORG-0003'].name", List.of("Unrelated", "Trois")).entrySet()) {
      String entity = template.formatted(example.getKey());
      String ids = EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD);
      assertFalse(ids.contains("notice."), ids);
      if (example.getKey().contains("[of ")) {
        assertTrue(ids.contains("INDEX /" + NAME + "[" + ORGANISATION_ID + " == 'ORG-0003']"), ids);
      }
      String expanded = EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY);
      assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, expanded, Notation.FIELD));
      assertEquals(example.getValue(), dictionaryLookup(expanded));
      assertEquals(example.getValue(), dictionaryLookup(entity));
      assertEquals(example.getValue(), dictionaryLookup(ids));
    }
    var error = assertThrows(TypeMismatchException.class, () -> display(template.formatted("notice.buyers")));
    assertTrue(error.getMessage().contains("Clause 'INDEX'"), error.getMessage());
  }

  /** Run the generated match, key and lookup together as an XSLT key on the fixture notice. */
  private static List<String> dictionaryLookup(String view) throws Exception {
    var capture = display(view);
    var stylesheet = DocumentBuilderFactory.newNSInstance().newDocumentBuilder().parse(
        SdkBusinessEntityResolverTest.class.getResource("SdkBusinessEntityResolverTest/dictionary.xsl").toExternalForm());
    String xsl = "http://www.w3.org/1999/XSL/Transform";
    var key = (Element) stylesheet.getElementsByTagNameNS(xsl, "key").item(0);
    key.setAttribute("match", capture.match.getScript());
    key.setAttribute("use", capture.key.getScript());
    var result = (Element) stylesheet.getElementsByTagNameNS(xsl, "sequence").item(0);
    result.setAttribute("select", capture.value.getScript());
    var transform = processor.newXsltCompiler().compile(new DOMSource(stylesheet)).load30();
    return transform.applyTemplates(notice.getRoot()).stream().map(XdmItem::getStringValue).toList();
  }

  private static DisplayMarkup display(String source) throws Exception {
    var capture = new DisplayMarkup();
    var deps = new SdkCorpusDependencyFactory(symbols) {
      @Override public MarkupGenerator createMarkupGenerator(String version, String qualifier, TranslatorOptions options) {
        return capture;
      }
    };
    EfxTranslator.translateTemplate(deps, VERSION, source);
    return capture;
  }

  private static final class DisplayMarkup extends MarkupGeneratorMock {
    record Loop(PathExpression path, Set<Argument> arguments) {}
    final List<Loop> loops = new ArrayList<>();
    @Override public Markup renderContextLoop(PathExpression path, Markup content, Set<Argument> arguments) {
      this.loops.add(new Loop(path, arguments));
      return super.renderContextLoop(path, content, arguments);
    }

    PathExpression match;
    StringExpression key;
    FieldTypes type;
    Expression value;
    Expression label;
    StringExpression labelKey;
    NumericExpression quantity;
    FieldPrivacy privacy;
    List<FieldPrivacy> nondisclosed;

    @Override public Markup renderNonDisclosureInformation(List<FieldPrivacy> fields, TranslatorContext context) {
      this.nondisclosed = fields;
      return super.renderNonDisclosureInformation(fields, context);
    }


    @Override public Markup renderDictionaryDeclaration(String name, PathExpression match, StringExpression key) {
      this.match = match;
      this.key = key;
      return super.renderDictionaryDeclaration(name, match, key);
    }

    @Override public Markup renderVariableExpression(Expression expression, FieldTypes fieldType, TranslatorContext context) {
      if (this.value == null) {
        this.value = expression;
        this.type = fieldType;
      }
      return super.renderVariableExpression(expression, fieldType, context);
    }

    @Override public Markup renderLabelFromKey(StringExpression key, NumericExpression quantity, TranslatorContext context) {
      this.labelKey = key;
      return super.renderLabelFromKey(key, quantity, context);
    }

    @Override public Markup renderLabelFromExpression(Expression expression, NumericExpression pluraliser, TranslatorContext context) {
      this.label = expression;
      this.quantity = pluraliser;
      return super.renderLabelFromExpression(expression, pluraliser, context);
    }

    @Override public Markup renderWithholdableField(Markup displayed, FieldPrivacy fieldPrivacy, TranslatorContext context) {
      this.privacy = fieldPrivacy;
      return super.renderWithholdableField(displayed, fieldPrivacy, context);
    }
  }

  @Test
  void rewritesATemplateFileAndRetainsItsIncludesAndOriginalText(@TempDir Path directory) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String helper = "--- TEMPLATE names ---\r\nLET text*:$ids;\r\n"
        + "DISPLAY ${for text:$id in $ids return " + NAME + "[" + ORGANISATION_ID
        + " == $id]:preferredLanguageText};\r\n";
    Files.writeString(directory.resolve("names.efx"), helper);
    String prefix = "#include \"names.efx\"\r\n--- MAIN ---\r\n// Organisation 🏢\r\n";
    String id = "OPT-300-Contract-Signatory";
    String source = prefix + "WITH ND-SettledContract INVOKE names(" + id + ");\r\n";
    String entity = prefix + "WITH Contract INVOKE names(.signatories:identifier);\r\n";
    Path main = directory.resolve("main.efx");
    Files.writeString(main, source);
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, main, Notation.ENTITY));
    assertEquals(helper, Files.readString(directory.resolve("names.efx")));
    assertEquals(source, Files.readString(main));
    String combined = helper + "--- MAIN ---\r\nWITH ND-SettledContract INVOKE names(" + id + ");\r\n";
    String expected = combined.replace(NAME + "[" + ORGANISATION_ID + " == $id]",
        "Organisation.name[Organisation.identifier == $id]").replace("ND-SettledContract", "Contract")
        .replace(id, ".signatories:identifier");
    assertEquals(expected, EfxTranslator.rewriteTemplate(deps, VERSION, combined, Notation.ENTITY));
    String canonical = EfxTranslator.rewriteTemplate(deps, VERSION, expected, Notation.FIELD);
    assertEquals(expected, EfxTranslator.rewriteTemplate(deps, VERSION, canonical, Notation.ENTITY));
    // The absolute field and slash span a comment. Moving only the bracket would change its subject.
    String commented = combined.replace("return " + NAME, "return / // keep this comment\r\n" + NAME);
    assertThrows(ParseCancellationException.class,
        () -> EfxTranslator.rewriteTemplate(deps, VERSION, commented, Notation.ENTITY));
  }

  @Test
  void templateIterationsRetainSourceOrderAndMembershipKeepsItsOwnPredicate() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String prefix = "WITH ND-Root DISPLAY ${";
    String source = BUYER_REFERENCE;
    String key = ORGANISATION_ID;
    String body = "for text:$id in " + source + " return " + NAME + "[" + key + " == $id]";
    String entity = EfxTranslator.rewriteTemplate(deps, VERSION, prefix + body + "};", Notation.ENTITY);
    assertTrue(entity.contains("for text:$id in "), entity);
    assertEquals(List.of("Beta", "Alpha", "Beta"), readings(display(entity).value, notice));
    String variable = "for context:$buyer in ND-ContractingParty return $buyer::" + source + " -> " + NAME;
    assertEquals("WITH notice DISPLAY ${for context:$buyer in Buyer return $buyer.name};",
        EfxTranslator.rewriteTemplate(deps, VERSION, prefix + variable + "};", Notation.ENTITY));
    String membership = NAME + "[" + key + " in /" + source + "]";
    String migrated = EfxTranslator.rewriteTemplate(deps, VERSION, prefix + membership + "};", Notation.ENTITY);
    assertTrue(migrated.contains(" in "), migrated);
    String read = migrated.substring(migrated.indexOf("${") + 2, migrated.lastIndexOf('}'));
    assertEquals(List.of("Alpha", "Beta"), evaluateEfx("WITH ND-Root COMPUTE " + read));
    assertEquals(List.of("Beta", "Alpha", "Beta"), evaluateEfx("WITH ND-Root COMPUTE " + body));
    var organisations = new EntityReference(List.of(), List.of("organisations"));
    assertTrue(resolver.canFilterByInstanceIdentifier(organisations, NAME, key));
    assertFalse(resolver.canFilterByInstanceIdentifier(organisations, "BT-500-Organization-TouchPoint", key));
  }

  @Test
  @Tag("corpus")
  void view25RoundTripsAndCallsItsGenericHelperInBothNotations() throws Exception {
    var view = corpus.getViewTemplates().stream().filter(p -> p.getFileName().toString().equals("25.efx"))
        .findFirst().orElseThrow();
    var options = new EfxTranslatorOptions("udf", DecimalFormat.EFX_DEFAULT);
    var deps = new SdkCorpusDependencyFactory(symbols);
    String original = Files.readString(view);
    String entity = EfxTranslator.rewriteTemplate(deps, VERSION, view, Notation.ENTITY, options);
    assertTrue(entity.contains("for text:$org-id in $org-ids return "
        + "Organisation.name[Organisation.identifier == $org-id]:preferredLanguageText"));
    assertTrue(entity.contains("Organisation.name[$org-tpo-id in this.Organisation.touchpoints.identifier]:preferredLanguageText"));
    assertTrue(entity.contains("INVOKE roles-and-org-names('auxiliary|text|organisation-signing-contract', "
        + ".signatories:identifier)"));
    String ids = EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD, options);
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY, options));
    var contract = xpath.evaluateSingle(symbols.getAbsolutePathOfNode("ND-SettledContract").getScript(), notice);
    for (String efx : List.of(original, entity, ids)) {
      var capture = new SignatoryHelperMarkup();
      var recording = new SdkCorpusDependencyFactory(symbols) {
        @Override public MarkupGenerator createMarkupGenerator(String sdkVersion, String qualifier,
            TranslatorOptions translatorOptions) {
          return capture;
        }
      };
      EfxTranslator.translateTemplate(recording, VERSION, efx, options);
      assertEquals(1, capture.signatoryCalls.size());
      assertEquals(1, capture.helperBodies.size());
      assertSignatoryNames("let $org-ids := (" + capture.signatoryCalls.getFirst() + ") return "
          + capture.helperBodies.getFirst(), contract);
    }
  }

  /** Capture the actual XPath passed by the contract and the actual XPath displayed by the helper. */
  private static final class SignatoryHelperMarkup extends MarkupGeneratorMock {
    final List<String> signatoryCalls = new ArrayList<>();
    final List<String> helperBodies = new ArrayList<>();

    @Override public Markup renderVariableExpression(Expression value, FieldTypes type, TranslatorContext context) {
      return new Markup(value.getScript());
    }

    @Override public Markup composeFragmentDefinition(String name, FragmentOutline outline,
        List<Conditional> conditions, Markup caption, Markup displayed, Markup children,
        Set<Parameter> parameters, TranslatorContext context) {
      if (name.equals("roles-and-org-names")) {
        this.helperBodies.add(displayed.script);
      }
      return super.composeFragmentDefinition(name, outline, conditions, caption, displayed, children, parameters, context);
    }

    @Override public Markup renderFragmentInvocation(String name, OutlineOffset offset,
        Set<Argument> arguments, TranslatorContext context) {
      if (name.equals("roles-and-org-names") && arguments.stream().anyMatch(a -> a.getName().equals("label-id")
          && a.getValue().equals("'auxiliary|text|organisation-signing-contract'"))) {
        arguments.stream().filter(a -> a.getName().equals("org-ids")).map(Argument::getValue).forEach(this.signatoryCalls::add);
      }
      return super.renderFragmentInvocation(name, offset, arguments, context);
    }
  }

  @Test
  void rewritesRulesInTheirDeclaredScopesAndPreservesTheInclude(@TempDir Path directory) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String declarations = """
        ENDPOINT 'checks';
        LET dynamic : ?check(text : $kind) CALL API 'checks', ON ERROR WARN;
        LET text* : $known = /BT-11-Procedure-Buyer;
        """;
    Path includes = directory.resolve("declarations.efx");
    Files.writeString(includes, declarations);
    String entityDeclarations = declarations.replace("/BT-11-Procedure-Buyer", "notice.buyers.buyerLegalType");
    assertEquals(entityDeclarations, EfxTranslator.rewriteRules(deps, VERSION, includes, Notation.ENTITY));
    assertEquals(declarations, EfxTranslator.rewriteRules(deps, VERSION, entityDeclarations, Notation.FIELD));
    var missingStage = assertThrows(InvalidUsageException.class, () -> EfxTranslator.translateRules(deps, VERSION, includes));
    assertEquals(InvalidUsageException.ErrorCode.EMPTY_RULES_FILE, missingStage.getErrorCode());
    String source = """
        #include "declarations.efx"
        ---- STAGE 1a ----
        // Buyer 🏢
        WITH context : $buyer = ND-ContractingParty, text : $kind = BT-11-Procedure-Buyer
          WHEN $kind in $known
          ASSERT ?check($buyer::BT-11-Procedure-Buyer) AS ERROR R-XNU-M72 FOR BT-11-Procedure-Buyer IN 1;
        """.replace("\n", "\r\n");
    String entity = source.replace("ND-ContractingParty", "Buyer")
        .replace("= BT-11-Procedure-Buyer", "= .buyerLegalType")
        .replace("$buyer::BT-11-Procedure-Buyer", "$buyer.buyerLegalType")
        .replace("FOR BT-11-Procedure-Buyer", "FOR .buyerLegalType");
    Path rules = directory.resolve("rules.efx");
    Files.writeString(rules, source);
    assertEquals(entity, EfxTranslator.rewriteRules(deps, VERSION, rules, Notation.ENTITY));
    assertEquals(source, Files.readString(rules));
    assertEquals(declarations, Files.readString(includes));

    var options = TranslatorOptions.withResolver(EfxTranslatorOptions.DEFAULT,
        new FileSystemIncludedFileResolver(directory));
    String canonical = EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD, options);
    assertEquals(entity, EfxTranslator.rewriteRules(deps, VERSION, canonical, Notation.ENTITY, options));
    for (String spelling : List.of(source, entity, canonical)) {
      var generated = EfxTranslator.translateRules(deps, VERSION, spelling, options);
      var schema = processor.newDocumentBuilder().build(new StreamSource(
          new StringReader(generated.get("dynamic/complete-validation.sch"))));
      var pattern = processor.newDocumentBuilder().build(new StreamSource(
          new StringReader(generated.get("dynamic/validation-stage-1a-1.sch"))));
      var query = new StringBuilder("""
          declare function efx:call-api($endpoint, $function, $argument) {
            if ($endpoint = 'checks' and $function = 'check' and $argument = 'arg1=body-pl') then 1 else -1
          };
          """);
      query.append("let $known := ").append(xpath.evaluateSingle("//*:let[@name='known']/@value", schema).getStringValue());
      query.append(" return (").append(xpath.evaluateSingle("//*:rule/@context", pattern).getStringValue()).append(") ! (");
      for (var declaration : xpath.evaluate("//*:rule/*:let", pattern)) {
        query.append("let $").append(xpath.evaluateSingle("@name", declaration).getStringValue())
            .append(" := ").append(xpath.evaluateSingle("@value", declaration).getStringValue()).append(' ');
      }
      // XPath permits a literal ampersand in a string. XQuery reads it as an entity reference.
      var evaluate = noticeQueryCompiler().compile(query.toString().replace("&", "&amp;")
          + "return $__apiResult1)").load();
      evaluate.setContextItem(notice);
      assertEquals(List.of("0", "1", "0", "0"),
          evaluate.evaluate().stream().map(XdmItem::getStringValue).toList());
    }
  }

  @Test
  void aRoleSensitiveWithLeavesIndependentReadsOfTheSameFieldRewritable() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ids = """
        WITH /ND-ProcedureProcurementScope[BT-23-Procedure is present] DISPLAY ${BT-23-Procedure};
        WITH /BT-23-Procedure DISPLAY ${BT-23-Procedure is present};
        """;
    String entity = """
        WITH notice.procurementScope[.mainNature is present] DISPLAY ${.mainNature};
        WITH notice.procurementMainNature DISPLAY ${this is present};
        """;
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.ENTITY));
  }

  @Test
  void nestedThisKeepsTheOrganisationsRole() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ids = """
        WITH /ND-Organization DISPLAY org;
          WITH ND-Organization DISPLAY roles;
            WITH ND-Organization[OPT-300-Procedure-Buyer is present] DISPLAY buyer;
        """;
    String entity = """
        WITH notice.organisations DISPLAY org;
          WITH this DISPLAY roles;
            WITH this[Buyer:identifier is present] DISPLAY buyer;
        """;
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
  }

  @Test
  void procedureFeaturesUseTheProcedureContext() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String relative = "WITH ND-ProcedureTenderingProcess SELECT BT-88-Procedure";
    String absolute = "WITH /ND-ProcedureTenderingProcess SELECT BT-88-Procedure";
    String entity = "WITH notice.procedure SELECT .procedureFeatures";
    assertEquals("WITH Procedure SELECT .procedureFeatures",
        EfxTranslator.rewriteExpression(deps, VERSION, relative, Notation.ENTITY));
    assertEquals(absolute, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, absolute, Notation.ENTITY));
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, absolute),
        EfxTranslator.translateExpression(deps, VERSION, entity));
  }

  @Test
  void procedureFeatureLanguagesAreCheckedPerTenderingProcess() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ruleId = "R-H8X-WEZ";
    String original = sdkRuleBlock(ruleId);
    String entity = EfxTranslator.rewriteRules(deps, VERSION,
        original.replace("WITH ND-ProcedureTenderingProcess", "WITH notice.procedure"), Notation.ENTITY);
    assertTrue(entity.contains("ASSERT .procedureFeatures@languageID has no duplicates"), entity);
    String canonical = EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD);
    assertEquals(entity, EfxTranslator.rewriteRules(deps, VERSION, canonical, Notation.ENTITY));

    var document = processor.newDocumentBuilder().build(new StreamSource(new StringReader("""
        <Notice xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
          <cac:TenderingProcess>
            <cbc:Description languageID="ENG">First</cbc:Description>
            <cbc:Description languageID="ENG">Duplicate</cbc:Description>
          </cac:TenderingProcess>
          <cac:TenderingProcess><cbc:Description languageID="ENG">Second</cbc:Description></cac:TenderingProcess>
        </Notice>
        """)));
    for (String source : List.of(original, entity, canonical)) {
      String generated = EfxTranslator.translateRules(deps, VERSION, source).get("static/validation-stage-2b.sch");
      var schema = processor.newDocumentBuilder().build(new StreamSource(new StringReader(generated)));
      assertEquals("ND-ProcedureTenderingProcess_BT-88-Procedure",
          xpath.evaluateSingle("//*[@id='" + ruleId + "']/@diagnostics", schema).getStringValue());
      assertEquals(List.of(false, true), assertionOutcomes(schema, ruleId, document));
    }
  }

  @Test
  void nestedSelectionsKeepTheirScopeWithAnImplicitOrExplicitNotice() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String children = " DISPLAY Procedure;\n"
        + "  WITH ND-ProcedureProcurementScope DISPLAY Relative;\n"
        + "  WITH /ND-ProcedureProcurementScope DISPLAY Absolute;";
    String members = " DISPLAY Procedure;\n"
        + "  WITH .procurementScope DISPLAY Relative;\n"
        + "  WITH notice.procurementScope DISPLAY Absolute;";
    for (String parent : List.of("2", "2 WITH ND-Root")) {
      String original = parent + children;
      String entity = EfxTranslator.rewriteTemplate(deps, VERSION, original, Notation.ENTITY);
      assertEquals(parent.replace("ND-Root", "notice") + members, entity);
      assertEquals(original, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
      assertEquals(display(original).loops.stream().map(loop -> loop.path().getScript()).toList(),
          display(entity).loops.stream().map(loop -> loop.path().getScript()).toList());
    }
  }

  @Test
  void anAppealTermsPredicateReadsItsOwnReviewDeadline() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ids = "WITH /ND-LotTenderingTerms DISPLAY ${count(ND-LotReviewTerms[BT-99-Lot is present])};";
    String entity = "WITH notice.lots.tenderingTerms DISPLAY ${count(.appealTerms[.reviewDeadlineDescription is present])};";
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD));
  }

  @Test
  void predicatesAndIteratorVariablesRetainTheirOwnSourceSelection() throws Exception {
    for (String operand : List.of("BT-23-Procedure[BT-23-Procedure is present]",
        "for context:$n in BT-23-Procedure return $n::BT-23-Procedure")) {
      String read = "count(" + operand + ") + count(";
      String entityRead = read.replace("BT-23-Procedure[BT-23-Procedure", "notice.procurementMainNature[this");
      checkRewrite("WITH notice COMPUTE " + entityRead + "notice.procurementMainNature)",
          "WITH ND-Root COMPUTE " + read.replace("BT-23-Procedure[", "/BT-23-Procedure[") + "/BT-23-Procedure)", notice, List.of("2"));
    }
  }

  @Test
  void rewritingKeepsTheReviewDeadlineRelativeToTheLotAppealTerms(@TempDir Path directory) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String rules = """
        --- STAGE 1a ---
        WITH ND-LotReviewTerms
          ASSERT .reviewDeadlineDescription is present AS ERROR R-THN-2EH FOR BT-99-Lot IN 1;
        """;
    String terms = "Lot.tenderingTerms.appealTerms";
    String entitySubject = rules.replace("ND-LotReviewTerms", terms).replace("FOR BT-99-Lot", "FOR .reviewDeadlineDescription");
    assertEquals(entitySubject, EfxTranslator.rewriteRules(deps, VERSION, rules, Notation.ENTITY));
    Path rulesFile = directory.resolve("main.efx");
    String withInclude = "--- STAGE 1a ---\nWITH ND-LotReviewTerms\n#include \"assertion.efx\"\n";
    Files.writeString(directory.resolve("assertion.efx"), rules.substring(rules.indexOf("  ASSERT")));
    String independent = "WITH ND-LotReviewTerms\n  ASSERT TRUE AS ERROR R-K7P-M2Q FOR BT-99-Lot IN 1;\n";
    Files.writeString(rulesFile, withInclude + independent);
    String rewritten = withInclude + independent.replace("ND-LotReviewTerms", terms)
        .replace("FOR BT-99-Lot", "FOR .reviewDeadlineDescription");
    assertEquals(rewritten, EfxTranslator.rewriteRules(deps, VERSION, rulesFile, Notation.ENTITY));

    String standalone = "WITH ND-LotReviewTerms COMPUTE .reviewDeadlineDescription is present";
    assertEquals("WITH " + terms + " COMPUTE .reviewDeadlineDescription is present",
        EfxTranslator.rewriteExpression(deps, VERSION, standalone, Notation.ENTITY));

    String specific = rules.replace("ND-LotReviewTerms", "notice.lots.tenderingTerms.appealTerms")
        .replace("FOR BT-99-Lot", "FOR .reviewDeadlineDescription");
    assertEquals(specific, EfxTranslator.rewriteRules(deps, VERSION, specific, Notation.ENTITY));
  }

  @Test
  @Tag("corpus")
  void sdkValidationFileRoundTripsAndChecksTheSameLotAndBuyerReferences() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    Path file = corpus.getRulesFile();
    var options = TranslatorOptions.withResolver(new EfxTranslatorOptions("udf", DecimalFormat.EFX_DEFAULT),
        new FileSystemIncludedFileResolver(file.getParent()));
    // Exercise references inside the included sources as well as those in the main file.
    var expanded = new IncludeProcessor(options.getIncludedFileResolver()).resolve(CharStreams.fromPath(file));
    String entity = EfxTranslator.rewriteRules(deps, VERSION, expanded.toString(), Notation.ENTITY, options);
    assertFalse(entity.contains("_self_") || entity.contains("_lookup_"));
    assertTrue(entity.contains("ASSERT .lotReference:identifier in notice.lots.identifier"));
    assertTrue(entity.contains("date:$interestA in Lot.tenderingProcess.expressionsReceptionDeadlineDate"
        + "[Lot.identifier == $lotA]"));
    assertTrue(entity.contains("ASSERT every text:$buyer in Buyer:identifier satisfies "
        + "($buyer in notice.organisations.identifier)"));
    String canonical = EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD, options);
    String again = EfxTranslator.rewriteRules(deps, VERSION, canonical, Notation.ENTITY, options);
    assertEquals(entity, again);
    assertEquals(canonical, EfxTranslator.rewriteRules(deps, VERSION, again, Notation.FIELD, options));
    var extractor = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    String fieldDependencies = extractor.extractDependencyGraph(canonical).toJson();
    assertTrue(fieldDependencies.equals(extractor.extractDependencyGraph(file).toJson()),
        "Rewriting the original SDK rules changed validation dependencies");
    assertTrue(fieldDependencies.equals(Files.readString(file.resolveSibling("dependencies.json")).stripTrailing()),
        "The SDK validation dependency graph is stale");
    assertTrue(fieldDependencies.equals(extractor.extractDependencyGraph(entity).toJson()),
        "Entity and field notation produced different validation dependencies");
    Map<String, String> original = EfxTranslator.translateRules(deps, VERSION, file, options);
    // Comparing three translations alone would miss regressions common to all notations.
    var shipped = file.getParent().resolveSibling("schematrons");
    try (var files = Files.walk(shipped)) {
      var expected = files.filter(Files::isRegularFile).map(shipped::relativize)
          .map(Path::toString).filter(name -> name.endsWith(".sch") || name.endsWith(".json"))
          .collect(java.util.stream.Collectors.toSet());
      assertEquals(expected, original.keySet());
    }
    for (var output : original.entrySet()) {
      assertTrue(Files.readString(shipped.resolve(output.getKey())).equals(output.getValue()),
          () -> "Different from shipped SDK file " + output.getKey());
    }
    for (String rules : List.of(entity, canonical)) {
      var generated = EfxTranslator.translateRules(deps, VERSION, rules, options);
      assertEquals(original.keySet(), generated.keySet());
      for (String name : original.keySet()) {
        assertTrue(original.get(name).equals(generated.get(name)), () -> "Different generated rules in " + name);
      }
      var schema = processor.newDocumentBuilder().build(new StreamSource(
          new StringReader(generated.get("static/validation-stage-5.sch"))));
      assertEquals(List.of(true, true, true), assertionOutcomes(schema, "R-I7G-1DZ"));
      assertEquals(List.of(false), assertionOutcomes(schema, "R-XNU-M72"));
    }
  }

  /** Evaluate the generated Schematron assertion on every notice element its context matches. */
  private static List<Boolean> assertionOutcomes(XdmNode schema, String id) throws Exception {
    return assertionOutcomes(schema, id, notice);
  }

  private static List<Boolean> assertionOutcomes(XdmNode schema, String id, XdmNode input) throws Exception {
    var assertion = xpath.evaluateSingle("//*[@id='" + id + "']", schema);
    var context = xpath.compilePattern(xpath.evaluateSingle("../@context", assertion).getStringValue()).load();
    var test = xpath.compile(xpath.evaluateSingle("@test", assertion).getStringValue()).load();
    List<Boolean> outcomes = new ArrayList<>();
    for (var element : xpath.evaluate("descendant-or-self::*", input)) {
      context.setContextItem(element);
      if (context.effectiveBooleanValue()) {
        test.setContextItem(element);
        outcomes.add(test.effectiveBooleanValue());
      }
    }
    return outcomes;
  }

  @Test
  void schematronMatchesOnlyTheNamesSelectedByTheRuleContext() throws Exception {
    String allNodes = "descendant-or-self::node() | .//@*";
    assertEquals(List.of(), matchRuleContext("notice.buyers[at 1].name", allNodes, "."));
    assertEquals(List.of("Alpha"), matchRuleContext("notice.buyers.name[at 1]", allNodes, "."));
  }

  @Test
  void standaloneCalculationsRunOnceForEachContextOccurrence() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var document = notice.getRoot();
    for (String context : List.of("ND-Lot", "Lot", "notice.lots", "Lot[TRUE]")) {
      var one = EfxTranslator.translateExpression(deps, VERSION, "WITH " + context + " COMPUTE 1");
      assertEquals(List.of("1", "1"), valuesAt(one, document), context);
      assertEquals(List.of("1", "1"), valuesAt(one, notice), context);
    }
    assertEquals(List.of("1"), valuesAt(EfxTranslator.translateExpression(deps, VERSION,
        "WITH ND-Root COMPUTE 1"), document));
    assertEquals(List.of(), valuesAt(EfxTranslator.translateExpression(deps, VERSION,
        "WITH Tender COMPUTE 1"), document));
    var second = xpath.evaluateSingle("cac:ProcurementProjectLot[cbc:ID/@schemeName='Lot'][2]", notice);
    var identifiers = EfxTranslator.translateExpression(deps, VERSION, "WITH Lot COMPUTE .identifier");
    assertEquals(List.of("LOT-0001", "LOT-0002"), valuesAt(identifiers, second));
    assertEquals(List.of("LOT-0001", "LOT-0002"), valuesAt(identifiers, document));
  }

  @Test
  void standaloneCalculationsPreserveValuesAndSelectorsPreserveNodeIdentity() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var document = notice.getRoot();
    var lots = xpath.evaluate("cac:ProcurementProjectLot[cbc:ID/@schemeName='Lot']/cbc:ID", notice);
    var stored = xpath.evaluate("//efac:LotResult/efac:TenderLot/cbc:ID", notice);
    assertEquals(2, lots.size());
    assertEquals(3, stored.size());
    for (String source : List.of("WITH LotResult", "WITH ND-LotResult", "WITH LotResult[TRUE]")) {
      var values = EfxTranslator.translateExpression(deps, VERSION, source + " COMPUTE .lotReference.identifier");
      assertEquals(List.of("LOT-0002", "LOT-0001", "LOT-0002"), valuesAt(values, document));
      var references = EfxTranslator.translateExpression(deps, VERSION, source + " SELECT .lotReference:identifier");
      assertEquals(stored.stream().toList(), xpath.evaluate(references, document).stream().toList());
      for (String member : List.of(".lotReference.identifier", "BT-13713-LotResult -> BT-137-Lot", "/BT-137-Lot")) {
        var path = EfxTranslator.translateExpression(deps, VERSION, source + " SELECT " + member);
        assertEquals(lots.stream().toList(), xpath.evaluate(path, document).stream().toList(), path);
      }
    }
    var attributes = EfxTranslator.translateExpression(deps, VERSION, "WITH Lot SELECT .identifier@schemeName");
    assertEquals(xpath.evaluate("cac:ProcurementProjectLot/cbc:ID/@schemeName[.='Lot']", notice).stream().toList(),
        xpath.evaluate(attributes, document).stream().toList());
    var absent = EfxTranslator.translateExpression(deps, VERSION, "WITH Tender SELECT /BT-137-Lot");
    assertEquals(0, xpath.evaluate(absent, document).size());
  }

  @Test
  void aTypedReferenceInWithKeepsTheSameSelectionAfterRewriting() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var one = retainedFixture("reference-targets.xml");
    var several = processor.newDocumentBuilder().build(new StreamSource(new StringReader("""
        <Notice xmlns:ext="urn:oasis:names:specification:ubl:schema:xsd:CommonExtensionComponents-2"
                xmlns:efext="http://data.europa.eu/p27/eforms-ubl-extensions/1"
                xmlns:efac="http://data.europa.eu/p27/eforms-ubl-extension-aggregate-components/1"
                xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
          <ext:UBLExtensions><ext:UBLExtension><ext:ExtensionContent><efext:EformsExtension><efac:NoticeResult>
            <efac:LotTender><efac:TenderLot><cbc:ID>LOT-0002</cbc:ID></efac:TenderLot></efac:LotTender>
            <efac:LotTender><efac:TenderLot><cbc:ID>LOT-0001</cbc:ID></efac:TenderLot></efac:LotTender>
            <efac:LotTender><efac:TenderLot><cbc:ID>LOT-0002</cbc:ID></efac:TenderLot></efac:LotTender>
          </efac:NoticeResult></efext:EformsExtension></ext:ExtensionContent></ext:UBLExtension></ext:UBLExtensions>
          <cac:ProcurementProjectLot><cbc:ID schemeName="Lot">LOT-0001</cbc:ID></cac:ProcurementProjectLot>
          <cac:ProcurementProjectLot><cbc:ID schemeName="Lot">LOT-0002</cbc:ID></cac:ProcurementProjectLot>
        </Notice>
        """)));
    for (String body : List.of("COMPUTE 1", "COMPUTE this", "SELECT this")) {
      var entity = "WITH Tender.lotReference[is Lot].identifier " + body;
      var fields = EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD);
      assertEquals("WITH BT-13714-Tender -> BT-137-Lot " + body.replace("this", "BT-137-Lot"), fields);
      var script = EfxTranslator.translateExpression(deps, VERSION, entity);
      assertEquals(script, EfxTranslator.translateExpression(deps, VERSION, fields));
      var reverse = EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY);
      assertEquals(entity, reverse);
      assertEquals(fields, EfxTranslator.rewriteExpression(deps, VERSION, reverse, Notation.FIELD));
      assertEquals(script, EfxTranslator.translateExpression(deps, VERSION, reverse));
      boolean constant = body.equals("COMPUTE 1");
      assertEquals(List.of(), valuesAt(script, notice.getRoot()));
      assertEquals(constant ? List.of("1") : List.of("LOT-0001"), valuesAt(script, one));
      assertEquals(constant ? List.of("1", "1") : List.of("LOT-0001", "LOT-0002"), valuesAt(script, several));
    }
  }

  @ParameterizedTest
  @CsvSource({
      "Tender.lotReference[is LotsGroup].identifier, BT-13714-Tender -> BT-137-LotsGroup",
      "notice.result.tenders.lotReference[is Lot].identifier, /BT-13714-Tender -> BT-137-Lot",
      "Tender.lotReference[is Lot].procurementScope.title@languageID, BT-13714-Tender -> BT-21-Lot@languageID",
      "ChangedSection.internalReference[is Tender].lotReference[is Lot].identifier, BT-13716-notice -> BT-13714-Tender -> BT-137-Lot"
  })
  void aStandaloneWithRecoversTheTypeSelectedByEachArrow(String entityPath, String fieldPath) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var entity = "WITH " + entityPath + " COMPUTE 1";
    var fields = "WITH " + fieldPath + " COMPUTE 1";
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY));
    assertEquals(fields, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, entity),
        EfxTranslator.translateExpression(deps, VERSION, fields));
    assertEquals(EfxTranslator.extractComputeDependencies(deps, VERSION, entity),
        EfxTranslator.extractComputeDependencies(deps, VERSION, fields));
  }

  @Test
  void standaloneWithSelectsTheFirstLot() throws Exception {
    var entities = "WITH Lot[at 1] COMPUTE .identifier";
    var ids = "WITH ND-Lot[at 1] COMPUTE BT-137-Lot";
    var deps = new SdkCorpusDependencyFactory(symbols);
    assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, entities, Notation.FIELD));
    assertEquals(entities, EfxTranslator.rewriteExpression(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(List.of("LOT-0001"), evaluateEfx(entities));
    assertEquals(List.of("LOT-0001"), evaluateEfx(ids));
  }

  @Test
  void standaloneIterationBindsTheOccurrenceAndPreservesTheFocusOfInnerPredicates() throws Exception {
    for (String lots : List.of("notice.lots", "ND-Lot")) {
      assertEquals(List.of("42", "42"), evaluateEfx("WITH " + lots + "[TRUE] COMPUTE 42"));
      assertEquals(List.of(), evaluateEfx("WITH " + lots + "[at 10] COMPUTE 42"));
      assertEquals(List.of("LOT-0001", "LOT-0002"),
          evaluateEfx("WITH " + lots + "[TRUE] SELECT BT-137-Lot"));
      assertEquals(List.of("1", "0"), evaluateEfx("WITH " + lots
          + "[TRUE] COMPUTE count(BT-137-Lot[this == 'LOT-0001'])"));
    }
  }

  @Test
  void withEveryRemovesOnlyTheSdkPredicateBeforeApplyingTheAuthorsIndex() throws Exception {
    String candidates = "cac:ProcurementProjectLot";
    assertEquals(List.of("LOT-0001"), matchRuleContext("notice.lots[at 1]", candidates, "cbc:ID"));
    assertEquals(List.of("PAR-0001"), matchRuleContext("EVERY notice.lots[at 1]", candidates, "cbc:ID"));
  }

  private static List<String> matchRuleContext(String selection, String candidates, String value) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String rules = "---- STAGE 1a ----\nWITH " + selection
        + "\n  ASSERT TRUE AS ERROR R-K7P-M2Q FOR " + NAME + " IN 1;";
    var files = EfxTranslator.translateRules(deps, VERSION, rules);
    String xml = files.get("static/validation-stage-1a-1.sch");
    var document = processor.newDocumentBuilder().build(new StreamSource(new StringReader(xml)));
    String pattern = xpath.evaluateSingle("string(/*/*:rule/@context)", document).getStringValue();
    var matcher = xpath.compilePattern(pattern).load();
    List<String> matched = new ArrayList<>();
    for (var candidate : xpath.evaluate(candidates, notice)) {
      matcher.setContextItem(candidate);
      if (matcher.effectiveBooleanValue()) {
        matched.add(xpath.evaluateSingle(value, candidate).getStringValue());
      }
    }
    return matched;
  }

  @Test
  void aSharedAnchorKeepsACommonMemberAfterLookup() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ids = "WITH ND-Root SELECT BT-500-Organization-TouchPoint[OPT-201-Organization-TouchPoint == 'TPO-0001']";
    String entity = "WITH notice SELECT Touchpoint[of 'TPO-0001'].name";
    assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    var expanded = EfxTranslator.rewriteExpression(deps, VERSION, ids, Notation.ENTITY);
    assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, expanded, Notation.FIELD));
    var expected = xpath.evaluate(EfxTranslator.translateExpression(deps, VERSION, entity), notice).stream().toList();
    for (String expression : List.of(ids, expanded)) {
      assertEquals(expected, xpath.evaluate(EfxTranslator.translateExpression(deps, VERSION, expression), notice).stream().toList());
    }
  }

  @Test
  void aBusinessPartyRuleReadsOnlyTheCurrentPartyInEveryNotation() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String original = """
        --- STAGE 2a ---
        WITH ND-BusinessParty
          ASSERT IS NOT PRESENT AS ERROR R-8DU-AC8 FOR BT-505-Business IN 1;
        """;
    String entity = EfxTranslator.rewriteRules(deps, VERSION, original, Notation.ENTITY);
    assertTrue(entity.contains("WITH BusinessParty"), entity);
    assertTrue(entity.contains("FOR .url"), entity);
    String identifiers = EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD);
    assertEquals(original, identifiers);
    for (String source : List.of(original, entity, identifiers)) {
      var generated = EfxTranslator.translateRules(deps, VERSION, source);
      var schema = generated.get("static/validation-stage-2a-1.sch");
      assertTrue(schema.contains("<rule context=\"/*/cac:BusinessParty\">"), schema);
      assertTrue(schema.contains("test=\"not(exists(cbc:WebsiteURI))\""), schema);
    }
  }

  @ParameterizedTest
  @CsvSource({
      "Lot, notice.lots",
      "Lot, Notice.lots",
      "Lot, notice.lots.identifier",
      "Lot, notice.lots.identifier@schemeName",
      "Tenderer, TenderingParty.tenderers",
      "Tenderer, TenderingParty.tenderers.isLeader"
  })
  void aSemanticCountKeepsTheScopeOfItsSubject(String context, String subject) throws Exception {
    var rule = "---- STAGE 1a ----\nWITH " + context + "\n"
        + "  ASSERT NOT REPEATED AS ERROR R-X1Y-W2Z FOR " + subject + " IN 1;";
    var explicit = rule.replace("NOT REPEATED", "count(" + subject + ") < 2");
    var lots = context.equals("Lot");
    checkSemanticRule(rule, explicit, lots ? notice : retainedFixture("repeated-references.xml"),
        lots ? List.of(false, false) : List.of(true, false, false));
  }

  @Test
  void aLocalSemanticCountChecksOneIdentifierPerLot() throws Exception {
    var rule = "---- STAGE 1a ----\nWITH ND-Lot\n"
        + "  ASSERT NOT REPEATED AS ERROR R-X1Y-W2Z FOR BT-137-Lot IN 1;";
    checkSemanticRule(rule, rule.replace("NOT REPEATED", "count(BT-137-Lot) < 2"), notice, List.of(true, true));
  }

  @Test
  void aSemanticSubjectCanNameAnEnclosingEntity() throws Exception {
    var rule = "---- STAGE 1a ----\nWITH Lot.procurementScope.title\n"
        + "  ASSERT IS NOT EMPTY AS ERROR R-X1Y-W2Z FOR this.LotProcurementScope.Lot.identifier IN 1;";
    var explicit = rule.replace("IS NOT EMPTY", "this.LotProcurementScope.Lot.identifier is present");
    checkSemanticRule(rule, explicit, notice, List.of(true, true));
  }

  @Test
  void aSemanticAssertionChecksOnlyTheNamedRole() throws Exception {
    var rule = "---- STAGE 1a ----\nWITH notice\n"
        + "  ASSERT IS NOT EMPTY AS ERROR R-X1Y-W2Z FOR BuyerOrganisation.name IN 1;";
    var explicit = rule.replace("IS NOT EMPTY", "BuyerOrganisation.name is present");
    var input = processor.newDocumentBuilder().build(new StreamSource(new StringReader("""
        <Notice xmlns:ext="urn:oasis:names:specification:ubl:schema:xsd:CommonExtensionComponents-2"
                xmlns:efext="http://data.europa.eu/p27/eforms-ubl-extensions/1"
                xmlns:efac="http://data.europa.eu/p27/eforms-ubl-extension-aggregate-components/1"
                xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
          <ext:UBLExtensions><ext:UBLExtension><ext:ExtensionContent><efext:EformsExtension><efac:Organizations>
            <efac:Organization><efac:Company>
              <cac:PartyIdentification><cbc:ID>ORG-0001</cbc:ID></cac:PartyIdentification>
            </efac:Company></efac:Organization>
            <efac:Organization><efac:Company>
              <cac:PartyIdentification><cbc:ID>ORG-0002</cbc:ID></cac:PartyIdentification>
              <cac:PartyName><cbc:Name>Unrelated</cbc:Name></cac:PartyName>
            </efac:Company></efac:Organization>
          </efac:Organizations></efext:EformsExtension></ext:ExtensionContent></ext:UBLExtension></ext:UBLExtensions>
          <cac:ContractingParty><cac:Party><cac:PartyIdentification><cbc:ID>ORG-0001</cbc:ID></cac:PartyIdentification></cac:Party></cac:ContractingParty>
        </Notice>
        """)));
    checkSemanticRule(rule, explicit, input, List.of(false));
    checkSemanticRule(rule, explicit, notice, List.of(true));
    var extractor = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    var test = extractor.extractDependencyGraph(rule).getOrCreateFieldEntry(NAME).getAssertDependencies().getFirst();
    assertEquals(Set.of(BUYER_REFERENCE, ORGANISATION_ID), test.getFields());
    assertEquals(Set.of("ND-ContractingParty", ORGANISATION), test.getNodes());
    for (var independent : List.of("TRUE", "NOT MODIFIED VIA TRUE")) {
      var graph = extractor.extractDependencyGraph(rule.replace("IS NOT EMPTY", independent));
      assertTrue(graph.getFieldEntries().isEmpty());
      assertTrue(graph.getNodeEntries().isEmpty());
    }
  }

  private static void checkSemanticRule(String rule, String explicit, XdmNode input, List<Boolean> results)
      throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var expected = EfxTranslator.translateRules(deps, VERSION, explicit);
    var reads = EfxTranslator.extractValidationDependencies(deps, VERSION, explicit).toJson();
    var fields = EfxTranslator.rewriteRules(deps, VERSION, rule, Notation.FIELD);
    for (var source : List.of(rule, fields, EfxTranslator.rewriteRules(deps, VERSION, fields, Notation.ENTITY))) {
      var generated = EfxTranslator.translateRules(deps, VERSION, source);
      var schema = processor.newDocumentBuilder().build(
          new StreamSource(new StringReader(generated.get("static/validation-stage-1a-1.sch"))));
      assertEquals(results, assertionOutcomes(schema, "R-X1Y-W2Z", input), source);
      assertEquals(expected, generated, source);
      assertEquals(reads, EfxTranslator.extractValidationDependencies(deps, VERSION, source).toJson(), source);
    }
  }

  @Test
  void aBuyerBehaviourTestsTheNameOfTheReferencedOrganisation() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var extractor = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    String rule = "---- STAGE 1a ----\nWITH notice.buyers ASSERT IS NOT EMPTY AS ERROR R-AAA-AAA FOR .name IN 1;";
    String explicit = rule.replace("IS NOT EMPTY", ".name is present");
    String fields = rule.replace("notice.buyers", "/ND-ContractingParty");
    String arrow = fields.replace("IS NOT EMPTY", BUYER_REFERENCE + " -> " + NAME + " is present")
        .replace("FOR .name", "FOR " + NAME);
    var expected = EfxTranslator.translateRules(deps, VERSION, explicit);
    var schema = processor.newDocumentBuilder().build(
        new StreamSource(new StringReader(expected.get("static/validation-stage-1a-1.sch"))));
    // The first buyer has no matching organisation. The others have names.
    assertEquals(List.of(false, true, true, true), assertionOutcomes(schema, "R-AAA-AAA"));
    var graph = extractor.extractDependencyGraph(explicit);
    var test = graph.getOrCreateFieldEntry(NAME).getAssertDependencies().getFirst();
    assertEquals(Set.of(BUYER_REFERENCE, ORGANISATION_ID), test.getFields());
    assertEquals(Set.of("ND-ContractingParty", ORGANISATION), test.getNodes());
    assertEquals(fields, EfxTranslator.rewriteRules(deps, VERSION, rule, Notation.FIELD));
    assertEquals(rule, EfxTranslator.rewriteRules(deps, VERSION, fields, Notation.ENTITY));
    for (String source : List.of(rule, fields, arrow)) {
      assertEquals(expected, EfxTranslator.translateRules(deps, VERSION, source), source);
      assertEquals(graph.toJson(), extractor.extractDependencyGraph(source).toJson(), source);
    }
    var diagnosticOnly = extractor.extractDependencyGraph(rule.replace("IS NOT EMPTY", "TRUE"));
    assertTrue(diagnosticOnly.getOrCreateFieldEntry(NAME).getAssertDependencies().getFirst().getFields().isEmpty());
  }

  @Test
  void changingTheStoredLotReferenceCanActivateTheFallback() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var entity = """
        ---- STAGE 1a ----
        WITH LotResult
          WHEN .lotReference:identifier == 'LOT-0002'
            ASSERT .lotReference is present AS ERROR R-AAA-001 FOR .lotReference:identifier IN 1;
          OTHERWISE ASSERT .identifier == 'RES-9999' AS ERROR R-AAA-002 FOR .identifier IN 1;
        """;
    var fields = EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD);
    for (var rules : List.of(entity, fields)) {
      var graph = EfxTranslator.extractValidationDependencies(deps, VERSION, rules);
      var stored = graph.getOrCreateFieldEntry(LOT_REFERENCE);
      var fallback = graph.getOrCreateFieldEntry("OPT-322-LotResult").getAssertDependencies().getFirst();
      assertEquals(Set.of(LOT_REFERENCE), fallback.getFields());
      assertEquals(Set.of("ND-LotResult"), fallback.getNodes());
      assertEquals(Set.of("OPT-322-LotResult"), stored.getRequiredByAssertFields());
      assertEquals(Set.of(LOT_ID), stored.getAssertDependencies().getFirst().getFields());
    }
  }

  @Test
  void aBehaviourFollowsTheLotReferenceInConditionalAndFallbackRules() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var extractor = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    String rules = """
        ---- STAGE 1a ----
        WITH notice.result.lotResults
          WHEN TRUE ASSERT IS NOT EMPTY AS ERROR R-AAA-AAA FOR .lotReference.identifier IN 1;
          OTHERWISE ASSERT IS NOT PRESENT AS ERROR R-AAA-BBB FOR .lotReference.identifier IN 1;
        """;
    String explicit = rules.replace("IS NOT EMPTY", ".lotReference.identifier is present")
        .replace("IS NOT PRESENT", ".lotReference.identifier is not present");
    var expected = EfxTranslator.translateRules(deps, VERSION, explicit);
    var graph = extractor.extractDependencyGraph(explicit);
    String fields = EfxTranslator.rewriteRules(deps, VERSION, rules, Notation.FIELD);
    assertEquals(rules.replace("notice.result.lotResults", "/ND-LotResult"), fields);
    for (String source : List.of(rules, fields)) {
      assertEquals(expected, EfxTranslator.translateRules(deps, VERSION, source), source);
      assertEquals(graph.toJson(), extractor.extractDependencyGraph(source).toJson(), source);
    }
  }

  @Test
  void ruleSubjectUsesTheSameLocalFieldForValidationDiagnosticsAndDependencies() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ids = """
        --- STAGE 2a ---
        WITH ND-ProcurementDetailsLotResult
          ASSERT IS NOT PRESENT AS ERROR R-2VL-CSC FOR BT-723-LotResult IN 1;
        """;
    String entity = """
        --- STAGE 2a ---
        WITH VehicleProcurementDetail
          ASSERT IS NOT PRESENT AS ERROR R-2VL-CSC FOR .categoryCode IN 1;
        """;
    assertEquals(entity, EfxTranslator.rewriteRules(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD));
    var expected = EfxTranslator.translateRules(deps, VERSION, ids);
    var extractor = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    for (var subject : List.of(".categoryCode", "this.categoryCode", "VehicleProcurementDetail.categoryCode",
        "notice.result.lotResults.vehicleProcurementDetails.categoryCode")) {
      var rule = entity.replace("FOR .categoryCode", "FOR " + subject);
      var expanded = rule.replace("IS NOT PRESENT", subject + " is not present");
      assertEquals(EfxTranslator.translateRules(deps, VERSION, expanded), EfxTranslator.translateRules(deps, VERSION, rule));
      if (!subject.startsWith("notice.")) {
        assertEquals(expected, EfxTranslator.translateRules(deps, VERSION, rule));
      }
      var graph = extractor.extractDependencyGraph(rule.replace("ASSERT IS NOT PRESENT", "ASSERT BT-137-Lot is present"));
      assertEquals(Set.of("BT-723-LotResult"), graph.getOrCreateFieldEntry("BT-137-Lot").getRequiredByAssertFields());
    }
  }

  @Test
  void anEntityAnchorReadsTheCurrentOccurrenceAndNoticeReadsAllOccurrences() throws Exception {
    var lots = xpath.evaluate(symbols.getAbsolutePathOfNode("ND-Lot").getScript(), notice);
    assertTrue(lots.size() > 1);
    var deps = new SdkCorpusDependencyFactory(symbols);
    var all = xpath.evaluate(symbols.getAbsolutePathOfField("BT-137-Lot").getScript(), notice).stream().toList();
    for (var member : List.of("Lot.identifier", "notice.lots.identifier")) {
      boolean absolute = member.startsWith("notice.");
      String source = "WITH Lot SELECT " + member;
      String ids = "WITH ND-Lot SELECT " + (absolute ? "/" : "") + "BT-137-Lot";
      assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.FIELD));
      String canonical = EfxTranslator.rewriteExpression(deps, VERSION, ids, Notation.ENTITY);
      assertEquals(absolute ? source : "WITH Lot SELECT .identifier", canonical);
      var script = deps.bodyAtOccurrence(VERSION, source);
      assertEquals(script, deps.bodyAtOccurrence(VERSION, ids));
      for (var lot : lots) {
        assertEquals(absolute ? all : xpath.evaluate("cbc:ID", lot).stream().toList(),
            xpath.evaluate(script, lot).stream().toList());
      }
    }
  }

  @Test
  void linkedPropertiesApplyToTheStoredIdentifierBeforeFollowingTheReference(@TempDir Path sdk) throws Exception {
    // The current SDK has no withholdable id-ref. Give the stored field a disclosure group in this copy.
    SdkCorpus.unpack(VERSION, sdk);
    var file = sdk.resolve("2.0/fields/fwd/fields.json");
    var mapper = new ObjectMapper();
    var metadata = mapper.readTree(file.toFile());
    for (var field : metadata.get("fields")) {
      if (LOT_REFERENCE.equals(field.get("id").asString())) {
        ((ObjectNode) field).putObject("disclosureControl").put("groupId", "test-group");
      }
    }
    mapper.writeValue(file.toFile(), metadata);
    var deps = new SdkCorpusDependencyFactory(new SdkSymbolResolver(VERSION, sdk));
    var fields = Map.of("publicationDate", "BT-198-notice", "justificationCode", "BT-197-notice",
        "justificationDescription", "BT-196-notice");
    for (var link : fields.entrySet()) {
      String entity = "WITH LotResult SELECT .lotReference:identifier : " + link.getKey();
      String ids = "WITH ND-LotResult SELECT " + LOT_REFERENCE + " : " + link.getKey();
      String direct = "WITH ND-LotResult SELECT " + link.getValue();
      assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
      assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, ids, Notation.ENTITY));
      assertEquals(EfxTranslator.translateExpression(deps, VERSION, direct),
          EfxTranslator.translateExpression(deps, VERSION, entity));
      assertEquals(Set.of("ND-LotResult", LOT_REFERENCE, link.getValue()),
          EfxTranslator.extractComputeDependencies(deps, VERSION, entity.replace("SELECT", "COMPUTE")));
    }
  }

  @Test
  void fieldOnlyUsesCheckWhatTheReferenceDenotes() {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String argument : List.of("Lot", "ND-Lot", "$lot", "$title")) {
      String header = switch (argument) {
        case "$lot" -> "WITH context:$lot = Lot ";
        case "$title" -> "WITH notice, text:$title = 'Title' ";
        default -> "WITH notice ";
      };
      for (String use : List.of("UNLESS MASKED % DISPLAY a: b;", "DISPLAY #{{%}};", "DISPLAY ${%:isMasked};",
          "DISPLAY ${%:publicationDate};", "DISPLAY ${%:rawValue};", "DISPLAY ${%:dateTime};",
          "DISPLAY ${%:preferredLanguage};", "DISPLAY ${%:preferredLanguageText};")) {
        String source = header + use.replace("%", argument);
        var error = assertThrows(TypeMismatchException.class,
            () -> EfxTranslator.translateTemplate(deps, VERSION, source), source);
        assertTrue(error.getMessage().contains("field reference"), error.getMessage());
      }
    }
    for (String argument : List.of("Lot", "ND-Lot", "$title")) {
      String source = "LET text:$title = 'Title';\nLET $entries INDEX " + argument + " BY 'key';\nWITH notice DISPLAY ok;";
      var error = assertThrows(TypeMismatchException.class, () -> EfxTranslator.translateTemplate(deps, VERSION, source));
      assertTrue(error.getMessage().contains("Clause 'INDEX'"), error.getMessage());
      assertTrue(error.getMessage().contains("field reference"), error.getMessage());
    }
  }

  @Test
  void aFieldContextVariableKeepsItsMetadataAndItsOwnOccurrence() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var root = xpath.evaluateSingle("/*", processor.newDocumentBuilder().build(new StreamSource(
        this.getClass().getResource("SdkBusinessEntityResolverTest/display.xml").toExternalForm())));
    var entity = "WITH notice COMPUTE for context:$amount in Tender.value return $amount";
    var ids = "WITH ND-Root COMPUTE for context:$amount in BT-720-Tender return $amount";
    checkRewrite(entity + ":rawValue", ids + ":rawValue", root, List.of("-1", "0042.50"));
    checkRewrite(entity + "@currencyID", ids + "@currencyID", root, List.of("EUR", "GBP"));
    checkRewrite(entity + ":publicationDate", ids + ":publicationDate", root, List.of("2099-12-01", "2099-12-01"));
    checkRewrite(entity + ":isMasked", ids + ":isMasked", root, List.of("true", "false"));
    for (var prefix : List.of(entity, ids)) {
      assertEquals(Set.of("ND-LotTender", "BT-720-Tender", "BT-720-Tender-Currency"),
          EfxTranslator.extractComputeDependencies(deps, VERSION, prefix + "@currencyID"));
      assertEquals(Set.of("ND-LotTender", "BT-720-Tender", "BT-198-notice"),
          EfxTranslator.extractComputeDependencies(deps, VERSION, prefix + ":publicationDate"));
    }
    for (String template : List.of(
        "WITH context:$amount = Tender.value UNLESS MASKED $amount DISPLAY amount: ${$amount:rawValue};",
        "WITH context:$code = notice.noticeType DISPLAY #{{$code}};")) {
      var fields = EfxTranslator.rewriteTemplate(deps, VERSION, template, Notation.FIELD);
      var rendered = EfxTranslator.translateTemplate(deps, VERSION, template);
      assertEquals(rendered, EfxTranslator.translateTemplate(deps, VERSION, fields));
      assertTrue(rendered.contains(template.contains("$amount") ? "$amount/text()" : "$code/normalize-space(text())"), rendered);
    }
  }

  @Test
  void aLinkHasToApplyToItsOwnOperand() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.translateExpression(deps, VERSION, "WITH Tender SELECT .value:identifier"));
    var error = assertThrows(TypeMismatchException.class,
        () -> EfxTranslator.translateExpression(deps, VERSION, "WITH LotResult SELECT .lotReference:publicationDate"));
    assertTrue(error.getMessage().contains("field reference"), error.getMessage());
    assertThrows(ParseCancellationException.class,
        () -> EfxTranslator.translateExpression(deps, VERSION, "WITH ND-LotResult SELECT " + LOT_REFERENCE + ":identifier"));
    assertThrows(ParseCancellationException.class,
        () -> EfxTranslator.translateExpression(deps, VERSION, "WITH Tender SELECT .value:publicationDate:identifier"));
  }

  @Test
  void ruleSubjectsCanNameTheStoredField() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String assertion = " ASSERT IS NOT EMPTY AS ERROR R-AAA-111 FOR ";
    String stage = "--- STAGE 1a ---\nWITH ";
    String entity = stage + "LotResult" + assertion + ".lotReference:identifier IN 1;";
    String ids = stage + "ND-LotResult" + assertion + LOT_REFERENCE + " IN 1;";
    assertEquals(ids, EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD));
    assertEquals(entity, EfxTranslator.rewriteRules(deps, VERSION, ids, Notation.ENTITY));
    assertEquals(EfxTranslator.translateRules(deps, VERSION, ids), EfxTranslator.translateRules(deps, VERSION, entity));
  }

  @ParameterizedTest
  @CsvSource({
      "BT-198-notice, :publicationDate",
      "BT-197-notice, :justificationCode",
      "BT-196-notice, :justificationDescription",
      "BT-720-Tender-Currency, @currencyID"
  })
  void aMentionOfALinkedFieldOrAttributeNamesTheSameFieldEverywhere(String fieldId, String suffix)
      throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var rule = "--- STAGE 1 ---\nWITH Tender ASSERT NOT REPEATED AS ERROR R-AAA-111 FOR %s IN 1;";
    var expected = EfxTranslator.translateRules(deps, VERSION, rule.formatted(fieldId));
    assertTrue(expected.values().stream().anyMatch(xml -> xml.contains("R-AAA-111") && xml.contains(fieldId)));
    for (var name : List.of("BT-720-Tender" + suffix, "Tender.value" + suffix, ".value" + suffix)) {
      assertEquals(expected, EfxTranslator.translateRules(deps, VERSION, rule.formatted(name)), name);
      for (var prefix : List.of("field|name|", "name|")) {
        String source = "WITH Tender DISPLAY #{" + prefix + name + "};";
        assertEquals(List.of("field|name|" + fieldId), readings(display(source).labelKey, notice), source);
        assertEquals("WITH ND-LotTender DISPLAY #{" + prefix + fieldId + "};",
            EfxTranslator.rewriteTemplate(deps, VERSION, source, Notation.FIELD));
      }
      var metadata = "WITH Tender COMPUTE %s:isWithholdable";
      assertEquals(EfxTranslator.translateExpression(deps, VERSION, metadata.formatted(fieldId)),
          EfxTranslator.translateExpression(deps, VERSION, metadata.formatted(name)), name);
    }
  }

  @Test
  void fieldMetadataIncludesTheNamedFieldAndItsRepeatableAncestors() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    for (var name : List.of("BT-720-Tender", "Tender.value", "notice.result.tenders.value")) {
      var read = "WITH notice COMPUTE " + name;
      assertEquals("(/*) ! (true())", EfxTranslator.translateExpression(deps, VERSION, read + ":isWithholdable"));
      assertEquals("(/*) ! ('ten-valu')", EfxTranslator.translateExpression(deps, VERSION, read + ":privacyCode"));
      assertEquals(Set.of("ND-LotTender", "BT-720-Tender"), extractor.extractDependencies(read + ":privacyCode"));
      assertEquals(Set.of("ND-LotTender", "BT-720-Tender"),
          extractor.extractDependencies(read + ":publicationDate:isWithholdable"));
    }
    assertEquals(Set.of("ND-LotTender", "BT-720-Tender-Currency"),
        extractor.extractDependencies("WITH notice COMPUTE Tender.value@currencyID:isWithholdable"));
    assertEquals(Set.of("ND-Organization", NAME),
        extractor.extractDependencies("WITH notice COMPUTE Buyer.name:privacyCode"));
    assertThrows(TypeMismatchException.class,
        () -> EfxTranslator.translateExpression(deps, VERSION, "WITH notice COMPUTE Tender:isWithholdable"));
  }

  @Test
  void aRuleSubjectCanNameANodeInEitherNotation() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var fieldNotation = "--- STAGE 1a ---\nWITH ND-Root ASSERT IS NOT PRESENT AS ERROR R-AAA-111 FOR ND-Lot IN 1;";
    var entityNotation = "--- STAGE 1a ---\nWITH notice ASSERT IS NOT PRESENT AS ERROR R-AAA-111 FOR notice.lots IN 1;";
    var outputs = EfxTranslator.translateRules(deps, VERSION, fieldNotation);
    assertEquals(outputs, EfxTranslator.translateRules(deps, VERSION, entityNotation.replace("notice.lots", "Lot")));
    var expanded = entityNotation.replace("IS NOT PRESENT", "notice.lots is not present");
    assertEquals(EfxTranslator.translateRules(deps, VERSION, expanded),
        EfxTranslator.translateRules(deps, VERSION, entityNotation));
    assertEquals(fieldNotation, EfxTranslator.rewriteRules(deps, VERSION, entityNotation, Notation.FIELD));
    assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateRules(deps, VERSION,
        fieldNotation.replace("FOR ND-Lot", "FOR ND-Lot@missing")));
    assertThrows(TypeMismatchException.class, () -> EfxTranslator.translateRules(deps, VERSION,
        fieldNotation.replace("FOR ND-Lot", "FOR ND-Lot:publicationDate")));
  }

  @Test
  void privacyCodeRejectsANodeIdAtTheMention() {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String source = "WITH notice COMPUTE ND-Lot:privacyCode";
    var error = assertThrows(TypeMismatchException.class,
        () -> EfxTranslator.translateExpression(deps, VERSION, source));
    assertEquals(TypeMismatchException.ErrorCode.CANNOT_CONVERT, error.getErrorCode());
    assertEquals("line 1:20 Type mismatch. Expected a field name instead of a node name.", error.getMessage());
  }

  @Test
  void staticFieldPropertiesRejectNodeMentionsInBothNotations() {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (var node : List.of("ND-Lot", "Lot", "notice.lots")) {
      for (var property : List.of(":isWithholdable", ":privacyCode", ":publicationDate:isWithholdable")) {
        var source = "WITH notice COMPUTE " + node + property;
        var error = assertThrows(TypeMismatchException.class,
            () -> EfxTranslator.translateExpression(deps, VERSION, source), source);
        assertTrue(error.getMessage().contains("field name"), error.getMessage());
      }
    }
  }

  @Test
  void aLiteralLabelIdIsNeverResolvedAsAMention() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (var id : List.of("auxiliary|name|ND-Lot:publicationDate", "code|name|ND-Lot@foo",
        "code|name|notice.lots@foo", "auxiliary|text|.value:publicationDate", "code|name|this:identifier")) {
      int separator = id.lastIndexOf('|') + 1;
      String key = id.substring(0, separator) + "${'" + id.substring(separator) + "'}";
      String template = "WITH notice DISPLAY #{" + key + "};";
      assertEquals(List.of(id), readings(display(template).labelKey, notice));
      assertEquals("WITH ND-Root DISPLAY #{" + key + "};",
          EfxTranslator.rewriteTemplate(deps, VERSION, template, Notation.FIELD));
    }
    assertThrows(TypeMismatchException.class,
        () -> display("WITH notice DISPLAY #{field|name|ND-Lot:publicationDate};"));
  }

  @Test
  void anInvalidDivisionInTheOldAttributeNotationSuggestsTheAttribute() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String old = "BT-710-LotResult/@currencyID";
    String attribute = "BT-710-LotResult@currencyID";
    String context = "WITH ND-LotResult COMPUTE ";
    String template = "WITH ND-LotResult DISPLAY ${" + old + "};";
    String rule = "---- STAGE 1a ----\nWITH ND-LotResult ASSERT " + old
        + " == 'EUR' AS ERROR R-AAA-AAA FOR BT-710-LotResult IN *;";
    for (var error : List.of(
        assertThrows(TypeMismatchException.class, () -> EfxTranslator.translateExpression(deps, VERSION, context + old)),
        assertThrows(TypeMismatchException.class, () -> EfxTranslator.translateTemplate(deps, VERSION, template)),
        assertThrows(TypeMismatchException.class, () -> EfxTranslator.translateRules(deps, VERSION, rule)))) {
      assertEquals(TypeMismatchException.ErrorCode.INCOMPATIBLE_OPERANDS, error.getErrorCode());
      assertTrue(error.getMessage().contains("Operator '/' cannot take 'number' and 'text'."), error.getMessage());
      assertTrue(error.getMessage().endsWith("To read the attribute, write 'BT-710-LotResult@currencyID'."),
          error.getMessage());
    }
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, context + "BT-710-LotResult-Currency"),
        EfxTranslator.translateExpression(deps, VERSION, context + attribute));
  }

  @Test
  void anAttributeFieldAndItsAttributeNotationHaveTheSameMeaning() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var id = "WITH notice COMPUTE BT-271-LotsGroup-Currency";
    var step = "WITH notice COMPUTE BT-271-LotsGroup@currencyID";
    var entity = "WITH notice COMPUTE LotsGroup.procurementScope.frameworkMaximumAmount@currencyID";
    for (String source : List.of(id, step, entity)) {
      assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.ENTITY));
      assertEquals(EfxTranslator.translateExpression(deps, VERSION, id),
          EfxTranslator.translateExpression(deps, VERSION, source));
    }
  }

  @Test
  void anAttributeFieldCannotSupplyAnotherAttribute() {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var field = "BT-271-LotsGroup-Currency";
    for (String source : List.of(
        "WITH notice COMPUTE " + field + "@currencyID",
        "WITH notice SELECT " + field + "[at 1]@currencyID",
        "WITH notice COMPUTE " + field + "@other",
        "WITH notice COMPUTE " + field + "@currencyID:publicationDate",
        "WITH notice COMPUTE " + field + "@currencyID:isWithholdable",
        "WITH " + field + " COMPUTE @currencyID",
        "WITH LotsGroup.procurementScope.frameworkMaximumAmount@currencyID COMPUTE this@currencyID",
        "WITH notice COMPUTE for context:$c in " + field + " return $c@currencyID")) {
      var error = assertThrows(InvalidUsageException.class,
          () -> EfxTranslator.translateExpression(deps, VERSION, source), source);
      var at = source.lastIndexOf('@');
      String name = source.substring(at).split(":")[0];
      assertEquals(InvalidUsageException.ErrorCode.ATTRIBUTE_ON_ATTRIBUTE, error.getErrorCode());
      assertEquals("line 1:" + at + " Cannot read '" + name + "' from field '" + field
          + "' because it already represents an attribute.", error.getMessage());
      for (var notation : Notation.values()) {
        var failure = assertThrows(InvalidUsageException.class,
            () -> EfxTranslator.rewriteExpression(deps, VERSION, source, notation), source);
        assertEquals(error.getMessage(), failure.getMessage());
      }
    }
  }

  @Test
  void rulesAndTemplatesRejectAnAttributeOfAnAttribute() {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var bad = "BT-271-LotsGroup-Currency@currencyID";
    String template = "WITH notice DISPLAY ${" + bad + "};";
    String rule = "---- STAGE 1a ----\nWITH notice ASSERT " + bad
        + " is present AS ERROR R-AAA-AAA FOR BT-271-LotsGroup IN *;";
    assertEquals(InvalidUsageException.ErrorCode.ATTRIBUTE_ON_ATTRIBUTE,
        assertThrows(InvalidUsageException.class, () -> EfxTranslator.translateTemplate(deps, VERSION, template)).getErrorCode());
    assertEquals(InvalidUsageException.ErrorCode.ATTRIBUTE_ON_ATTRIBUTE,
        assertThrows(InvalidUsageException.class, () -> EfxTranslator.translateRules(deps, VERSION, rule)).getErrorCode());
    for (var notation : Notation.values()) {
      assertThrows(InvalidUsageException.class, () -> EfxTranslator.rewriteTemplate(deps, VERSION, template, notation));
      assertThrows(InvalidUsageException.class, () -> EfxTranslator.rewriteRules(deps, VERSION, rule, notation));
    }
  }

  @Test
  void anAttributeWithoutAnSdkFieldCanBeReadButCannotBeMentioned() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String attribute = "BT-01-notice@listName";
    assertEquals("(/*) ! (cbc:RegulatoryDomain/@listName)",
        EfxTranslator.translateExpression(deps, VERSION, "WITH ND-Root COMPUTE " + attribute));
    assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(deps, VERSION,
        "WITH ND-Root COMPUTE " + attribute + ":isWithholdable"));
    assertThrows(SymbolResolutionException.class, () -> display("WITH notice DISPLAY #{name|" + attribute + "};"));
    assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateRules(deps, VERSION,
        "--- STAGE 1 ---\nWITH notice ASSERT TRUE AS ERROR R-AAA-111 FOR " + attribute + " IN 1;"));
  }

  @Test
  void directLabelsUseTheCurrentContextOnlyWhenTheAssetKindIsKnown() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (var pair : Map.of("field|name|.value", "field|name|BT-720-Tender",
        "name|.value", "field|name|BT-720-Tender",
        "indicator|when-true|this.isVariant", "indicator|when-true|BT-193-Tender",
        "node|name|this", "node|name|ND-LotTender",
        "code|name|this.value", "code|name|this.value",
        "code|name|this.123", "code|name|this.123",
        "${'field'}|name|this.value", "field|name|this.value").entrySet()) {
      var template = "WITH Tender DISPLAY #{" + pair.getKey() + "};";
      var rewritten = EfxTranslator.rewriteTemplate(deps, VERSION, template, Notation.FIELD);
      for (var view : List.of(template, rewritten)) {
        assertEquals(List.of(pair.getValue()), readings(display(view).labelKey, notice), view);
      }
    }
    assertEquals(List.of("node|name|ND-Lot"),
        readings(display("WITH notice DISPLAY #{node|name|.lots};").labelKey, notice));
    assertEquals(List.of("field|name|BT-720-Tender-Currency"),
        readings(display("WITH Tender.value DISPLAY #{name|@currencyID};").labelKey, notice));
  }

  @Test
  void aMentionCannotSelectOccurrences() {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String name : List.of("Tender[FALSE].value", "Tender[at 1].value", "Tender.value[at 1]",
        "BT-3202-Contract -> BT-720-Tender", "/BT-720-Tender", "$t::BT-720-Tender", "$t.value")) {
      for (String property : List.of("isWithholdable", "privacyCode")) {
        assertThrows(ParseCancellationException.class, () -> EfxTranslator.translateExpression(deps, VERSION,
            "WITH notice COMPUTE " + name + ":" + property), name);
      }
      assertThrows(ParseCancellationException.class, () -> EfxTranslator.translateRules(deps, VERSION,
          "--- STAGE 1 ---\nWITH notice ASSERT TRUE AS ERROR R-AAA-111 FOR " + name + " IN 1;"), name);
      assertThrows(ParseCancellationException.class, () -> display("WITH notice DISPLAY #{name|" + name + "};"), name);
    }
  }

  @Test
  void aPrivacyLinkCannotBeSkippedByLaterNavigation() {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (var path : List.of("Tender.value:publicationDate.identifier", "Tender.value:publicationDate[at 1].identifier")) {
      var expression = "WITH notice SELECT " + path;
      assertThrows(ParseCancellationException.class, () -> EfxTranslator.translateExpression(deps, VERSION, expression));
    }
  }

  @Test
  void dependenciesFollowTheReferencesAndReadTheLinkedPropertyOfTheTarget() {
    var compute = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    var expected = Set.of("OPT-315-LotResult", "ND-SettledContract", "OPT-316-Contract",
        "BT-3202-Contract", "ND-LotTender", "OPT-321-Tender", "BT-720-Tender", "BT-198-notice",
        "ND-LotResult", "ND-LotResultContractReference", "ND-SettledContractTenderReference");
    for (String selection : List.of("OPT-315-LotResult -> BT-3202-Contract -> BT-720-Tender",
        "/OPT-315-LotResult -> BT-3202-Contract[at 1] -> BT-720-Tender",
        "LotResult.contractReferences.tenderReferences.value")) {
      assertEquals(expected, compute.extractDependencies("WITH ND-Root COMPUTE " + selection + ":publicationDate"), selection);
    }
    assertEquals(Set.of("ND-SettledContract", "ND-SettledContractTenderReference", "BT-3202-Contract",
        "ND-LotTender", "OPT-321-Tender", "BT-720-Tender-Currency"),
        compute.extractDependencies("WITH ND-Root COMPUTE BT-3202-Contract -> BT-720-Tender@currencyID"));
  }

  @Test
  void aBareIdentifierReadsTheSameStoredReferenceAsThisIdentifier() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String explicit = "WITH Buyer COMPUTE this:identifier";
    String shorthand = "WITH Buyer COMPUTE :identifier";
    String field = "WITH ND-ContractingParty COMPUTE OPT-300-Procedure-Buyer";
    for (var expression : List.of(explicit, shorthand)) {
      assertEquals(EfxTranslator.translateExpression(deps, VERSION, field),
          EfxTranslator.translateExpression(deps, VERSION, expression));
      assertEquals(EfxTranslator.extractComputeDependencies(deps, VERSION, field),
          EfxTranslator.extractComputeDependencies(deps, VERSION, expression));
      assertEquals(field, EfxTranslator.rewriteExpression(deps, VERSION, expression, Notation.FIELD));
    }
  }

  @Test
  void aLinkedPropertyOnThisUsesTheCurrentField() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String entity = "WITH Tender.value COMPUTE this:publicationDate";
    String fields = "WITH BT-720-Tender COMPUTE BT-720-Tender:publicationDate";
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, fields),
        EfxTranslator.translateExpression(deps, VERSION, entity));
    assertEquals(EfxTranslator.extractComputeDependencies(deps, VERSION, fields),
        EfxTranslator.extractComputeDependencies(deps, VERSION, entity));
  }

  @Test
  void dependencyExtractionIncludesTheSelectedPrivacyCompanion() {
    var compute = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    var rules = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    var companions = Map.of("publicationDate", "BT-198-notice", "justificationCode", "BT-197-notice",
        "justificationDescription", "BT-196-notice");
    for (var entry : companions.entrySet()) {
      String property = ":" + entry.getKey();
      var fields = Set.of("BT-720-Tender", entry.getValue());
      assertEquals(Set.of("ND-LotTender", "BT-720-Tender", entry.getValue()),
          compute.extractDependencies("WITH ND-Root COMPUTE BT-720-Tender" + property));
      assertEquals(Set.of("ND-LotTender", "BT-720-Tender", entry.getValue()),
          compute.extractDependencies("WITH ND-Root COMPUTE for context:$t in ND-LotTender return $t::BT-720-Tender" + property));
      for (String selection : List.of("notice.result.tenders[at 1].value", "Tender[at 1].value")) {
        assertEquals(Set.of("ND-LotTender", "BT-720-Tender", entry.getValue()),
            compute.extractDependencies("WITH ND-Root COMPUTE " + selection + property));
        var graph = rules.extractDependencyGraph("--- STAGE 1a ---\nWITH ND-Root\n  ASSERT "
            + selection + property + " is present AS ERROR R-AAA-111 FOR BT-04-notice IN *;");
        assertEquals(fields, graph.getOrCreateFieldEntry("BT-04-notice").getAssertDependencies().getFirst().getFields());
        assertEquals(Set.of("BT-04-notice"), graph.getOrCreateFieldEntry(entry.getValue()).getRequiredByAssertFields());
      }
    }
  }

  @Test
  void anAbsoluteReferenceAddsNoDependencyOfItsOwn() {
    var compute = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    String local = "WITH ND-Lot COMPUTE count(";
    for (String selection : List.of("/BT-137-Lot", "notice.lots.identifier", "Notice.lots.identifier",
        "Lot[at 1].identifier", "Notice.lots[at 1].identifier")) {
      assertEquals(Set.of("ND-Lot", LOT_ID), compute.extractDependencies(local + selection + ")"), selection);
    }
    for (String root : List.of("notice", "Notice", "/ND-Root")) {
      assertEquals(Set.of("ND-Lot"), compute.extractDependencies(local + root + ")"), root);
      assertEquals(Set.of("ND-Lot", LOT_ID), compute.extractDependencies("WITH " + root + " COMPUTE Lot.identifier"), root);
    }
    for (String attribute : List.of("/BT-137-Lot@schemeName", "notice.lots.identifier@schemeName",
        "Notice.lots.identifier@schemeName")) {
      assertEquals(Set.of("ND-Lot", "BT-137-Lot-Scheme"), compute.extractDependencies(local + attribute + ")"), attribute);
    }
    assertEquals(Set.of("ND-Lot", ORGANISATION, "ND-ContractingParty", BUYER_REFERENCE, ORGANISATION_ID),
        compute.extractDependencies(local + "Organisation[is BuyerOrganisation])"));
  }

  @Test
  void validationRecordsTheSameDependenciesForBothNoticeSpellingsAndAbsoluteFields() {
    var rules = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    String source = """
        --- STAGE 1a ---
        WITH ND-Lot
          ASSERT count(/BT-137-Lot) == 2 AS ERROR R-K7P-M2Q FOR BT-21-Lot IN 1;
        """;
    var original = rules.extractDependencyGraph(source);
    var dependency = original.getOrCreateFieldEntry(TITLE).getAssertDependencies().getFirst();
    assertEquals(Set.of(LOT_ID), dependency.getFields());
    assertEquals(Set.of("ND-Lot"), dependency.getNodes());
    for (String expression : List.of("notice.lots.identifier", "Notice.lots.identifier")) {
      var entity = source.replace("ND-Lot", "Lot").replace("/BT-137-Lot", expression);
      assertEquals(original.toJson(), rules.extractDependencyGraph(entity).toJson(), expression);
    }
  }

  @Test
  void missingFieldsInArrowsAndUnknownParticipantsInRoleFiltersPreserveExplicitIds() {
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    assertEquals(Set.of("ND-LotResult", LOT_REFERENCE, "BT-99-Unknown"),
        extractor.extractDependencies("WITH ND-Root COMPUTE " + LOT_REFERENCE + " -> BT-99-Unknown:isWithheld"));
    assertEquals(Set.of("ND-Unknown"),
        extractor.extractDependencies("WITH ND-Root COMPUTE count(ND-Unknown[is BuyerOrganisation])"));
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "Lot.unknownMember is present | Lot.unknownMember",
      "notice.lots.unknownMember is present | unknownMember",
      "BT-99-Unknown is present | BT-99-Unknown",
      "Lot.identifier[this.NotAnOwner.identifier is present] is present | NotAnOwner",
      "Lot.unknownMember:isWithholdable | unknownMember",
      "BT-13713-LotResult -> BT-500-Organization-Company is present | BT-13713-LotResult",
      "Organisation[is Lot] is present | Lot"
  })
  void aValidationGraphRejectsUnresolvedReferences(String test, String symbol) {
    var extractor = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    String rules = "---- STAGE 1a ----\nWITH notice\n  ASSERT " + test
        + " AS ERROR R-X1Y-W2Z FOR BT-04-notice IN 1;";
    var failure = assertThrows(SymbolResolutionException.class, () -> extractor.extractDependencyGraph(rules));
    assertTrue(failure.getMessage().contains(symbol), failure.getMessage());
    assertTrue(failure.getMessage().startsWith("line 3:"), failure.getMessage());
  }

  @Test
  void aPartialExpressionCanKeepItsKnownDependenciesWhileARuleMustResolve() {
    var expression = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    var validation = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    String test = "Lot.identifier is present and Lot.unknownMember is present";
    assertEquals(Set.of(LOT_ID, "ND-Lot"), expression.extractDependencies("WITH notice COMPUTE " + test));
    String rule = "---- STAGE 1a ----\nWITH notice\n  ASSERT " + test
        + " AS ERROR R-X1Y-W2Z FOR BT-04-notice IN 1;";
    var failure = assertThrows(SymbolResolutionException.class, () -> validation.extractDependencyGraph(rule));
    assertEquals(SymbolResolutionException.ErrorCode.UNRESOLVED_BUSINESS_ENTITY_PATH, failure.getErrorCode());
    assertTrue(failure.getMessage().startsWith("line 3:39 "), failure.getMessage());
    var valid = validation.extractDependencyGraph(rule.replace(test, "TRUE"));
    assertTrue(valid.getFieldEntries().isEmpty());
    assertTrue(valid.getNodeEntries().isEmpty());
  }

  @Test
  void aRuleCannotReadAnOwnerThatDidNotSupplyTheCurrentOccurrence() {
    var validation = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    String start = "---- STAGE 1a ----\nWITH notice.buyers.name\n  ASSERT ";
    for (var test : List.of(
        "this.Buyer.buyerLegalType is present AS ERROR R-X1Y-W2Z FOR BT-04-notice IN 1;",
        "IS NOT EMPTY AS ERROR R-X1Y-W2Z FOR this.Buyer.buyerLegalType IN 1;")) {
      var failure = assertThrows(SymbolResolutionException.class, () -> validation.extractDependencyGraph(start + test));
      assertEquals(SymbolResolutionException.ErrorCode.INVALID_STRUCTURAL_PARENT, failure.getErrorCode());
      assertTrue(failure.getMessage().startsWith("line 3:"), failure.getMessage());
    }
    var rule = """
        ---- STAGE 1a ----
        WITH Buyer
          ASSERT %s[this.Buyer.buyerLegalType is present] is present AS ERROR R-X1Y-W2Z FOR BT-04-notice IN 1;
        """;
    var arrow = "OPT-300-Procedure-Buyer -> BT-500-Organization-Company";
    for (var member : List.of(".name", arrow)) {
      var graph = validation.extractDependencyGraph(rule.formatted(member));
      var reads = graph.getOrCreateFieldEntry("BT-04-notice").getAssertDependencies().getFirst();
      assertTrue(reads.getFields().contains("BT-11-Procedure-Buyer"), member);
    }
    var rooted = assertThrows(SymbolResolutionException.class,
        () -> validation.extractDependencyGraph(rule.formatted("/" + arrow)));
    assertEquals(SymbolResolutionException.ErrorCode.INVALID_STRUCTURAL_PARENT, rooted.getErrorCode());
  }

  @Test
  void aPostOnlyRuleStillNeedsAResolvableTarget() {
    var validation = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    for (var subject : List.of("Lot.unknownMember", "BT-99-Unknown")) {
      String rules = "---- STAGE 1a ----\nWITH notice\n  ASSERT TRUE AS ERROR R-X1Y-W2Z FOR "
          + subject + " IN 1 SCOPE @POST;";
      var failure = assertThrows(SymbolResolutionException.class, () -> validation.extractDependencyGraph(rules));
      assertTrue(failure.getMessage().startsWith("line 3:"), failure.getMessage());
      assertTrue(failure.getMessage().contains(subject), failure.getMessage());
    }
  }

  @Test
  void anUnresolvedRuleTargetKeepsItsSourcePosition() {
    var validation = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    for (var test : List.of("TRUE", "IS NOT EMPTY")) {
      String rules = "---- STAGE 1a ----\nWITH notice\n  ASSERT " + test
          + " AS ERROR R-X1Y-W2Z\n    FOR notice.lots.unknownMember IN 1;";
      var failure = assertThrows(SymbolResolutionException.class, () -> validation.extractDependencyGraph(rules));
      assertTrue(failure.getMessage().startsWith("line 4:8 "), failure.getMessage());
      assertTrue(failure.getMessage().contains("notice.lots.unknownMember"), failure.getMessage());
    }
  }

  @Test
  void aReferenceErrorPointsToTheConditionInTheIncludedFile(@TempDir Path directory) throws Exception {
    var extractor = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    Path file = directory.resolve("main.efx");
    Files.writeString(file, "---- STAGE 1a ----\nWITH notice\n#include \"conditions.efx\"\n");
    Files.writeString(directory.resolve("conditions.efx"), """
        WHEN Lot.unknownMember is present
          ASSERT TRUE AS ERROR R-X1Y-W2Z FOR BT-04-notice IN 1;
        OTHERWISE ASSERT FALSE AS ERROR R-X1Y-W2Y FOR BT-04-notice IN 1;
        """);
    var failure = assertThrows(SymbolResolutionException.class, () -> extractor.extractDependencyGraph(file));
    assertTrue(failure.getMessage().startsWith("line 1:5 in 'conditions.efx' "), failure.getMessage());
    assertTrue(failure.getMessage().contains("Lot.unknownMember"), failure.getMessage());
  }

  @Test
  void validationNeedsMetadataToIdentifySubjectsInEitherNotation() {
    assertThrows(NullPointerException.class,
        () -> new EfxValidationDependencyExtractor(null, ThrowingErrorListener.INSTANCE));
    var extractor = new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    String rule = "---- STAGE 1a ----\nWITH ND-Lot\n"
        + "  ASSERT BT-137-Lot is present AS ERROR R-AAA-AAA FOR %s IN *;";
    for (String subject : List.of("BT-137-Lot", ".identifier", "notice.lots.identifier", "Lot.identifier")) {
      assertEquals(Set.of("ND-Lot"), extractor.extractDependencyGraph(rule.formatted(subject))
          .getOrCreateFieldEntry(LOT_ID).getAssertDependencies().getFirst().getNodes(), subject);
    }
    for (String subject : List.of("Form-Unknown", "BT-137-Lot@unknown", "BT-999-Unknown:publicationDate")) {
      var failure = assertThrows(SymbolResolutionException.class,
          () -> extractor.extractDependencyGraph(rule.formatted(subject)), subject);
      assertEquals(SymbolResolutionException.ErrorCode.UNKNOWN_SYMBOL, failure.getErrorCode());
    }
  }

  @Test
  void anUnfinishedAnchorDoesNotMakeTheNoticeRootADependency() {
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    assertEquals(Set.of(), extractor.extractDependencies("WITH notice COMPUTE Buy"));
  }

  @Test
  void anUnfinishedParentKeepsTheDependenciesAlreadyWritten() {
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    assertEquals(Set.of("ND-Lot"), extractor.extractDependencies("WITH ND-Lot COMPUTE .Not"));
  }

  @Test
  void anUnfinishedEntityMemberKeepsTheDependenciesAlreadyWritten() {
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    assertEquals(Set.of("ND-Lot"), extractor.extractDependencies("WITH ND-Lot COMPUTE .proc"));
    assertEquals(Set.of("ND-Lot", LOT_ID), extractor.extractDependencies(
        "WITH ND-Lot COMPUTE .identifier is present and .proc is present"));
  }

  @Test
  void includesEveryPhysicalDependencyOfTheLookup() {
    var extractor = new EfxComputeDependencyExtractor(symbols, null);
    var expected = Set.of("ND-ContractingParty", BUYER_REFERENCE, ORGANISATION,
        ORGANISATION_ID, NAME);
    assertEquals(expected, extractor.extractDependencies("WITH notice COMPUTE notice.buyers.name"));
    assertEquals(expected, extractor.extractDependencies(
        "WITH ND-Root COMPUTE " + BUYER_REFERENCE + "->" + NAME));
    String local = "WITH ND-ContractingParty COMPUTE ";
    assertEquals(extractor.extractDependencies(local + "notice.buyers.name"),
        extractor.extractDependencies(local + "/" + BUYER_REFERENCE + "->" + NAME));
  }

  @Test
  void structuralNodesAndFields() throws Exception {
    var organisations = List.of("organisations");
    roundTrip(new EntityReference(organisations, List.of("address")),
        new FieldReference(node("ND-Organization"), node("ND-CompanyAddress")));
    var street = new EntityReference(organisations, List.of("address", "addressLine1"));
    roundTrip(street, new FieldReference(node("ND-Organization"), field(STREET)));
    var explicitAddress = List.of(node("ND-CompanyAddress"), field(STREET));
    assertEquals(street, resolver.toEntityReferences(
        new FieldReference(List.of(DataElement.node("ND-Organization")), explicitAddress)).getFirst());
    assertEquals(List.of("First", "Second"), evaluate(resolver.toFieldReference(street)));
    roundTrip(new EntityReference(List.of(), List.of()), new FieldReference(node("ND-Root"), node("ND-Root")));
  }

  @Test
  void attributesOfStoredKeysKeepTheirFieldIdentityInExpressionsAndLabels() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (var pair : Map.of("Buyer:identifier", "OPT-300-Procedure-Buyer",
        "LotResult.lotReference:identifier", "BT-13713-LotResult").entrySet()) {
      var field = pair.getValue();
      var member = pair.getKey() + "@schemeName";
      var original = "WITH ND-Root SELECT " + field + "@schemeName";
      var entity = "WITH notice SELECT " + member;
      var expected = EfxTranslator.translateExpression(deps, VERSION, original);
      assertEquals(expected, EfxTranslator.translateExpression(deps, VERSION, entity));
      var rewritten = EfxTranslator.rewriteExpression(deps, VERSION, original, Notation.ENTITY);
      assertTrue(rewritten.endsWith(":identifier@schemeName"), rewritten);
      assertEquals(expected, EfxTranslator.translateExpression(deps, VERSION, rewritten));
      var label = "WITH notice DISPLAY #{name|" + member + "};";
      var ids = EfxTranslator.rewriteTemplate(deps, VERSION, label, Notation.FIELD);
      assertTrue(ids.contains("#{name|" + field + "-Scheme}"), ids);
      assertEquals(EfxTranslator.translateTemplate(deps, VERSION, label),
          EfxTranslator.translateTemplate(deps, VERSION, ids));
    }
  }

  @Test
  void anIndexOnTheIdentifiersAttributeSelectsTheSameOccurrenceInBothNotations() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String ids = "WITH ND-Root SELECT " + LOT_REFERENCE + "@schemeName[at 1]";
    String entity = "WITH notice SELECT LotResult.lotReference:identifier@schemeName[at 1]";
    String attribute = "WITH ND-Root SELECT " + LOT_REFERENCE + "-Scheme[at 1]";
    String expected = EfxTranslator.translateExpression(deps, VERSION, attribute);
    assertEquals(expected, EfxTranslator.translateExpression(deps, VERSION, entity));
    assertEquals(expected, EfxTranslator.translateExpression(deps, VERSION, ids));
    assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, ids, Notation.ENTITY));
  }

  @ParameterizedTest
  @CsvSource({"lotReference:identifier, BT-13713-LotResult",
      "lotReference:identifier@schemeName, BT-13713-LotResult-Scheme"})
  void aQualifiedMemberResolvesTheSameWayFromTheEntityAndItsNode(String member, String expected) {
    var context = node("ND-LotResult");
    var property = List.of(member);
    var parts = expected.equals(LOT_REFERENCE) ? List.of("lotReference", ":identifier")
        : List.of("lotReference", ":identifier", "@schemeName");
    var path = List.of("result", "lotResults");
    var reference = new EntityReference(path, parts);
    assertEquals(new FieldReference(context, field(expected)), resolver.toFieldReference(reference));
    for (var names : List.of(property, parts)) {
      var anchored = resolver.resolveAnchor("LotResult", names);
      var relative = resolver.resolveMemberSelection(context, names);
      assertEquals(List.of(field(expected)), resolver.resolveMembers(context, names));
      assertEquals(anchored.fieldNotation(), relative.fieldNotation());
      assertEquals(EntityReference.concatenate(path, parts), relative.entityNotation());
      assertEquals(anchored.entityNotation(), relative.entityNotation());
    }
  }

  @Test
  void aStoredIdentifierKeepsItsOwnerWhenUsedAsTheContext() {
    var key = field(LOT_REFERENCE);
    var context = List.of("result", "lotResults", "lotReference:identifier");
    assertEquals(node("ND-LotResult"), resolver.resolveReceiver(key, context).element());
    assertEquals(LOT_REFERENCE, resolver.resolveKeyField(key));
    var owner = resolver.resolveOwners(key, context, List.of("LotResult"), List.of("lotReference:identifier"));
    assertEquals(key, owner.target().element());
    assertEquals(List.of("result", "lotResults", "lotReference", ":identifier"), owner.target().entityNotation());
  }

  @Test
  void readsTheLotKeyOrFollowsItForEachLotResult() throws Exception {
    var context = List.of("result", "lotResults");
    var key = new EntityReference(context, List.of("lotReference:identifier"));
    roundTrip(key, new FieldReference(node("ND-LotResult"), field(LOT_REFERENCE)));
    assertEquals(List.of("LOT-0002", "LOT-0001", "LOT-0002"),
        evaluate(resolver.toFieldReference(key)));
    var title = new EntityReference(context, List.of("lotReference", "procurementScope", "title"));
    roundTrip(title, relative("ND-LotResult", LOT_REFERENCE, TITLE));
    assertEquals(List.of("Supplies", "Works", "Supplies"), evaluate(resolver.toFieldReference(title)));
  }

  @ParameterizedTest
  @CsvSource({"signatories:identifier,OPT-300-Contract-Signatory",
      "signatories:identifier@schemeName,OPT-300-Contract-Signatory-Scheme"})
  void anInheritedRolesIdentifierStillRequiresTheEnclosingReference(String member, String fieldId) {
    var context = node("ND-ContractModification");
    var entity = new EntityReference(List.of("contractModifications"), List.of(member));
    var fields = new FieldReference(List.of(context), List.of(field("BT-1501(c)-Contract"), field(fieldId)));
    assertEquals(fields, resolver.toFieldReference(entity));
    assertTrue(resolver.toEntityReferences(fields).contains(entity));
    assertTrue(resolver.toEntityReferences(new FieldReference(context, field(fieldId))).isEmpty());
  }

  @Test
  void separatesTheBuyersLocalPropertiesFromItsInheritedIdentity() throws Exception {
    var buyers = List.of("buyers");
    var legalType = new EntityReference(buyers, List.of("buyerLegalType"));
    roundTrip(legalType, new FieldReference(node("ND-ContractingParty"), field("BT-11-Procedure-Buyer")));
    assertEquals(List.of("body-pl"), evaluate(resolver.toFieldReference(legalType)));
    var buyerName = new EntityReference(buyers, List.of("name"));
    roundTrip(buyerName, relative("ND-ContractingParty", BUYER_REFERENCE, NAME));
    assertEquals(List.of("Beta", "Alpha", "Beta"), evaluate(resolver.toFieldReference(buyerName)));
    var fromNotice = new EntityReference(List.of(), List.of("buyers", "name"));
    roundTrip(fromNotice, relative("ND-Root", BUYER_REFERENCE, NAME));
    assertEquals(List.of("Alpha", "Beta"), evaluate(resolver.toFieldReference(fromNotice)));
    assertTrue(resolver.toEntityReferences(new FieldReference(node("ND-ContractingParty"), field(NAME))).isEmpty());
    roundTrip(new EntityReference(List.of(), List.of("organisations", "name")),
        new FieldReference(node("ND-Root"), field(NAME)));
  }

  @Test
  void theProcedureIdentifierBelongsToTheNotice() throws Exception {
    var ids = new FieldReference(node("ND-Root"), field("BT-04-notice"));
    roundTrip(new EntityReference(List.of(), List.of("procedureIdentifier")), ids);
    assertEquals(List.of("Procurement-123"), evaluate(ids));
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String invalid : List.of("Procedure.identifier", "notice.procedure.identifier")) {
      var failure = assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(
          deps, VERSION, "WITH notice COMPUTE " + invalid));
      assertEquals(SymbolResolutionException.ErrorCode.UNRESOLVED_BUSINESS_ENTITY_PATH, failure.getErrorCode());
    }
  }

  @Test
  void retainsLookupsInTheContextAndCanStartAtAField() {
    var address = List.of(field(BUYER_REFERENCE), node("ND-CompanyAddress"));
    roundTrip(new EntityReference(List.of("buyers", "address"), List.of("addressLine1")),
        new FieldReference(address, List.of(DataElement.field(STREET))));
    roundTrip(new EntityReference(List.of("result", "lotResults", "lotReference"),
        List.of("procurementScope", "title")),
        new FieldReference(List.of(field(LOT_REFERENCE), node("ND-Lot")), List.of(DataElement.field(TITLE))));
  }

  @Test
  void preservesTheOrderOfAnInheritedReferenceAndItsLookup() {
    var ubo = field("OPT-302-Organization");
    var buyer = List.of(DataElement.node("ND-ContractingParty"));
    var target = "BT-500-UBO";
    roundTrip(new EntityReference(List.of("buyers"), List.of("ubos", "familyName")),
        new FieldReference(buyer, List.of(field(BUYER_REFERENCE), ubo, field(target))));
    assertTrue(resolver.toEntityReferences(
        new FieldReference(buyer, List.of(ubo, field(BUYER_REFERENCE), field(target)))).isEmpty());
  }

  @Test
  void followsTheLocalTendererBeforeItsOrganisation() {
    var contractor = List.of("result", "tenderingParties", "subContractors");
    var lookup = "OPT-301-Tenderer-MainCont";
    var property = resolver.referenceFrom(field(lookup), field("OPT-170-Tenderer"));
    assertEquals(node("ND-Tenderer"), property.node());
    assertEquals("OPT-300-Tenderer", property.identifierField());
    roundTrip(new EntityReference(contractor, List.of("mainContractors", "isLeader")),
        relative("ND-SubContractor", lookup, "OPT-170-Tenderer"));
    roundTrip(new EntityReference(contractor, List.of("mainContractors", "name")),
        new FieldReference(List.of(node("ND-SubContractor")),
            List.of(field(lookup), field("OPT-300-Tenderer"), field(NAME))));
    assertThrows(SymbolResolutionException.class, () -> resolver.resolveArrows(List.of(field(lookup), field(NAME))));
  }

  @ParameterizedTest
  @CsvSource({
      ".mainContractors.isLeader, OPT-301-Tenderer-MainCont -> OPT-170-Tenderer, true, , false",
      ".mainContractors.name, OPT-301-Tenderer-MainCont -> OPT-300-Tenderer -> BT-500-Organization-Company, Shared, , Shared",
      ".mainContractors:identifier, OPT-301-Tenderer-MainCont, ORG-0008, ORG-0009, ORG-0008"
  })
  void aSubcontractorCanOnlyReferToTenderersInItsOwnParty(String member, String arrows,
      String first, String missing, String second) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String entity = "WITH SubContractor SELECT " + member;
    String fields = "WITH ND-SubContractor SELECT " + arrows;
    String script = translateBothNotations(deps, entity, fields);
    var input = retainedFixture("repeated-references.xml");
    var subcontractors = xpath.evaluate("//efac:SubContractor", input);
    assertEquals(List.of(first), valuesAt(script, subcontractors.itemAt(0)));
    assertEquals(missing == null ? List.of() : List.of(missing), valuesAt(script, subcontractors.itemAt(1)));
    assertEquals(List.of(second), valuesAt(script, subcontractors.itemAt(2)));
  }

  @ParameterizedTest
  @CsvSource({
      ".mainContractors[at 1]:identifier, ORG-0008, ORG-0008",
      ".mainContractors[of 'ORG-0008']:identifier, ORG-0008, ORG-0008",
      "for context:$t in .mainContractors return $t:identifier, ORG-0008, ORG-0008",
      ".mainContractors[this:identifier == 'ORG-0008'].isLeader, true, false",
      "for context:$id in .mainContractors[at 1]:identifier return $id.Tenderer.isLeader, true, false"
  })
  void aReachedTendererKeepsItsOwnStoredIdentifier(String member, String first, String second) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var input = retainedFixture("repeated-references.xml");
    var subcontractors = xpath.evaluate("//efac:SubContractor", input);
    var source = "WITH SubContractor COMPUTE " + member;
    var fields = EfxTranslator.rewriteExpression(deps, VERSION, source, Notation.FIELD);
    var entity = EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY);
    for (var expr : List.of(source, fields, entity)) {
      var script = deps.bodyAtOccurrence(VERSION, expr);
      assertEquals(List.of(first), valuesAt(script, subcontractors.itemAt(0)), expr);
      // The second subcontractor refers to ORG-0009, a tenderer only in the other party.
      assertEquals(List.of(), valuesAt(script, subcontractors.itemAt(1)), expr);
      assertEquals(List.of(second), valuesAt(script, subcontractors.itemAt(2)), expr);
    }
  }

  @Test
  void aMainContractorContextReadsTheTendererReferenceWithoutFollowingIt() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String context = "WITH SubContractor.mainContractors";
    String source = context + " COMPUTE this:identifier";
    var expected = deps.bodyAtOccurrence(VERSION, "WITH Tenderer COMPUTE this:identifier");
    assertEquals(expected, deps.bodyAtOccurrence(VERSION, source));
    assertEquals(expected, deps.bodyAtOccurrence(VERSION, context + " COMPUTE :identifier"));
    assertEquals(Set.of("ND-TenderingParty", "ND-Tenderer", "ND-SubContractor", "ND-SubContractorTakerReference",
        "OPT-301-Tenderer-MainCont", "OPT-300-Tenderer"),
        EfxTranslator.extractComputeDependencies(deps, VERSION, source));
    var input = retainedFixture("repeated-references.xml");
    var rule = "---- STAGE 1m ----\n" + context
        + "\n  ASSERT this:identifier == 'ORG-0008' AS ERROR R-AR0-OPR FOR OPT-300-Tenderer IN *;";
    var files = EfxTranslator.translateRules(deps, VERSION, rule);
    var schema = processor.newDocumentBuilder().build(
        new StreamSource(new StringReader(files.get("static/validation-stage-1m.sch"))));
    assertEquals(List.of(true, true), assertionOutcomes(schema, "R-AR0-OPR", input));
    var template = context + " DISPLAY ${this:identifier};";
    assertEquals(EfxTranslator.translateTemplate(deps, VERSION, context + " DISPLAY ${OPT-300-Tenderer};"),
        EfxTranslator.translateTemplate(deps, VERSION, template));
  }

  @Test
  void aReferencedLotHasNoRoleIdentifierOfItsOwn() {
    var deps = new SdkCorpusDependencyFactory(symbols);
    assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(deps, VERSION,
        "WITH LotResult.lotReference COMPUTE this:identifier"));
  }

  @Test
  void aRootedSelectionKeepsTenderersWithTheSameIdInDifferentParties() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var input = retainedFixture("repeated-references.xml");
    String entity = "WITH notice SELECT notice.result.tenderingParties.subContractors.mainContractors.isLeader";
    String fields = "WITH ND-Root SELECT /OPT-301-Tenderer-MainCont -> OPT-170-Tenderer";
    for (var source : List.of(entity, fields)) {
      var script = EfxTranslator.translateExpression(deps, VERSION, source);
      assertEquals(List.of("true", "false"), valuesAt(script, input));
    }
  }

  @Test
  void aMainContractorRuleMatchesOnlyTheLocalTenderers() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var input = retainedFixture("repeated-references.xml");
    String rule = "---- STAGE 1m ----\nWITH SubContractor.mainContractors.isLeader\n"
        + "  ASSERT this AS ERROR R-AR0-OPR FOR OPT-170-Tenderer IN *;";
    var fields = EfxTranslator.rewriteRules(deps, VERSION, rule, Notation.FIELD);
    for (var source : List.of(rule, fields, EfxTranslator.rewriteRules(deps, VERSION, fields, Notation.ENTITY))) {
      String sch = EfxTranslator.translateRules(deps, VERSION, source).get("static/validation-stage-1m.sch");
      var schema = processor.newDocumentBuilder().build(new StreamSource(new StringReader(sch)));
      assertEquals(List.of(true, false), assertionOutcomes(schema, "R-AR0-OPR", input));
    }
  }

  private static String translateBothNotations(SdkCorpusDependencyFactory deps, String entity, String fields)
      throws Exception {
    assertEquals(fields, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY));
    String script = deps.bodyAtOccurrence(VERSION, entity);
    assertEquals(script, deps.bodyAtOccurrence(VERSION, fields));
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, entity),
        EfxTranslator.translateExpression(deps, VERSION, fields));
    var extractor = new EfxComputeDependencyExtractor(deps.createSymbolResolver(VERSION, ""), ThrowingErrorListener.INSTANCE);
    assertEquals(extractor.extractDependencies(fields), extractor.extractDependencies(entity));
    return script;
  }

  private static List<String> valuesAt(String script, XdmItem context) throws Exception {
    return xpath.evaluate(script, context).stream().map(XdmItem::getStringValue).toList();
  }

  // The SDK has no lot-to-lot reference. Use its nodes with two test fields,
  // one on the lot itself and one inside its tendering terms.
  private static SdkCorpusDependencyFactory relatedLots() throws Exception {
    var version = new SdkVersion(VERSION);
    var nodes = SdkRepositoryFactory.getSdkNodeRepository(version, corpus.getSdkRoot());
    var types = SdkRepositoryFactory.getSdkDataTypeRepository(version, corpus.getSdkRoot());
    String resource = "SdkBusinessEntityResolverTest/related-lots.json";
    try (var input = SdkBusinessEntityResolverTest.class.getResourceAsStream(resource)) {
      var metadata = new ObjectMapper().readTree(input);
      var fields = SdkRepositoryFactory.getSdkFieldRepositoryFromJson(version, metadata, nodes);
      var entities = SdkRepositoryFactory.getSdkBusinessEntityRepositoryFromJson(version, metadata, metadata,
          metadata.get("composition"), fields, nodes);
      return new SdkCorpusDependencyFactory(new SdkSymbolResolver(nodes, fields, Map.of(), null, types, entities));
    }
  }

  @ParameterizedTest
  @CsvSource({
      ".relatedLot.identifier, BT-999-Lot-Link -> BT-137-Lot, LOT-0002, LOT-0001",
      ".tenderingTerms.relatedLot.identifier, BT-999-Lot-Nested -> BT-137-Lot, LOT-0002, LOT-0001",
      ".relatedLot.relatedLot.identifier, BT-999-Lot-Link -> BT-999-Lot-Link -> BT-137-Lot, LOT-0001, LOT-0002"
  })
  void aLotCanReferToItsSiblings(String member, String arrows, String first, String second) throws Exception {
    var deps = relatedLots();
    String entity = "WITH Lot SELECT " + member;
    String fields = "WITH ND-Lot SELECT " + arrows;
    String script = translateBothNotations(deps, entity, fields);
    var lots = xpath.evaluate("//cac:ProcurementProjectLot", retainedFixture("repeated-references.xml"));
    assertEquals(List.of(first), valuesAt(script, lots.itemAt(0)));
    assertEquals(List.of(second), valuesAt(script, lots.itemAt(1)));
  }

  @Test
  void referencedLotsIncludeTheSourceItselfAndAppearOnceInDocumentOrder() throws Exception {
    var deps = relatedLots();
    var input = retainedFixture("repeated-references.xml");
    var source = "WITH notice SELECT notice.lots.relatedLot.identifier";
    assertEquals(List.of("LOT-0001", "LOT-0002", "LOT-0003"),
        valuesAt(EfxTranslator.translateExpression(deps, VERSION, source), input));
    assertEquals(List.of("LOT-0002"), valuesAt(EfxTranslator.translateExpression(deps, VERSION,
        "WITH ND-Root SELECT /BT-999-Lot-Link[at 1] -> BT-137-Lot"), input));
    assertEquals(List.of("LOT-0001"), valuesAt(EfxTranslator.translateExpression(deps, VERSION,
        "WITH ND-Root SELECT /BT-999-Lot-Link -> BT-137-Lot[at 1]"), input));
  }

  @Test
  void repeatedSectionReferencesSelectOneProcedureAndOneResult() throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    var input = retainedFixture("repeated-references.xml");
    String section = "notice.changes.changes.sections.internalReference";
    var expressions = Map.of("string-length(" + section + "[is Procedure].procedureType)", "4",
        section + "[is NoticeResult].totalValue > 0", "true");
    for (var item : expressions.entrySet()) {
      var entity = "WITH notice COMPUTE " + item.getKey();
      var ids = EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD);
      for (var source : List.of(entity, ids)) {
        assertEquals(List.of(item.getValue()), valuesAt(EfxTranslator.translateExpression(deps, VERSION, source), input));
      }
    }
  }

  @Test
  void rejectsUnboundOrUnknownPathsAndUnrelatedKeys() {
    assertThrows(SymbolResolutionException.class, () -> resolver.toFieldReference(
        new EntityReference(List.of("lots"), List.of("name"))));
    var unbound = new EntityReference(List.of("changes", "changes", "sections"),
        List.of("internalReference", "identifier"));
    assertThrows(SymbolResolutionException.class, () -> resolver.toFieldReference(unbound));
    assertThrows(SymbolResolutionException.class,
        () -> resolver.resolveArrows(List.of(field(LOT_REFERENCE), field(ORGANISATION_ID))));
    assertEquals(LOT_ID, resolver.referenceFrom(field(LOT_REFERENCE), field(TITLE)).identifierField());
  }

  @ParameterizedTest
  @CsvSource({
      "Lot,7,notice.lots.procurementScope,ND-LotAdditionalClassification,R-ZA1-JTF,R-G9R-HCI",
      "Part,4,notice.parts.procurementScope,ND-PartAdditionalClassification,R-8SD-END,R-ZFS-N7W",
      "Procedure,1,notice.procurementScope,ND-ProcedureAdditionalCommodityClassification,R-7VA-45V,R-DKC-DB2"
  })
  void aClassificationSchemeIsCheckedAgainstItsOwnCode(String branch, String subtype, String scope,
      String node, String requiredRule, String forbiddenRule) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String project = """
        <cac:ProcurementProject>
          <cac:AdditionalCommodityClassification>
            <cbc:ItemClassificationCode listName="cpv">45000000</cbc:ItemClassificationCode>
          </cac:AdditionalCommodityClassification>
          <cac:AdditionalCommodityClassification/>
          <cac:AdditionalCommodityClassification>
            <cbc:ItemClassificationCode>71000000</cbc:ItemClassificationCode>
          </cac:AdditionalCommodityClassification>
        </cac:ProcurementProject>
        """;
    if (!branch.equals("Procedure")) {
      project = "<cac:ProcurementProjectLot><cbc:ID schemeName=\"" + branch + "\">1</cbc:ID>"
          + project + "</cac:ProcurementProjectLot>";
    }
    var document = processor.newDocumentBuilder().build(new StreamSource(new StringReader("""
        <Notice xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
          %s
        </Notice>
        """.formatted(project))));
    String field = "BT-263-" + branch;
    for (String id : List.of(requiredRule, forbiddenRule)) {
      String original = this.sdkAssertion(id);
      String entity = EfxTranslator.rewriteRules(deps, VERSION, original, Notation.ENTITY);
      assertTrue(entity.contains("WITH " + node + "\n"), entity);
      assertTrue(entity.contains(field + " is not present"), entity);
      // The named parent would select the schemes of sibling classifications too.
      assertTrue(entity.contains("FOR BT-26(a)-" + branch), entity);
      String canonical = EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD);
      assertEquals(entity, EfxTranslator.rewriteRules(deps, VERSION, canonical, Notation.ENTITY));
      String broader = entity.replace(field + " is not present", scope + ".additionalClassifications is not present");
      for (String source : List.of(original, entity, canonical, broader)) {
        var schemas = EfxTranslator.translateRules(deps, VERSION, source);
        String generated = schemas.get("static/validation-stage-4-" + subtype + ".sch");
        var schema = processor.newDocumentBuilder().build(new StreamSource(new StringReader(generated)));
        assertEquals(node + "_BT-26_a_-" + branch,
            xpath.evaluateSingle("//*[@id='" + id + "']/@diagnostics", schema).getStringValue());
        // A scheme attribute can only occur on a code element. Only the required rule
        // changes its outcome when the empty classification borrows a sibling's code.
        var expected = id.equals(requiredRule) ? List.of(true, !source.equals(broader), false)
            : List.of(true, true, true);
        assertEquals(expected, assertionOutcomes(schema, id, document), source);
      }
    }
  }

  private static String sdkRuleBlock(String id) throws Exception {
    String rules = Files.readString(corpus.getRulesFile());
    int assertion = rules.indexOf("AS ERROR " + id);
    assertTrue(assertion >= 0, id);
    int stage = rules.lastIndexOf("--- STAGE ", assertion);
    int with = rules.lastIndexOf("\nWITH ", assertion);
    int end = rules.indexOf("\nWITH ", assertion);
    return rules.substring(stage, rules.indexOf('\n', stage)) + rules.substring(with, end >= 0 ? end : rules.length());
  }

  private static List<String> ruleNotations(String original) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    String entity = EfxTranslator.rewriteRules(deps, VERSION, original, Notation.ENTITY);
    String canonical = EfxTranslator.rewriteRules(deps, VERSION, entity, Notation.FIELD);
    assertEquals(entity, EfxTranslator.rewriteRules(deps, VERSION, canonical, Notation.ENTITY));
    return List.of(original, entity, canonical);
  }

  private static XdmNode retainedFixture(String file) throws Exception {
    return processor.newDocumentBuilder().build(new StreamSource(SdkBusinessEntityResolverTest.class
        .getResource("SdkBusinessEntityResolverTest/" + file).toExternalForm()));
  }

  // Check real SDK assertions against each selected occurrence in all three source forms.
  private static void checkSdkRuleBlock(String id, String schemaName, XdmNode input,
      Map<String, List<Boolean>> expected) throws Exception {
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String source : ruleNotations(sdkRuleBlock(id))) {
      String generated = EfxTranslator.translateRules(deps, VERSION, source).get("static/validation-stage-" + schemaName + ".sch");
      var schema = processor.newDocumentBuilder().build(new StreamSource(new StringReader(generated)));
      for (var entry : expected.entrySet()) {
        assertEquals(entry.getValue(), assertionOutcomes(schema, entry.getKey(), input), entry.getKey());
      }
    }
  }

  @Test
  void vehicleDetailsRequireAContractTypeInTheirOwnGroup() throws Exception {
    checkSdkRuleBlock("R-H9C-BWR", "4-29", retainedFixture("retained-contexts.xml"),
        Map.of("R-H9C-BWR", List.of(true, false, true)));
  }

  @Test
  void eachLotSuppliesItsOwnAppealDeadlineAndInformationParty() throws Exception {
    var input = retainedFixture("retained-contexts.xml");
    checkSdkRuleBlock("R-O63-1A8", "2b", input, Map.of(
        "R-DCS-FM2", List.of(true, false, true, true),
        "R-O63-1A8", List.of(false, true, true, true),
        "R-U9P-29G", List.of(true, false, true, true)));
    checkSdkRuleBlock("R-THN-2EH", "4-7", input, Map.of("R-THN-2EH", List.of(true, true, false, true)));
    checkSdkRuleBlock("R-YRZ-L7P", "4-CEI", input, Map.of("R-YRZ-L7P", List.of(true, true, true, false)));
  }

  @Test
  void accelerationAndRelaunchUseTheSelectedTenderingProcess() throws Exception {
    var input = retainedFixture("retained-contexts.xml");
    checkSdkRuleBlock("R-4VG-TC6", "4-16", input, Map.of("R-4VG-TC6", List.of(true, false)));
    checkSdkRuleBlock("R-FIG-XB6", "5-17", input, Map.of("R-FIG-XB6", List.of(true, false)));
    checkSdkRuleBlock("R-XYC-UY0", "5", input, Map.of("R-XYC-UY0", List.of(false, true)));
  }

  @Test
  void theProcedureIdentifierIsValidatedWithoutATenderingProcess() throws Exception {
    var input = retainedFixture("procedure-id-without-process.xml");
    checkSdkRuleBlock("R-NQR-1YP", "2a-10", input, Map.of("R-NQR-1YP", List.of(true)));
    checkSdkRuleBlock("R-A8Q-VDB", "3b", input, Map.of(
        "R-3U8-D7E", List.of(true), "R-A8Q-VDB", List.of(false)));

    var folder = corpus.getRulesFile().getParent();
    String dynamic = Files.readString(folder.resolve("dynamic-functions.efx")) + "\n"
        + Files.readString(folder.resolve("stage-6m.efx"));
    var deps = new SdkCorpusDependencyFactory(symbols);
    for (String source : ruleNotations(dynamic)) {
      var generated = EfxTranslator.translateRules(deps, VERSION, source).get("dynamic/validation-stage-6m.sch");
      var schema = processor.newDocumentBuilder().build(new StreamSource(new StringReader(generated)));
      for (String id : List.of("R-9KT-CGL", "R-BXJ-MMD")) {
        var assertion = xpath.evaluateSingle("//*[@id='" + id + "']", schema);
        // Supply a local dynamic API with one published notice matching this procedure ID.
        StringBuilder query = new StringBuilder("""
            declare function efx:call-api($endpoint, $function, $arguments) {
              if ($function = 'notice-procedure-identifier-is')
              then xs:integer($arguments = 'arg1=matching&amp;arg2=Procurement-123')
              else 1
            };
            """);
        query.append(xpath.evaluateSingle("../@context", assertion).getStringValue()).append(" ! (");
        for (var binding : xpath.evaluate("../*:let", assertion)) {
          // XQuery string literals require entity references for literal ampersands in XPath.
          String value = xpath.evaluateSingle("@value", binding).getStringValue().replace("&", "&amp;");
          query.append("let $").append(xpath.evaluateSingle("@name", binding).getStringValue())
              .append(" := ").append(value).append('\n');
        }
        query.append("return ").append(xpath.evaluateSingle("@test", assertion).getStringValue()).append(')');
        var check = noticeQueryCompiler().compile(query.toString()).load();
        check.setContextItem(input);
        assertEquals(List.of("true", "false"), check.evaluate().stream().map(XdmItem::getStringValue).toList(), id);
      }
    }
  }

  @ParameterizedTest
  @CsvSource({
      "17, ND-ProcedureProcurementScope, BT-04-notice, procedure-id-without-process.xml, ../cbc:ContractFolderID",
      "17, ND-ProcedureProcurementScope, ND-ProcedureTenderingProcess[BT-1351-Procedure, retained-contexts.xml, ../cac:TenderingProcess[1]",
      "29, ND-Organization, BT-165-Organization-Company, company-context.xml, efac:Company/efbc:CompanySizeCode"
  })
  void nestedSdkViewLinesKeepTheirLocalSelection(String subtype, String parent, String operand,
      String fixture, String expectedPath) throws Exception {
    var file = corpus.getViewTemplates().stream().filter(p -> p.getFileName().toString().equals(subtype + ".efx"))
        .findFirst().orElseThrow();
    String line = Files.readAllLines(file).stream().map(String::strip)
        .filter(l -> l.startsWith("WITH " + operand)).findFirst().orElseThrow();
    String original = "WITH /" + parent + " DISPLAY Parent;\n  " + line + "\n";
    var deps = new SdkCorpusDependencyFactory(symbols);
    String entity = EfxTranslator.rewriteTemplate(deps, VERSION, original, Notation.ENTITY);
    String canonical = EfxTranslator.rewriteTemplate(deps, VERSION, entity, Notation.FIELD);
    assertEquals(entity, EfxTranslator.rewriteTemplate(deps, VERSION, canonical, Notation.ENTITY));
    var input = retainedFixture(fixture);
    var parents = xpath.evaluate(symbols.getAbsolutePathOfNode(parent).getScript(), input).stream().toList();
    assertEquals(1, xpath.evaluate("(" + symbols.getAbsolutePathOfNode(parent).getScript() + ") ! ("
        + expectedPath + ")", input).size());
    for (String view : List.of(original, entity, canonical)) {
      var loops = display(view).loops;
      assertEquals(2, loops.size());
      var paths = loops.stream().map(loop -> loop.path().getScript()).toList();
      // An inner line may select a notice-wide field. Identify the outer loop by its node.
      String outer = symbols.getAbsolutePathOfNode(parent).getScript();
      assertTrue(paths.contains(outer), view);
      String inner = paths.stream().filter(p -> !p.equals(outer)).findFirst().orElseThrow();
      assertEquals(parents, xpath.evaluate(outer, input).stream().toList(), view);
      for (var occurrence : parents) {
        assertEquals(xpath.evaluate(expectedPath, occurrence).stream().toList(),
            xpath.evaluate(inner, occurrence).stream().toList(), view);
      }
    }
  }
}
