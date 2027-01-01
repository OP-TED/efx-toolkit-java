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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.StringReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.xml.transform.stream.StreamSource;

import org.apache.commons.io.FileUtils;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.atn.PredictionMode;
import org.antlr.v4.runtime.misc.ParseCancellationException;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.Trees;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import eu.europa.ted.eforms.sdk.SdkSymbolResolver;
import tools.jackson.databind.ObjectMapper;
import eu.europa.ted.efx.EfxTranslator;
import eu.europa.ted.efx.exceptions.InvalidIdentifierException;
import eu.europa.ted.efx.exceptions.SdkInconsistencyException;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.exceptions.ThrowingErrorListener;
import eu.europa.ted.efx.exceptions.TypeMismatchException;
import eu.europa.ted.efx.interfaces.Argument;
import eu.europa.ted.efx.interfaces.MarkupGenerator;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.TranslatorContext;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.mock.MarkupGeneratorMock;
import eu.europa.ted.efx.references.BusinessEntityResolver;
import eu.europa.ted.efx.model.expressions.Expression;
import eu.europa.ted.efx.model.expressions.PathExpression;
import eu.europa.ted.efx.model.references.Notation;
import eu.europa.ted.efx.model.templates.Markup;
import eu.europa.ted.efx.model.types.FieldTypes;
import net.sf.saxon.s9api.Processor;
import net.sf.saxon.s9api.QName;
import net.sf.saxon.s9api.XPathCompiler;
import net.sf.saxon.s9api.XdmItem;
import net.sf.saxon.s9api.XdmNode;
import eu.europa.ted.efx.parser.EfxErrorReportingLexer;
import eu.europa.ted.efx.translation.TranslatorListener;

/** Checks both canonical spellings and the ordered result on a notice with repeated values and references. */
class ReferenceRewriteGrammarTest {
  private static final String VERSION = "eforms-sdk-2.0";
  private static SdkSymbolResolver symbols;
  private static SdkCorpusDependencyFactory dependencies;
  private static final Processor processor = new Processor(false);
  private static XPathCompiler xpath;
  private static XdmNode notice;

  @BeforeAll
  static void loadMiniSdk() throws Exception {
    var resources = Path.of(ReferenceRewriteGrammarTest.class.getResource("ReferenceRewriteGrammarTest").toURI());
    symbols = new SdkSymbolResolver(VERSION, resources.resolve("sdk"));
    dependencies = new SdkCorpusDependencyFactory(symbols);
    xpath = processor.newXPathCompiler();
    xpath.declareNamespace("fn", "http://www.w3.org/2005/xpath-functions");
    xpath.declareNamespace("sch", "http://purl.oclc.org/dsdl/schematron");
    var document = processor.newDocumentBuilder().build(new StreamSource(resources.resolve("notice.xml").toFile()));
    notice = (XdmNode) xpath.evaluateSingle("/*", document);
  }

  @Test
  void aNoticeWideReadRequiresIndependentBranches(@TempDir Path sdk) throws Exception {
    String book = "BT-1-Book";
    String author = "BT-6-Author";
    var resolver = new BusinessEntityResolver(symbols);
    assertTrue(resolver.canReadFromNotice(field(book), field(author)));
    assertFalse(resolver.canReadFromNotice(field(book), field(book)));

    var resources = Path.of(this.getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    FileUtils.copyDirectory(resources.toFile(), sdk.toFile());
    var fields = sdk.resolve("2.0/fields/fwd/fields.json").toFile();
    var mapper = new ObjectMapper();
    var metadata = mapper.readTree(fields);
    var authorId = metadata.get("fields").asArray().valueStream()
        .filter(item -> author.equals(item.get("id").asString())).findFirst().orElseThrow().asObject();

    // If the author identifier is stored on the current book, a read from
    // the notice root could also select the identifiers on other books.
    authorId.put("parentNodeId", "ND-Book");
    authorId.put("xpathAbsolute", "/*/Book[HasAuthor]/AuthorID");
    authorId.put("xpathRelative", "AuthorID");
    authorId.putArray("xsdSequenceOrder").addObject().put("AuthorID", 10);
    mapper.writeValue(fields, metadata);
    var restricted = new SdkSymbolResolver(VERSION, sdk);
    assertFalse(new BusinessEntityResolver(restricted).canReadFromNotice(field(book), field(author)));
  }

  @Test
  void anIntermediateSubtypeAlsoUsesTheReferencesToItsDescendants(@TempDir Path sdk) throws Exception {
    var resources = Path.of(this.getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    FileUtils.copyDirectory(resources.toFile(), sdk.toFile());
    var folder = sdk.resolve("2.0/fields/fwd");
    var mapper = new ObjectMapper();
    // Author <- Contributor <- ListedAuthor <- FeaturedAuthor. Only ListedAuthor has a lookup.
    var hierarchyFile = folder.resolve("business-entity-hierarchy.json").toFile();
    var hierarchy = mapper.readTree(hierarchyFile);
    var types = hierarchy.get("hierarchy").asArray();
    types.valueStream().filter(item -> item.get("id").asString().equals("ListedAuthor")).findFirst()
        .orElseThrow().asObject().put("parentId", "Contributor");
    types.addObject().put("id", "Contributor").put("nodeId", "ND-Author").put("parentId", "Author");
    mapper.writeValue(hierarchyFile, hierarchy);
    var membersFile = folder.resolve("business-entity-properties.json").toFile();
    var members = mapper.readTree(membersFile);
    var properties = members.get("properties").asArray();
    properties.addObject().put("entityId", "Notice").put("name", "contributors").put("entityType", "Contributor");
    properties.addObject().put("entityId", "Contributor").put("name", "name").put("dataType", "text")
        .put("inherits", "Author");
    mapper.writeValue(membersFile, members);
    var compositionFile = folder.resolve("business-entity-composition.json").toFile();
    var composition = mapper.readTree(compositionFile);
    composition.get("properties").asArray().addObject().put("name", "contributors").put("type", "entity")
        .put("entityType", "Contributor").put("nodeId", "ND-Author").putArray("properties")
        .addObject().put("name", "name").put("type", "primitive").put("primitiveType", "text").put("fieldId", "BT-7-Author");
    mapper.writeValue(compositionFile, composition);
    var deps = new SdkCorpusDependencyFactory(new SdkSymbolResolver(VERSION, sdk));
    String implicit = "WITH notice SELECT Contributor.name";
    String explicit = "WITH notice SELECT Author[is Contributor].name";
    String otherContext = "WITH ND-Root SELECT Author[is Contributor].name";
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, explicit),
        EfxTranslator.translateExpression(deps, VERSION, implicit));
    assertEquals(implicit, EfxTranslator.rewriteExpression(deps, VERSION, implicit, Notation.FIELD));
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, implicit),
        EfxTranslator.translateExpression(deps, VERSION, otherContext));
  }

  @Test
  void anUnboundRoleDoesNotPreventReadingTheBaseEntity(@TempDir Path sdk) throws Exception {
    var resources = Path.of(this.getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    FileUtils.copyDirectory(resources.toFile(), sdk.toFile());
    var composition = sdk.resolve("2.0/fields/fwd/business-entity-composition.json");
    String published = Files.readString(composition);
    String partial = published.replace("\"fieldId\": \"BT-8-Featured\"", "\"fieldId\": null");
    assertFalse(published.equals(partial));
    Files.writeString(composition, partial);
    var deps = new SdkCorpusDependencyFactory(new SdkSymbolResolver(VERSION, sdk));
    String fields = "WITH ND-Root SELECT BT-6-Author";
    String entity = EfxTranslator.rewriteExpression(deps, VERSION, fields, Notation.ENTITY);
    assertEquals("WITH notice SELECT Author.identifier", entity);
    assertEquals(fields, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    assertEquals(SymbolResolutionException.ErrorCode.INVALID_ROLE_FILTER,
        assertThrows(SymbolResolutionException.class,
            () -> EfxTranslator.translateExpression(deps, VERSION, "WITH notice SELECT ListedAuthor")).getErrorCode());
  }

  @Test
  void fullAndShortLabelsShareTheLiteralLabelType() {
    var tree = parser("WITH notice DISPLAY #{name} #{description|BT-541} "
        + "#{field|hint|Book.title} #{field|${'text'}|Book.title};").templateFile();
    assertEquals(List.of("name", "description", "hint"),
        Trees.findAllRuleNodes(tree, EfxParser.RULE_literalLabelType).stream().map(ParseTree::getText).toList());
  }

  @Test
  void fullAndShortLabelsShareTheLiteralAssetId() {
    var tree = parser("WITH notice DISPLAY #{name} #{description|BT-541} #{name|Book.title} "
        + "#{field|hint|Book.title} #{code|name|currency.EUR} #{code|name|${'currency.EUR'}};").templateFile();
    assertEquals(List.of("BT-541", "Book.title", "Book.title", "currency.EUR"),
        Trees.findAllRuleNodes(tree, EfxParser.RULE_literalAssetId).stream().map(ParseTree::getText).toList());
  }

  @Test
  void directLabelsHaveThreeNamedPartsEvenWhenAnIdLooksLikeAReference() {
    var tree = parser("WITH notice DISPLAY #{node|name|notice.books} #{code|name|notice.books} "
        + "#{field|name|Book.title} #{indicator|when-true|this.available} "
        + "#{auxiliary|name|Book.title} #{${'field'}|name|Book.title} #{code|name|this.123};")
        .templateFile();
    assertEquals(List.of("node", "code", "field", "indicator", "auxiliary", "code"),
        Trees.findAllRuleNodes(tree, EfxParser.RULE_literalAssetType).stream().map(ParseTree::getText).toList());
    assertEquals(List.of("notice.books", "notice.books", "Book.title", "this.available",
        "Book.title", "Book.title", "this.123"),
        Trees.findAllRuleNodes(tree, EfxParser.RULE_assetId).stream().map(ParseTree::getText).toList());
  }

  @ParameterizedTest
  @ValueSource(strings = {"field|name|notice.123", "node|name|this.123", "indicator|when-true|currency.EUR"})
  void aLiteralCodeCannotStandInForAMention(String label) {
    var template = "WITH notice DISPLAY #{" + label + "};";
    parser(template).templateFile(); // The compiler checks the reference after reading the asset type.
    assertThrows(ParseCancellationException.class, () -> EfxTranslator.translateTemplate(dependencies, VERSION, template));
    for (var notation : Notation.values()) {
      assertThrows(ParseCancellationException.class,
          () -> EfxTranslator.rewriteTemplate(dependencies, VERSION, template, notation));
    }
  }

  @Test
  void aFieldOutsideTheSdkCanBeSuppliedAsTextButCannotBeMentioned() throws Exception {
    String unknown = "WITH ND-Root DISPLAY #{field|name|BT-999-Unknown};";
    assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.translateTemplate(dependencies, VERSION, unknown));
    assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.rewriteTemplate(dependencies, VERSION, unknown, Notation.ENTITY));

    String label = "#{field|name|${'BT-999-Unknown'}}";
    String ids = "WITH ND-Root DISPLAY " + label + ";";
    String entity = EfxTranslator.rewriteTemplate(dependencies, VERSION, ids, Notation.ENTITY);
    assertEquals("WITH notice DISPLAY " + label + ";", entity);
    assertEquals(EfxTranslator.translateTemplate(dependencies, VERSION, ids),
        EfxTranslator.translateTemplate(dependencies, VERSION, entity));
  }

  @Test
  void fieldMetadataNeedsNoPathToAFieldOccurrence() throws Exception {
    var metadata = (SymbolResolver) Proxy.newProxyInstance(SymbolResolver.class.getClassLoader(),
        new Class<?>[] {SymbolResolver.class}, (proxy, method, args) -> {
          if (method.getName().equals("getRelativePathOfField") || method.getName().equals("getAbsolutePathOfField")) {
            throw new AssertionError(method.getName());
          }
          try {
            return method.invoke(symbols, args);
          } catch (InvocationTargetException ex) {
            throw ex.getCause();
          }
        });
    var deps = new SdkCorpusDependencyFactory(metadata);
    for (var name : List.of("BT-3-Book", "Book.price", "notice.books.price")) {
      assertEquals("(/*) ! (false())", EfxTranslator.translateExpression(deps, VERSION,
          "WITH notice COMPUTE " + name + ":isWithholdable"));
    }
  }

  @Test
  void roleKeyAndNamedOwnerResolutionUseOnlyDeclaredSymbols() throws Exception {
    // Exercise an implementation that supplies symbols but omits the optional sequence positions.
    var plain = (SymbolResolver) Proxy.newProxyInstance(SymbolResolver.class.getClassLoader(),
        new Class<?>[] {SymbolResolver.class}, (proxy, method, args) -> {
          if (method.getName().equals("getSequenceOrder")) {
            return Optional.empty();
          }
          try {
            return method.invoke(symbols, args);
          } catch (InvocationTargetException ex) {
            throw ex.getCause();
          }
        });
    var generic = new SdkCorpusDependencyFactory(plain);
    for (var source : List.of("WITH notice SELECT notice.authors[is ListedAuthor].name",
        "WITH notice SELECT notice.books[of 'B2'].authorReference.name",
        "WITH ND-Printing SELECT this.Book", "WITH ND-Printing SELECT Book.printingName",
        "WITH ND-Edition SELECT Book.editions.caption", "WITH ND-Book SELECT Notice.books.identifier")) {
      assertEquals(EfxTranslator.translateExpression(dependencies, VERSION, source),
          EfxTranslator.translateExpression(generic, VERSION, source), source);
      assertEquals(rewrite(source, Notation.FIELD),
          EfxTranslator.rewriteExpression(generic, VERSION, source, Notation.FIELD), source);
    }
  }

  private record Example(String ids, String entities, String expectedXPath) {
    @Override
    public String toString() {
      return this.ids;
    }
  }

  private static Example compute(String ids, String entities, String result) {
    return new Example("WITH ND-Root COMPUTE " + ids, "WITH notice COMPUTE " + entities, result);
  }

  private static Example select(String ids, String entities, String result) {
    return new Example("WITH ND-Root SELECT " + ids, "WITH notice SELECT " + entities, result);
  }

  static List<Example> examples() {
    return List.of(
        compute("BT-24-Book:dateTime", "Book.publicationDate:dateTime", "xs:dateTime('2024-05-03T17:25:30')"),
        compute("(BT-3-Book[at 1] + 2) * 3", "(Book.price[at 1] + 2) * 3", "15"),
        compute("BT-2-Book[BT-2-Book == 'red']", "Book.tags[this == 'red']", "('red','red')"),
        compute("count(ND-Book[is Book])", "count(Book[is Book])", "3"),
        compute("count(ND-Book[of 'B2'])", "count(Book[of 'B2'])", "1"),
        compute("BT-2-Book@languageID", "Book.tags@languageID", "('ENG','FRA','ENG')"),
        compute("BT-3-Book:rawValue", "Book.price:rawValue", "('3','5','7')"),
        compute("BT-2-Book[at 1] in [...tags]", "Book.tags[at 1] in [...tags]", "true()"),
        compute("'blue' is unique in BT-2-Book", "'blue' is unique in Book.tags", "true()"),
        compute("BT-2-Book is empty", "Book.tags is empty", "false()"),
        compute("BT-2-Book has duplicates", "Book.tags has duplicates", "true()"),
        compute("BT-2-Book[at 1] like '^r'", "Book.tags[at 1] like '^r'", "true()"),
        compute("if BT-3-Book is present and (count(ND-Book) == 3 or FALSE) then BT-3-Book[at 2] else 0",
            "if Book.price is present and (count(Book) == 3 or FALSE) then Book.price[at 2] else 0", "5"),
        compute("some number:$p in BT-3-Book satisfies $p > 4",
            "some number:$p in Book.price satisfies $p > 4", "true()"),
        compute("[BT-3-Book[at 1], BT-3-Book[at 2]]", "[Book.price[at 1], Book.price[at 2]]", "(3,5)"),
        compute("for context:$b in ND-Book return $b::BT-1-Book",
            "for context:$b in Book return $b.identifier", "('B1','B2','B3')"),
        compute("for context:$n in ND-Root return count($n::ND-Book)",
            "for context:$n in this return count($n.books)", "3"),
        compute("BT-3-Book:isWithholdable", "Book.price:isWithholdable", "false()"),
        compute("for context:$f in ND-Featured return $f::BT-8-Featured",
            "for context:$f in FeaturedAuthor return $f:identifier", "('A2','A1')"),
        compute("for context:$b in ND-Book return $b::BT-4-Book",
            "for context:$b in Book return $b.authorReference:identifier", "('A2','A2','absent')"),
        select("BT-4-Book", "Book.authorReference:identifier", "Book/AuthorID"),
        select("BT-4-Book -> BT-6-Author", "Book.authorReference.identifier", "Author[ID='A2']/ID"),
        select("BT-8-Featured", "FeaturedAuthor:identifier", "Featured/AuthorID"),
        compute("BT-4-Book -> BT-7-Author", "Book.authorReference.name", "'Bo'"),
        compute("BT-8-Featured -> BT-7-Author", "FeaturedAuthor.name", "('Ada','Bo')"),
        select("BT-2-Book", "Book.tags", "Book/Tag"),
        select("BT-9-Book", "Book.dispatchAddress.city", "Book/Address/City"),
        select("BT-10-Author", "Author.address.city", "Author/Address/City"),
        select("ND-Author", "Author", "Author"),
        select("BT-2-Book@languageID", "Book.tags@languageID", "Book/Tag/@languageID"),
        select("BT-14-Book@source", "Book.classificationCodes@source", "Book/ClassificationCode/@source"));
  }

  // The expected identifiers come from the test fixture, independently of the resolver under test.
  private static String bookIdentifiers(String expression) {
    return expression.replace(".price", "BT-3-Book").replace(".tags", "BT-2-Book")
        .replace(".identifier", "BT-1-Book").replace(".title", "BT-5-Book")
        .replace(".dateText", "BT-12-Book").replace(".timeText", "BT-13-Book");
  }

  static List<Example> bookExpressions() throws Exception {
    var table = Path.of(ReferenceRewriteGrammarTest.class.getResource("ReferenceRewriteGrammarTest/functions.tsv").toURI());
    return Files.readAllLines(table).stream().skip(1).map(row -> {
      var columns = row.split("\t", -1);
      return new Example("WITH ND-Book COMPUTE " + bookIdentifiers(columns[0]), "WITH Book COMPUTE " + columns[0],
          columns[1]);
    }).toList();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("bookExpressions")
  void builtInsAndOperatorsKeepTheirOperandsAndValues(Example example) throws Exception {
    assertParity(example);
    var book = xpath.evaluateSingle("Book[1]", notice);
    assertBodyAtOccurrence(example.ids, example.expectedXPath, book);
    assertBodyAtOccurrence(example.entities, example.expectedXPath, book);
  }

  private static void assertParity(Example example) throws Exception {
    assertEquals(example.entities, rewrite(example.ids, Notation.ENTITY));
    assertEquals(example.ids, rewrite(example.entities, Notation.FIELD));
    assertEquals(EfxTranslator.translateExpression(dependencies, VERSION, example.ids),
        EfxTranslator.translateExpression(dependencies, VERSION, example.entities), example.entities);
  }

  private static String rewrite(String source, Notation form) throws Exception {
    return EfxTranslator.rewriteExpression(dependencies, VERSION, source, form);
  }

  private static void assertResult(String expression, String expectedXPath, XdmItem notice) throws Exception {
    assertValues(expression, checkedTranslation(expression), expectedXPath, notice);
  }

  private static void assertBodyAtOccurrence(String expression, String expectedXPath, XdmItem item) throws Exception {
    checkedTranslation(expression);
    assertValues(expression, dependencies.bodyAtOccurrence(VERSION, expression), expectedXPath, item);
  }

  private static String checkedTranslation(String expression) throws Exception {
    var script = EfxTranslator.translateExpression(dependencies, VERSION, expression);
    String entity = rewrite(expression, Notation.ENTITY);
    String fields = rewrite(entity, Notation.FIELD);
    String again = rewrite(fields, Notation.ENTITY);
    assertEquals(entity, again, expression);
    assertEquals(fields, rewrite(again, Notation.FIELD), expression);
    assertEquals(script, EfxTranslator.translateExpression(dependencies, VERSION, entity), expression);
    assertEquals(script, EfxTranslator.translateExpression(dependencies, VERSION, fields), expression);
    return script;
  }

  private static void assertValues(String expression, String script, String expectedXPath, XdmItem context) throws Exception {
    var actual = xpath.evaluate(script, context);
    var expected = xpath.evaluate(expectedXPath, context);
    assertEquals(expected.size(), actual.size(), expression);
    for (int i = 0; i < expected.size(); i++) {
      var item = expected.itemAt(i);
      if (item instanceof XdmNode) {
        assertEquals(item, actual.itemAt(i), expression);
      } else {
        assertEquals(item.getStringValue(), actual.itemAt(i).getStringValue(), expression);
      }
    }
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("examples")
  void rewritesAndEvaluatesBothSpellings(Example example) throws Exception {
    assertParity(example);
    assertResult(example.ids, example.expectedXPath, notice);
    assertResult(example.entities, example.expectedXPath, notice);
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "ND-Book -> BT-1-Book", "/ND-Book -> BT-1-Book", "ND-Book -> BT-4-Book -> BT-7-Author",
      "BT-4-Book -> ND-Author", "BT-4-Book -> ND-Author -> BT-7-Author", "ND-Book -> ND-Author",
      "ND-Book[at 2] -> BT-2-Book", "BT-4-Book[at 1] -> ND-Author"
  })
  void theCompilerRejectsNodesAnywhereInANavigation(String invalid) {
    for (String expression : List.of("WITH notice SELECT " + invalid, "WITH notice COMPUTE " + invalid,
        "WITH " + invalid + " SELECT this")) {
      var error = assertThrows(SymbolResolutionException.class,
          () -> EfxTranslator.translateExpression(dependencies, VERSION, expression), expression);
      assertTrue(error.getMessage().contains("'->' requires a field on both sides"), error.getMessage());
      assertTrue(error.getMessage().contains(invalid.contains("ND-Book") ? "ND-Book" : "ND-Author"), error.getMessage());
    }
    assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateTemplate(dependencies,
        VERSION, "WITH notice DISPLAY ${" + invalid + "};"));
    assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateRules(dependencies, VERSION,
        "--- STAGE 1 ---\nWITH ND-Root ASSERT " + invalid + " is present AS ERROR R-AAA-111 FOR BT-1-Book IN 1;"));
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "Book -> BT-7-Author", "Book.authorReference -> BT-7-Author", ".authorReference -> BT-7-Author",
      "BT-4-Book -> Author.name", "BT-4-Book -> .name", "BT-4-Book -> /BT-7-Author",
      "Book[at 1] -> BT-2-Book", "Book.authorReference:identifier -> BT-7-Author"
  })
  void theParserRequiresFieldNotationAndOneStartingContextForNavigation(String invalid) {
    for (String expression : List.of("WITH notice SELECT " + invalid, "WITH notice COMPUTE " + invalid,
        "WITH " + invalid + " SELECT this")) {
      assertThrows(ParseCancellationException.class, () -> parser(expression).singleExpression(), expression);
    }
    assertThrows(ParseCancellationException.class,
        () -> parser("WITH notice DISPLAY ${" + invalid + "};").templateFile());
    assertThrows(ParseCancellationException.class, () -> parser("--- STAGE 1 ---\nWITH ND-Root ASSERT "
        + invalid + " is present AS ERROR R-AAA-111 FOR BT-1-Book IN 1;").rulesFile());
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "ND-Book.identifier", "ND-Book[at 1].identifier", "/ND-Book[at 1].identifier",
      "$n::ND-Book[at 1].identifier", "ND-Author[is ListedAuthor].name",
      "ND-Book[BT-3-Book > 4][at 1].tags", "BT-4-Book[of 'A2'].identifier"
  })
  void aSingleReferenceCannotSwitchNotation(String mixed) {
    for (String source : List.of("WITH notice COMPUTE " + mixed, "WITH notice SELECT " + mixed,
        "WITH " + mixed + " SELECT this")) {
      assertThrows(ParseCancellationException.class, () -> parser(source).singleExpression(), source);
    }
    assertThrows(ParseCancellationException.class,
        () -> parser("WITH notice DISPLAY ${" + mixed + "};").templateFile());
    assertThrows(ParseCancellationException.class, () -> parser("--- STAGE 1 ---\nWITH ND-Root ASSERT "
        + mixed + " is present AS ERROR R-AAA-111 FOR BT-1-Book IN 1;").rulesFile());
  }

  @Test
  void separateReferencesCanUseDifferentNotations() throws Exception {
    assertResult("WITH ND-Book[at 1] SELECT .identifier", "Book[1]/ID", notice);
    assertResult("WITH Book[at 2] SELECT BT-1-Book", "Book[2]/ID", notice);
    assertResult("WITH notice SELECT Book[BT-3-Book > 4].identifier", "Book[Price > 4]/ID", notice);
    assertResult("WITH notice SELECT ND-Book[.price > 4]", "Book[Price > 4]", notice);
  }

  @Test
  void successiveQualifiersSelectTheBookAndThenItsEdition() throws Exception {
    assertResult("WITH notice SELECT Book[at 1].editions[at 2].caption", "Book[1]/Edition[2]/Caption", notice);
    assertResult("WITH notice SELECT Book[at 1].editions[.caption == 'Paperback'].caption",
        "Book[1]/Edition[2]/Caption", notice);
  }

  @Test
  void theSourceOfEachArrowMustReferenceTheTarget() throws Exception {
    for (String invalid : List.of("BT-1-Book -> BT-2-Book", "BT-4-Book -> BT-3-Book",
        "BT-4-Book -> BT-7-Author -> BT-6-Author")) {
      var failure = assertThrows(SymbolResolutionException.class,
          () -> EfxTranslator.translateExpression(dependencies, VERSION, "WITH notice SELECT " + invalid), invalid);
      assertEquals(SymbolResolutionException.ErrorCode.UNRESOLVED_BUSINESS_ENTITY_PATH, failure.getErrorCode());
    }
    assertResult("WITH notice SELECT Book.authorReference", "Author[ID='A2']", notice);
    assertResult("WITH notice SELECT Book[at 2].tags", "Book[2]/Tag", notice);
    assertResult("WITH notice SELECT ListedAuthor.name", "Author/Name", notice);
    assertResult("WITH notice SELECT BT-4-Book[at 1] -> BT-7-Author", "Author[2]/Name", notice);
    assertResult("WITH notice SELECT BT-4-Book[at 3] -> BT-7-Author", "()", notice);
  }

  @Test
  void aQualifierAfterTheTargetSelectsFromTheWholeNavigation() throws Exception {
    // The references name Bo first and Ada second. The target fields occur in the opposite order.
    assertResult("WITH notice SELECT BT-8-Featured -> BT-7-Author", "Author/Name", notice);
    assertResult("WITH notice SELECT BT-8-Featured[at 1] -> BT-7-Author", "Author[2]/Name", notice);
    assertResult("WITH notice SELECT BT-8-Featured -> BT-7-Author[at 1]", "Author[1]/Name", notice);
    assertResult("WITH notice COMPUTE /BT-8-Featured -> BT-7-Author[at 1]", "'Ada'", notice);
    assertResult("WITH notice COMPUTE for context:$f in ND-Featured return $f::BT-8-Featured -> BT-7-Author",
        "('Bo', 'Ada')", notice);
  }

  @Test
  void aReferenceInTheHeaderPreservesTheRouteToTheSelectedEntity() throws Exception {
    var author = xpath.evaluateSingle("Author[2]", notice);
    var example = new Example("WITH Book.authorReference SELECT BT-7-Author",
        "WITH Book.authorReference SELECT .name", "Name");
    assertParity(example);
    assertBodyAtOccurrence(example.ids, example.expectedXPath, author);
    assertBodyAtOccurrence(example.entities, example.expectedXPath, author);
  }

  @Test
  void labelsAndContextsUseTheFieldThatStoresTheKey() throws Exception {
    var ids = "WITH /BT-4-Book DISPLAY #{name} #{name|BT-4-Book} $value;";
    var entity = "WITH notice.books.authorReference:identifier DISPLAY #{name} "
        + "#{name|notice.books.authorReference:identifier} $value;";
    assertEquals(entity, EfxTranslator.rewriteTemplate(dependencies, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteTemplate(dependencies, VERSION, entity, Notation.FIELD));
    assertEquals(EfxTranslator.translateTemplate(dependencies, VERSION, ids),
        EfxTranslator.translateTemplate(dependencies, VERSION, entity));
  }

  @Test
  void aDanglingReferenceHasAStoredKeyAndNoTarget() throws Exception {
    var book = xpath.evaluateSingle("Book[3]", notice);
    assertBodyAtOccurrence("WITH notice.books SELECT .authorReference", "()", book);
    assertBodyAtOccurrence("WITH notice.books SELECT .authorReference.identifier", "()", book);
    assertBodyAtOccurrence("WITH notice.books SELECT .authorReference:identifier", "AuthorID", book);
    assertBodyAtOccurrence("WITH notice.books COMPUTE .authorReference:identifier:rawValue", "'absent'", book);
  }

  @Test
  void onlyReferencesAndPolymorphicRolesExposeStoredKeys() throws Exception {
    var role = xpath.evaluateSingle("Featured[1]", notice);
    assertBodyAtOccurrence("WITH notice.featured SELECT this:identifier", "AuthorID", role);
    assertBodyAtOccurrence("WITH notice.featured SELECT :identifier", "AuthorID", role);
    assertThrows(ParseCancellationException.class,
        () -> parser("WITH notice SELECT notice.books.authorReference:identifier.name").singleExpression());
    assertResult("WITH notice SELECT FeaturedAuthor:identifier", "Featured/AuthorID", notice);
    for (var member : List.of("books:identifier", "books.price:identifier",
        "books._lookup_authorReference_", "featured._self_", "featured._lookup_self_")) {
      assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(
          dependencies, VERSION, "WITH notice SELECT notice." + member), member);
    }
  }

  @Test
  void aSubtypeSelectsOnlyMatchingAuthorsBeforeTakingAnIndexOrReadingAMember() throws Exception {
    var document = processor.newDocumentBuilder().build(new StreamSource(new StringReader("""
        <Notice>
          <Author><ID>A1</ID><Name>Ada</Name></Author>
          <Author><ID>A2</ID><Name>Bo</Name></Author>
          <Author><ID>A3</ID><Name>Clara</Name></Author>
          <Featured><AuthorID>A3</AuthorID></Featured>
          <Featured><AuthorID>A1</AuthorID></Featured>
          <Featured><AuthorID>A1</AuthorID></Featured>
        </Notice>
        """)));
    var root = xpath.evaluateSingle("/*", document);
    assertResult("WITH ND-Root COMPUTE count(ND-Author[is ListedAuthor])", "2", root);
    assertResult("WITH notice COMPUTE count(ListedAuthor)", "2", root);
    for (var example : Map.of("ListedAuthor.name", "Author[ID=('A1','A3')]/Name",
        "ListedAuthor[at 2].name", "Author[3]/Name",
        "ListedAuthor[of 'A2'].name", "()").entrySet()) {
      var implicit = "WITH notice SELECT " + example.getKey();
      var explicit = implicit.replace("ListedAuthor", "Author[is ListedAuthor]");
      assertResult(implicit, example.getValue(), root);
      assertResult(explicit, example.getValue(), root);
      assertEquals(EfxTranslator.translateExpression(dependencies, VERSION, explicit),
          EfxTranslator.translateExpression(dependencies, VERSION, implicit));
    }
    assertResult("WITH notice SELECT Author[at 2][is ListedAuthor].name", "()", root);
    assertResult("WITH ListedAuthor SELECT .name", "Author[ID=('A1','A3')]/Name", root);
    assertResult("WITH notice SELECT Author.name", "Author/Name", root);
  }

  @Test
  void aHandwrittenRoleTestKeepsTheAuthorOrderRatherThanTheReferenceOrder() throws Exception {
    var document = processor.newDocumentBuilder().build(new StreamSource(new StringReader("""
        <Notice>
          <Author><ID>A1</ID><Name>Ada</Name></Author>
          <Author><ID>A2</ID><Name>Bo</Name></Author>
          <Author><ID>A3</ID><Name>Clara</Name></Author>
          <Featured><AuthorID>A3</AuthorID></Featured>
          <Featured><AuthorID>A1</AuthorID></Featured>
          <Featured><AuthorID>A1</AuthorID></Featured>
        </Notice>
        """)));
    var root = (XdmNode) xpath.evaluateSingle("/*", document);
    String selection = "ND-Author[BT-6-Author in BT-8-Featured]";
    var original = select("Author[BT-6-Author in BT-8-Featured].name", "ListedAuthor.name",
        "Author[ID = ('A1','A3')]/Name");
    assertEquals(original.entities, dependencies.simplifyExpression(VERSION, original.ids, Notation.ENTITY));
    for (var expression : List.of(original.ids, original.entities, rewrite(original.entities, Notation.FIELD))) {
      assertResult(expression, original.expectedXPath, root);
    }

    var source = "---- STAGE 1a ----\nWITH /" + selection
        + "\n  ASSERT BT-7-Author is present AS ERROR R-K7P-M2Q FOR BT-7-Author IN 1;";
    var entities = EfxTranslator.rewriteRules(dependencies, VERSION, source, Notation.ENTITY);
    assertTrue(dependencies.simplifyRules(VERSION, source, Notation.ENTITY)
        .contains("WITH notice.authors[is ListedAuthor]"), entities);
    var identifiers = EfxTranslator.rewriteRules(dependencies, VERSION, entities, Notation.FIELD);
    assertEquals(entities, EfxTranslator.rewriteRules(dependencies, VERSION, identifiers, Notation.ENTITY));
    var outputs = EfxTranslator.translateRules(dependencies, VERSION, source);
    for (var rules : List.of(entities, identifiers)) {
      assertEquals(outputs, EfxTranslator.translateRules(dependencies, VERSION, rules));
      var schema = EfxTranslator.translateRules(dependencies, VERSION, rules).get("static/validation-stage-1a.sch");
      var pattern = processor.newDocumentBuilder().build(new StreamSource(new StringReader(schema)));
      var context = xpath.evaluateSingle("//sch:rule[sch:assert/@id='R-K7P-M2Q']/@context", pattern).getStringValue();
      assertEquals(xpath.evaluate("Author[ID = ('A1','A3')]", root).stream().toList(), xpath.evaluate(context, root).stream().toList());
    }
  }

  @Test
  void aGuardedAbsenceTestReadsOnlyTheCurrentAuthor() throws Exception {
    var document = processor.newDocumentBuilder().build(new StreamSource(new StringReader("""
        <Notice>
          <Author><ID>A1</ID></Author>
          <Author><ID>A1</ID><Name>Ada</Name></Author>
          <Author><ID>A2</ID></Author>
          <Featured><AuthorID>A1</AuthorID></Featured>
        </Notice>
        """)));
    var condition = "BT-6-Author in BT-8-Featured and BT-7-Author is not present";
    var original = "WITH ND-Author COMPUTE " + condition;
    var entities = rewrite(original, Notation.ENTITY);
    assertEquals("WITH Author COMPUTE .identifier in FeaturedAuthor:identifier and .name is not present", entities);
    assertEquals(entities, dependencies.simplifyExpression(VERSION, original, Notation.ENTITY));
    var explicit = "WITH Author COMPUTE this[is ListedAuthor][.name is not present] is present";
    assertEquals(explicit, dependencies.simplifyExpression(VERSION, explicit, Notation.ENTITY));
    var identifiers = rewrite(entities, Notation.FIELD);
    assertEquals(entities, rewrite(identifiers, Notation.ENTITY));
    var authors = xpath.evaluate("/Notice/Author", document);
    for (var source : List.of(original, entities, identifiers, explicit)) {
      var script = EfxTranslator.translateExpression(dependencies, VERSION, source);
      var outcomes = xpath.evaluate(script, document);
      assertEquals(authors.size(), outcomes.size());
      for (int i = 0; i < authors.size(); i++) {
        assertEquals(Boolean.toString(i == 0), outcomes.itemAt(i).getStringValue());
      }
    }

    String rule = "---- STAGE 1a ----\nWITH ND-Author\n  WHEN " + condition
        + "\n  ASSERT IS NOT EMPTY AS ERROR R-K7P-M2Q FOR BT-7-Author IN 1;";
    var entityRule = EfxTranslator.rewriteRules(dependencies, VERSION, rule, Notation.ENTITY);
    assertEquals(entityRule, dependencies.simplifyRules(VERSION, rule, Notation.ENTITY));
    var idRule = EfxTranslator.rewriteRules(dependencies, VERSION, entityRule, Notation.FIELD);
    for (var source : List.of(rule, entityRule, idRule)) {
      var schema = EfxTranslator.translateRules(dependencies, VERSION, source).get("static/validation-stage-1a.sch");
      var pattern = processor.newDocumentBuilder().build(new StreamSource(new StringReader(schema)));
      var assertion = xpath.evaluateSingle("//sch:assert[@id='R-K7P-M2Q']", pattern);
      assertEquals("ND-Author_BT-7-Author", xpath.evaluateSingle("@diagnostics", assertion).getStringValue());
      var context = xpath.evaluateSingle("../@context", assertion).getStringValue();
      assertEquals(authors.stream().toList(), xpath.evaluate(context, document).stream().toList());
      var test = xpath.evaluateSingle("@test", assertion).getStringValue();
      for (int i = 0; i < authors.size(); i++) {
        assertEquals(Boolean.toString(i != 0), xpath.evaluateSingle(test, authors.itemAt(i)).getStringValue());
      }
    }
  }

  static List<Arguments> referenceCardinalities() {
    return List.of(
        Arguments.of("BT-1-Book", "Book/ID", false),
        Arguments.of("Book.identifier", "Book/ID", false),
        Arguments.of("Book[at 1].identifier", "Book[1]/ID", true),
        Arguments.of("Book[at 9].identifier", "Book[9]/ID", true),
        Arguments.of("Book[at 1].tags", "Book[1]/Tag", false),
        Arguments.of("Book[is Book].identifier", "Book/ID", false),
        Arguments.of("Book[at 1][is Book].identifier", "Book[1]/ID", true),
        Arguments.of("Book[of 'B2'].identifier", "Book[ID='B2']/ID", false),
        Arguments.of("Book[of 'missing'].identifier", "Book[ID='missing']/ID", false),
        Arguments.of("Book[.price > 4].identifier", "Book[Price > 4]/ID", false),
        Arguments.of("Book[BT-3-Book > 4].identifier", "Book[Price > 4]/ID", false),
        Arguments.of("Book.authorReference:identifier[of 'A2']", "Book/AuthorID[.='A2']", false),
        Arguments.of("Book[.authorReference:identifier == 'A2'].identifier", "Book[AuthorID='A2']/ID", false),
        Arguments.of("BT-4-Book -> BT-7-Author", "Author[2]/Name", false),
        Arguments.of("Book.authorReference.name", "Author[2]/Name", false),
        Arguments.of("BT-8-Featured -> BT-7-Author", "(Author[1]/Name,Author[2]/Name)", false),
        Arguments.of("FeaturedAuthor.name", "(Author[1]/Name,Author[2]/Name)", false));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("referenceCardinalities")
  void referencesPreserveScalarAndSequenceChecks(String reference, String selectedNodes,
      boolean acceptsScalar) throws Exception {
    assertResult("WITH notice SELECT " + reference, selectedNodes, notice);
    assertResult("WITH notice COMPUTE count(" + reference + ")", "count(" + selectedNodes + ")", notice);
    var expression = "WITH notice COMPUTE string-length(" + reference + ")";
    if (acceptsScalar) {
      assertResult(expression, "string-length(" + selectedNodes + ")", notice);
    } else {
      var error = assertThrows(TypeMismatchException.class,
          () -> EfxTranslator.translateExpression(dependencies, VERSION, expression), expression);
      assertEquals(TypeMismatchException.ErrorCode.FIELD_MAY_REPEAT, error.getErrorCode(), expression);
    }
  }

  @Test
  void selectingByTheEntityKeyKeepsDuplicateOccurrencesForValidation() throws Exception {
    var document = processor.newDocumentBuilder().build(new StreamSource(new StringReader(
        "<Notice><Book><ID>B1</ID></Book><Book><ID>B1</ID></Book></Notice>")));
    var root = xpath.evaluateSingle("/*", document);
    var example = select("ND-Book[of 'B1']", "Book[of 'B1']", "Book");
    assertParity(example);
    assertResult(example.ids, example.expectedXPath, root);
    assertResult(example.entities, example.expectedXPath, root);
  }

  @Test
  void aSelectedPrimitiveAndItsOwnersPropertyHaveDifferentOccurrences() throws Exception {
    var selected = xpath.evaluateSingle("Book[1]/Tag[2]", notice);
    var ids = "WITH BT-2-Book SELECT BT-2-Book";
    var mixed = "WITH Book.tags SELECT this";
    assertEquals(mixed, rewrite(ids, Notation.ENTITY));
    assertEquals(ids, rewrite(mixed, Notation.FIELD));
    assertBodyAtOccurrence(mixed, ".", selected);
    assertBodyAtOccurrence("WITH notice.books.tags SELECT .Book.tags", "../Tag", selected);
    assertBodyAtOccurrence("WITH notice.books.tags SELECT this", ".", selected);
    assertBodyAtOccurrence("WITH notice.books.tags SELECT BT-2-Book-Language", "@languageID", selected);
    assertBodyAtOccurrence("WITH notice.books.tags SELECT .Book.tags@languageID", "../Tag/@languageID", selected);
  }

  @Test
  void aPrimitiveContextRequiresItsNamedOwnerForMemberAccess() {
    for (String source : List.of("WITH BT-5-Book SELECT .title", "WITH notice.books.title COMPUTE this.title",
        "WITH notice COMPUTE for context:$title in notice.books.title return $title.title",
        "WITH notice SELECT notice.books.title[.title is present]",
        "WITH notice.books.price@currencyID SELECT .price")) {
      var expected = SymbolResolutionException.ErrorCode.MEMBER_OF_PRIMITIVE;
      assertEquals(expected, assertThrows(SymbolResolutionException.class,
          () -> EfxTranslator.translateExpression(dependencies, VERSION, source), source).getErrorCode());
      for (var notation : Notation.values()) {
        assertEquals(expected, assertThrows(SymbolResolutionException.class, () -> rewrite(source, notation), source).getErrorCode());
      }
    }
  }

  @Test
  void fieldContextsInRulesAndViewsRequireTheSameOwnerAsExpressions() {
    var template = "WITH notice.books.tags DISPLAY ${.title};";
    var rules = "---- STAGE 1a ----\nWITH notice.books.tags\n"
        + " ASSERT .title is present AS ERROR R-K7P-M2Q FOR BT-5-Book IN 1;";
    var code = SymbolResolutionException.ErrorCode.MEMBER_OF_PRIMITIVE;
    assertEquals(code, assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.translateTemplate(dependencies, VERSION, template)).getErrorCode());
    assertEquals(code, assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.translateRules(dependencies, VERSION, rules)).getErrorCode());
    for (var notation : Notation.values()) {
      assertEquals(code, assertThrows(SymbolResolutionException.class,
          () -> EfxTranslator.rewriteTemplate(dependencies, VERSION, template, notation)).getErrorCode());
      assertEquals(code, assertThrows(SymbolResolutionException.class,
          () -> EfxTranslator.rewriteRules(dependencies, VERSION, rules, notation)).getErrorCode());
    }
  }

  @Test
  void aNodeCanUseEitherMemberSpellingAndParentHasNoImplicitMeaning() throws Exception {
    var book = xpath.evaluateSingle("Book[1]", notice);
    for (String member : List.of(".title", "this.title")) {
      assertBodyAtOccurrence("WITH notice.books SELECT " + member, "Title", book);
    }
    assertThrows(ParseCancellationException.class, () -> parser("WITH notice.books SELECT ..title").singleExpression());
    for (String member : List.of(".parent", "this.parent.title")) {
      assertEquals(SymbolResolutionException.ErrorCode.UNRESOLVED_BUSINESS_ENTITY_PATH,
          assertThrows(SymbolResolutionException.class, () ->
              EfxTranslator.translateExpression(dependencies, VERSION, "WITH notice.books SELECT " + member)).getErrorCode());
    }
  }

  @Test
  void theSecondClassificationKeepsItsOwnScheme() throws Exception {
    var book = xpath.evaluateSingle("Book[1]", notice);
    var selected = xpath.evaluateSingle("ClassificationCode[2]", book);
    var scheme = new Example("WITH ND-Book SELECT BT-14-Book[at 2]@listName",
        "WITH Book SELECT .classificationCodes[at 2]@listName", "ClassificationCode[2]/@listName");
    assertEquals(scheme.entities, rewrite(scheme.ids, Notation.ENTITY));
    assertEquals(scheme.ids, rewrite(scheme.entities, Notation.FIELD));
    assertBodyAtOccurrence(scheme.ids, scheme.expectedXPath, book);
    assertBodyAtOccurrence(scheme.entities, scheme.expectedXPath, book);

    // From inside the selected code, the original field ID still identifies this occurrence.
    for (var operation : List.of("COMPUTE", "SELECT")) {
      String operand = operation + " BT-14-Book-List";
      String ids = "WITH BT-14-Book " + operand;
      String mixed = "WITH Book.classificationCodes " + operation + " @listName";
      String canonicalIds = "WITH BT-14-Book " + operation + " @listName";
      String expected = operation.equals("SELECT") ? "@listName" : "'second-scheme'";
      assertEquals(mixed, rewrite(ids, Notation.ENTITY));
      assertEquals(canonicalIds, rewrite(mixed, Notation.FIELD));
      for (String attribute : List.of("@listName", "this@listName")) {
        assertBodyAtOccurrence("WITH notice.books.classificationCodes " + operation + " " + attribute, expected, selected);
      }
      assertBodyAtOccurrence(ids, expected, selected);
      assertBodyAtOccurrence(mixed, expected, selected);
    }
    assertBodyAtOccurrence("WITH notice.books.classificationCodes COMPUTE .Book.classificationCodes@listName",
        "('first-scheme','second-scheme')", selected);
  }

  @Test
  void boundAndUnboundAttributesUseTheSelectedCodeInBothNotations() throws Exception {
    var selected = xpath.evaluateSingle("Book[1]/ClassificationCode[2]", notice);
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    for (String name : List.of("listName", "source")) {
      String ids = "WITH BT-14-Book SELECT @" + name;
      String entity = "WITH Book.classificationCodes SELECT @" + name;
      assertEquals(ids, rewrite(entity.replace("SELECT @", "SELECT this@"), Notation.FIELD));
      assertEquals(entity, rewrite(ids.replace("SELECT @", "SELECT BT-14-Book@"), Notation.ENTITY));
      assertBodyAtOccurrence(entity, "@" + name, selected);
      var expected = name.equals("listName") ? Set.of("ND-Book", "BT-14-Book", "BT-14-Book-List")
          : Set.of("ND-Book", "BT-14-Book");
      assertEquals(expected, extractor.extractDependencies(ids));
      assertEquals(expected, extractor.extractDependencies(entity));
    }
    assertBodyAtOccurrence("WITH notice.books.classificationCodes COMPUTE @listName == 'second-scheme'", "true()", selected);
    assertBodyAtOccurrence("WITH notice.books.classificationCodes COMPUTE this", "'B2'", selected);
    assertBodyAtOccurrence("WITH ND-Book COMPUTE BT-14-Book[at 2]@source", "'catalogue'", xpath.evaluateSingle("Book[1]", notice));
  }

  @Test
  void rewritingARawNumericAttributeKeepsItsLexicalValue() throws Exception {
    var selected = xpath.evaluateSingle("Book[1]/ClassificationCode[2]", notice);
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    String ids = "WITH BT-14-Book COMPUTE substring(BT-14-Book@rank:rawValue, 1, 1)";
    String entities = rewrite(ids, Notation.ENTITY);
    assertTrue(entities.contains("@rank:rawValue"), entities);
    String again = rewrite(entities, Notation.FIELD);
    for (String expression : List.of(ids, entities, again)) {
      assertBodyAtOccurrence(expression, "'0'", selected);
      assertTrue(extractor.extractDependencies(expression).contains("BT-14-Book-Rank"));
    }
    String typed = "WITH BT-14-Book COMPUTE @rank + 1";
    assertBodyAtOccurrence(typed, "8", selected);
    assertBodyAtOccurrence(rewrite(typed, Notation.ENTITY), "8", selected);
    String template = "WITH BT-14-Book DISPLAY ${substring(BT-14-Book@rank:rawValue, 1, 1)};";
    for (var notation : List.of(Notation.ENTITY, Notation.FIELD)) {
      template = EfxTranslator.rewriteTemplate(dependencies, VERSION, template, notation);
      assertEquals("0", xpath.evaluateSingle(compileDisplay(template).value(), selected).getStringValue());
    }
  }

  @Test
  void divisionByAnAttributeOfTheCurrentFieldIsIndependentOfSpacing() throws Exception {
    var code = xpath.evaluateSingle("Book[1]/ClassificationCode[2]", notice);
    for (String operand : List.of("BT-14-Book-Rank/@rank", "BT-14-Book-Rank / @rank",
        "(BT-14-Book-Rank) / @rank", "BT-14-Book-Rank / (@rank)", "BT-14-Book-Rank / this@rank",
        "14 / 2 / @rank")) {
      String division = "WITH BT-14-Book COMPUTE " + operand;
      assertBodyAtOccurrence(division, "1", code);
      assertBodyAtOccurrence(rewrite(division, Notation.ENTITY), "1", code);
    }
  }

  @Test
  void theAttributeSuggestionKeepsTheSelectionAndRequiresAValidSubject() throws Exception {
    for (String reference : List.of("/BT-3-Book[at 1]", "Book.price[at 1]")) {
      String source = "WITH notice COMPUTE " + reference;
      var error = assertThrows(TypeMismatchException.class,
          () -> EfxTranslator.translateExpression(dependencies, VERSION, source + " / @currencyID"));
      assertTrue(error.getMessage().endsWith("To read the attribute, write '" + reference + "@currencyID'."),
          error.getMessage());
      assertResult(source + "@currencyID", "'EUR'", notice);
    }
    for (String expression : List.of("1 / @currencyID", "BT-3-Book-Currency/@currencyID",
        "BT-3-Book / 'text'", "BT-3-Book / this@currencyID", "BT-3-Book * @currencyID")) {
      var error = assertThrows(TypeMismatchException.class,
          () -> EfxTranslator.translateExpression(dependencies, VERSION, "WITH ND-Book COMPUTE " + expression));
      assertFalse(error.getMessage().contains("To read the attribute"), expression);
    }
  }

  @Test
  void aHyphenInsideANameIsNotSubtraction() throws Exception {
    var book = xpath.evaluateSingle("Book[1]", notice);
    assertBodyAtOccurrence("WITH ND-Book COMPUTE this . price - 1", "2", book);
    assertBodyAtOccurrence("WITH ND-Book COMPUTE .price - 1", "2", book);
    var error = assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.translateExpression(dependencies, VERSION, "WITH ND-Book COMPUTE this.price-1"));
    assertEquals(SymbolResolutionException.ErrorCode.UNRESOLVED_BUSINESS_ENTITY_PATH, error.getErrorCode());
    assertTrue(error.getMessage().contains("price-1"));
  }

  @Test
  void aHyphenatedPropertyResolvesByItsFullName(@TempDir Path sdk) throws Exception {
    var resources = Path.of(this.getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    FileUtils.copyDirectory(resources.toFile(), sdk.toFile());
    for (String file : List.of("business-entity-properties.json", "business-entity-composition.json")) {
      var path = sdk.resolve("2.0/fields/fwd").resolve(file);
      Files.writeString(path, Files.readString(path).replace("\"price\"", "\"price-1\""));
    }
    var deps = new SdkCorpusDependencyFactory(new SdkSymbolResolver(VERSION, sdk));
    String entity = "WITH notice SELECT Book.price-1";
    String ids = "WITH ND-Root SELECT BT-3-Book";
    assertEquals(EfxTranslator.translateExpression(deps, VERSION, ids),
        EfxTranslator.translateExpression(deps, VERSION, entity));
    assertEquals(ids, EfxTranslator.rewriteExpression(deps, VERSION, entity, Notation.FIELD));
    assertEquals(entity, EfxTranslator.rewriteExpression(deps, VERSION, ids, Notation.ENTITY));

    assertEquals(EfxTranslator.translateExpression(deps, VERSION, "WITH BT-5-Book SELECT BT-3-Book"),
        EfxTranslator.translateExpression(deps, VERSION, "WITH notice.books.title SELECT this.Book.price-1"));
    assertEquals(EfxTranslator.translateTemplate(deps, VERSION, "WITH ND-Root DISPLAY #{field|name|BT-3-Book};"),
        EfxTranslator.translateTemplate(deps, VERSION, "WITH notice DISPLAY #{field|name|notice.books.price-1};"));
    String rule = "---- STAGE 1a ----\nWITH Book ASSERT .price-1 is present AS ERROR R-K7P-M2Q FOR .price-1 IN 1;";
    assertTrue(EfxTranslator.rewriteRules(deps, VERSION, rule, Notation.FIELD).contains("FOR BT-3-Book"));
  }

  @Test
  void anOwnerMustStartARelativePath() {
    for (String path : List.of("notice.Book.identifier", "Book.Book.identifier", "this.books.Book.identifier")) {
      var error = assertThrows(SymbolResolutionException.class,
          () -> EfxTranslator.translateExpression(dependencies, VERSION, "WITH notice SELECT " + path), path);
      assertEquals(SymbolResolutionException.ErrorCode.UNRESOLVED_BUSINESS_ENTITY_PATH, error.getErrorCode());
    }
  }

  @Test
  void standaloneWithEvaluatesTheBodyForEachSelectedOccurrence() throws Exception {
    var examples = List.of(
        new Example("WITH ND-Root[TRUE] SELECT BT-1-Book", "WITH notice[TRUE] SELECT Book.identifier", "Book/ID"),
        new Example("WITH ND-Root[FALSE] SELECT BT-1-Book", "WITH notice[FALSE] SELECT Book.identifier", "()"),
        new Example("WITH ND-Book[at 1] SELECT ND-Book", "WITH Book[at 1] SELECT this", "Book[1]"),
        new Example("WITH ND-Book[at 1] COMPUTE BT-1-Book", "WITH Book[at 1] COMPUTE .identifier", "'B1'"),
        new Example("WITH ND-Book[at 2] SELECT BT-3-Book", "WITH Book[at 2] SELECT .price", "Book[2]/Price"),
        new Example("WITH ND-Book[at 1] SELECT BT-2-Book[at 2]",
            "WITH Book[at 1] SELECT .tags[at 2]", "Book[1]/Tag[2]"),
        new Example("WITH ND-Book[at 9] COMPUTE 42", "WITH Book[at 9] COMPUTE 42", "()"),
        new Example("WITH ND-Book[BT-3-Book > 4] COMPUTE 7", "WITH Book[.price > 4] COMPUTE 7", "(7,7)"),
        new Example("WITH ND-Book[of 'B2'][is Book] COMPUTE BT-1-Book",
            "WITH Book[of 'B2'][is Book] COMPUTE .identifier", "'B2'"),
        new Example("WITH Book[at 1].tags SELECT BT-2-Book", "WITH Book[at 1].tags SELECT this", "Book[1]/Tag"),
        new Example("WITH BT-3-Book[at 2] COMPUTE BT-3-Book", "WITH Book.price[at 2] COMPUTE this", "5"));
    for (var example : examples) {
      assertResult(example.ids, example.expectedXPath, notice);
      assertResult(example.entities, example.expectedXPath, notice);
      assertEquals(example.entities, rewrite(example.ids, Notation.ENTITY));
      assertEquals(example.ids, rewrite(example.entities, Notation.FIELD));
    }
    for (String invalid : List.of("WITH notice.books[at TRUE] COMPUTE .identifier",
        "WITH ND-Book[at TRUE] SELECT BT-1-Book")) {
      assertThrows(TypeMismatchException.class, () -> EfxTranslator.translateExpression(dependencies, VERSION, invalid));
    }
    var dependent = "WITH notice.books[.price > 4] COMPUTE .identifier";
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    assertTrue(extractor.extractDependencies(dependent).containsAll(Set.of("ND-Book", "BT-3-Book", "BT-1-Book")));
    String parameter = "WITH notice.books[at $Position], number:$Position COMPUTE .identifier";
    for (var source : List.of(parameter, rewrite(parameter, Notation.FIELD))) {
      String script = EfxTranslator.translateExpression(dependencies, VERSION, source, "2");
      assertEquals("B2", xpath.evaluateSingle(script, notice).getStringValue());
    }
  }

  @Test
  void rewritingAnInvalidContextCannotTurnItIntoAValidContext() {
    for (String source : List.of("WITH $missing::ND-Book COMPUTE .identifier",
        "WITH BT-14-Book/@rank SELECT this", "WITH BT-14-Book / @rank[at 1] SELECT this",
        "WITH ND-Book COMPUTE for context:$s in BT-14-Book/@listName return $s",
        "WITH ND-Book COMPUTE for context:$s in BT-14-Book / @listName return $s")) {
      assertThrows(ParseCancellationException.class, () -> EfxTranslator.translateExpression(dependencies, VERSION, source));
      for (var notation : Notation.values()) {
        assertThrows(ParseCancellationException.class, () -> rewrite(source, notation));
      }
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"ND-Lot", "BT-01(c)-Procedure", "OPP-021(BT-12)-Lot", "Form-33",
      // Deferred with the ESPD lexer fragments.
      // "C37_slc-abil-ref-work", "C37_slc-abil-ref-work/RG1/RSG1/QSG1/Q1",
      // "C65_OT_sme/QG1", "C65_OT_sme/QG1/RQ1",
      "`BT-00`", "`item 1`", "`a\\`b\\\\c`"})
  void indirectLabelsUseTheExpressionLexerForReferences(String id) {
    var lexer = new EfxErrorReportingLexer(CharStreams.fromString("DISPLAY #{{" + id + "}};\n"));
    var tokens = lexer.getAllTokens();
    assertEquals(0, lexer.getNumberOfSyntaxErrors());
    assertEquals(List.of(id), tokens.stream().filter(t -> t.getType() == EfxLexer.DataElementId)
        .map(Token::getText).toList());
    assertEquals(EfxLexer.DEFAULT_MODE, lexer._mode);
    assertTrue(lexer._modeStack.isEmpty());
  }

  @Test
  void businessTermsRulesAndTemplateNamesKeepTheirOwnTokens() {
    parser("WITH notice DISPLAY #{name|BT-00} `plain text`;").templateFile();
    parser("WITH notice INVOKE Item-Row(1);").templateFile();
    var lexer = new EfxLexer(CharStreams.fromString("BT-00 R-ABC-123 BT-712(b)-LotResult-1 Lot-1"));
    lexer.pushMode(EfxLexer.EXPRESSION);
    assertEquals(List.of(EfxLexer.BtId, EfxLexer.RuleIdentifier, EfxLexer.DataElementId,
        EfxLexer.Minus, EfxLexer.IntegerLiteral, EfxLexer.DataElementId),
        lexer.getAllTokens().stream().filter(t -> t.getChannel() == 0).map(t -> t.getType()).toList());
  }

  private SdkSymbolResolver bookSymbols(Path sdk, String book, String identifier) throws Exception {
    var resources = Path.of(this.getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI());
    FileUtils.copyDirectory(resources.toFile(), sdk.toFile());
    var json = new ObjectMapper();
    try (var files = Files.list(sdk.resolve("2.0/fields/fwd"))) {
      for (Path file : files.toList()) {
        Files.writeString(file, Files.readString(file)
            .replace("\"ND-Book\"", json.writeValueAsString(book))
            .replace("\"BT-1-Book\"", json.writeValueAsString(identifier)));
      }
    }
    return new SdkSymbolResolver(VERSION, sdk);
  }

  @ParameterizedTest
  @CsvSource({
      "BT-123-Example, ND-Example, BT-123-Example, ND-Example",
      "Form-Group1, Form-1, Form-Group1, Form-1",
      "Form-1, Form-1/Item1, Form-1, `Form-1/Item1`",
      // Deferred with the ESPD lexer fragments.
      // "C37_slc-abil-ref-work/RG1, C37_slc-abil-ref-work/RG1/RQ1, C37_slc-abil-ref-work/RG1, C37_slc-abil-ref-work/RG1/RQ1",
      "Book, BT-00, `Book`, `BT-00`",
      "my group, R-ABC-123, `my group`, `R-ABC-123`",
      "a`b, a\\b//c, `a\\`b`, `a\\\\b//c`"
  })
  void theSdkDeterminesTheKindOfEachId(String book, String identifier, String nodeId, String fieldId,
      @TempDir Path sdk) throws Exception {
    var resolver = this.bookSymbols(sdk, book, identifier);
    var factory = new SdkCorpusDependencyFactory(resolver);
    assertEquals(node(book), resolver.getDataElement(book));
    assertEquals(field(identifier), resolver.getDataElement(identifier));
    String source = "WITH " + nodeId + " SELECT " + fieldId;
    String entity = "WITH Book SELECT .identifier";
    assertEquals("(/*/Book)/(ID)", EfxTranslator.translateExpression(factory, VERSION, source));
    assertEquals(entity, EfxTranslator.rewriteExpression(factory, VERSION, source, Notation.ENTITY));
    assertEquals(source, EfxTranslator.rewriteExpression(factory, VERSION, entity, Notation.FIELD));
    assertEquals(Set.of(book, identifier), new EfxComputeDependencyExtractor(resolver, null).extractDependencies(source));
    String validation = "--- STAGE 1 ---\nWITH " + nodeId + " ASSERT " + fieldId
        + " is present AS ERROR R-AAA-111 FOR BT-5-Book IN *;";
    var graph = new EfxValidationDependencyExtractor(resolver, ThrowingErrorListener.INSTANCE)
        .extractDependencyGraph(validation);
    var assertion = graph.getOrCreateFieldEntry("BT-5-Book").getAssertDependencies().getFirst();
    assertEquals(Set.of(book), assertion.getNodes());
    assertEquals(Set.of(identifier), assertion.getFields());
    String label = "WITH notice DISPLAY #{field|name|" + fieldId + "};";
    assertEquals(EfxTranslator.translateTemplate(factory, VERSION, "WITH notice DISPLAY #{field|name|Book.identifier};"),
        EfxTranslator.translateTemplate(factory, VERSION, label));
  }

  @ParameterizedTest
  @ValueSource(strings = {"item 1", "item|id", "item;id", "item{id}"})
  void keepTheEntityPathWhenTheFieldIdCannotBeWrittenInALabel(String id, @TempDir Path sdk) throws Exception {
    var factory = new SdkCorpusDependencyFactory(this.bookSymbols(sdk, "ND-Book", id));
    for (String prefix : List.of("field|name|", "name|")) {
      String source = "WITH notice DISPLAY #{" + prefix + "Book.identifier};";
      String rewritten = EfxTranslator.rewriteTemplate(factory, VERSION, source, Notation.FIELD);
      assertTrue(rewritten.contains("#{" + prefix + "Book.identifier}"), rewritten);
      assertEquals(EfxTranslator.translateTemplate(factory, VERSION, source),
          EfxTranslator.translateTemplate(factory, VERSION, rewritten));
    }
  }

  @Test
  void anIdSharedByAFieldAndNodeIsAnSdkError(@TempDir Path sdk) throws Exception {
    var resolver = this.bookSymbols(sdk, "Form-1", "Form-1");
    var failure = assertThrows(SdkInconsistencyException.class, () -> resolver.getDataElement("Form-1"));
    assertEquals(SdkInconsistencyException.ErrorCode.AMBIGUOUS_DATA_ELEMENT_ID, failure.getErrorCode());
  }

  @Test
  void unknownDataElementsAreReportedAtTheId() {
    String source = "WITH notice SELECT /`my unknown field`";
    var failure = assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.translateExpression(dependencies, VERSION, source));
    assertEquals(SymbolResolutionException.ErrorCode.UNKNOWN_SYMBOL, failure.getErrorCode());
    assertTrue(failure.getMessage().contains("line 1:20"), failure.getMessage());
    assertTrue(failure.getMessage().contains("'my unknown field'"), failure.getMessage());
    assertEquals(Set.of("my unknown field"),
        new EfxComputeDependencyExtractor(symbols, null).extractDependencies(source));
  }

  @ParameterizedTest
  @ValueSource(strings = {"Form-Unknown is present", "Form-Unknown:isWithholdable",
      "Form-Unknown@value:isWithholdable"})
  void onlyTheFlatDependencySetCanIncludeAnUnknownId(String expression) {
    var compute = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    assertEquals(Set.of("Form-Unknown"), compute.extractDependencies("WITH ND-Root COMPUTE " + expression));
    var rules = "--- STAGE 1 ---\nWITH ND-Root ASSERT " + expression + " AS ERROR R-AAA-111 FOR BT-1-Book IN *;";
    var graphFailure = assertThrows(SymbolResolutionException.class,
        () -> new EfxValidationDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE).extractDependencyGraph(rules));
    assertEquals(SymbolResolutionException.ErrorCode.UNKNOWN_SYMBOL, graphFailure.getErrorCode());
    assertTrue(graphFailure.getMessage().contains("Form-Unknown"), graphFailure.getMessage());
  }

  @Test
  void theLexerReadsOneIdentifierAfterEachDot() {
    var lexer = new EfxLexer(CharStreams.fromString(".Book.date.count.identifier.value-1@SchemeID"));
    lexer.pushMode(EfxLexer.EXPRESSION);
    var tokens = lexer.getAllTokens();
    assertEquals(List.of(EfxLexer.Dot, EfxLexer.Identifier, EfxLexer.Dot, EfxLexer.Identifier,
        EfxLexer.Dot, EfxLexer.Identifier, EfxLexer.Dot, EfxLexer.Identifier,
        EfxLexer.Dot, EfxLexer.Identifier, EfxLexer.AtPrefix, EfxLexer.Identifier),
        tokens.stream().map(t -> t.getType()).toList());
    assertEquals(List.of("Book", "date", "count", "identifier", "value-1", "SchemeID"),
        tokens.stream().filter(t -> t.getType() == EfxLexer.Identifier).map(t -> t.getText()).toList());
  }

  @Test
  void theLexerKeepsEachDirectLabelPartInOneToken() {
    String source = "DISPLAY #{code|name|legal-basis-1.32014L0024} #{field|name|Book.identifier} "
        + "#{code|name|Book.identifier} #{business-term|name|BT-67(a)} #{auxiliary|text|field};";
    var tree = parser(source).templateFile();
    assertEquals(List.of("legal-basis-1.32014L0024", "Book.identifier", "Book.identifier", "BT-67(a)", "field"),
        Trees.findAllRuleNodes(tree, EfxParser.RULE_assetId).stream().map(ParseTree::getText).toList());
    assertEquals(15, Trees.findAllTokenNodes(tree, EfxLexer.LabelPart).size());
  }

  @Test
  void labelsReturnToTemplateTextAfterExpressionsAndPredicates() {
    var lexer = new EfxLexer(CharStreams.fromString(
        "DISPLAY #{code|name|currency.EUR;${2}} #{{Book[at 1].title}} #{${'code'}|name|this.123} end;\n"));
    var tokens = lexer.getAllTokens();
    assertTrue(tokens.stream().anyMatch(t -> t.getType() == EfxLexer.FreeText && t.getText().equals("end")));
    assertEquals(EfxLexer.DEFAULT_MODE, lexer._mode);
    assertTrue(lexer._modeStack.isEmpty());
  }

  @ParameterizedTest
  @ValueSource(strings = {"Book.", "BT-01-Book@", "$", "Book[at $].title", "Book[count($) == 1].title"})
  void missingNamesInIndirectLabelsDoNotConsumeTheFollowingLine(String incomplete) {
    var lexer = new EfxErrorReportingLexer(CharStreams.fromString(
        "DISPLAY #{{" + incomplete + "}};\nDISPLAY #{code|name|currency.EUR};\n"));
    lexer.removeErrorListeners();
    var tokens = lexer.getAllTokens();
    assertEquals(1, lexer.getNumberOfSyntaxErrors());
    assertEquals(List.of(1, 2), tokens.stream().filter(t -> t.getType() == EfxLexer.DISPLAY)
        .map(Token::getLine).toList());
    assertEquals(EfxLexer.DEFAULT_MODE, lexer._mode);
    assertTrue(lexer._modeStack.isEmpty());
  }

  @ParameterizedTest
  @ValueSource(strings = {"currency.", "item@", "$"})
  void punctuationInLiteralIdsDoesNotChangeLexerMode(String literal) {
    var lexer = new EfxErrorReportingLexer(CharStreams.fromString(
        "DISPLAY #{auxiliary|text|" + literal + "};\nDISPLAY #{code|name|currency.EUR};\n"));
    lexer.removeErrorListeners();
    var tokens = lexer.getAllTokens();
    assertEquals(0, lexer.getNumberOfSyntaxErrors());
    assertEquals(List.of(1, 2), tokens.stream().filter(t -> t.getType() == EfxLexer.DISPLAY)
        .map(Token::getLine).toList());
    assertEquals(EfxLexer.DEFAULT_MODE, lexer._mode);
    assertTrue(lexer._modeStack.isEmpty());
  }

  @Test
  void aBoundAttributeCanDeclareTheCurrentOccurrence() throws Exception {
    var book = xpath.evaluateSingle("Book[1]", notice);
    var scheme = xpath.evaluateSingle("ClassificationCode[2]/@listName", book);
    var ids = "WITH BT-14-Book@listName SELECT this";
    var entity = "WITH Book.classificationCodes@listName SELECT this";
    assertEquals(entity, rewrite(ids, Notation.ENTITY));
    assertBodyAtOccurrence(ids, ".", scheme);
    assertBodyAtOccurrence(entity, ".", scheme);
    var iterate = "WITH ND-Book COMPUTE for context:$s in BT-14-Book[at 2]@listName return $s";
    assertBodyAtOccurrence(iterate, "'second-scheme'", book);
    assertBodyAtOccurrence(rewrite(iterate, Notation.ENTITY), "'second-scheme'", book);
    var view = "WITH notice.books.classificationCodes DISPLAY code;\n  WITH @listName DISPLAY $value;";
    var transformed = EfxTranslator.rewriteTemplate(dependencies, VERSION, view, Notation.FIELD);
    assertEquals(EfxTranslator.translateTemplate(dependencies, VERSION, view),
        EfxTranslator.translateTemplate(dependencies, VERSION, transformed));
    for (String invalid : List.of("WITH BT-14-Book@source SELECT this", iterate.replace("@listName", "@source"))) {
      assertThrows(SymbolResolutionException.class,
          () -> EfxTranslator.translateExpression(dependencies, VERSION, invalid));
    }
  }

  @Test
  void dollarValueDisplaysTheSelectedCodeAndRemainsAVariableInExpressions() throws Exception {
    var selected = xpath.evaluateSingle("Book[1]/ClassificationCode[2]", notice);
    var display = "WITH notice.books.classificationCodes DISPLAY $value;";
    assertEquals("B2", xpath.evaluateSingle(compileDisplay(display).value(), selected).getStringValue());

    var context = "WITH notice.books.classificationCodes";
    // Existing authors can declare a variable called $value even in a field context.
    assertBodyAtOccurrence(context + " COMPUTE for text:$value in ['local'] return $value", "'local'", selected);
    for (String operand : List.of("$value", "$value@listName", "$value/@listName")) {
      var error = assertThrows(InvalidIdentifierException.class,
          () -> EfxTranslator.translateExpression(dependencies, VERSION, context + " COMPUTE " + operand));
      assertEquals(InvalidIdentifierException.ErrorCode.UNDECLARED_IDENTIFIER, error.getErrorCode());
      if (operand.contains("/")) {
        assertThrows(ParseCancellationException.class, () -> parser(context + " SELECT " + operand).singleExpression());
      } else {
        assertThrows(InvalidIdentifierException.class,
            () -> EfxTranslator.translateExpression(dependencies, VERSION, context + " SELECT " + operand));
      }
    }
    assertThrows(ParseCancellationException.class, () -> parser(context + " DISPLAY $value@listName;").templateFile());
    var rules = "---- STAGE 1a ----\n" + context
        + "\n  ASSERT $value == 'B2' AS ERROR R-K7P-M2Q FOR BT-14-Book IN 1;";
    assertThrows(InvalidIdentifierException.class, () -> EfxTranslator.translateRules(dependencies, VERSION, rules));
    assertThrows(InvalidIdentifierException.class,
        () -> EfxTranslator.translateTemplate(dependencies, VERSION, context + " DISPLAY ${$value/@listName};"));
  }

  @Test
  void aSingletonPropertyReselectsTheCurrentFieldAndItsOwnAttribute() throws Exception {
    for (var price : xpath.evaluate("Book/Price", notice)) {
      for (var example : List.of(
          new Example("WITH BT-3-Book SELECT BT-3-Book", "WITH Book.price SELECT this", "."),
          new Example("WITH BT-3-Book SELECT @currencyID",
              "WITH Book.price SELECT @currencyID", "@currencyID"))) {
        assertEquals(example.entities, rewrite(example.ids, Notation.ENTITY));
        assertEquals(example.ids, rewrite(example.entities, Notation.FIELD));
        assertBodyAtOccurrence(example.ids, example.expectedXPath, price);
        assertBodyAtOccurrence(example.entities, example.expectedXPath, price);
      }
    }
  }

  @Test
  void aSelectedAttributeCanReadItsSingletonElement() throws Exception {
    var currency = xpath.evaluateSingle("Book[2]/Price/@currencyID", notice);
    var ids = "WITH BT-3-Book-Currency SELECT BT-3-Book";
    var entities = "WITH Book.price@currencyID SELECT Book.price";
    assertEquals(entities, rewrite(ids, Notation.ENTITY));
    assertEquals(ids, rewrite(entities, Notation.FIELD));
    assertBodyAtOccurrence(ids, "..", currency);
    assertBodyAtOccurrence(entities, "..", currency);
  }

  @Test
  void multilingualFieldsAndFieldsBelowRepeatingNodesKeepTheSelectedOccurrence() throws Exception {
    assertMultipleOccurrences("BT-5-Book", "title", "Book[1]/Title");
    assertMultipleOccurrences("BT-11-Book", "editionIdentifiers", "Book[1]/Edition/ID");
  }

  private static void assertMultipleOccurrences(String id, String property, String path) throws Exception {
    var occurrences = xpath.evaluate(path, notice);
    assertEquals(2, occurrences.size());
    var context = occurrences.itemAt(1);
    var ids = "WITH " + id + " SELECT " + id;
    var entityContext = "WITH Book." + property + " SELECT ";
    assertEquals(entityContext + "this", rewrite(ids, Notation.ENTITY));
    assertBodyAtOccurrence(entityContext + "this", ".", context);
    assertBodyAtOccurrence(entityContext + ".Book." + property, "/*/" + path, context);
  }

  @Test
  void eachNamedStepChecksOneOwnerOfTheSelectedOccurrence() throws Exception {
    var city = xpath.evaluateSingle("Book[1]/Address/City", notice);
    String header = "WITH Book.dispatchAddress.city SELECT ";
    for (String path : List.of(".Address.Book.identifier", "this.Address.Book.identifier")) {
      var expression = header + path;
      var ids = rewrite(expression, Notation.FIELD);
      assertEquals("WITH BT-9-Book SELECT BT-1-Book", ids);
      assertBodyAtOccurrence(expression, "../../ID", city);
      assertBodyAtOccurrence(ids, "../../ID", city);
    }
    assertBodyAtOccurrence("WITH notice.books.tags SELECT this.Book.title", "../Title", xpath.evaluateSingle("Book[1]/Tag[2]", notice));
    for (String invalid : List.of(".Book.identifier", ".Address.Author.identifier")) {
      assertEquals(SymbolResolutionException.ErrorCode.INVALID_STRUCTURAL_PARENT,
          assertThrows(SymbolResolutionException.class, () -> rewrite(header + invalid, Notation.FIELD)).getErrorCode());
    }
  }

  @Test
  void anEditionCaptionNeedsTheBranchThatDeclaresIt() throws Exception {
    // Both paths select the same Edition XML nodes. Only Book.editions exposes the caption.
    var editions = xpath.evaluate("Book/Edition", notice);
    assertEquals(2, editions.size());
    var physical = "WITH ND-Edition SELECT BT-15-Book";
    var summary = "WITH Edition SELECT Edition.caption";
    var explicit = "WITH notice.books.editions SELECT ";
    assertEquals(summary, rewrite(physical, Notation.ENTITY));
    assertEquals(physical, rewrite(summary, Notation.FIELD));
    assertEquals(explicit + ".caption", rewrite(explicit + "BT-15-Book", Notation.ENTITY));
    assertEquals(explicit + "BT-15-Book", rewrite(explicit + ".caption", Notation.FIELD));
    for (var edition : editions) {
      for (var source : List.of(physical, summary, explicit + ".caption", explicit + "BT-15-Book")) {
        assertBodyAtOccurrence(source, "Caption", edition);
      }
    }
    assertThrows(SymbolResolutionException.class,
        () -> EfxTranslator.translateExpression(dependencies, VERSION, "WITH notice.editions SELECT .caption"));
  }

  @Test
  void anAnchorSelectsTheSiblingsOfTheCurrentOccurrence() throws Exception {
    var firstEdition = xpath.evaluateSingle("Book[1]/Edition[1]", notice);
    assertBodyAtOccurrence("WITH ND-Edition SELECT Book.editions.caption", "../Edition/Caption", firstEdition);
    assertBodyAtOccurrence("WITH ND-Edition SELECT Book.editionIdentifiers", "../Edition/ID", firstEdition);
    assertBodyAtOccurrence("WITH ND-Edition SELECT Book.editions[at 2].caption", "../Edition[2]/Caption", firstEdition);
    assertBodyAtOccurrence("WITH ND-Edition SELECT Edition.caption", "Caption", firstEdition);
    var firstTag = xpath.evaluateSingle("Book[1]/Tag[1]", notice);
    assertBodyAtOccurrence("WITH BT-2-Book SELECT Book.tags", "../Tag", firstTag);
    assertBodyAtOccurrence("WITH BT-2-Book SELECT this", ".", firstTag);
  }

  @Test
  void twoRolesOfOneNodeCanExposeDisjointMembers() throws Exception {
    var editions = xpath.evaluate("Book/Edition", notice);
    assertEquals(2, editions.size());
    var physical = "WITH ND-Edition COMPUTE concat(BT-15-Book, BT-23-Book)";
    var entities = rewrite(physical, Notation.ENTITY);
    var canonical = rewrite(entities, Notation.FIELD);
    assertEquals(entities, rewrite(canonical, Notation.ENTITY));
    for (var edition : editions) {
      for (var source : List.of(physical, entities, canonical)) {
        assertBodyAtOccurrence(source, "concat(Caption, ShelfMark)", edition);
      }
      assertBodyAtOccurrence("WITH notice.books.editions SELECT .caption", "Caption", edition);
      assertBodyAtOccurrence("WITH notice.editions SELECT .shelfMark", "ShelfMark", edition);
    }
    for (var invalid : List.of("WITH notice.books.editions SELECT .shelfMark",
        "WITH notice.editions SELECT .caption")) {
      assertThrows(SymbolResolutionException.class,
          () -> EfxTranslator.translateExpression(dependencies, VERSION, invalid));
    }
  }

  @Test
  void aPredicateRetainsTheEditionBranchWhenItsOperandNeedsIt() throws Exception {
    var book = xpath.evaluateSingle("Book[1]", notice);
    var entity = "WITH Book SELECT .editions[.caption == 'Paperback']";
    var ids = "WITH ND-Book SELECT .editions[BT-15-Book == 'Paperback']";
    assertEquals(ids, rewrite(entity, Notation.FIELD));
    assertEquals(entity, rewrite(ids, Notation.ENTITY));
    for (var source : List.of(entity, ids)) {
      assertBodyAtOccurrence(source, "Edition[2]", book);
    }
  }

  @Test
  void anIteratorRetainsTheBranchRequiredByItsVariable() throws Exception {
    var entity = "WITH notice COMPUTE for context:$e in notice.books.editions return $e.caption";
    var ids = "WITH ND-Root COMPUTE for context:$e in notice.books.editions return $e::BT-15-Book";
    assertEquals(ids, rewrite(entity, Notation.FIELD));
    assertEquals(entity, rewrite(ids, Notation.ENTITY));
    for (var source : List.of(entity, ids)) {
      assertResult(source, "('Hardback', 'Paperback')", notice);
    }
  }

  @Test
  void anIndexedEditionRetainsTheBranchOfItsFollowingMember() throws Exception {
    var entity = "WITH notice SELECT notice.books.editions[at 1].caption";
    var ids = "WITH ND-Root SELECT notice.books.editions[at 1].caption";
    assertEquals(ids, rewrite(entity, Notation.FIELD));
    assertEquals(entity, rewrite(ids, Notation.ENTITY));
    for (var source : List.of(entity, ids)) {
      assertResult(source, "(Book/Edition)[1]/Caption", notice);
    }
  }

  @Test
  void aReusableAddressGetsItsStructuralParentFromTheSelectedOccurrence() throws Exception {
    assertAddressParent("Book/Address/City", "BT-9-Book", "BT-1-Book", "Book.dispatchAddress.city", "Book");
    assertAddressParent("Author/Address/City", "BT-10-Author", "BT-6-Author", "Author.address.city", "Author");
    assertEquals(SymbolResolutionException.ErrorCode.UNANCHORED_BUSINESS_ENTITY,
        assertThrows(SymbolResolutionException.class,
            () -> EfxTranslator.translateExpression(dependencies, VERSION, "WITH notice SELECT Address.city")).getErrorCode());
  }

  private static void assertAddressParent(String selectedCity, String cityId, String parentId, String cityPath, String owner)
      throws Exception {
    var context = xpath.evaluateSingle(selectedCity, notice);
    var ids = "WITH " + cityId + " SELECT " + parentId;
    var entities = "WITH " + cityPath + " SELECT " + owner + ".identifier";
    var node = "WITH " + cityPath + " SELECT " + owner;
    var nodeIds = "WITH " + cityId + " SELECT ND-" + owner;
    assertEquals(node, rewrite(nodeIds, Notation.ENTITY));
    assertEquals(nodeIds, rewrite(node, Notation.FIELD));
    assertBodyAtOccurrence(node, "../..", context);
    assertBodyAtOccurrence(nodeIds, "../..", context);
    assertEquals(entities, rewrite(ids, Notation.ENTITY));
    assertEquals(ids, rewrite(entities, Notation.FIELD));
    assertBodyAtOccurrence(entities, "../../ID", context);
    assertBodyAtOccurrence(ids, "../../ID", context);
  }

  private static final String ID_VIEW = "WITH /ND-Book DISPLAY ${BT-5-Book:preferredLanguage} ${BT-5-Book:preferredLanguageText};";
  private static final String ENTITY_VIEW = "WITH notice.books DISPLAY ${.title:preferredLanguage} ${.title:preferredLanguageText};";

  @Test
  void languageSelectionRunsInItsTemplateVocabulary() throws Exception {
    assertEquals(ENTITY_VIEW, EfxTranslator.rewriteTemplate(dependencies, VERSION, ID_VIEW, Notation.ENTITY));
    assertEquals(ID_VIEW, EfxTranslator.rewriteTemplate(dependencies, VERSION, ENTITY_VIEW, Notation.FIELD));
    assertEquals(EfxTranslator.translateTemplate(dependencies, VERSION, ID_VIEW),
        EfxTranslator.translateTemplate(dependencies, VERSION, ENTITY_VIEW));
  }

  @Test
  void unboundNodesUseTheNearestOwnerAndKeepTheirOwnFocus() throws Exception {
    var header = "WITH ND-Printing SELECT ";
    var printing = xpath.evaluateSingle("Book[1]/Printing[2]", notice);
    assertBodyAtOccurrence(header + "this", ".", printing);
    assertBodyAtOccurrence(header + "this.Book", "..", printing);
    assertBodyAtOccurrence(header + "this.Book.Notice", "/*", printing);
    assertBodyAtOccurrence(header + "BT-17-Book", "Name", printing);
    assertBodyAtOccurrence(header + "this.Book.printingName", "../Printing/Name", printing);
    assertBodyAtOccurrence(header + "Book.printingName", "../Printing/Name", printing);
    assertEquals(header + "BT-17-Book", rewrite(header + "BT-17-Book", Notation.ENTITY));
    assertEquals(header + "this.Book.printingName", rewrite(header + "this.Book.printingName", Notation.FIELD));

    assertThrows(SymbolResolutionException.class, () -> rewrite(header + ".printingName", Notation.FIELD));
    assertEquals(SymbolResolutionException.ErrorCode.INVALID_STRUCTURAL_PARENT, assertThrows(SymbolResolutionException.class,
        () -> rewrite(header + "this.Notice", Notation.FIELD)).getErrorCode());
  }

  @Test
  void aPropertyCannotDisambiguateTwoDefinitionsOfTheContainingNode() throws Exception {
    String header = "WITH ND-EditionDetail SELECT ";
    String ids = header + "BT-15-Book";
    assertEquals(header + "Edition.caption", rewrite(ids, Notation.ENTITY));
    assertEquals(SymbolResolutionException.ErrorCode.AMBIGUOUS_BUSINESS_ENTITY_PATH, assertThrows(SymbolResolutionException.class,
        () -> rewrite(header + "this.Edition.caption", Notation.FIELD)).getErrorCode());
    assertEquals(header + "this.Edition", rewrite(header + "ND-Edition", Notation.ENTITY));
    assertEquals(header + "ND-Edition", rewrite(header + "this.Edition", Notation.FIELD));
    assertEquals(SymbolResolutionException.ErrorCode.AMBIGUOUS_BUSINESS_ENTITY_PATH, assertThrows(SymbolResolutionException.class,
        () -> rewrite(header + "this.Edition.Book", Notation.FIELD)).getErrorCode());
    for (var detail : xpath.evaluate("Book/Edition/Detail", notice)) {
      assertBodyAtOccurrence(header + "this.Edition", "..", detail);
      assertBodyAtOccurrence(ids, "../Caption", detail);
    }
  }

  @Test
  void enclosingIterationReadsThroughSingleAndRepeatingContainers() throws Exception {
    for (boolean named : List.of(false, true)) {
      String name = named ? "book" : "efxOwner1";
      String bind = "context:$" + name + " = ";
      String source = "WITH " + (named ? bind : "") + "/ND-Book DISPLAY Book;\n"
          + "  WITH ND-Imprint[BT-16-Book is present] DISPLAY Imprint;\n"
          + "    WITH ND-Imprint DISPLAY ${BT-16-Book};\n"
          + "  WITH ND-Printing DISPLAY ${BT-17-Book};\n"
          + "  WITH /ND-Imprint DISPLAY ${BT-16-Book};";
      String entity = "WITH " + (named ? bind : "") + "notice.books DISPLAY Book;\n"
          + "  WITH ND-Imprint[Book.imprintName is present] DISPLAY Imprint;\n"
          + "    WITH this DISPLAY ${Book.imprintName};\n"
          + "  WITH ND-Printing DISPLAY ${BT-17-Book};\n"
          + "  WITH /ND-Imprint DISPLAY ${Book.imprintName};";
      assertEquals(entity, EfxTranslator.rewriteTemplate(dependencies, VERSION, source, Notation.ENTITY));
      var canonical = EfxTranslator.rewriteTemplate(dependencies, VERSION, entity, Notation.FIELD);
      assertEquals(entity, EfxTranslator.rewriteTemplate(dependencies, VERSION, canonical, Notation.ENTITY));
    }

    var resolver = new BusinessEntityResolver(symbols);
    assertTrue(resolver.canReadThroughContainer("ND-Book", node("ND-Imprint"), field("BT-16-Book")));
    assertFalse(resolver.canReadThroughContainer("ND-Book", node("ND-Printing"), field("BT-17-Book")));
    for (var imprint : xpath.evaluate("Book/Imprint", notice)) {
      assertBodyAtOccurrence("WITH ND-Imprint SELECT BT-16-Book", "../Imprint/Name", imprint);
    }
    var printing = xpath.evaluateSingle("Book[1]/Printing[1]", notice);
    assertBodyAtOccurrence("WITH ND-Printing SELECT BT-17-Book", "Name", printing);
    assertEquals(2, xpath.evaluate("../Printing/Name", printing).size());
  }

  @Test
  void siblingBranchesCanStartAtNoticeWhenTheirCommonContainerIsUnique() throws Exception {
    var desks = xpath.evaluate("Catalogue/Desk", notice);
    assertEquals(2, desks.size());
    for (var target : List.of(new Example("ND-Shelf", "Shelf", "../Shelf"),
        new Example("BT-18-Shelf", "Shelf.code", "../Shelf/Code"))) {
      String id = target.ids;
      String entity = target.entities;
      String header = "WITH ND-Desk SELECT ";
      assertEquals(header + entity, rewrite(header + id, Notation.ENTITY));
      assertEquals(header + id, rewrite(header + entity, Notation.FIELD));
      assertEquals(header + entity.replace("Shelf", "notice.shelves"), rewrite(header + "/" + id, Notation.ENTITY));
      for (var desk : desks) {
        for (String expression : List.of(id, entity, "/" + id)) {
          assertBodyAtOccurrence(header + expression, target.expectedXPath, desk);
        }
      }
    }
  }

  @Test
  void siblingFieldsCanUseTheirNamedOwnerWhenTheirContainerIsUniquePerOwner() throws Exception {
    String ids = "WITH BT-21-Book SELECT BT-16-Book";
    String entity = "WITH Book.imprintCode SELECT Book.imprintName";
    assertEquals(entity, rewrite(ids, Notation.ENTITY));
    assertEquals(ids, rewrite(entity, Notation.FIELD));
    var codes = xpath.evaluate("Book/Imprint/Code", notice);
    assertEquals(2, codes.size());
    for (var code : codes) {
      assertBodyAtOccurrence(ids, "../Name", code);
      assertBodyAtOccurrence(entity, "../Name", code);
    }
  }

  @Test
  void siblingFieldsOfARepeatedContainerKeepTheirLocalSelection() throws Exception {
    String ids = "WITH BT-22-Book SELECT BT-17-Book";
    String header = "WITH Book.printingCode SELECT ";
    String local = header + "BT-17-Book";
    String anchored = header + "Book.printingName";
    String owner = header + "this.Book.printingName";
    String ownerIds = "WITH BT-22-Book SELECT this.Book.printingName";
    assertEquals(local, rewrite(ids, Notation.ENTITY));
    assertEquals(ids, rewrite(local, Notation.FIELD));
    assertEquals(anchored, rewrite(ownerIds, Notation.ENTITY));
    assertEquals(anchored, rewrite(anchored, Notation.FIELD));
    assertEquals(ownerIds, rewrite(owner, Notation.FIELD));
    var codes = xpath.evaluate("Book[1]/Printing/Code", notice);
    assertEquals(2, codes.size());
    for (var code : codes) {
      assertBodyAtOccurrence(local, "../Name", code);
      assertBodyAtOccurrence(anchored, "../../Printing/Name", code);
      assertBodyAtOccurrence(owner, "../../Printing/Name", code);
      assertBodyAtOccurrence(ownerIds, "../../Printing/Name", code);
    }
  }

  @Test
  void aRepeatedCommonAncestorOrAnUnmodelledXmlElementKeepsTheReadLocal() throws Exception {
    var resolver = new BusinessEntityResolver(symbols);
    assertFalse(resolver.canReadFromNotice(node("ND-Imprint"), field("BT-17-Book")));
    String local = "WITH ND-Imprint SELECT BT-17-Book";
    assertEquals("WITH ND-Imprint SELECT Book.printingName", rewrite(local, Notation.ENTITY));
    for (var imprint : xpath.evaluate("Book/Imprint", notice)) {
      assertBodyAtOccurrence(local, "../Printing/Name", imprint);
    }
    assertEquals(0, xpath.evaluate("../Printing/Name", xpath.evaluateSingle("Book[2]/Imprint", notice)).size());
    assertEquals(2, xpath.evaluate("Book/Printing/Name", notice).size());

    // Both fields list Catalogue as parent in the SDK. Their actual XML parent is a Ticket.
    assertFalse(resolver.canReadFromNotice(field("BT-19-Catalogue"), field("BT-20-Catalogue")));
    String ticket = "WITH BT-19-Catalogue SELECT BT-20-Catalogue";
    assertEquals(ticket, rewrite(ticket, Notation.ENTITY));
    for (var key : xpath.evaluate("Catalogue/Ticket/Key", notice)) {
      assertBodyAtOccurrence(ticket, "../Value", key);
    }
  }

  static List<String> templateFunctions() {
    return List.of("format-number(.price, '0.00')", "format-short(date(.dateText))",
        "format-medium(date(.dateText))", "format-long(date(.dateText))",
        "preferred-language(.title)", "preferred-language-text(.title)");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("templateFunctions")
  void templateFunctionsKeepTheirFieldOperands(String call) throws Exception {
    var ids = "WITH /ND-Book DISPLAY ${" + bookIdentifiers(call) + "};";
    var entities = "WITH notice.books DISPLAY ${" + call + "};";
    assertEquals(entities, EfxTranslator.rewriteTemplate(dependencies, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteTemplate(dependencies, VERSION, entities, Notation.FIELD));
    var expected = Map.of("format-number(.price, '0.00')", "3.00", "format-short(date(.dateText))", "03/05/2024",
        "format-medium(date(.dateText))", "03 May 2024", "format-long(date(.dateText))", "03 May 2024");
    if (expected.containsKey(call)) {
      for (var source : List.of(ids, entities)) {
        var book = xpath.evaluateSingle("Book[1]", notice);
        assertEquals(expected.get(call), xpath.evaluateSingle(compileDisplay(source).value(), book).getStringValue());
      }
    } else {
      // The target renderer supplies the preferred-language functions at display time.
      assertEquals(EfxTranslator.translateTemplate(dependencies, VERSION, ids),
          EfxTranslator.translateTemplate(dependencies, VERSION, entities));
    }
  }

  private record DisplayLoop(String path, Set<Argument> arguments) {}
  private record CompiledDisplay(List<DisplayLoop> loops, String value) {}

  private static CompiledDisplay compileDisplay(String source) throws Exception {
    var loops = new ArrayList<DisplayLoop>();
    var values = new ArrayList<String>();
    var capture = new SdkCorpusDependencyFactory(symbols) {
      @Override
      public MarkupGenerator createMarkupGenerator(String version, String qualifier, TranslatorOptions options) {
        return new MarkupGeneratorMock() {
          @Override
          public Markup renderContextLoop(PathExpression path, Markup body, Set<Argument> arguments) {
            loops.add(new DisplayLoop(path.getScript(), arguments));
            return super.renderContextLoop(path, body, arguments);
          }

          @Override
          public Markup renderVariableExpression(Expression expression, FieldTypes type, TranslatorContext context) {
            values.add(expression.getScript());
            return super.renderVariableExpression(expression, type, context);
          }
        };
      }
    };
    EfxTranslator.translateTemplate(capture, VERSION, source);
    assertEquals(1, values.size());
    return new CompiledDisplay(loops, values.getFirst());
  }

  @Test
  void aFilteredChildViewReadsTheSelectedTagAndItsOwnBook() throws Exception {
    String original = """
        WITH /ND-Book DISPLAY book;
          WITH number:$all = count(BT-2-Book), BT-2-Book[BT-2-Book@languageID == 'ENG'], text:$tag = BT-2-Book DISPLAY ${concat(text($all), '/', BT-1-Book, '/', $tag)};
        """;
    String entity = """
        WITH notice.books DISPLAY book;
          WITH number:$all = count(Book.tags), .tags[@languageID == 'ENG'], text:$tag = this DISPLAY ${concat(text($all), '/', Book.identifier, '/', $tag)};
        """;
    String canonical = original
        .replace("BT-2-Book@languageID", "@languageID");
    assertEquals(entity, EfxTranslator.rewriteTemplate(dependencies, VERSION, original, Notation.ENTITY));
    assertEquals(canonical, EfxTranslator.rewriteTemplate(dependencies, VERSION, entity, Notation.FIELD));
    assertEquals(entity, EfxTranslator.rewriteTemplate(dependencies, VERSION, canonical, Notation.ENTITY));
    var output = EfxTranslator.translateTemplate(dependencies, VERSION, original);
    for (String view : List.of(original, entity, canonical)) {
      assertEquals(output, EfxTranslator.translateTemplate(dependencies, VERSION, view), view);
      var compiled = compileDisplay(view);
      var loops = compiled.loops();
      assertEquals(2, loops.size());
      var outer = loops.stream().filter(loop -> loop.path().startsWith("/")).findFirst().orElseThrow();
      var inner = loops.stream().filter(loop -> !loop.path().startsWith("/")).findFirst().orElseThrow();
      var compiler = processor.newXPathCompiler();
      for (var argument : inner.arguments()) {
        compiler.declareVariable(new QName(argument.getName()));
      }
      var display = compiler.compile(compiled.value()).load();
      var rendered = new ArrayList<String>();
      for (var book : xpath.evaluate(outer.path(), notice)) {
        for (var tag : xpath.evaluate(inner.path(), book)) {
          display.setContextItem(tag);
          for (var argument : inner.arguments()) {
            display.setVariable(new QName(argument.getName()), xpath.evaluate(argument.getValue(), tag));
          }
          rendered.add(display.evaluateSingle().getStringValue());
        }
      }
      assertEquals(List.of("3/B1/red", "3/B2/red"), rendered, view);
    }
  }

  @Test
  void otherwiseChecksItsOwnImplicitSubjectOnTheSameBook() throws Exception {
    String ids = """
        ---- STAGE 1a ----
        WITH /ND-Book
          WHEN BT-3-Book < 5 ASSERT NOT REPEATED AS ERROR R-K7P-M2Q FOR BT-2-Book IN 1;
          OTHERWISE ASSERT IS NOT EMPTY AS ERROR R-K7P-M2R FOR BT-5-Book IN 1;
        """;
    String entities = """
        ---- STAGE 1a ----
        WITH notice.books
          WHEN .price < 5 ASSERT NOT REPEATED AS ERROR R-K7P-M2Q FOR .tags IN 1;
          OTHERWISE ASSERT IS NOT EMPTY AS ERROR R-K7P-M2R FOR .title IN 1;
        """;
    assertEquals(entities, EfxTranslator.rewriteRules(dependencies, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteRules(dependencies, VERSION, entities, Notation.FIELD));
    for (String source : List.of(ids, entities)) {
      String schema = EfxTranslator.translateRules(dependencies, VERSION, source).get("static/validation-stage-1a.sch");
      var pattern = processor.newDocumentBuilder().build(new StreamSource(new StringReader(schema)));
      assertBookRule(pattern, "R-K7P-M2Q", "ND-Book_BT-2-Book", List.of(false, true, true));
      assertBookRule(pattern, "R-K7P-M2R", "ND-Book_BT-5-Book", List.of(true, true, false));
    }
  }

  private static void assertBookRule(XdmNode pattern, String id, String diagnostic, List<Boolean> expected)
      throws Exception {
    var assertion = xpath.evaluateSingle("//sch:assert[@id='" + id + "']", pattern);
    assertEquals(diagnostic, xpath.evaluateSingle("@diagnostics", assertion).getStringValue());
    var books = xpath.evaluate(xpath.evaluateSingle("../@context", assertion).getStringValue(), notice);
    assertEquals(xpath.evaluate("Book", notice).stream().toList(), books.stream().toList());
    var test = xpath.compile(xpath.evaluateSingle("@test", assertion).getStringValue()).load();
    var outcomes = new ArrayList<Boolean>();
    for (var book : books) {
      test.setContextItem(book);
      outcomes.add(test.effectiveBooleanValue());
    }
    assertEquals(expected, outcomes, id);
  }

  @Test
  void ruleUsesItsDeclaredContextAndNamesTheDiagnosticField() throws Exception {
    String ids = "---- STAGE 1a ----\nWITH /ND-Book\n    ASSERT BT-3-Book > 4 AS ERROR R-K7P-M2Q FOR BT-3-Book IN 1;";
    String entities = "---- STAGE 1a ----\nWITH notice.books\n    ASSERT .price > 4 AS ERROR R-K7P-M2Q FOR .price IN 1;";
    assertEquals(entities, EfxTranslator.rewriteRules(dependencies, VERSION, ids, Notation.ENTITY));
    assertEquals(ids, EfxTranslator.rewriteRules(dependencies, VERSION, entities, Notation.FIELD));
    for (var source : List.of(ids, entities)) {
      var patterns = EfxTranslator.translateRules(dependencies, VERSION, source);
      var pattern = processor.newDocumentBuilder().build(
          new StreamSource(new StringReader(patterns.get("static/validation-stage-1a.sch"))));
      assertBookRule(pattern, "R-K7P-M2Q", "ND-Book_BT-3-Book", List.of(false, true, true));
    }
  }

  @ParameterizedTest
  @CsvSource({
      ".price:publicationDate,                       , :publicationDate",
      "BT-3-Book:justificationCode,                  , :justificationCode",
      ".authorReference:identifier,        :identifier,",
      ".authorReference.identifier,                  ,",
      ".authorReference:identifier:publicationDate, :identifier, :publicationDate",
      "this:identifier:justificationDescription,    :identifier, :justificationDescription",
      ".authorReference:identifier@schemeName,      :identifier,",
      ".authorReference:identifier[of 'A2'][at 1],  :identifier,"
  })
  void linkedPropertiesHaveOneInterpretation(String expression, String onReference, String onField) {
    var parser = parser("WITH Book COMPUTE " + expression);
    parser.setProfile(true);
    parser.getInterpreter().setPredictionMode(PredictionMode.LL_EXACT_AMBIG_DETECTION);
    var tree = parser.singleExpression();
    assertEquals(onReference == null ? List.of() : List.of(onReference),
        Trees.findAllRuleNodes(tree, EfxParser.RULE_entityReferenceProperty).stream().map(ParseTree::getText).toList());
    assertEquals(onField == null ? List.of() : List.of(onField),
        Trees.findAllRuleNodes(tree, EfxParser.RULE_linkedFieldProperty).stream().map(ParseTree::getText).toList());
    assertTrue(Arrays.stream(parser.getParseInfo().getDecisionInfo()).allMatch(d -> d.ambiguities.isEmpty()));
  }

  @Test
  void theCurrentNoticeAndContextAreDistinctFromEntityNames() {
    var examples = Map.of(
        "notice.lots", EfxParser.CurrentNoticeContext.class,
        "Notice.lots", EfxParser.EntityNameContext.class,
        "Lot.identifier", EfxParser.EntityNameContext.class,
        "this.lots", EfxParser.CurrentContextContext.class);
    examples.forEach((source, expected) -> {
      var expression = parser("WITH notice COMPUTE " + source).singleExpression().expression();
      var reference = ((EfxParser.ReferenceExpressionContext) expression).reference().baseReference().referenceInEntityNotation();
      assertEquals(expected, reference.unqualifiedReferenceInEntityNotation().getChild(0).getClass(), source);
    });
  }

  @Test
  void aBaseReferenceCanContainQualifiersBeforeTheLastMember() {
    var tree = parser("WITH notice SELECT Book[at 2].price@currencyID").singleExpression();
    var base = tree.selection.reference().attributeReference().baseReference();
    assertEquals("Book[at2].price", base.getText());
    var entity = base.referenceInEntityNotation();
    var qualified = entity.qualifiedReferenceInEntityNotation();
    assertEquals("Book", qualified.unqualifiedReferenceInEntityNotation().getText());
    assertEquals("2", qualified.qualifier(0).indexer().position.getText());
    assertEquals("price", entity.memberPath().names.getFirst().getText());
  }

  @Test
  void memberNamesKeepTheirLocationsAndExcludeTheStoredIdentifier() {
    String source = "WITH Book.price SELECT this.Book.authorReference:identifier";
    var entity = parser(source).singleExpression().selection.reference().baseReference().referenceInEntityNotation();
    var path = entity.unqualifiedReferenceInEntityNotation().memberPath();
    assertEquals(List.of("Book", "authorReference"), path.names.stream().map(name -> name.getText()).toList());
    assertEquals(source.lastIndexOf("Book"), path.names.getFirst().getStartIndex());
    assertEquals(source.indexOf("authorReference"), path.names.getLast().getStartIndex());
    assertEquals(":identifier", path.entityReferenceProperty().getText());
  }

  @Test
  void navigationEndsAtTheTargetFieldBeforeItsLinkedProperty() {
    var expression = parser("WITH notice COMPUTE /BT-4-Book[at 1] -> BT-7-Author:publicationDate[at 2]")
        .singleExpression().expression();
    var qualified = (EfxParser.QualifiedExpressionContext) expression;
    var read = (EfxParser.ReferenceExpressionContext) qualified.expression();
    var field = read.reference().linkedFieldReference();
    var absolute = field.baseReference().referenceInFieldNotation();
    assertEquals("/", absolute.Slash().getText());
    var navigation = absolute.navigation();
    var operand = navigation.navigationOperand(0);
    assertEquals("BT-4-Book", operand.source.getText());
    assertEquals("1", operand.qualifier(0).indexer().position.getText());
    assertEquals("BT-7-Author", navigation.target.getText());
    assertEquals(navigation.target, navigation.stop);
    assertEquals(":publicationDate", field.linkedFieldProperty().getText());
    assertEquals("2", qualified.qualifier().indexer().position.getText());
  }

  @ParameterizedTest
  @ValueSource(strings = {"BT-1-Book", "BT-3-Book:publicationDate", "BT-4-Book[at 1] -> BT-7-Author", "ND-Book"})
  void aVariableSuppliesTheStartingContextOfADataElement(String target) {
    var parser = parser("WITH ND-Root COMPUTE $c::" + target);
    parser.setProfile(true);
    parser.getInterpreter().setPredictionMode(PredictionMode.LL_EXACT_AMBIG_DETECTION);
    var expression = (EfxParser.ReferenceExpressionContext) parser.singleExpression().expression();
    var read = expression.reference();
    var base = read.baseReference() == null ? read.linkedFieldReference().baseReference() : read.baseReference();
    var reference = base.referenceInFieldNotation();
    assertEquals("$c", reference.variableReference().getText());
    assertEquals("$c::" + target.replace(" ", ""), expression.getText());
    if (reference.navigation() == null) {
      assertEquals(target.split(":")[0], reference.id.getText());
    }
    assertTrue(Arrays.stream(parser.getParseInfo().getDecisionInfo()).allMatch(d -> d.ambiguities.isEmpty()));
  }

  @Test
  void theVariableSuppliesTheFieldAndNodeContextForEachBook() throws Exception {
    var start = "WITH ND-Root COMPUTE for context:$b in ND-Book return ";
    var currency = start + "$b::BT-3-Book@currencyID";
    assertResult(currency, "('EUR', 'GBP')", notice);
    assertResult(start + "count($b::ND-Edition)", "(2, 0, 0)", notice);
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    assertEquals(Set.of("ND-Book", "BT-3-Book-Currency"), extractor.extractDependencies(currency));
    assertResult(start + "$b::ND-Edition@currencyID", "Book/Edition/@currencyID", notice);
  }

  @Test
  void rawValueAcceptsAFieldHeldByAVariable() throws Exception {
    var start = "WITH notice COMPUTE for context:$x in Book return ";
    assertResult(start + "$x.price:rawValue", "('3', '5', '7')", notice);
    assertResult(start + "$x::BT-3-Book:rawValue", "('3', '5', '7')", notice);
    assertThrows(TypeMismatchException.class, () -> EfxTranslator.translateExpression(dependencies, VERSION, start + "$x:rawValue"));
    assertResult("WITH notice COMPUTE for context:$x in Book.price return $x:rawValue", "('3', '5', '7')", notice);
    assertResult("WITH notice COMPUTE for context:$x in Book.price return $x@currencyID", "('EUR','GBP')", notice);
    assertResult("WITH notice COMPUTE for context:$x in Book return $x@id", "Book/@id", notice);
    EfxTranslator.translateTemplate(dependencies, VERSION, "WITH context:$x = Book.price DISPLAY ${$x:rawValue};");
  }

  @Test
  void contextVariablesKeepTheSelectedOccurrenceThroughAnotherIterator() throws Exception {
    assertResult("WITH notice COMPUTE for context:$book in Book[at 2], context:$same in $book "
        + "return $same.identifier", "'B2'", notice);
    assertResult("WITH notice COMPUTE for context:$price in Book.price, context:$copy in $price "
        + "return $copy:rawValue", "('3', '5', '7')", notice);
    assertResult("WITH notice COMPUTE for context:$book in Book return count($book[.price > 4])",
        "(0, 1, 1)", notice);
    assertResult("WITH notice SELECT Book[some context:$p in .price, context:$copy in $p satisfies $copy > 4]",
        "Book[Price > 4]", notice);
  }

  @Test
  void aContextVariableCanSupplyAnotherLineOrInitialiseAnotherVariable() throws Exception {
    String start = "WITH context:$book = Book[at 2] DISPLAY Book;\n  WITH ";
    for (String line : List.of("$book DISPLAY ${.identifier};", "context:$same = $book DISPLAY ${$same.identifier};")) {
      String source = start + line;
      var compiled = compileDisplay(source);
      assertTrue(compiled.loops().stream().anyMatch(loop -> loop.path().equals("$book")), source);
      var ids = EfxTranslator.rewriteTemplate(dependencies, VERSION, source, Notation.FIELD);
      assertEquals(EfxTranslator.translateTemplate(dependencies, VERSION, source),
          EfxTranslator.translateTemplate(dependencies, VERSION, ids));
    }
  }

  @Test
  void valueVariablesCannotEstablishAContext() {
    String start = "WITH notice, text:$title = 'Title' DISPLAY Book;\n  WITH ";
    for (String reference : List.of("$title", "context:$copy = $title")) {
      var error = assertThrows(InvalidIdentifierException.class, () -> EfxTranslator.translateTemplate(
          dependencies, VERSION, start + reference + " DISPLAY invalid;"));
      assertEquals(InvalidIdentifierException.ErrorCode.NOT_A_CONTEXT_VARIABLE, error.getErrorCode());
      assertTrue(error.getMessage().contains("Variable '$title' is not a context variable."), error.getMessage());
    }
    var iterator = assertThrows(InvalidIdentifierException.class, () -> EfxTranslator.translateExpression(
        dependencies, VERSION, "WITH notice COMPUTE for text:$title in ['Title'], context:$x in $title return $x"));
    assertEquals(InvalidIdentifierException.ErrorCode.NOT_A_CONTEXT_VARIABLE, iterator.getErrorCode());
    for (String source : List.of("WITH notice, text:$title SELECT $title", "WITH $title, text:$title SELECT Book")) {
      var error = assertThrows(InvalidIdentifierException.class,
          () -> EfxTranslator.translateExpression(dependencies, VERSION, source, "'Title'"));
      assertEquals(InvalidIdentifierException.ErrorCode.NOT_A_CONTEXT_VARIABLE, error.getErrorCode());
      assertTrue(error.getMessage().contains("Parameter '$title' is not a context variable."), source);
    }
  }

  @Test
  void anAttributeCanBeReadDirectlyOrThroughTheVariableHoldingItsNode() throws Exception {
    var document = processor.newDocumentBuilder().build(new StreamSource(new StringReader(
        "<Notice><Book edition='first'/><Book edition='second'/></Notice>")));
    var root = xpath.evaluateSingle("/*", document);
    assertResult("WITH notice SELECT Book[at 2]@edition", "Book[2]/@edition", root);
    assertResult("WITH notice COMPUTE for context:$book in Book return $book@edition",
        "('first', 'second')", root);
    assertBodyAtOccurrence("WITH Book COMPUTE @edition", "'first'", xpath.evaluateSingle("Book[1]", root));
  }

  @Test
  void theAttributeAndItsOwnerCanBeSelectedBeforeFollowingTheLink(@TempDir Path sdk) throws Exception {
    // Only the first book has a date. Make it the disclosure date for the currency of that book.
    FileUtils.copyDirectory(Path.of(this.getClass().getResource("ReferenceRewriteGrammarTest/sdk").toURI()).toFile(), sdk.toFile());
    var file = sdk.resolve("2.0/fields/fwd/fields.json").toFile();
    var mapper = new ObjectMapper();
    var metadata = mapper.readTree(file).asObject();
    metadata.putObject("specialPurpose").put("disclosureDate", "BT-24-Book");
    metadata.get("fields").asArray().valueStream().filter(field -> field.get("id").asString().equals("BT-3-Book-Currency"))
        .findFirst().orElseThrow().asObject().putObject("disclosureControl").put("groupId", "currency");
    mapper.writeValue(file, metadata);
    var resolver = new SdkSymbolResolver(VERSION, sdk);
    var deps = new SdkCorpusDependencyFactory(resolver);
    var extractor = new EfxComputeDependencyExtractor(resolver, ThrowingErrorListener.INSTANCE);
    for (var field : List.of("Book.price", "BT-3-Book")) {
      String start = "WITH notice COMPUTE " + field;
      for (int position : List.of(1, 2)) {
        for (String selection : List.of("[at " + position + "]@currencyID[at 1]", "@currencyID[at " + position + "]")) {
          var source = start + selection + ":publicationDate";
          var path = EfxTranslator.translateExpression(deps, VERSION, source);
          assertEquals(position == 1 ? List.of("2024-05-03") : List.of(),
              xpath.evaluate(path, notice).stream().map(XdmItem::getStringValue).toList(), source);
        }
      }
      assertEquals(Set.of("ND-Book", "BT-3-Book-Currency", "BT-24-Book"),
          extractor.extractDependencies(start + "@currencyID[at 1]:publicationDate"));
      assertEquals(Set.of("ND-Book", "BT-1-Book", "BT-3-Book-Currency", "BT-24-Book"),
          extractor.extractDependencies(start + "[BT-1-Book == 'B2']@currencyID:publicationDate"));
      assertEquals(Set.of("ND-Book", "BT-3-Book", "BT-3-Book-Currency", "BT-24-Book"),
          extractor.extractDependencies(start + "[at 1]@currencyID:publicationDate"));
    }
  }

  @Test
  void aNodeRemainsANodeWithAnyPrefix() {
    for (var prefix : List.of("", "/", "$c::")) {
      var node = prefix + "ND-Book";
      var selection = parser("WITH notice SELECT " + node).singleExpression().selection;
      var ids = selection.reference().baseReference().referenceInFieldNotation();
      assertEquals(node, ids.getText());
      assertEquals("ND-Book", ids.id.getText());
      if (!prefix.isEmpty()) {
        // A mention cannot have a context override, even when it names a field.
        assertThrows(ParseCancellationException.class,
            () -> parser("WITH notice COMPUTE " + node + ":isWithholdable").singleExpression(), node);
      }
      var context = prefix.startsWith("$") ? "WITH context:$c = notice " : "WITH notice ";
      for (String use : List.of("UNLESS MASKED " + node + " DISPLAY a: b;",
          "DISPLAY #{{" + node + "}};", "DISPLAY ${" + node + "[at 1]:isMasked};")) {
        var error = assertThrows(TypeMismatchException.class,
            () -> EfxTranslator.translateTemplate(dependencies, VERSION, context + use), use);
        assertTrue(error.getMessage().contains("field reference"), error.getMessage());
      }
      if (!prefix.startsWith("$")) {
        var error = assertThrows(TypeMismatchException.class, () -> EfxTranslator.translateTemplate(dependencies, VERSION,
            "LET $entries INDEX " + node + " BY 'book';\nWITH notice DISPLAY a;"));
        assertTrue(error.getMessage().contains("field reference"), error.getMessage());
      }
    }
  }

  @Test
  void attributesUseTheSameNameWithAnExplicitOrImplicitSubject() {
    for (var subject : List.of("", "this", "BT-3-Book", "Book.price", "ND-Book", "$b", "$b::BT-3-Book[at 1]")) {
      var parser = parser("WITH BT-3-Book COMPUTE " + subject + "@currencyID");
      parser.setProfile(true);
      parser.getInterpreter().setPredictionMode(PredictionMode.LL_EXACT_AMBIG_DETECTION);
      var expression = (EfxParser.ReferenceExpressionContext) parser.singleExpression().expression();
      var read = expression.reference().attributeReference();
      assertEquals("currencyID", read.attribute().name.getText());
      assertEquals(subject.replace(" ", "") + "@currencyID", read.getText());
      assertTrue(Arrays.stream(parser.getParseInfo().getDecisionInfo()).allMatch(d -> d.ambiguities.isEmpty()));
    }
  }

  @Test
  void examplesExerciseEveryExpressionAlternativeAndSelectionKind() {
    Set<Class<?>> expressions = new HashSet<>();
    Set<Class<?>> selections = new HashSet<>();
    for (var example : examples()) {
      for (var source : List.of(example.ids, example.entities)) {
        collect(parser(source).singleExpression(), expressions, selections);
      }
    }
    collect(parser("WITH Book.price[at 1]:publicationDate SELECT this").singleExpression(), expressions, selections);
    collect(parser("WITH notice COMPUTE ?total()").singleExpression(), expressions, selections);
    collect(parser(ID_VIEW).templateFile(), expressions, selections);
    collect(parser(ENTITY_VIEW).templateFile(), expressions, selections);
    collect(parser("WITH context:$book = Book DISPLAY Book;\n  WITH $book::BT-1-Book DISPLAY $value;")
        .templateFile(), expressions, selections);
    var alternatives = Arrays.stream(EfxParser.class.getDeclaredClasses())
        .filter(type -> type.getSuperclass() == EfxParser.ExpressionContext.class).collect(Collectors.toSet());
    assertEquals(alternatives, expressions);
    var selectionKinds = Arrays.stream(EfxParser.ReferenceContext.class.getDeclaredMethods())
        .filter(method -> method.getParameterCount() == 0)
        .map(method -> method.getReturnType()).filter(ParserRuleContext.class::isAssignableFrom)
        .collect(Collectors.toSet());
    assertEquals(selectionKinds, selections);
  }

  @Test
  void examplesExerciseEveryBuiltInFunctionAlternative() throws Exception {
    var families = Set.of(EfxParser.BooleanFunctionContext.class, EfxParser.NumericFunctionContext.class,
        EfxParser.StringFunctionContext.class, EfxParser.DateFunctionContext.class, EfxParser.TimeFunctionContext.class,
        EfxParser.DateTimeFunctionContext.class, EfxParser.DurationFunctionContext.class, EfxParser.SequenceFunctionContext.class);
    Set<Class<?>> expected = Arrays.stream(EfxParser.class.getDeclaredClasses())
        .filter(type -> families.contains(type.getSuperclass())).collect(Collectors.toSet());
    Set<Class<?>> seen = new HashSet<>();
    for (var example : bookExpressions()) {
      collectFunctions(parser(example.entities).singleExpression(), seen);
    }
    for (var call : templateFunctions()) {
      collectFunctions(parser("WITH notice.books DISPLAY ${" + call + "};").templateFile(), seen);
    }
    assertEquals(expected, seen);
  }

  private static void collectFunctions(ParseTree tree, Set<Class<?>> seen) {
    if (tree instanceof EfxParser.BuiltInFunctionInvocationContext) {
      seen.add(tree.getChild(0).getClass());
    }
    for (int i = 0; i < tree.getChildCount(); i++) {
      collectFunctions(tree.getChild(i), seen);
    }
  }

  private static EfxParser parser(String source) {
    return TranslatorListener.parserOf(new EfxErrorReportingLexer(CharStreams.fromString(source)), ThrowingErrorListener.INSTANCE);
  }

  private static void collect(ParseTree tree, Set<Class<?>> expressions, Set<Class<?>> selections) {
    if (tree instanceof EfxParser.ExpressionContext) {
      expressions.add(tree.getClass());
    } else if (tree instanceof EfxParser.ReferenceContext) {
      selections.add(tree.getChild(0).getClass());
    }
    for (int i = 0; i < tree.getChildCount(); i++) {
      collect(tree.getChild(i), expressions, selections);
    }
  }
}
