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
package eu.europa.ted.efx.exceptions;

/**
 * Exception thrown when the toolkit encounters inconsistent data in the SDK.
 * This indicates a problem with the SDK data, not a user error or a toolkit bug.
 */
public class SdkInconsistencyException extends IllegalStateException {

    public enum ErrorCode {
        MISSING_PRIVACY_CODE_FIELD,
        MISSING_PUBLICATION_DATE_FIELD,
        MISSING_JUSTIFICATION_CODE_FIELD,
        MISSING_JUSTIFICATION_DESCRIPTION_FIELD,
        UNKNOWN_DATA_TYPE,
        INVALID_WITHHOLDING_CONDITION,
        INVALID_DATE_TIME_PAIR,
        DATE_TIME_FIELD,
        ROOT_NODE_NOT_FOUND,
        UNKNOWN_CODELIST,
        MISSING_ATTRIBUTE_FIELD,
        MISSING_CODELIST,
        MISSING_REFERENCE_TYPE,
        AMBIGUOUS_DATA_ELEMENT_ID
    }

    private static final String MISSING_PRIVACY_CODE_FIELD =
        "Field '%s' has a privacy code but no privacy code field ID. "
        + "This indicates inconsistent privacy settings in the SDK data.";

    private static final String MISSING_PUBLICATION_DATE_FIELD =
        "Field '%s' has a privacy code but no publication date field ID. "
        + "This indicates inconsistent privacy settings in the SDK data.";

    private static final String MISSING_JUSTIFICATION_CODE_FIELD =
        "Field '%s' has a privacy code but no justification code field ID. "
        + "This indicates inconsistent privacy settings in the SDK data.";

    private static final String MISSING_JUSTIFICATION_DESCRIPTION_FIELD =
        "Field '%s' has a privacy code but no justification description field ID. "
        + "This indicates inconsistent privacy settings in the SDK data.";

    private static final String INVALID_WITHHOLDING_CONDITION =
        "The withholding condition of field '%s' cannot be translated: %s. "
        + "The SDK gives this condition: %s";

    private static final String UNKNOWN_DATA_TYPE =
        "Unknown data type '%s'. "
        + "This indicates a field type that is not defined in the SDK.";

    private static final String DATE_TIME_FIELD =
        "Field '%s' has the type 'date-time', which no field can have: a notice records a date and a time "
        + "in two fields, which ':dateTime' joins. This indicates an error in the SDK data.";

    private static final String INVALID_DATE_TIME_PAIR =
        "Field '%s' is paired with field '%s' to give a date-time, but %s. "
        + "This indicates an inconsistent pair of date and time fields in the SDK data.";

    private final ErrorCode errorCode;

    private SdkInconsistencyException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public static SdkInconsistencyException ambiguousDataElementId(String id) {
        return new SdkInconsistencyException(ErrorCode.AMBIGUOUS_DATA_ELEMENT_ID,
            String.format("A field and a node share the ID '%s'.", id));
    }

    public static SdkInconsistencyException missingPrivacyCodeField(String fieldId) {
        return new SdkInconsistencyException(ErrorCode.MISSING_PRIVACY_CODE_FIELD,
                String.format(MISSING_PRIVACY_CODE_FIELD, fieldId));
    }

    public static SdkInconsistencyException missingPublicationDateField(String fieldId) {
        return new SdkInconsistencyException(ErrorCode.MISSING_PUBLICATION_DATE_FIELD,
                String.format(MISSING_PUBLICATION_DATE_FIELD, fieldId));
    }

    public static SdkInconsistencyException missingJustificationCodeField(String fieldId) {
        return new SdkInconsistencyException(ErrorCode.MISSING_JUSTIFICATION_CODE_FIELD,
                String.format(MISSING_JUSTIFICATION_CODE_FIELD, fieldId));
    }

    public static SdkInconsistencyException missingJustificationDescriptionField(String fieldId) {
        return new SdkInconsistencyException(ErrorCode.MISSING_JUSTIFICATION_DESCRIPTION_FIELD,
                String.format(MISSING_JUSTIFICATION_DESCRIPTION_FIELD, fieldId));
    }

    /**
     * @param fieldId the field
     * @param condition the withholding condition of the field, as the SDK writes it
     * @param reason why the condition cannot be translated
     * @return the exception
     */
    public static SdkInconsistencyException invalidWithholdingCondition(String fieldId,
            String condition, String reason) {
        return new SdkInconsistencyException(ErrorCode.INVALID_WITHHOLDING_CONDITION,
                String.format(INVALID_WITHHOLDING_CONDITION, fieldId, reason, condition));
    }

    /**
     * @param fieldId the date or time field that {@code :dateTime} is read from
     * @param partnerId the field the SDK pairs it with
     * @param reason what is wrong with the pair, such as "'BT-1' is not a time field"
     * @return the exception
     */
    public static SdkInconsistencyException invalidDateTimePair(String fieldId, String partnerId,
            String reason) {
        return new SdkInconsistencyException(ErrorCode.INVALID_DATE_TIME_PAIR,
                String.format(INVALID_DATE_TIME_PAIR, fieldId, partnerId, reason));
    }

    public static SdkInconsistencyException dateTimeField(String fieldId) {
        return new SdkInconsistencyException(ErrorCode.DATE_TIME_FIELD,
                String.format(DATE_TIME_FIELD, fieldId));
    }

    public static SdkInconsistencyException unknownDataType(String fieldType) {
        return new SdkInconsistencyException(ErrorCode.UNKNOWN_DATA_TYPE,
                String.format(UNKNOWN_DATA_TYPE, fieldType));
    }

    public static SdkInconsistencyException rootNodeNotFound() {
        return new SdkInconsistencyException(ErrorCode.ROOT_NODE_NOT_FOUND,
                "The SDK defines no root node.");
    }

    public static SdkInconsistencyException unknownCodelist(String fieldId, String codelistId) {
        return new SdkInconsistencyException(ErrorCode.UNKNOWN_CODELIST,
                String.format("Field '%s' refers to unknown codelist '%s'.", fieldId, codelistId));
    }

    public static SdkInconsistencyException missingUnitField(String fieldId) {
        return new SdkInconsistencyException(ErrorCode.MISSING_ATTRIBUTE_FIELD,
                String.format("Displaying the unit of field '%s' requires a supplementary attribute field.", fieldId));
    }

    public static SdkInconsistencyException missingCodelistForField(String fieldId) {
        return new SdkInconsistencyException(ErrorCode.MISSING_CODELIST,
                String.format("Displaying a code label for field '%s' requires a codelist.", fieldId));
    }

    public static SdkInconsistencyException missingUnitCodelist(String dataType) {
        return new SdkInconsistencyException(ErrorCode.MISSING_CODELIST,
                String.format("Displaying the unit of a calculated '%s' requires a unit codelist.", dataType));
    }

    public static SdkInconsistencyException missingReferenceType(String property) {
        return new SdkInconsistencyException(ErrorCode.MISSING_REFERENCE_TYPE,
                String.format("The identifier reference '%s' has no declared dataType.", property));
    }
}
