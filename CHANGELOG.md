# Changes since 2.0.0-alpha.10

These changes are on the `develop` branch and will be part of the next pre-release.

## Improvements

- **SDK 2 is read from its `fields/fwd` folder**: the nodes and fields of an SDK 2 now come from `fields/fwd`, no longer from `fields/fields.json`. Its data types now come from `fields/fwd/data-types.json`, no longer from the built-in list of the eForms Core Library. An SDK 1 is read as before.
- **The disclosure fields of SDK 2 are the notice-level ones**: BT-195-notice, BT-196-notice, BT-197-notice and BT-198-notice. This changes what EFX-2 generates for the privacy properties of a field, for example whether it is withheld and its publication date.
- **Fields that can be withheld**: in EFX-2, when a template displays a field that can be withheld from publication directly, as `${BT-00-Text}`, `${BT-00-Text[BT-00-Code == 'x']}` or `$value`, or the label of its value, as `#value`, a markup generator receives it with the privacy of the field (`FieldPrivacy`) and decides what to display. A value computed from such a field is displayed as before.
- **Withholding conditions**: some fields can be withheld only for some of their occurrences, such as the name of an organisation, only for tenderers and subcontractors. For such a field, `:wasWithheld`, `:isWithheld`, `:isMasked` and `:isDisclosed`, and the same four in the privacy that a markup generator receives, concern only the occurrences for which the withholding condition of the field is true.
- **Lines that check whether fields are masked**: in EFX-2, `WHEN MASKED f1, f2 DISPLAY caption` is the first alternative of a line that chooses what it displays, followed by WHEN, OTHERWISE or both; the caption after DISPLAY is optional. `UNLESS MASKED f1, f2 DISPLAY caption: content;` displays its template unless any of the fields is masked. The fields can only be fields that can be withheld. Each can be followed by a predicate or an index, which selects the occurrences that the line displays, and only these are asked whether they are masked, as when a template displays the field itself (`UNLESS MASKED BT-500-Organization-Company[OPT-200-Organization-Company == $id] DISPLAY …`). The alternative is chosen when any of the fields is masked (`f1:isMasked or f2:isMasked` for fields named without a predicate or an index), and displays its caption, if any, followed by the non-disclosure information of the fields, which a markup generator renders with the new method `renderNonDisclosureInformation`. A markup generator receives the alternative as the first of the conditionals of the line, like any other WHEN alternative. In a heading, this alternative is the only one that can have a caption.
- **Privacy properties of some occurrences of a field**: in EFX-2, `:wasWithheld`, `:isWithheld`, `:isDisclosed` and `:isMasked` can follow a field with a predicate or an index, as after MASKED: `BT-00-Text[BT-00-Code == 'x']:isMasked` concerns only the occurrences selected, and is true when any of them is masked. `WHEN MASKED F[...]` and `WHEN F[...]:isMasked` choose the same alternative. `:isWithholdable` and `:privacyCode` describe the field itself and take no predicate. A field linked to the privacy settings of another, such as `BT-00-Text:publicationDate`, can no longer be written before these four properties: it cannot be withheld.
- **An SDK from the content of its files**: `SdkSymbolResolver` has a public constructor that takes the nodes, fields, code lists, notice subtypes and data types of an SDK, for an application that has the content of the SDK files but no SDK folder. The application obtains the nodes, fields, notice subtypes and data types from `SdkRepositoryFactory` with that content (`getSdkNodeRepositoryFromJson` and the other `...FromJson` methods, from the next pre-release of the eForms Core Library), and builds the map of code lists itself, with `SdkEntityFactory.getSdkCodelist`. The resolver resolves the symbols as the resolver that reads an SDK folder.

## Corrections

- **EFX 1 is translated as before 2.0.0-alpha.10 again**: 2.0.0-alpha.10 changed the XPath generated from EFX 1. It put an operand in parentheses where the precedence of EFX 1 requires it, so a condition such as `BT-195-notice is present and BT-193-Tender == FALSE` was read as `(... and BT-193-Tender) == FALSE`, and the view templates of SDK 1 displayed wrong values. It also renamed the variables of its own XPath, for example `$T` to `$__T`. The XPath of EFX 1 is now again the same as with 2.0.0-alpha.9. The release notes of 2.0.0-alpha.10 wrongly said that EFX 1 translation works as before.

## What you need to change

- This version requires the next pre-release of the eForms Core Library.
- **Jackson 3**: the toolkit now brings Jackson 3 (`tools.jackson`) instead of Jackson 2. Its public API has no Jackson types. If your application used Jackson 2 through the toolkit, declare Jackson 2 in your own build; both versions can be used side by side. If you keep Jackson 2, make sure your build resolves the shared `com.fasterxml.jackson.core:jackson-annotations` dependency to 2.23 or later, which Jackson 3 needs.
- An SDK 2 without a `fields/fwd` folder can no longer be loaded. Of the SDK 2 pre-releases, only 2.0.0-alpha.1 has none.
- To display a duration with its unit, use an SDK 2 whose `fields/fwd/data-types.json` gives the unit of a duration. The SDK 2 pre-releases up to 2.0.0-alpha.6 do not.
- When an SDK cannot be loaded, for example because its folder or one of its files is missing, `SdkSymbolResolver` now throws `InstantiationException` with the reason as its cause. If you catch `IllegalArgumentException` or `RuntimeException` for this case, catch `InstantiationException` instead.
- If you wrote your own `MarkupGenerator`, implement `renderWithholdableField`. To display a field that can be withheld as before, return its `value`.
- If you wrote your own `MarkupGenerator`, implement `renderNonDisclosureInformation`. It receives the privacy of each field that a line names after MASKED, and returns what the line displays in the place of its content when any of them is masked, for example the label "undisclosed". The alternative that WHEN MASKED chooses in a heading has a caption: display it, as for the alternatives of other lines.
- If you wrote your own `SymbolResolver`, implement `getWithholdingConditionOfField`. It returns the withholding condition of the field as the SDK writes it, or null for a field without one.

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
