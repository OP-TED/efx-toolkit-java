/*
 * Copyright 2023 European Union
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
package eu.europa.ted.efx.sdk1.xpath;

import java.util.Set;

import eu.europa.ted.eforms.sdk.component.SdkComponent;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.eforms.xpath.XPathInfo;
import eu.europa.ted.eforms.xpath.XPathProcessor;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.model.expressions.Expression;
import eu.europa.ted.efx.model.expressions.PathExpression;
import eu.europa.ted.efx.model.expressions.Precedence;
import eu.europa.ted.efx.model.expressions.scalar.BooleanExpression;
import eu.europa.ted.efx.model.expressions.scalar.NodePath;
import eu.europa.ted.efx.model.expressions.scalar.NumericExpression;
import eu.europa.ted.efx.model.expressions.scalar.StringExpression;
import eu.europa.ted.efx.model.expressions.scalar.StringLiteral;
import eu.europa.ted.efx.model.types.EfxDataType;
import eu.europa.ted.efx.xpath.XPathScriptGenerator;

@SdkComponent(versions = {"1"}, componentType = SdkComponentType.SCRIPT_GENERATOR)
public class XPathScriptGeneratorV1 extends XPathScriptGenerator {

    /** The variables that SDK 1 XPath named without the prefix "__" before 2.0.0-alpha.10. */
    private static final Set<String> NAMES_WITHOUT_PREFIX =
        Set.of("F", "T", "x", "y", "n", "v", "L1", "L2");

    public XPathScriptGeneratorV1(TranslatorOptions translatorOptions) {
        super(translatorOptions);
    }

    /**
     * SDK 1 keeps comparing durations by adding them to the current date, so that its generated
     * output does not change.
     */
    @Override
    protected String momentForDurationComparison() {
        return "current-date()";
    }

    /**
     * SDK 1 does not add the parentheses that the precedence of an operand's place requires, so
     * that its generated output does not change. The XPath then applies its own precedence, which
     * is what the authors of the SDK 1 templates and rules relied on. In EFX-1, "or" binds more
     * tightly than "and", and both bind more tightly than a comparison of two booleans or an "in"
     * after a boolean; in XPath, it is the other way round. Parentheses that the expression itself
     * contains are kept.
     *
     * <p>This holds even where the XPath is then not valid, such as for {@code 1 == 1 == TRUE}:
     * the precedence of an expression is that of the EFX-1 expression, which is not always how
     * XPath reads the script written without parentheses, so adding parentheses there could change
     * the result of XPath that was valid before.</p>
     */
    @Override
    protected String operandScript(final Expression operand, final Precedence required) {
        return operand.getScript();
    }

    /**
     * SDK 1 keeps the names that its translations have always given to the variables of their
     * own XPath, without the prefix "__", so that its generated output does not change. The
     * variables that already had the prefix before 2.0.0-alpha.10 keep it.
     */
    @Override
    protected String ownVariable(final String name) {
        return NAMES_WITHOUT_PREFIX.contains(name) ? "$" + name : super.ownVariable(name);
    }

    /**
     * SDK 1 keeps using an indicator field's element as its value, as before TEDEFO-5328, so that
     * its generated output does not change.
     */
    @Override
    public PathExpression composeFieldValueReference(final PathExpression fieldReference) {
        if (fieldReference.is(EfxDataType.Boolean.class)) {
            return fieldReference;
        }
        return super.composeFieldValueReference(fieldReference);
    }

    /**
     * EFX 1 makes the owning element relative to the context before appending the attribute.
     * This preserves {@code ./@listName} on that element and {@code ../@listName} on the
     * attribute itself, including in SDKs that have no field ID for the owner.
     */
    @Override
    public PathExpression contextualizeAttributePath(final PathExpression absolutePath,
            final PathExpression contextPath) {
        final XPathInfo attribute = XPathProcessor.parse(absolutePath.getScript());
        // Only an abbreviated @ step needs the EFX 1 spelling. A resolver may use attribute::name.
        if (!attribute.isAttribute()) {
            return this.contextualizePath(absolutePath, contextPath);
        }
        final NodePath element = new NodePath(attribute.getPathToLastElement());
        return this.composeFieldAttributeReference(this.contextualizePath(element, contextPath),
                attribute.getAttributeName(), absolutePath.getClass());
    }

    /**
     * SDK 1 keeps translating a presence condition as the path alone, so that its generated output
     * does not change.
     */
    @Override
    public BooleanExpression composeExistsCondition(final PathExpression reference) {
        return Expression.from(reference, BooleanExpression.class);
    }

    @SuppressWarnings("removal")
    @Override
    public PathExpression composeFieldReferenceWithAxis(final PathExpression fieldReference,
        final String axis) {
        String resultXPath = XPathProcessor.addAxis(axis, fieldReference.getScript());
        return Expression.instantiate(resultXPath, fieldReference.getClass());
    }

    @Override
    public StringExpression composeToStringConversion(NumericExpression number) {
        String formatString = this.translatorOptions.getDecimalFormat().adaptFormatString("0.##########");
        return new StringExpression("format-number(" + number.getScript() + ", '" + formatString + "')");
    }

    /**
     * Preserved V1 behavior: pass EFX string literal through as-is without converting
     * escape sequences to XPath format.
     */
    @Override
    public StringLiteral getStringLiteralEquivalent(String literal) {
        return new StringLiteral(literal);
    }

    /**
     * Preserved V1 behavior: pass EFX pattern literal through as-is without converting
     * escape sequences to XPath format.
     */
    @Override
    public BooleanExpression composePatternMatchCondition(StringExpression expression,
        String pattern) {
        return new BooleanExpression(
            String.format("fn:matches(normalize-space(%s), %s)", expression.getScript(), pattern));
    }

    /***
     * Retrieves the value of a multilingual text field in the "preferred" language.
     * Preferred language is the first language among the languages listed in the
     * translator options for which a text value is available in the field.
     *
     * This is a workaround for a limitation of EFX 1: the language cannot be selected
     * explicitly by the template author, so template translation applies this
     * implicitly to every multilingual field it renders. In EFX 2 the selection is
     * done explicitly, by calling a function designed to perform this task.
     *
     * If the reference already comes with a predicate that filters by @languageID,
     * then the template author has already pinned a language and the value is
     * retrieved as-is.
     */
    @Override
    public StringExpression getTextInPreferredLanguage(final PathExpression fieldReference) {
        final XPathInfo xpathInfo = XPathProcessor.parse(fieldReference.getScript());
        if (xpathInfo.hasPredicate("@languageID")) {
            // The value reference is a PathExpression, which is not a StringExpression and cannot
            // be returned as such. Only the generated script matters here: the caller re-creates
            // the expression using the type of the field reference it started from.
            return Expression.from(super.composeFieldValueReference(fieldReference),
                StringExpression.class);
        }
        return super.getTextInPreferredLanguage(fieldReference);
    }

    @SuppressWarnings("removal")
    @Override
    public PathExpression composeExternalReference(StringExpression externalReference) {
        return new NodePath(
            "fn:doc(concat($urlPrefix, " + externalReference.getScript() + "))");
    }

    @SuppressWarnings("removal")
    @Override
    public PathExpression composeFieldInExternalReference(PathExpression externalReference,
        PathExpression fieldReference) {
        return Expression.instantiate(operandScript(externalReference, Precedence.PRIMARY) + fieldReference.getScript(), fieldReference.getClass());
    }
}
