/*
 * Copyright 2025 European Union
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
package eu.europa.ted.efx.exceptions;

import java.util.List;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;

import eu.europa.ted.efx.model.identifiers.DynamicFunction;
import eu.europa.ted.efx.model.templates.FormatOptions.FormatStyle;
import eu.europa.ted.efx.model.types.EfxDataType;
import eu.europa.ted.efx.model.types.EfxTypeTokenLookup;
import eu.europa.ted.efx.model.types.FieldTypes;

/**
 * Exception thrown when an EFX construct is used incorrectly, such as referencing
 * a non-withholdable field for privacy properties, or calling a template-only
 * function in an expression or validation rule.
 */
public class InvalidUsageException extends EfxCompilationException {

    public enum ErrorCode {
        SHORTHAND_REQUIRES_CODE_OR_INDICATOR,
        SHORTHAND_REQUIRES_FIELD_CONTEXT,
        SHORTHAND_REQUIRES_CONTEXT,
        LABEL_REQUIRES_FIELD,
        LABEL_REQUIRES_NODE,
        LABEL_REQUIRES_INDICATOR,
        INVALID_SYMBOLIC_ASSET_ID,
        UNKNOWN_SHORTHAND_LABEL_TYPE,
        INVALID_NOTICE_SUBTYPE_RANGE_ORDER,
        ATTRIBUTE_ON_ATTRIBUTE,
        FIELD_NOT_WITHHOLDABLE,
        TEMPLATE_ONLY_FUNCTION,
        UNSUPPORTED_REGEX_CONSTRUCT,
        CIRCULAR_INCLUDE,
        EMPTY_RULES_FILE,
        DYNAMIC_FUNCTION_OUTSIDE_RULE,
        INVALID_ENDPOINT_NAME,
        DECIMALS_NOT_APPLICABLE,
        STYLE_NOT_APPLICABLE,
        UNIT_FOR_LIST,
        NO_UNIT_NOT_APPLICABLE,
        OUTLINE_NUMBER_TOO_LARGE,
        TAG_RESERVED,
        NAVIGATION_ADDRESS_GIVEN_TWICE,
        NAVIGATION_HEADING_WITHOUT_TAG,
        HYPERLINK_IN_NAVIGATION_HEADING,
        NAVIGATION_ENTRY_WITHOUT_HEADING,
        RECURSIVE_TEMPLATE_INVOCATION,
        LINES_NESTED_IN_INVOCATION,
        LINES_NESTED_IN_HEADER_PART,
        BETWEEN_BOUNDS_NOT_IN_ORDER,
        DATE_TIME_NEEDS_DATE_OR_TIME_FIELD,
        DATE_OR_TIME_FIELD_NOT_PAIRED,
        DATE_TIME_API_PARAMETER
    }

    private static final String SHORTHAND_REQUIRES_CODE_OR_INDICATOR = "'%s' needs a field of type 'code' or 'indicator', but '%s' is of type '%s'.";
    private static final String INVALID_SYMBOLIC_ASSET_ID = "Invalid label reference '%s'. Expected a field or node ID or an entity path.";
    private static final String UNKNOWN_SHORTHAND_LABEL_TYPE = "Unknown shorthand label type '%s'. Use #{asset-type|label-type|asset-id} for a custom label, or #{{field}} for the label of a field value.";
    private static final String LABEL_REQUIRES_FIELD = "The label requires a field, but '%s' refers to a node.";
    private static final String LABEL_REQUIRES_NODE = "The label requires a node, but '%s' refers to a field.";
    private static final String LABEL_REQUIRES_INDICATOR = "An indicator label requires an indicator field, but '%s' has type '%s'.";
    private static final String SHORTHAND_REQUIRES_FIELD_CONTEXT = "'%s' can only be used when the context is a field.";
    private static final String INVALID_NOTICE_SUBTYPE_RANGE_ORDER = "Notice subtype range '%s-%s' is not in ascending order.";
    private static final String ATTRIBUTE_ON_ATTRIBUTE = "Cannot read '%s' from field '%s' because it already represents an attribute.";
    private static final String FIELD_NOT_WITHHOLDABLE = "Field '%s' is always published and cannot be withheld from publication.";
    private static final String TEMPLATE_ONLY_FUNCTION = "%s can only be used in templates, not in expressions or validation rules.";
    private static final String UNSUPPORTED_REGEX_CONSTRUCT = "Invalid regex pattern %s at position %d: %s";
    private static final String CIRCULAR_INCLUDE = "Circular #include: %s.";
    private static final String EMPTY_RULES_FILE = "Rules file must contain at least one validation stage.";
    private static final String DYNAMIC_FUNCTION_OUTSIDE_RULE = "%s can only be called inline within a rule expression (ASSERT/REPORT). Use 'LET dynamic : $var = ?%s(...)' to declare a dynamic variable at this scope.";
    private static final String INVALID_ENDPOINT_NAME = "Endpoint name '%s' is not valid. Endpoint names must start with a letter and contain only letters, digits, hyphens, and underscores.";
    private static final String DECIMALS_NOT_APPLICABLE = "Format option '%d' cannot format a value of type '%s': it is for a number or a duration.";
    private static final String STYLE_NOT_APPLICABLE = "Format option '%s' cannot format a value of type '%s': it is for a date, a time or a date-time.";
    private static final String UNIT_FOR_LIST = "A unit can only be displayed with a single value. Add no-unit to display the values without their unit.";
    private static final String NO_UNIT_NOT_APPLICABLE = "Format option 'no-unit' cannot format a value of type '%s': it is for an amount, a measure or a duration.";
    private static final String OUTLINE_NUMBER_TOO_LARGE = "Outline number '%s' is too large: the largest is %d.";
    private static final String TAG_RESERVED = "'%1$s' cannot be a tag: '#%1$s' starts an include directive.";
    private static final String NAVIGATION_ADDRESS_GIVEN_TWICE = "Another heading displayed for the same element has the navigation address '%s'. Give the two headings different numbers or tags, or place them under different headings.";
    private static final String NAVIGATION_HEADING_WITHOUT_TAG = "A heading of the navigation section needs an outline number or a tag, as in '#notice-info', to name the heading it links to.";
    private static final String HYPERLINK_IN_NAVIGATION_HEADING = "A heading of the navigation section cannot display a hyperlink block, because what it displays is the link to its heading in the main section.";
    private static final String NAVIGATION_ENTRY_WITHOUT_HEADING = "No heading of the main section, or of a template it invokes, has the navigation address '%s' of this navigation entry, so it has no heading to link to.";
    private static final String LINES_NESTED_IN_INVOCATION = "A line that invokes a template cannot have nested lines.";
    private static final String LINES_NESTED_IN_HEADER_PART = "A line that displays a part of the header, such as #TITLE, cannot have nested lines.";
    private static final String RECURSIVE_TEMPLATE_INVOCATION = "Template '%s' invokes itself, directly or through other templates. A template cannot be invoked recursively.";
    private static final String DATE_TIME_NEEDS_DATE_OR_TIME_FIELD = "':dateTime' needs a date field or a time field, but '%s' is of type '%s'.";
    private static final String DATE_OR_TIME_FIELD_NOT_PAIRED = "Field '%s' has no %s field paired with it, so ':dateTime' has nothing to join it with.";
    private static final String DATE_TIME_API_PARAMETER = "%s cannot be a date-time: the API that a dynamic function calls takes no date-time values.";
    private static final String BETWEEN_BOUNDS_NOT_IN_ORDER = "The lower bound %s of BETWEEN is greater than its upper bound %s, so this semantic assertion can never be satisfied. Write the lower bound first.";

    private final ErrorCode errorCode;

    private InvalidUsageException(ErrorCode errorCode, String template, Object... args) {
        super(template, args);
        this.errorCode = errorCode;
    }

    private InvalidUsageException(ErrorCode errorCode, ParserRuleContext ctx, String template, Object... args) {
        super(ctx, template, args);
        this.errorCode = errorCode;
    }

    private InvalidUsageException(ErrorCode errorCode, Token token, String template, Object... args) {
        super(token, template, args);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return this.errorCode;
    }

    public static InvalidUsageException shorthandRequiresCodeOrIndicator(ParserRuleContext ctx, String fieldName, String fieldType) {
        return indirectLabelRequiresCodeOrIndicator(ctx, "#{" + fieldName + "}", fieldName, fieldType);
    }

    public static InvalidUsageException indirectLabelRequiresCodeOrIndicator(ParserRuleContext ctx,
            String label, String fieldName, String fieldType) {
        return new InvalidUsageException(ErrorCode.SHORTHAND_REQUIRES_CODE_OR_INDICATOR, ctx,
                SHORTHAND_REQUIRES_CODE_OR_INDICATOR, label, fieldName, fieldType);
    }

    public static InvalidUsageException invalidSymbolicAssetId(Token id) {
        return new InvalidUsageException(ErrorCode.INVALID_SYMBOLIC_ASSET_ID, id, INVALID_SYMBOLIC_ASSET_ID, id.getText());
    }

    public static InvalidUsageException shorthandRequiresContext(ParserRuleContext ctx) {
        return new InvalidUsageException(ErrorCode.SHORTHAND_REQUIRES_CONTEXT, ctx,
                "A contextual label needs a field or node context. Name the asset explicitly.");
    }

    public static InvalidUsageException unknownShorthandLabelType(Token type) {
        return new InvalidUsageException(ErrorCode.UNKNOWN_SHORTHAND_LABEL_TYPE, type, UNKNOWN_SHORTHAND_LABEL_TYPE, type.getText());
    }

    public static InvalidUsageException labelRequiresField(ParserRuleContext ctx, String name) {
        return new InvalidUsageException(ErrorCode.LABEL_REQUIRES_FIELD, ctx, LABEL_REQUIRES_FIELD, name);
    }

    public static InvalidUsageException labelRequiresNode(ParserRuleContext ctx, String name) {
        return new InvalidUsageException(ErrorCode.LABEL_REQUIRES_NODE, ctx, LABEL_REQUIRES_NODE, name);
    }

    public static InvalidUsageException labelRequiresIndicator(ParserRuleContext ctx, String name, String type) {
        return new InvalidUsageException(ErrorCode.LABEL_REQUIRES_INDICATOR, ctx, LABEL_REQUIRES_INDICATOR, name, type);
    }

    public static InvalidUsageException shorthandRequiresFieldContext(ParserRuleContext ctx, String shorthandType) {
        return new InvalidUsageException(ErrorCode.SHORTHAND_REQUIRES_FIELD_CONTEXT, ctx, SHORTHAND_REQUIRES_FIELD_CONTEXT, shorthandType);
    }

    public static InvalidUsageException invalidNoticeSubtypeRangeOrder(String start, String end) {
        return new InvalidUsageException(ErrorCode.INVALID_NOTICE_SUBTYPE_RANGE_ORDER, INVALID_NOTICE_SUBTYPE_RANGE_ORDER, start, end);
    }

    public static InvalidUsageException attributeOnAttribute(ParserRuleContext attribute, String fieldId) {
        return new InvalidUsageException(ErrorCode.ATTRIBUTE_ON_ATTRIBUTE, attribute, ATTRIBUTE_ON_ATTRIBUTE,
                attribute.getText(), fieldId);
    }

    public static InvalidUsageException fieldNotWithholdable(ParserRuleContext ctx, String fieldId) {
        return new InvalidUsageException(ErrorCode.FIELD_NOT_WITHHOLDABLE, ctx, FIELD_NOT_WITHHOLDABLE, fieldId);
    }

    /**
     * A call, outside a template, of a built-in that only templates can call.
     *
     * @param ctx the call
     * @param call how the error names the call, as a type error does: "Function 'format-short'",
     *        or "Operator ':preferredLanguage'" after a field
     * @return the exception
     */
    public static InvalidUsageException templateOnlyFunction(ParserRuleContext ctx, String call) {
        return new InvalidUsageException(ErrorCode.TEMPLATE_ONLY_FUNCTION, ctx, TEMPLATE_ONLY_FUNCTION, call);
    }

    public static InvalidUsageException unsupportedRegexConstruct(String pattern, int position, String reason) {
        return new InvalidUsageException(ErrorCode.UNSUPPORTED_REGEX_CONSTRUCT, UNSUPPORTED_REGEX_CONSTRUCT, pattern, position, reason);
    }

    /**
     * @param cycle the files that include each other in a circle, from the first one back to it
     * @return the error, which names each file of the circle
     */
    public static InvalidUsageException circularInclude(List<String> cycle) {
        final StringBuilder includes = new StringBuilder("'").append(cycle.get(0))
            .append("' includes '").append(cycle.get(1)).append('\'');
        for (final String path : cycle.subList(2, cycle.size())) {
            includes.append(", which includes '").append(path).append('\'');
        }
        return new InvalidUsageException(ErrorCode.CIRCULAR_INCLUDE, CIRCULAR_INCLUDE, includes);
    }

    public static InvalidUsageException emptyRulesFile() {
        return new InvalidUsageException(ErrorCode.EMPTY_RULES_FILE, EMPTY_RULES_FILE);
    }

    /**
     * A dynamic function called outside the expression of a rule. The message names the function
     * as an error names it, such as "Function '?check'", and shows how to call it there.
     *
     * @param ctx the call
     * @param function the function called
     * @return the exception
     */
    public static InvalidUsageException dynamicFunctionOutsideRule(ParserRuleContext ctx,
            DynamicFunction function) {
        return new InvalidUsageException(ErrorCode.DYNAMIC_FUNCTION_OUTSIDE_RULE, ctx,
                DYNAMIC_FUNCTION_OUTSIDE_RULE, function.describe(), function.name);
    }

    public static InvalidUsageException invalidEndpointName(ParserRuleContext ctx, String endpointName) {
        return new InvalidUsageException(ErrorCode.INVALID_ENDPOINT_NAME, ctx, INVALID_ENDPOINT_NAME, endpointName);
    }

    /**
     * A number of decimals given to a value that is neither a number nor a duration.
     *
     * @param ctx the expression block
     * @param decimals the number of decimals given
     * @param type the type of the value
     * @return the exception
     */
    public static InvalidUsageException decimalsNotApplicable(ParserRuleContext ctx, int decimals,
            Class<? extends EfxDataType> type) {
        return new InvalidUsageException(ErrorCode.DECIMALS_NOT_APPLICABLE, ctx, DECIMALS_NOT_APPLICABLE, decimals,
                EfxTypeTokenLookup.nameOf(type));
    }

    /**
     * A style given to a value that is neither a date nor a time.
     *
     * @param ctx the expression block
     * @param style the style given
     * @param type the type of the value
     * @return the exception
     */
    public static InvalidUsageException styleNotApplicable(ParserRuleContext ctx, FormatStyle style,
            Class<? extends EfxDataType> type) {
        return new InvalidUsageException(ErrorCode.STYLE_NOT_APPLICABLE, ctx, STYLE_NOT_APPLICABLE, style.getName(),
                EfxTypeTokenLookup.nameOf(type));
    }

    public static InvalidUsageException unitForList(ParserRuleContext ctx) {
        return new InvalidUsageException(ErrorCode.UNIT_FOR_LIST, ctx, UNIT_FOR_LIST);
    }

    /**
     * No-unit given to a value that has no unit.
     *
     * @param ctx the expression block
     * @param type the type of the value
     * @return the exception
     */
    public static InvalidUsageException noUnitNotApplicable(ParserRuleContext ctx, Class<? extends EfxDataType> type) {
        return new InvalidUsageException(ErrorCode.NO_UNIT_NOT_APPLICABLE, ctx, NO_UNIT_NOT_APPLICABLE,
                EfxTypeTokenLookup.nameOf(type));
    }

    /**
     * An outline number, at the start of a template line, larger than the largest {@code int}.
     *
     * @param outlineNumber the token of the outline number, where the error is placed
     * @param number the outline number as written
     * @return the exception
     */
    public static InvalidUsageException outlineNumberTooLarge(Token outlineNumber, String number) {
        return new InvalidUsageException(ErrorCode.OUTLINE_NUMBER_TOO_LARGE, outlineNumber, OUTLINE_NUMBER_TOO_LARGE, number, Integer.MAX_VALUE);
    }

    /**
     * A tag that cannot be written after the '#' of a template line, because it would start a
     * directive, as 'include' does.
     *
     * @param marker the token of the tag, where the error is placed
     * @param tag the tag, without its '#'
     * @return the exception
     */
    /**
     * A line nested in a line that invokes a template: the template takes the place of that line, so
     * nothing can be nested in it.
     */
    public static InvalidUsageException linesNestedInInvocation(Token line) {
        return new InvalidUsageException(ErrorCode.LINES_NESTED_IN_INVOCATION, line, LINES_NESTED_IN_INVOCATION);
    }

    /**
     * A line nested in a line that displays a part of the header: the part is what that line
     * displays, and nothing else.
     */
    public static InvalidUsageException linesNestedInHeaderPart(Token line) {
        return new InvalidUsageException(ErrorCode.LINES_NESTED_IN_HEADER_PART, line, LINES_NESTED_IN_HEADER_PART);
    }

    public static InvalidUsageException tagReserved(Token marker, String tag) {
        return new InvalidUsageException(ErrorCode.TAG_RESERVED, marker, TAG_RESERVED, tag);
    }

    /**
     * Two headings that can be displayed for the same element with the same navigation address, so
     * that a navigation entry with this address cannot tell them apart.
     *
     * @param marker the token of the marker of the second heading, where the error is placed
     * @param address the navigation address, as "1_details"
     * @return the exception
     */
    public static InvalidUsageException navigationAddressGivenTwice(Token marker, String address) {
        return new InvalidUsageException(ErrorCode.NAVIGATION_ADDRESS_GIVEN_TWICE, marker, NAVIGATION_ADDRESS_GIVEN_TWICE, address);
    }

    /**
     * A heading of the navigation section that starts with a '#' without a tag, so that it names no
     * heading to link to.
     *
     * @param marker the token of the '#', where the error is placed
     * @return the exception
     */
    public static InvalidUsageException navigationHeadingWithoutTag(Token marker) {
        return new InvalidUsageException(ErrorCode.NAVIGATION_HEADING_WITHOUT_TAG, marker, NAVIGATION_HEADING_WITHOUT_TAG);
    }

    /**
     * A hyperlink block in a heading of the navigation section, which is itself the link to its
     * heading, so that the hyperlink would be a link inside a link; or the invocation of a template
     * that displays one.
     *
     * @param marker the token of the marker of the heading, where the error is placed
     * @return the exception
     */
    public static InvalidUsageException hyperlinkInNavigationHeading(Token marker) {
        return new InvalidUsageException(ErrorCode.HYPERLINK_IN_NAVIGATION_HEADING, marker, HYPERLINK_IN_NAVIGATION_HEADING);
    }

    /**
     * A heading of the navigation section whose navigation address no heading of the main section,
     * or of a template that the main section invokes, has.
     *
     * @param marker the token of the marker of the heading, where the error is placed
     * @param address the navigation address of the heading, as "1_details"
     * @return the exception
     */
    public static InvalidUsageException navigationEntryWithoutHeading(Token marker, String address) {
        return new InvalidUsageException(ErrorCode.NAVIGATION_ENTRY_WITHOUT_HEADING, marker, NAVIGATION_ENTRY_WITHOUT_HEADING, address);
    }

    /**
     * A template that invokes itself, directly or through other templates.
     *
     * @param invocation the token where the invocation that closes the circle starts
     * @param template the name of the template
     * @return the exception
     */
    public static InvalidUsageException recursiveTemplateInvocation(Token invocation, String template) {
        return new InvalidUsageException(ErrorCode.RECURSIVE_TEMPLATE_INVOCATION, invocation, RECURSIVE_TEMPLATE_INVOCATION, template);
    }

    /**
     * A semantic assertion written with BETWEEN whose first number, the lower bound, is greater
     * than its second number, the upper bound, so that nothing can satisfy it.
     *
     * @param between the token of BETWEEN, where the error is placed
     * @param lower the lower bound, as it is written
     * @param upper the upper bound, as it is written
     * @return the exception
     */
    public static InvalidUsageException betweenBoundsNotInOrder(Token between, String lower, String upper) {
        return new InvalidUsageException(ErrorCode.BETWEEN_BOUNDS_NOT_IN_ORDER, between, BETWEEN_BOUNDS_NOT_IN_ORDER, lower, upper);
    }

    /**
     * {@code :dateTime} after a field that is neither a date field nor a time field.
     *
     * @param ctx the field followed by the property, where the error is placed
     * @param fieldId the field
     * @param fieldType the type of the field
     * @return the exception
     */
    public static InvalidUsageException dateTimeNeedsDateOrTimeField(ParserRuleContext ctx, String fieldId,
            String fieldType) {
        return new InvalidUsageException(ErrorCode.DATE_TIME_NEEDS_DATE_OR_TIME_FIELD, ctx,
                DATE_TIME_NEEDS_DATE_OR_TIME_FIELD, fieldId, fieldType);
    }

    /**
     * {@code :dateTime} after a date field that the SDK pairs with no time field, or after a time
     * field that it pairs with no date field.
     *
     * @param ctx the field followed by the property, where the error is placed
     * @param fieldId the field
     * @param missing the type of the field that is missing: date or time
     * @return the exception
     */
    public static InvalidUsageException dateOrTimeFieldNotPaired(ParserRuleContext ctx, String fieldId,
            FieldTypes missing) {
        return new InvalidUsageException(ErrorCode.DATE_OR_TIME_FIELD_NOT_PAIRED, ctx,
                DATE_OR_TIME_FIELD_NOT_PAIRED, fieldId, missing.getName());
    }

    /**
     * A parameter of a dynamic function declared as a date-time: the API it calls receives text,
     * numbers, indicators, dates, times and durations only.
     *
     * @param ctx the declaration of the parameter, where the error is placed
     * @param parameter the parameter as an error names it, such as "Parameter '$p'"
     * @return the exception
     */
    public static InvalidUsageException dateTimeApiParameter(ParserRuleContext ctx, String parameter) {
        return new InvalidUsageException(ErrorCode.DATE_TIME_API_PARAMETER, ctx,
                DATE_TIME_API_PARAMETER, parameter);
    }
}
