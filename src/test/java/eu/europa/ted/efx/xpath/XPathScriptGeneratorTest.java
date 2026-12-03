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
package eu.europa.ted.efx.xpath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import eu.europa.ted.efx.EfxTranslatorOptions;
import eu.europa.ted.efx.model.expressions.Expression;
import eu.europa.ted.efx.model.expressions.Precedence;
import eu.europa.ted.efx.model.expressions.scalar.BooleanExpression;
import eu.europa.ted.efx.model.expressions.scalar.NodePath;
import eu.europa.ted.efx.model.expressions.scalar.NumericExpression;
import eu.europa.ted.efx.model.expressions.scalar.StringExpression;
import eu.europa.ted.efx.model.expressions.scalar.StringPath;
import eu.europa.ted.efx.model.expressions.sequence.BooleanSequencePath;
import eu.europa.ted.efx.model.expressions.sequence.NodeSequencePath;
import eu.europa.ted.efx.model.expressions.sequence.SequencePath;
import eu.europa.ted.efx.sdk1.xpath.XPathScriptGeneratorV1;

/**
 * A path that the generator composes from a {@code for} expression keeps the precedence of the
 * {@code for}, so that a predicate, an index or a path step after it applies to the whole
 * sequence. The EFX-1 generator otherwise writes its operands as it always has.
 */
class XPathScriptGeneratorTest {

  private final XPathScriptGenerator generator =
      new XPathScriptGenerator(EfxTranslatorOptions.DEFAULT);

  /** A {@code for} expression that returns each element {@code n} of the root, as a sequence of nodes. */
  private NodeSequencePath loop() {
    return this.generator.composeForExpression(
        this.generator.composeIteratorList(List.of(this.generator.composeIteratorExpression(
            new NodePath("$x"), new NodeSequencePath("/*/n")))),
        new NodePath("$x"), NodeSequencePath.class);
  }

  @Test
  void testPredicateAfterAForExpression() {
    assertEquals("(for $x in /*/n return $x)[true()]",
        this.generator.composeNodeReferenceWithPredicate(this.loop(),
            new BooleanExpression("true()")).getScript());
    assertEquals("(for $x in /*/n return $x)[true()]",
        this.generator.composeFieldReferenceWithPredicate(this.loop(),
            new BooleanExpression("true()")).getScript());
  }

  @Test
  void testFieldInExternalReferenceAfterAForExpression() {
    assertEquals("(for $x in /*/n return $x)/a",
        new XPathScriptGeneratorV1(EfxTranslatorOptions.DEFAULT)
            .composeFieldInExternalReference(this.loop(), new StringPath("/a")).getScript());
  }

  @Test
  void testSdk1KeepsTheGroupingOfXPath() {
    final XPathScriptGeneratorV1 v1 = new XPathScriptGeneratorV1(EfxTranslatorOptions.DEFAULT);
    // EFX-1 reads "a and b == false" as "(a and b) == false", but SDK 1 has always written the
    // XPath without parentheses, which XPath reads as "a and (b = false())".
    assertEquals("a and b = false()",
        v1.composeComparisonOperation(
            v1.composeLogicalAnd(new BooleanExpression("a"), new BooleanExpression("b")), "==",
            new BooleanExpression("false()")).getScript());
  }

  @Test
  void testSdk1KeepsTheNamesOfItsVariables() {
    final XPathScriptGeneratorV1 v1 = new XPathScriptGeneratorV1(EfxTranslatorOptions.DEFAULT);
    assertEquals("count(for $x in a, $y in /*/b[. = $x] return $y) = 1",
        v1.composeUniqueValueCondition(new NodePath("a"), new NodeSequencePath("/*/b")).getScript());
    // Before 2.0.0-alpha.10, the variables of repeat already had the prefix.
    assertTrue(v1.composeRepeatFunction(new StringExpression("'a'"), new NumericExpression("2"))
        .getScript().contains("$__s"));
  }

  @Test
  void testSdk1PresenceOfAForExpression() {
    final XPathScriptGeneratorV1 v1 = new XPathScriptGeneratorV1(EfxTranslatorOptions.DEFAULT);
    assertEquals("true() and (for $x in /*/n return $x)",
        v1.composeLogicalAnd(new BooleanExpression("true()"),
            v1.composeExistsCondition(this.loop())).getScript());
  }

  @Test
  void testSdk1IndicatorValueOfAForExpression() {
    final XPathScriptGeneratorV1 v1 = new XPathScriptGeneratorV1(EfxTranslatorOptions.DEFAULT);
    assertEquals(Precedence.PREFIX, v1.composeFieldValueReference(
        Expression.from(this.loop(), BooleanSequencePath.class)).getPrecedence());
  }

  @Test
  void testConversionKeepsThePrecedence() {
    final SequencePath converted = this.loop().asScalar().asSequence();
    assertEquals(Precedence.PREFIX, converted.getPrecedence());
    assertEquals("(for $x in /*/n return $x)[1]", this.generator
        .composeIndexer(converted, new NumericExpression("1"), NodePath.class).getScript());
  }
}
