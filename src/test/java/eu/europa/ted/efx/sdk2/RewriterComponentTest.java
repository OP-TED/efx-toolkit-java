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

import static eu.europa.ted.efx.model.references.Notation.ENTITY;
import static eu.europa.ted.efx.model.references.Notation.FIELD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import eu.europa.ted.eforms.sdk.SdkSymbolResolver;
import eu.europa.ted.eforms.sdk.component.SdkComponent;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.efx.EfxTranslator;
import eu.europa.ted.efx.EfxTranslatorOptions;
import eu.europa.ted.efx.component.EfxTranslatorFactory;
import eu.europa.ted.efx.exceptions.TranslatorConfigurationException;
import eu.europa.ted.efx.interfaces.EfxExpressionRewriter;
import eu.europa.ted.efx.interfaces.EfxExpressionTranslator;
import eu.europa.ted.efx.interfaces.EfxRulesTranslator;
import eu.europa.ted.efx.interfaces.EfxTemplateTranslator;
import eu.europa.ted.efx.interfaces.MarkupGenerator;
import eu.europa.ted.efx.interfaces.ScriptGenerator;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.interfaces.ValidatorGenerator;
import eu.europa.ted.efx.model.references.Notation;

class RewriterComponentTest {
  private static final String VERSION = "eforms-sdk-2.0";
  private static final TranslatorOptions OPTIONS = EfxTranslatorOptions.DEFAULT;
  private static SymbolResolver symbols;

  @BeforeAll
  static void loadSdk() throws Exception {
    var sdk = SdkCorpus.unpack(VERSION, Path.of("target", "rewriter-component-test", "sdk"));
    symbols = new SdkSymbolResolver(VERSION, sdk.getSdkRoot());
  }

  @Test
  void translatorsDoNotAdvertiseSourceRewriting() {
    for (var type : List.of(EfxExpressionTranslator.class, EfxRulesTranslator.class,
        EfxTemplateTranslator.class, EfxExpressionTranslatorV2.class, EfxRulesTranslatorV2.class,
        EfxTemplateTranslatorV2.class)) {
      assertFalse(Arrays.stream(type.getMethods()).anyMatch(method ->
          method.getName().startsWith("rewrite") || method.getName().startsWith("simplify")), type.getName());
    }
  }

  @Test
  void unsupportedVersionsAndQualifiersAreRejectedBeforeLoadingDependencies() {
    var unused = new SdkCorpusDependencyFactory(symbols) {
      @Override
      public SymbolResolver createSymbolResolver(String version, String qualifier) {
        throw new AssertionError("Unexpected SDK lookup for " + version + " / " + qualifier);
      }
    };
    assertThrows(UnsupportedOperationException.class,
        () -> EfxTranslator.rewriteExpression(unused, "1.0", "WITH ND-Lot SELECT BT-137-Lot", ENTITY));
    assertThrows(UnsupportedOperationException.class,
        () -> EfxTranslatorFactory.getEfxTemplateRewriter("1.0", unused, OPTIONS));
    assertThrows(UnsupportedOperationException.class,
        () -> EfxTranslatorFactory.getEfxRulesRewriter("1.0", unused, OPTIONS));
    assertThrows(IllegalArgumentException.class,
        () -> EfxTranslatorFactory.getEfxExpressionRewriter(VERSION, null, unused));
    assertThrows(IllegalArgumentException.class,
        () -> EfxTranslatorFactory.getEfxExpressionRewriter(VERSION, "missing", unused));
    assertThrows(IllegalArgumentException.class,
        () -> EfxTranslatorFactory.getEfxRulesRewriter(VERSION, "missing", unused, OPTIONS));
    assertThrows(IllegalArgumentException.class,
        () -> EfxTranslatorFactory.getEfxTemplateRewriter(VERSION, "missing", unused, OPTIONS));
  }

  @SdkComponent(versions = {"2"}, componentType = SdkComponentType.EFX_EXPRESSION_REWRITER,
      qualifier = "rewrite-only")
  public static final class CustomRewriter implements EfxExpressionRewriter {
    public CustomRewriter(SymbolResolver resolver, BaseErrorListener errors) {
      assertEquals(symbols, resolver);
    }

    @Override public String rewriteExpression(String source, Notation notation) {
      return "rewrite " + notation + " " + source;
    }

    @Override public String simplifyExpression(String source, Notation notation) {
      return "simplify " + notation + " " + source;
    }
  }

  @Test
  void theQualifierSelectsARewriterIndependentlyOfAnyTranslator() throws Exception {
    var factory = new SdkCorpusDependencyFactory(symbols) {
      @Override
      public SymbolResolver createSymbolResolver(String version, String qualifier) {
        assertEquals(VERSION, version);
        assertEquals("rewrite-only", qualifier);
        return symbols;
      }

      @Override
      public ScriptGenerator createScriptGenerator(String version, String qualifier, TranslatorOptions options) {
        throw new AssertionError("Standalone rewriting needs no output generator");
      }
    };
    var custom = EfxTranslatorFactory.getEfxExpressionRewriter(VERSION, "rewrite-only", factory);
    assertEquals("rewrite FIELD input", custom.rewriteExpression("input", FIELD));
    assertEquals("simplify ENTITY input", custom.simplifyExpression("input", ENTITY));
  }

  @Test
  void theExpressionRewriterKeepsSimplificationOptIn() throws Exception {
    var factory = new SdkCorpusDependencyFactory(symbols) {
      @Override
      public ScriptGenerator createScriptGenerator(String version, String qualifier, TranslatorOptions options) {
        throw new AssertionError("An expression rewriter must not request a script generator");
      }
    };
    var rewriter = EfxTranslatorFactory.getEfxExpressionRewriter(VERSION, factory);
    var input = "WITH ND-Root COMPUTE BT-500-Organization-Company[OPT-200-Organization-Company == 'ORG-0002']";
    var simplified = "WITH notice COMPUTE Organisation[of 'ORG-0002'].name";
    assertEquals(simplified, rewriter.simplifyExpression(input, ENTITY));
    var rewritten = rewriter.rewriteExpression(input, ENTITY);
    assertFalse(rewritten.contains("[of "), rewritten);
    assertEquals(input, rewriter.rewriteExpression(rewritten, FIELD));
    assertEquals(rewritten, EfxTranslator.rewriteExpression(factory, VERSION, input, ENTITY));
  }

  @Test
  void fileRewritersUseTheCallerResolverAndNeverRenderOutput(@TempDir Path directory) throws Exception {
    var factory = new SdkCorpusDependencyFactory(symbols) {
      @Override
      public MarkupGenerator createMarkupGenerator(String version, String qualifier, TranslatorOptions options) {
        throw new AssertionError("Rewriting must not render a template");
      }

      @Override
      public ValidatorGenerator createValidatorGenerator(String version, String qualifier, TranslatorOptions options) {
        throw new AssertionError("Rewriting must not generate Schematron");
      }
    };
    var include = "#include \"declarations.efx\"\r\n";
    var options = TranslatorOptions.withResolver(OPTIONS, path -> {
      assertEquals("declarations.efx", path);
      return "LET text:$label = 'test';\n";
    });
    var rules = EfxTranslatorFactory.getEfxRulesRewriter(VERSION, factory, options);
    var templates = EfxTranslatorFactory.getEfxTemplateRewriter(VERSION, factory, options);
    var rule = include + "--- STAGE 1a ---\r\nWITH notice ASSERT IS NOT PRESENT AS ERROR R-AAA-111 FOR notice.lots IN 1;";
    var ruleIds = rule.replace("WITH notice", "WITH ND-Root").replace("FOR notice.lots", "FOR ND-Lot");
    var view = include + "WITH Lot DISPLAY ${.identifier};";
    var viewIds = include + "WITH ND-Lot DISPLAY ${BT-137-Lot};";
    var file = directory.resolve("input.efx");
    for (int pass = 0; pass < 2; pass++) {
      Files.writeString(file, rule);
      assertEquals(ruleIds, rules.rewriteRules(file, FIELD));
      assertEquals(ruleIds, rules.simplifyRules(file, FIELD));
      assertEquals(ruleIds, EfxTranslator.rewriteRules(factory, VERSION, rule, FIELD, options));
      assertEquals(rule, Files.readString(file));
      Files.writeString(file, view);
      assertEquals(viewIds, templates.rewriteTemplate(file, FIELD));
      assertEquals(viewIds, templates.simplifyTemplate(file, FIELD));
      assertEquals(viewIds, EfxTranslator.rewriteTemplate(factory, VERSION, view, FIELD, options));
      assertEquals(view, Files.readString(file));
    }
  }

  @Test
  void simplifyingAFileResolvesItsSiblingIncludeAgainAfterATypeFilter(@TempDir Path directory)
      throws Exception {
    var factory = new SdkCorpusDependencyFactory(symbols);
    var templates = EfxTranslatorFactory.getEfxTemplateRewriter(VERSION, factory, OPTIONS);
    var include = directory.resolve("declarations.efx");
    var declaration = "LET text:$caption = 'Buyer';\n";
    Files.writeString(include, declaration);
    var source = """
        #include "declarations.efx"
        WITH ND-Organization, text:$saved = OPT-200-Organization-Company DISPLAY Org;
          WITH ND-Organization DISPLAY Organisations;
            WITH ND-Organization[$saved in OPT-300-Procedure-Buyer] DISPLAY ${$caption};
              WITH OPP-050-Organization DISPLAY Flag;
        """;
    var file = Files.writeString(directory.resolve("view.efx"), source);
    var simple = templates.simplifyTemplate(file, ENTITY);
    assertTrue(simple.startsWith("#include \"declarations.efx\"\n"), simple);
    assertTrue(simple.contains("WITH this[is BuyerOrganisation] DISPLAY ${$caption};"), simple);
    assertTrue(simple.contains("WITH .isGroupLead DISPLAY Flag;"), simple);
    assertFalse(templates.rewriteTemplate(file, ENTITY).contains("[is BuyerOrganisation]"));
    assertEquals(source, Files.readString(file));
    assertEquals(declaration, Files.readString(include));
    assertThrows(TranslatorConfigurationException.class, () -> templates.simplifyTemplate(source, ENTITY));
    assertThrows(TranslatorConfigurationException.class, () -> EfxTranslator.rewriteRules(factory,
        VERSION, "#include \"declarations.efx\"\n", ENTITY));
  }

  @Test
  void aNonThrowingListenerReceivesSyntaxErrorsWithoutPartialEdits() throws Exception {
    var messages = new java.util.ArrayList<String>();
    var factory = new SdkCorpusDependencyFactory(symbols) {
      @Override
      public BaseErrorListener createErrorListener() {
        return new BaseErrorListener() {
          @Override
          public void syntaxError(Recognizer<?, ?> recognizer, Object symbol, int line, int column,
              String message, RecognitionException error) {
            messages.add(message);
          }
        };
      }
    };
    var expressions = EfxTranslatorFactory.getEfxExpressionRewriter(VERSION, factory);
    String invalid = "WITH ND-Lot COMPUTE (";
    assertEquals(invalid, expressions.rewriteExpression(invalid, ENTITY));
    assertFalse(messages.isEmpty());
    messages.clear();
    var templates = EfxTranslatorFactory.getEfxTemplateRewriter(VERSION, factory, OPTIONS);
    String incomplete = "WITH ND-Lot DISPLAY ${BT-137-Lot";
    assertEquals(incomplete, templates.simplifyTemplate(incomplete, ENTITY));
    assertFalse(messages.isEmpty());
    assertEquals("WITH ND-Lot DISPLAY ${BT-137-Lot};",
        templates.rewriteTemplate("WITH Lot DISPLAY ${.identifier};", FIELD));
  }
}
