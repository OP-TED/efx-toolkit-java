# Changes since 2.0.0-alpha.12

These changes are on the `develop` branch and will be part of the next pre-release.

## Improvements

- **Date-times in EFX-2**: a new data type, `date-time`, for a moment given by a date field and its time field, with single values and lists like every other type. `BT-05(b)-notice:dateTime` joins a date field or a time field with the field that the SDK pairs it with (`timeFieldId` and `dateFieldId` in `fields/fwd/fields.json`); where the field occurs several times, it gives one date-time for each occurrence, and an occurrence whose date or time is missing gives none. `current-date-time()` gives the current moment. A date-time literal is a date without its time zone, the letter `T` and a time with its time zone, such as `2026-12-17T10:00:00Z`; `date-time(...)` reads a date-time from a text in the same form, where fractions of a second and the time zone are optional, and `text(...)` writes one in that form, with fractions of a second and a time zone only when the date-time has them. A date-time minus a date-time gives a duration, and two date-times can be compared. A date-time plus or minus a duration gives a date-time, written with `+` and `-` as for dates, or with `add-duration` and `subtract-duration`: `BT-05(b)-notice:dateTime >= current-date-time() - P1D and BT-05(b)-notice:dateTime <= current-date-time()` checks that the notice was sent in the last 24 hours. `year`, `month`, `day`, `hours`, `minutes` and `seconds` read the parts of a date-time, in its own time zone. The list functions take lists of date-times. `date-time` is a type keyword for variables, functions, parameters and iterators; the value of a date-time parameter of a single expression is a date-time literal, or a list of them. A parameter of an API function cannot be a date-time. The date-time has the timezone of its time: the timezone of the date is ignored. No field can have the type `date-time`: a field of that type is reported as an error in the SDK data.
- **Displaying date-times**: a template displays a date-time as its date followed by its time, in the same style: `15/12/2026 23:34 +01:00` (short, the default), `15 Dec 2026 23:34:00` (medium) or `15 December 2026 23:34:00 +01:00` (long). `format-short`, `format-medium` and `format-long` also take a date-time.

## Corrections

- **Durations of hours compare correctly in EFX-2**: two durations were compared by adding both to the current date, which drops hours, so 1 hour and 23 hours compared as equal. EFX-2 now adds them to the current date and time. This changes the XPath of every EFX-2 comparison of durations. EFX-1 is translated as before.
- **A calculated duration shows its hours**: in EFX-2, a calculated duration of days is displayed as its days with up to one decimal, for example 1.9 days for 1 day and 21 hours, instead of its whole days. Whole days are displayed as before, and so are durations of months and years. Two dates in different time zones, such as winter time and summer time, are not whole days apart: 59 days and 23 hours is now displayed as 60 days, where it was displayed as 59. A number of decimals given in the format options still applies.
- **Numbers displayed with a number of decimals are rounded half up, and labels agree with them**: in EFX-2, when an expression block gives a number of decimals, such as `|2`, and for a calculated duration, the number is rounded to the decimals displayed before it is formatted, as the EFX function `round` does. A number exactly halfway is rounded up: 0.125 with two decimals is displayed as 0.13, where it was 0.12. The singular or plural label of a unit is chosen with the rounded number, so an amount of 1.4 displayed with `|0` is 1 with the singular label, and 1 day and 1 hour is displayed as 1 day. Any other number is not rounded first: it is displayed with up to nine decimals, as before. EFX-1 is translated as before.
- **Dependencies include what properties and attributes read without naming it**: the fields, nodes and codelists that an EFX-2 expression or rule depends on now also include those that its properties and attribute steps read without naming them. `:publicationDate`, `:justificationCode` and `:justificationDescription` read the field linked to the privacy settings of the field. `:wasWithheld`, `:isWithheld`, `:isDisclosed` and `:isMasked` read the field that lists the privacy codes withheld, and the fields, nodes and codelists of the withholding condition of the field; `:isWithheld` and `:isDisclosed` also read the date from which the field can be published. An attribute step, such as `BT-27-Procedure/@currencyID`, and a selector of an attribute read the field of the attribute, when the attribute is the one that the data type of the field defines, such as the currency of an amount.
- **Dependencies of an unfinished codelist reference**: extracting the dependencies of an expression with a codelist reference that is not finished, such as `count(BT-00-Code in [...`, stopped with a NullPointerException. The syntax error is now reported to the error listener, and the dependencies read are returned. Tools that extract dependencies from a text while it is being typed no longer fail.
- **Negative durations in weeks keep their sign**: `-P2W` was translated as a duration of two weeks forward, in EFX-1 and in EFX-2. It is now translated as two weeks back, as `-P14D` is. No SDK 1 content uses a negative duration in weeks, so the XPath that the toolkit generates for existing EFX-1 content does not change.
- **The values of expression parameters are checked in EFX-2**: a value passed for a parameter of a single expression must now have the type of the parameter, and a list is refused for a parameter that takes a single value. The error is the same type error as for a variable. Before, any literal was accepted, and the XPath failed only when it was evaluated, or gave a wrong result. A single value is still accepted for a list parameter, as a list of one value.

## What you need to change

- This version requires the next pre-release of the eForms Core Library, which reads the date and time field of each field.
- For date-times, use an SDK 2 whose `fields/fwd/fields.json` pairs date and time fields.
- If you wrote your own `SymbolResolver`, implement `getDateFieldIdOfTimeField` and `getTimeFieldIdOfDateField`. They return the field that the SDK pairs a time field or a date field with, or null for a field without one.
- If you wrote your own `ScriptGenerator`, implement `composeDateTime`, `getCurrentDateTime`, `composeSubtraction(DateTimeExpression, DateTimeExpression)`, `getDateTimeLiteralEquivalent`, `composeToDateTimeConversion`, `composeToStringConversion(DateTimeExpression)`, `composeAddition(DateTimeExpression, DurationExpression)`, `composeSubtraction(DateTimeExpression, DurationExpression)`, `composeYearFunction`, `composeMonthFunction`, `composeDayFunction`, `composeHoursFunction`, `composeMinutesFunction` and `composeSecondsFunction` for a `DateTimeExpression`, `composeUniqueValueCondition(DateTimeExpression, DateTimeSequenceExpression)`, `composeDivision(DurationExpression, DurationExpression)`, `composeToDayTimeDurationConversion(DurationExpression)`, `composeRoundFunction(NumericExpression, int)`, `composeFormatDateTimeShort`, `composeFormatDateTimeMedium` and `composeFormatDateTimeLong`.
- The enum of the built-in functions on dates, times and durations, `eu.europa.ted.efx.model.builtins.DateTimeFunctions`, is now `TemporalFunctions`: it also holds functions on date-times, so its old name read as if it held only those. If your code refers to it, use the new name.
- If you wrote your own `MarkupGenerator`, map the new primitive type `EfxDataType.DateTime` in `getEfxDataTypeEquivalent`, for example to `xs:dateTime` for XSLT. A displayed date-time comes with the field type `FieldTypes.DATE_TIME`.

# EFX Toolkit 2.0.0-alpha.12 Release Notes

_The EFX Toolkit for Java developers is a library that enables the transpilation of [EFX](https://docs.ted.europa.eu/eforms/latest/efx) expressions and templates to different target languages. It also includes an implementation of an EFX-to-XPath transpiler._

EFX Toolkit 2.0.0-alpha.12 corrects one error of version 2.0.0-alpha.11. It has no other changes: it has the same requirements and the same API as 2.0.0-alpha.11.

## Corrections

The view templates of eForms SDK 1.0.0 to 1.9.1 can be translated again. Versions 2.0.0-alpha.10 and 2.0.0-alpha.11 stopped with the error "Unknown symbol" when a template displayed the label of a field that does not exist in the SDK, such as `#{name|BT-500-grouping}` in X01. This version translates such a label as 2.0.0-alpha.9 did.

The release notes of 2.0.0-alpha.11 said that EFX 1 is translated exactly as with 2.0.0-alpha.9. That was not true for these labels.

## Download

You can download the latest EFX Toolkit from Maven Central.
[![Maven Central](https://img.shields.io/maven-central/v/eu.europa.ted.eforms/efx-toolkit-java?label=Download%20&style=flat-square)](https://central.sonatype.com/artifact/eu.europa.ted.eforms/efx-toolkit-java)

Documentation for the EFX Toolkit is available at: <https://docs.ted.europa.eu/eforms/latest/efx-toolkit>

# EFX Toolkit 2.0.0-alpha.11 Release Notes

_The EFX Toolkit for Java developers is a library that enables the transpilation of [EFX](https://docs.ted.europa.eu/eforms/latest/efx) expressions and templates to different target languages. It also includes an implementation of an EFX-to-XPath transpiler._

EFX Toolkit 2.0.0-alpha.11 is a pre-release of version 2.0.0. It implements the EFX 2 language of eForms SDK 2.0.0-alpha.7, and it continues to support EFX 1 for eForms SDK 1.

## Before you upgrade

This version requires Java 21 or later. For EFX 2, it requires eForms SDK 2.0.0-alpha.7, which it reads from its `fields/fwd` folder; an SDK 2 without this folder, such as 2.0.0-alpha.1, can no longer be loaded. It uses eForms Core Library 2.0.0-alpha.2.

The toolkit now uses Jackson 3 (`tools.jackson`) instead of Jackson 2. Its public API has no Jackson types. If your application used Jackson 2 through the toolkit, declare Jackson 2 in your own build; both versions can be used side by side. In that case, make sure that your build resolves `com.fasterxml.jackson.core:jackson-annotations` to version 2.23 or later, which Jackson 3 needs.

For SDK 2, the privacy properties of a field, for example whether it is withheld and its publication date, now come from the notice-level disclosure fields BT-195-notice to BT-198-notice.

When an SDK cannot be loaded, for example because one of its files is missing, `SdkSymbolResolver` now throws an `InstantiationException` with the reason as its cause.

## Changes for applications that extend the toolkit

An implementation of `MarkupGenerator` must implement two new methods. `renderWithholdableField` receives a field that a template displays directly, with the privacy of the field, and decides what to display when the field is withheld; to display it as before, return its value. `renderNonDisclosureInformation` returns what a line displays in the place of its content when a field named after `MASKED` is masked, for example the label "undisclosed".

An implementation of `SymbolResolver` must implement `getWithholdingConditionOfField`, which returns the withholding condition of a field as the SDK gives it, or null for a field without one.

## New possibilities

Templates can now name the fields that can be withheld on which a line depends. `UNLESS MASKED` displays the line unless one of these fields is masked; `WHEN MASKED` is the first alternative of a line that chooses what it displays. When a field is masked, the line displays its caption and the non-disclosure information of the field. A predicate or an index after a field limits the check to the occurrences that the line displays, also with the properties `:isMasked`, `:isWithheld`, `:wasWithheld` and `:isDisclosed`. For fields that can be withheld only for some of their occurrences, such as the name of a tenderer, these properties now concern only those occurrences.

An application that has the content of the SDK files but no SDK folder can now build an `SdkSymbolResolver` from the repositories that the eForms Core Library builds from that content.

## Corrections

EFX 1 is translated again exactly as with 2.0.0-alpha.9. Version 2.0.0-alpha.10 had changed the XPath generated from EFX 1, so that some conditions were read in the wrong order and some view templates of SDK 1 displayed wrong values.

## Download

You can download the latest EFX Toolkit from Maven Central.
[![Maven Central](https://img.shields.io/maven-central/v/eu.europa.ted.eforms/efx-toolkit-java?label=Download%20&style=flat-square)](https://central.sonatype.com/artifact/eu.europa.ted.eforms/efx-toolkit-java)

Documentation for the EFX Toolkit is available at: <https://docs.ted.europa.eu/eforms/latest/efx-toolkit>

# EFX Toolkit 2.0.0-alpha.10 Release Notes

_The EFX Toolkit for Java developers is a library that enables the transpilation of [EFX](https://docs.ted.europa.eu/eforms/latest/efx) expressions and templates to different target languages. It also includes an implementation of an EFX-to-XPath transpiler._

EFX Toolkit 2.0.0-alpha.10 is a pre-release of version 2.0.0. It implements the EFX 2 language of eForms SDK 2.0.0-alpha.6, and it continues to support EFX 1 for eForms SDK 1. It is the first version of the toolkit that requires Java 21.

## Before you upgrade

This version requires Java 21 or later. For EFX 2, it requires eForms SDK 2.0.0-alpha.6; earlier pre-releases of SDK 2 are not supported. It uses eForms Core Library 2.0.0-alpha.1.

Templates and rules written for an earlier pre-release of SDK 2 must be adapted to the EFX 2 language of SDK 2.0.0-alpha.6. The [release notes of the SDK](https://github.com/OP-TED/eForms-SDK/releases/tag/2.0.0-alpha.6) describe these language changes. The view templates and rules of the SDK already follow them.

The Schematron generated by the toolkit requires an XSLT 3.0 processor, such as Saxon 12.

## Changes for applications that extend the toolkit

Applications that only call the translators do not need to change their code, because the public constructors of the translators are unchanged. Applications that provide their own implementation of an interface of the toolkit must adapt it as follows.

An implementation of `MarkupGenerator` must implement the new forms of four methods and the new method `composeNoticeHeader`. `composeFragmentDefinition` receives the outline of each template line, its caption and its alternatives. `renderFragmentInvocation` receives the position at which a called template is displayed. `composeOutputFile` receives the header of the notice, which `composeNoticeHeader` composes. `renderVariableExpression` receives the eForms field type of each displayed value. The earlier forms of the four methods are deprecated, and the EFX 2 translator no longer calls them. The Javadoc of the interface describes each new parameter.

An implementation of `SymbolResolver` must implement three new methods, and the methods that resolved aliases are removed, because EFX no longer uses aliases. An application that extends `XPathSymbolResolver` must also remove its implementations of `fieldByAlias` and `nodeByAlias`. A custom implementation of the `efx:call-api` function for dynamic rules now receives the complete query string.

Applications that extend the EFX 2 translators, or that use the model and exception classes of the toolkit, must review the changes described in the Javadoc, because many of these classes have changed. In the dependency graph, the key for code lists is now `codelists` instead of `codeLists`.

## New possibilities

The markup generator now receives more information about the template lines that it displays: the kind of each line (for example a heading or an item of a bulleted list), its nesting level and heading level, the main part of its navigation identifier, and its caption separately from its content. It also receives the lines of the header section of the notice, and the eForms field type of each value displayed. For example, an application can display the value of a field of type `url` as a link. Entries of the navigation section link to the corresponding headings of the notice, and the toolkit reports an entry that cannot be linked.

Numbers, dates, times, amounts, measures and durations are displayed in a formatted way, with the label of their unit in the correct singular or plural form. A template can choose the format.

In validation rules, a rule set can apply to every element of a node or field, and a rule can state what a field requires with a semantic assertion, for example that it is mandatory or that its length is limited. Semantic assertions are translated to the same Schematron as the equivalent expressions. Applications can read them through `ValidationRule.getBehaviour()`, for example to configure the fields of an online form. For dynamic rules, each call to the external service is made only once.

Error messages in EFX 2 expressions, templates and rules now indicate the line and column of the error, also in included files. Errors found while files are included, such as a circular inclusion, have no line and column. The messages explain the cause and, where possible, suggest a correction. In our measurements, the view templates and validation rules of the SDK are translated about five times faster than with 2.0.0-alpha.9. The jar also contains the list of EFX 2 functions, keywords and properties, which code editors can use to propose completions.

## Corrections

A text or pattern with two backslashes before a quotation mark now keeps both backslashes. EFX 1 translation works as before, with clearer error messages and some corrections.

## Download

You can download the latest EFX Toolkit from Maven Central.
[![Maven Central](https://img.shields.io/maven-central/v/eu.europa.ted.eforms/efx-toolkit-java?label=Download%20&style=flat-square)](https://central.sonatype.com/artifact/eu.europa.ted.eforms/efx-toolkit-java)

Documentation for the EFX Toolkit is available at: <https://docs.ted.europa.eu/eforms/latest/efx-toolkit>
