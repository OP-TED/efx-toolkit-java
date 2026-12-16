package eu.europa.ted.efx.model.types;

import java.util.HashMap;
import java.util.Map;

/**
 * Enumeration of eForms SDK field types.
 *
 * Maps the field type strings from the SDK (e.g., "text", "indicator", "date")
 * to enum constants. Expression classes use this to determine the appropriate
 * EFX type for a given field.
 */
public enum FieldTypes {
    ID("id"), //
    ID_REF("id-ref"), //
    TEXT("text"), //
    TEXT_MULTILINGUAL("text-multilingual"), //
    INDICATOR("indicator"), //
    AMOUNT("amount"), //
    NUMBER("number"), //
    MEASURE("measure"), //
    DURATION("duration"), //
    CODE("code"), //
    INTERNAL_CODE("internal-code"), //
    INTEGER("integer"), //
    DATE("date"), //
    ZONED_DATE("zoned-date"), //
    TIME("time"), //
    ZONED_TIME("zoned-time"), //
    /**
     * The type of a date-time displayed by a template. No field can have this type: a notice records a
     * date and a time in two fields, which :dateTime joins, and a field of this type is reported as an
     * error in the SDK data.
     */
    DATE_TIME("date-time"), //
    URL("url"), //
    PHONE("phone"), //
    EMAIL("email");

    private static final Map<String, FieldTypes> lookup = new HashMap<>();

    static {
        for (FieldTypes fieldType : FieldTypes.values()) {
            lookup.put(fieldType.getName(), fieldType);
        }
    }

    private String name;

    FieldTypes(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    public static FieldTypes fromString(String typeName) {
        return lookup.get(typeName);
    }
}