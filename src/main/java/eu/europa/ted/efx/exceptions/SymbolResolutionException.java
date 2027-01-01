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

import org.antlr.v4.runtime.ParserRuleContext;

/**
 * Exception thrown when symbol resolution fails during EFX template processing.
 * This includes unknown fields, nodes, codelists, or other symbol lookup failures.
 */
public class SymbolResolutionException extends EfxCompilationException {

    public enum ErrorCode {
        UNKNOWN_SYMBOL,
        UNKNOWN_CODELIST,
        NO_CODELIST_FOR_FIELD,
        NO_ATTRIBUTE_FOR_FIELD,
        ROOT_NODE_NOT_FOUND,
        UNKNOWN_NOTICE_SUBTYPE,
        BUSINESS_ENTITIES_UNAVAILABLE,
        NO_INSTANCE_IDENTIFIER,
        UNANCHORED_BUSINESS_ENTITY,
        INVALID_STRUCTURAL_PARENT,
        INVALID_ROLE_FILTER,
        MEMBER_OF_PRIMITIVE,
        UNRESOLVED_BUSINESS_ENTITY_PATH,
        AMBIGUOUS_BUSINESS_ENTITY_PATH
    }

    private static final String UNKNOWN_SYMBOL = "Unknown symbol '%s'.";
    private static final String UNKNOWN_CODELIST = "Unknown codelist '%s'.";
    private static final String NO_CODELIST_FOR_FIELD = "Field '%s' is not associated with a codelist.";
    private static final String NO_ATTRIBUTE_FOR_FIELD = "Field '%s' has no attribute field for the supplementary component of its data type.";
    private static final String ROOT_NODE_NOT_FOUND = "Could not find the root node. Check that node metadata is loaded correctly.";
    private static final String UNKNOWN_NOTICE_SUBTYPE = "Unknown notice subtype '%s'.";
    private static final String UNKNOWN_NOTICE_SUBTYPE_IN_RANGE = "Unknown notice subtype '%s' in range '%s'.";

    private final ErrorCode errorCode;
    private int parentHop;

    /** One-based index of the structural hop where resolution stopped. */
    public int getParentHop() {
        return this.parentHop;
    }

    public SymbolResolutionException atParentHop(int hop) {
        this.parentHop = hop;
        return this;
    }

    private SymbolResolutionException(ErrorCode errorCode, String template, Object... args) {
        super(template, args);
        this.errorCode = errorCode;
    }

    private SymbolResolutionException(ErrorCode errorCode, ParserRuleContext ctx, String template, Object... args) {
        super(ctx, template, args);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return this.errorCode;
    }

    public static SymbolResolutionException unknownCodelist(String codelistId) {
        return new SymbolResolutionException(ErrorCode.UNKNOWN_CODELIST, UNKNOWN_CODELIST, codelistId);
    }

    public static SymbolResolutionException unknownSymbol(String symbol) {
        return new SymbolResolutionException(ErrorCode.UNKNOWN_SYMBOL, UNKNOWN_SYMBOL, symbol);
    }

    public static SymbolResolutionException businessEntitiesUnavailable() {
        return new SymbolResolutionException(ErrorCode.BUSINESS_ENTITIES_UNAVAILABLE,
                "The symbol resolver has no business entity metadata.");
    }

    public static SymbolResolutionException businessEntitiesUnavailable(InstantiationException cause) {
        var failure = new SymbolResolutionException(ErrorCode.BUSINESS_ENTITIES_UNAVAILABLE,
                "Cannot load SDK business entity metadata. %s", cause.getMessage());
        failure.initCause(cause);
        return failure;
    }

    public static SymbolResolutionException noInstanceIdentifier(String collection) {
        return new SymbolResolutionException(ErrorCode.NO_INSTANCE_IDENTIFIER,
                "Selection by identity requires an entity with a local SDK identifier or an SDK reference field. Check '%s'.", collection);
    }

    public static SymbolResolutionException unanchoredBusinessEntity(String type) {
        return new SymbolResolutionException(ErrorCode.UNANCHORED_BUSINESS_ENTITY,
                "Entity '%s' has no SDK node anchor. Reach it through a property of an anchored entity.", type);
    }

    public static SymbolResolutionException referenceTypeRequired(String property, java.util.List<String> targets) {
        var choices = targets.stream().map(type -> property + "[is " + type + "]").toList();
        return new SymbolResolutionException(ErrorCode.UNRESOLVED_BUSINESS_ENTITY_PATH,
                "Choose the target of '%s' with %s. Use %s:identifier to read the stored identifier.",
                property, String.join(" or ", choices), property);
    }

    public static SymbolResolutionException invalidRoleFilter(String subject, String type) {
        return new SymbolResolutionException(ErrorCode.INVALID_ROLE_FILTER,
                "Cannot establish entity type '%s' on the selected occurrence of '%s'.", type, subject);
    }

    public static SymbolResolutionException memberOfPrimitive(String field, String member) {
        return new SymbolResolutionException(ErrorCode.MEMBER_OF_PRIMITIVE,
                "Field '%s' has no member '%s'. Name the owning entity before reading its properties.", field, member);
    }

    public static SymbolResolutionException wrongStructuralOwner(String context, String expected) {
        return new SymbolResolutionException(ErrorCode.INVALID_STRUCTURAL_PARENT,
                "'%s' has no immediate structural owner of type '%s' in this context.", context, expected);
    }

    /** Keep the SDK condition's error as the cause so the caller can locate the field in its own source. */
    public static SymbolResolutionException inWithholdingCondition(String fieldId, SymbolResolutionException cause) {
        var error = new SymbolResolutionException(cause.getErrorCode(),
                "Cannot resolve the withholding condition of field '%s'. %s", fieldId, cause.getMessage());
        error.initCause(cause);
        return error;
    }

    public static SymbolResolutionException missingOwnerOccurrence(String type) {
        return new SymbolResolutionException(ErrorCode.INVALID_STRUCTURAL_PARENT,
                "The occurrence of '%s' from which this inherited property was selected is unavailable.", type);
    }

    public static SymbolResolutionException nodeInNavigation(String node) {
        return new SymbolResolutionException(ErrorCode.UNRESOLVED_BUSINESS_ENTITY_PATH,
                "Operator '->' requires a field on both sides. '%s' is a node.", node);
    }

    public static SymbolResolutionException unresolvedBusinessEntityPath(String path) {
        return new SymbolResolutionException(ErrorCode.UNRESOLVED_BUSINESS_ENTITY_PATH,
                "Cannot resolve business entity path '%s' to a field or node in the SDK.", path);
    }

    public static SymbolResolutionException ambiguousBusinessEntityPath(String path, String alternatives) {
        return new SymbolResolutionException(ErrorCode.AMBIGUOUS_BUSINESS_ENTITY_PATH,
                "Several SDK routes connect '%s' (%s). Name an intermediate field or node.", path, alternatives);
    }

    public static SymbolResolutionException noCodelistForField(String fieldId) {
        return new SymbolResolutionException(ErrorCode.NO_CODELIST_FOR_FIELD, NO_CODELIST_FOR_FIELD, fieldId);
    }

    public static SymbolResolutionException noAttributeForField(String fieldId) {
        return new SymbolResolutionException(ErrorCode.NO_ATTRIBUTE_FOR_FIELD, NO_ATTRIBUTE_FOR_FIELD, fieldId);
    }

    public static SymbolResolutionException rootNodeNotFound() {
        return new SymbolResolutionException(ErrorCode.ROOT_NODE_NOT_FOUND, ROOT_NODE_NOT_FOUND);
    }

    public static SymbolResolutionException unknownNoticeSubtype(String noticeSubtype) {
        return new SymbolResolutionException(ErrorCode.UNKNOWN_NOTICE_SUBTYPE, UNKNOWN_NOTICE_SUBTYPE, noticeSubtype);
    }

    public static SymbolResolutionException unknownNoticeSubtype(String noticeSubtype, String rangeString) {
        return new SymbolResolutionException(ErrorCode.UNKNOWN_NOTICE_SUBTYPE, UNKNOWN_NOTICE_SUBTYPE_IN_RANGE, noticeSubtype, rangeString);
    }
}
