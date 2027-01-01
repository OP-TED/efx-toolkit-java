# Changes since 2.0.0-alpha.12

These changes are on the `develop` branch and will be part of the next pre-release.

## Improvements

- **EFX 2 dependency extraction** includes every repeatable ancestor of a field or node used by an expression or validation rule. Adding or removing a group can therefore trigger recalculation or validation even when the EFX names only a field inside it.
- **Find the field to match when following a reference** with `SymbolResolver.getIdentifierFieldOfTargetEntity`. Pass the SDK identifier of the target entity. `SdkSymbolResolver` gets the field from the Core Library. The default implementation uses the existing composition and hierarchy lookups.
- **EFX 2 reference selection** uses structural metadata to check whether a different route would select the same occurrences. This applies when rewriting references and when translating selections by identifier. The check is independent of the target language.

- **Attribute fields in EFX 2** use the path selected by the expression. In the context of an attribute, reading the same field now generates `.` instead of looking it up again on its parent. EFX 1 keeps its existing XPath.
- **Template names in EFX 2** follow the same identifier rules in a declaration and after `INVOKE`. Names such as `Item-Row` and `date` now work in both places.
- **Date-times in EFX-2**: a new data type, `date-time`, for a moment given by a date field and its time field, with single values and lists like every other type. `BT-05(b)-notice:dateTime` joins a date field or a time field with the field that the SDK pairs it with (`timeFieldId` and `dateFieldId` in `fields/fwd/fields.json`); where the field occurs several times, it gives one date-time for each occurrence, and an occurrence whose date or time is missing gives none. `current-date-time()` gives the current moment. A date-time literal is a date without its time zone, the letter `T` and a time with its time zone, such as `2026-12-17T10:00:00Z`; `date-time(...)` reads a date-time from a text in the same form, where fractions of a second and the time zone are optional, and `text(...)` writes one in that form, with fractions of a second and a time zone only when the date-time has them. A date-time minus a date-time gives a duration, and two date-times can be compared. A date-time plus or minus a duration gives a date-time, written with `+` and `-` as for dates, or with `add-duration` and `subtract-duration`: `BT-05(b)-notice:dateTime >= current-date-time() - P1D and BT-05(b)-notice:dateTime <= current-date-time()` checks that the notice was sent in the last 24 hours. `year`, `month`, `day`, `hours`, `minutes` and `seconds` read the parts of a date-time, in its own time zone. The list functions take lists of date-times. `date-time` is a type keyword for variables, functions, parameters and iterators; the value of a date-time parameter of a single expression is a date-time literal, or a list of them. A parameter of an API function cannot be a date-time. The date-time has the timezone of its time: the timezone of the date is ignored. No field can have the type `date-time`: a field of that type is reported as an error in the SDK data.
- **Displaying date-times**: a template displays a date-time as its date followed by its time, in the same style: `15/12/2026 23:34 +01:00` (short, the default), `15 Dec 2026 23:34:00` (medium) or `15 December 2026 23:34:00 +01:00` (long). `format-short`, `format-medium` and `format-long` also take a date-time.
- **Field and node IDs in EFX 2** can follow the eForms conventions or a more general pattern such as `Form-123`. Enclose other IDs in backticks, as in `` WITH notice SELECT `item 1` ``. Inside the backticks, escape a backtick with a backslash and write a literal backslash as `\\`.
- **Code labels in EFX 2** preserve the code as published, including capitals, underscores and leading digits. For example, `#{code|name|currency.EUR}` and `#{code | name | legal-basis-1.32014L0024}` use the exact SDK keys. Spaces around the separators are optional.
- **Repeated qualifiers in EFX 2** apply in the order written. Each field in `WHEN MASKED` and `UNLESS MASKED` can now take several qualifiers, as can fields before `:isMasked`, `:isWithheld`, `:wasWithheld` and `:isDisclosed`.
- **Linked fields in EFX 2** can follow a selection. In `BT-720-Tender[at 2]:publicationDate`, the index selects the second tender value. In `BT-720-Tender:publicationDate[at 2]`, it selects the second publication date. A selection that finds no source occurrence gives no linked value.

## Corrections

- **EFX 2 validation dependency extraction** now reports unresolved entity references with their source location, just as it does for unknown field IDs. Previously it could return an incomplete graph. Expression dependency extraction still supports unfinished editor input.
- **Semantic assertions in EFX 2** read the `FOR` subject with the same scope as the equivalent explicit expression. Notice-wide paths, organisation roles and paths through an enclosing entity retain their selection during translation, dependency extraction and rewriting. For example, `WITH Lot` and `ASSERT NOT REPEATED` for `notice.lots` now count all lots in the notice on each pass.
- **EFX 2 predicates on inherited properties** keep the source occurrence when a rewrite follows a field arrow. For example, `WITH Buyer COMPUTE .name[this.Buyer:identifier == 'ORG-0001']` can now be translated after conversion to field notation. The predicate still runs on each name and can refer back to the buyer that supplied it.
- **EFX 2 validation dependencies** for `OTHERWISE ASSERT` and `OTHERWISE REPORT` now include every preceding `WHEN` condition in the same rule set. Editing a field in a condition can activate or deactivate the fallback rule.
- **EFX 2 dependencies** use only repeatable groups as node dependencies for calculations, selectors and validation rules. A reference to a non-repeatable node contributes all its repeatable ancestors. Semantic assertions such as `ASSERT IS NOT EMPTY` now include the repeatable groups enclosing their subject, just like the equivalent explicit test. A field remains excluded from its own dependencies.
- **Field arrows in a standalone EFX 2 `WITH`** now recover the target type in entity notation. For example, `BT-13714-Tender -> BT-137-Lot` becomes `Tender.lotReference[is Lot].identifier`. The rewriter previously left the arrow unchanged.
- **Organisation roles in EFX 2 rewrites** retain their own type when two roles share a node. For example, `WITH EconomicOperator COMPUTE count(BuyerOrganisation)` now survives a round trip through field notation. The rewriter previously produced an invalid type filter on `this`.
- **Standalone EFX 2 expressions and selectors** now start from the whole notice in both notations. Evaluate the generated XPath once per notice. A computation runs for every occurrence selected by `WITH` and retains repeated values. A selector returns each selected node or attribute once in document order. Custom script generators need `composeComputation` and `composeSelection` for standalone EFX 2. The XPath generator uses the XPath 3.0 simple map operator for calculations. EFX 1, templates and rules keep their existing evaluation behaviour.
- **Following a reference in EFX 2** keeps the lookup key in the caller's context. For example, in `WITH LotResult COMPUTE notice.result.lotResults[of .identifier].lotReference.identifier`, the lookup uses the current lot result's identifier. Previously it used the candidate lot's identifier and could return an empty result.
- **Resolvers for different SDK folders are now independent.** `ComponentFactory.getSymbolResolver` reuses a resolver only for the same SDK version string, qualifier and normalised absolute SDK root. Restart the application after replacing an SDK in place.
- **Durations of hours compare correctly in EFX-2**: two durations were compared by adding both to the current date, which drops hours, so 1 hour and 23 hours compared as equal. EFX-2 now adds them to the current date and time. This changes the XPath of every EFX-2 comparison of durations. EFX-1 is translated as before.
- **A calculated duration shows its hours**: in EFX-2, a calculated duration of days is displayed as its days with up to one decimal, for example 1.9 days for 1 day and 21 hours, instead of its whole days. Whole days are displayed as before, and so are durations of months and years. Two dates in different time zones, such as winter time and summer time, are not whole days apart: 59 days and 23 hours is now displayed as 60 days, where it was displayed as 59. A number of decimals given in the format options still applies.
- **Numbers displayed with a number of decimals are rounded half up, and labels agree with them**: in EFX-2, when an expression block gives a number of decimals, such as `|2`, and for a calculated duration, the number is rounded to the decimals displayed before it is formatted, as the EFX function `round` does. A number exactly halfway is rounded up: 0.125 with two decimals is displayed as 0.13, where it was 0.12. The singular or plural label of a unit is chosen with the rounded number, so an amount of 1.4 displayed with `|0` is 1 with the singular label, and 1 day and 1 hour is displayed as 1 day. Any other number is not rounded first: it is displayed with up to nine decimals, as before. EFX-1 is translated as before.
- **Rule behaviours** follow references in the `FOR` target. With `WITH notice.buyers`, `ASSERT IS NOT EMPTY` for `.name` checks the current buyer’s organisation, just like `ASSERT .name is present`. The dependency graph includes the fields used to find the organisation. The rewriter keeps `FOR .name` when a field ID alone would lose the reference.
- **Predicates before `->`** use the field on the left of that arrow as their context. Rewriting a predicate preserves references to other fields. Rewriting and dependency extraction now handle `this` inside the predicate without recursing into it.
- **Dependencies of properties and attributes** now include the paired field of a date-time, linked privacy fields and the fields, nodes and codelists read by withholding conditions. A direct attribute such as `BT-27-Procedure@currencyID` has the same dependency as its SDK attribute field ID. When a predicate selects a tender by ID to read its currency, the dependencies include the tender ID and currency. The amount is included if the expression reads it or selects an amount by position. An attribute without an SDK field depends on the base field.
- **Dependencies of an unfinished codelist reference**: extracting the dependencies of an expression with a codelist reference that is not finished, such as `count(BT-00-Code in [...`, stopped with a NullPointerException. The syntax error is now reported to the error listener, and the dependencies read are returned. Tools that extract dependencies from a text while it is being typed no longer fail.
- **Negative durations in weeks keep their sign**: `-P2W` was translated as a duration of two weeks forward, in EFX-1 and in EFX-2. It is now translated as two weeks back, as `-P14D` is. No SDK 1 content uses a negative duration in weeks, so the XPath that the toolkit generates for existing EFX-1 content does not change.
- **The values of expression parameters are checked in EFX-2**: a value passed for a parameter of a single expression must now have the type of the parameter, and a list is refused for a parameter that takes a single value. The error is the same type error as for a variable. Before, any literal was accepted, and the XPath failed only when it was evaluated, or gave a wrong result. A single value is still accepted for a list parameter, as a list of one value.

## What you need to change

### Library and SDK versions

- **Upgrade the eForms Core Library** to the next pre-release. It reads the date and time fields that the SDK pairs, provides the schema order of fields and nodes as `XsdPosition` records, and supplies the target identifier field for business entities. It also registers the new rewriter component types and checks qualifiers. Upgrade Core first, including in SDK 1 applications. An older Core on the class path fails to read the new component annotations before it can select an SDK version.
- **For date-times**, use an SDK 2 whose `fields/fwd/fields.json` pairs date and time fields.

### EFX 2 field and node IDs

Separate subtraction from an ID or entity name with spaces. For example, `BT-720-Tender-1` names a single data element. Use `BT-720-Tender - 1` for subtraction. Business term IDs such as `BT-00` and rule IDs such as `R-ABC-123` keep their meaning. Enclose an ID with a reserved spelling in backticks to use it as a field or node.

### EFX 2 attributes and references from a variable

Replace `field/@attribute` with `field@attribute` in expressions, templates and rules. This applies even if you keep using field notation. A leading `/` still starts an absolute reference. If `BT-710-LotResult/@currencyID` fails as division, the error now suggests `BT-710-LotResult@currencyID`. Valid division by an attribute of the current context still works.

An attribute cannot have attributes of its own. Write `BT-271-LotsGroup-Currency` or `BT-271-LotsGroup@currencyID`. The compiler and rewriter reject `BT-271-LotsGroup-Currency@currencyID` with `InvalidUsageException.ErrorCode.ATTRIBUTE_ON_ATTRIBUTE`.

A context variable holds a field or node occurrence. In a nested template line, `WITH $lot` selects the occurrence held by `$lot`. Use `WITH context:$copy = $lot` to name that occurrence again. A text variable cannot establish a context. The same check applies to `SELECT` and context iterators.

A variable can also supply the starting context of a reference. For example, `$lot::BT-137-Lot` names a field and `$lot::ND-Lot` names a node. Attributes can follow a field or node directly, including a context variable such as `$amount@currencyID`. Remove parentheses around the subject of an attribute.

### EFX 2 lookups on stored identifiers

`LotResult.lotReference:identifier[of 'LOT-0001']` keeps each occurrence of the stored identifier that matches `LOT-0001`. The equivalent field notation is `BT-13713-LotResult[of 'LOT-0001']`. Both preserve order and duplicates. To select the lot results that refer to this lot, write `LotResult[.lotReference:identifier == 'LOT-0001']`.

### EFX 2 main contractors

With the corrected SDK lookup, `SubContractor.mainContractors` selects tenderers in the subcontractor's own tendering party. To read the organisation name in field notation, replace `OPT-301-Tenderer-MainCont -> BT-500-Organization-Company` with `OPT-301-Tenderer-MainCont -> OPT-300-Tenderer -> BT-500-Organization-Company`. The entity notation stays `.mainContractors.name`.

### EFX 2 dictionary lookups

- **Use `$entries[of $key]` in place of `$entries[$key]`.** The key must be text and matches the value of the dictionary's `BY` expression. A lookup returns all matches. Use `$entries[of $key][at 1]` to select the first match. EFX 1 is unchanged.

### EFX 2 field properties and mentions

Use a field name for `:isWithholdable` and `:privacyCode`. For example, write `Tender.value:privacyCode` to ask about the field definition. An occurrence selector such as `Tender[at 1].value:privacyCode` is a syntax error. To check a particular tender, use an occurrence property such as `Tender[at 1].value:isMasked`.

Use a field reference directly before an instance property. Write `Tender.value[at 1]:rawValue` without parentheses around the field. If `$amount` holds a tender value, use `$amount:rawValue` or `$amount:publicationDate`. If `$t` holds the tender, use `$t.value:rawValue` or `$t::BT-720-Tender:rawValue`.

The compiler checks that `INDEX`, `MASKED`, instance properties, linked fields and indirect labels receive a field. Passing a node or a value variable now gives a type error even when the operand uses a node ID.

### EFX 2 label IDs

For `field`, `node` and `indicator` labels, supply a mention or an expression block as the third part. For example, `#{node|name|notice.lots}` names the lots node. The same text in `#{code|name|notice.lots}` stays literal. A code such as `notice.123` is valid in `#{code|name|notice.123}`. The compiler rejects `#{field|name|notice.123}` because a property name cannot start with a digit.

Full labels accept custom asset and label types. Literal parts can include punctuation such as `.`, `$` or `@`. Use an expression for spaces, line breaks, braces, vertical bars and semicolons. Short forms require a declared literal label type. Use `#{field|${$type}|BT-137-Lot}` to compute the label type.

For the label of a field value, replace `#{BT-23-Procedure}` with `#{{BT-23-Procedure}}`. Put a pluraliser after the inner brace. The current-field shortcut `#value` and computed key `#{${$key}}` keep their meaning. EFX 1 is unchanged.

### EFX 2 parser visitors and listeners

- **Read the three parts of a `standardLabelId` through `literalAssetType`, `labelType` and `assetId`.** The lexer emits `LabelPart` for each literal. A `shorthandLabelId` contains a `literalLabelType` and an optional `literalAssetId`. For a `computedLabelId`, the leading expression supplies the asset type if an `assetId` follows, or the whole key otherwise.
- **Resolve symbolic IDs separately.** The template parse tree keeps each literal ID in one token. For explicit `field`, `node` and `indicator` labels and two-part shorthand, the Toolkit parses this token's text in `EXPRESSION` mode using `symbolicAssetId`. That rule accepts a `mention` or a `BtId` and requires the end of input. Only shorthand accepts a business term through this rule. Other full labels keep the literal ID as written.
- **Read computed label parts through `expressionBlock`.** Its `expression` is now a direct child. Replace `exitStandardExpressionBlock` with `exitExpressionBlock` in listeners. The `$value` shorthand in `DISPLAY` continues to use `contextFieldExpressionBlock`.
- **Read the operands of `singleExpression` by name.** `context` holds the reference after `WITH`. `selection` holds the reference after `SELECT` and is absent for `COMPUTE`. Both are `qualifiedReference` nodes.
- **Update function call visitors and listeners.** `functionInvocation` becomes `declaredFunctionInvocation` for template and API functions such as `?total()`. This includes the call in a `dynamicVariableInitializer`. `builtInFunction` becomes `builtInFunctionInvocation` for calls such as `count(Lot)`. The corresponding expression alternatives are `declaredFunctionInvocationExpression` and `builtInFunctionInvocationExpression`. EFX source stays the same.
- **Read the operands directly.** In `argumentList`, use `expression()` to get the arguments in order. The `predicateFilter` alternative exposes its expression as `predicate`, and `labelReference` exposes its optional expression block as `pluraliser`.
- **Handle `qualifiedExpression` for expressions with square brackets.** A `qualifier` contains an `indexer`, a `keyLookup` or a `filter`. The two filters are `typeFilter` and `predicateFilter`.
- **Read field and node IDs through `DataElementId`.** This token replaces `FieldId` and `NodeId`. Use the `id` token on `referenceInFieldNotation` and `mentionInFieldNotation`. Use `EfxReferenceResolver.dataElementId(token)` to decode a delimited ID. A `referenceInFieldNotation` contains an ID or a navigation, with an optional `/` or `$variable::` prefix. Update visitors and listeners that handled `absoluteFieldReference`, `absoluteNodeReference`, `fieldFromContextExpression` or `nodeFromContextExpression`.
- **Read attributes through `attributeReference`.** It covers both `@currencyID` and `this@currencyID` in expressions and contexts. The first uses the current occurrence.
- **Read entity notation through `referenceInEntityNotation`.** `currentNotice` matches `notice`, `currentContext` matches `this`, and `entityName` matches names such as `Notice` and `Lot`. The `[is …]` filter also uses `entityName`.
- **Handle `reference` and `qualifiedReference`.** A `reference` can be a `baseReference`, a `linkedFieldReference` or an `attributeReference`. A `baseReference` can be a variable or a reference in either notation, including navigation and paths such as `Tender[at 2].value`. A `qualifiedReference` adds zero or more qualifiers. It is the operand of `WITH`, `SELECT` and context iterators.
- **Read entity paths through `unqualifiedReferenceInEntityNotation` and `qualifiedReferenceInEntityNotation`.** In `Lot[at 1].identifier`, the unqualified part is `Lot`, the qualified part is `Lot[at 1]` and the following member path is `.identifier`. Read the ordered identifier tokens from `memberPath.names`. A trailing `:identifier` is a separate `entityReferenceProperty`.
- **Read navigation through `referenceInFieldNotation`.** Each `navigationOperand` gives its `source` and optional qualifiers. Both the source and the final `navigation.target` are `DataElementId` tokens. The compiler requires fields on both sides of `->`. In `A -> B[at 1]`, the index selects the first result of the entire navigation.
- **Handle field properties according to their operand.** A `staticFieldPropertyExpression` takes a `mention`. An `instanceFieldPropertyExpression` takes a `qualifiedReference`, as do `maskedFields`, dictionary indexes and indirect labels. In a `linkedFieldReference`, the qualifiers in `beforeAttribute` select the base field or node and those in `beforeLink` select the field supplying the link.
- **Read field and node names through `mention`.** The `FOR` clause and static field properties use `mentionInFieldNotation` or `mentionInEntityNotation`. Static field properties require a field.

### Java imports

Replace `eu.europa.ted.efx.model.builtins.DateTimeFunctions` with `eu.europa.ted.efx.model.builtins.TemporalFunctions`. The enum now covers date-times as well as dates, times and durations.

If you import any of these classes from `eu.europa.ted.efx.sdk2`, update the imports and recompile.

| Classes | New package |
|---|---|
| `FileSystemIncludedFileResolver`, `IncludeProcessor` | `eu.europa.ted.efx.includes` |
| `EfxErrorReportingLexer`, `EfxErrorStrategy` | `eu.europa.ted.efx.parser` |

### Custom implementations

- **For dependency extraction**, supply `getParentNodeOfField`, `getParentNodeOfNode` and `isNodeRepeatableFromContext` in your `SymbolResolver`, including for field notation. The extractor checks each node relative to its immediate parent.

- **Implement `SymbolResolver.getDataElement(String id)`** for field notation, even if your application uses no business entities. Look up the unescaped ID in the metadata and return `DataElement.field(id)` or `DataElement.node(id)`. Report an unknown ID with `SymbolResolutionException.unknownSymbol(id)` and a shared ID with `SdkInconsistencyException.ambiguousDataElementId(id)`.
- **For references between entities**, support paths from a field to itself, from that field to the parent of the target node and from the parent to the target node. See the [symbol resolver examples](src/main/java/eu/europa/ted/efx/interfaces/README.md).
- **Supply a symbol resolver to both EFX 2 dependency extractors.** The expression extractor still includes unknown IDs in its set while an author is typing. The validation graph distinguishes fields from nodes and reports an unknown ID.
- **If you implement `SymbolResolver`**, add `getDateFieldIdOfTimeField` and `getTimeFieldIdOfDateField`. Return the ID of the paired field, or null if the field has no pair.
- **Custom symbol resolvers must implement** `getAttributeNameOfAttributeField` and `getAttributeFieldCodelistIdOfDataType`. Rename the corresponding overrides as shown under [Deprecations](#deprecations).
- **For optional lookups on a known field**, return `null` when `getRootCodelistOfField`, `getAttributeFieldIdOfField` or `getAttributeNameOfAttributeField` has no value. The default two-argument overload of `getAttributeFieldIdOfField` relies on this convention. Check for `null` if you call these methods directly.
- **The `SymbolResolver` signatures now list the unchecked exceptions.** Throw `SymbolResolutionException` for unknown IDs or unsupported lookups. Throw `SdkInconsistencyException` if the SDK has no root node or a field refers to a missing codelist. The [resolver examples](src/main/java/eu/europa/ted/efx/interfaces/README.md#reporting-lookup-results) show how to construct each exception.
- **If you implement `MarkupGenerator`**, map the new primitive type `EfxDataType.DateTime` in `getEfxDataTypeEquivalent`, for example to `xs:dateTime` for XSLT. A displayed date-time has the field type `FieldTypes.DATE_TIME`.
- **Attribute fields** require the complete path, including the attribute, from `SymbolResolver.getAbsolutePathOfField`. The new default method `ScriptGenerator.contextualizeAttributePath` calls `contextualizePath`. The EFX 1 XPath generator overrides it to preserve the XPath of existing expressions and labels.
- **If you implement `ScriptGenerator`**, add the methods listed below.

| Operation | Required methods |
|---|---|
| Create a date-time | `composeDateTime`, `getCurrentDateTime`, `getDateTimeLiteralEquivalent` |
| Convert between text and a date-time | `composeToDateTimeConversion`, `composeToStringConversion(DateTimeExpression)` |
| Add or subtract a duration | `composeAddition(DateTimeExpression, DurationExpression)`, `composeSubtraction(DateTimeExpression, DurationExpression)` |
| Read parts of a date-time | `composeYearFunction`, `composeMonthFunction`, `composeDayFunction`, `composeHoursFunction`, `composeMinutesFunction` and `composeSecondsFunction` for a `DateTimeExpression` |
| Subtract date-times | `composeSubtraction(DateTimeExpression, DateTimeExpression)` |
| Check uniqueness | `composeUniqueValueCondition(DateTimeExpression, DateTimeSequenceExpression)` |
| Divide and convert durations | `composeDivision(DurationExpression, DurationExpression)`, `composeToDayTimeDurationConversion(DurationExpression)` |
| Round numbers | `composeRoundFunction(NumericExpression, int)` |
| Format date-times | `composeFormatDateTimeShort`, `composeFormatDateTimeMedium`, `composeFormatDateTimeLong` |

### Applications that catch or classify errors

If you catch `EfxCompilationException` or `SymbolResolutionException`, handle `SdkInconsistencyException` separately for SDK data errors. Check the exception type before reading its error code.

| Situation | Previous `SymbolResolutionException` code | New `SdkInconsistencyException` code |
|---|---|---|
| A code label requires a codelist but the field has none | `NO_CODELIST_FOR_FIELD` | `MISSING_CODELIST` |
| A field refers to a codelist missing from the SDK | `UNKNOWN_CODELIST` | `UNKNOWN_CODELIST` |
| A template displays a unit but the supplementary attribute field is missing | `NO_ATTRIBUTE_FOR_FIELD` | `MISSING_ATTRIBUTE_FIELD` |
| The SDK has no root node | `ROOT_NODE_NOT_FOUND` | `ROOT_NODE_NOT_FOUND` |

When a field has no codelist or supplementary attribute field, the resolver returns `null`. The template translator raises an error only when it needs the missing information.

Calling `expandCodelist` with an unknown ID still throws `SymbolResolutionException` with code `UNKNOWN_CODELIST`. Passing an unknown data type ID to `getAttributeFieldCodelistIdOfDataType` now throws `SymbolResolutionException` with code `UNKNOWN_SYMBOL`. The resolver still reports an undefined type referenced by the SDK as `SdkInconsistencyException` with code `UNKNOWN_DATA_TYPE`.

## Business entities in EFX 2

Expressions, view templates and validation rules can refer to fields and nodes by business entity and property name. For example, `WITH Lot SELECT .identifier` selects the same field as `WITH ND-Lot SELECT BT-137-Lot`. In a lot result, `.lotReference` selects the referenced lot and `.lotReference:identifier` reads its stored identifier.

When a field can reference several entities, choose the target with `[is …]` before reading its properties. For example, use `Tender.lotReference[is Lot].identifier` or `Tender.lotReference[is LotsGroup].identifier`. The rewriter uses the destination field of an arrow to recover that choice. It keeps the entity notation when the arrow would follow a different identifier.

A fixed change identifier selects all instances of the entity type. For example, `ChangedSection.internalReference[is Buyer]` selects every buyer when the stored identifier is `BUYER`. Add `[.isGroupLead]` to select the lead. A reference with a single stored ID and a unique target ID selects at most one instance.

Each reference uses one notation. Write `Lot[at 1].identifier` for the first lot's identifier. The spelling `ND-Lot[at 1].identifier` is invalid. Separate references can use either notation, as in `WITH ND-Lot COMPUTE .identifier` or `Lot[BT-137-Lot == 'LOT-0001'].identifier`.

In field notation, `->` follows an `id-ref` from one field to another. For example, `BT-13713-LotResult -> BT-137-Lot` reads the identifier of the referenced lot. The same operation reads inherited properties in polymorphic composition. For example, `OPT-300-Procedure-Buyer -> BT-500-Organization-Company` corresponds to `Buyer.name`. Each operand must be a field ID.

Both notations follow each reference from the field that stores the identifier. The compiler finds the target node's parent relative to that field and matches the identifier among its children. For example, `.mainContractors.isLeader` reads the leader indicator in the subcontractor's tendering party, even when the same organisation belongs to another party. Several references to the same occurrence select it once, in document order.

In entity notation, `:identifier` reads the identifier stored by a reference. For example, `.lotReference:identifier` reads the stored value even if the lot is missing. In a buyer context, `:identifier` is short for `this:identifier` and reads the buyer's reference to its organisation.

A mention identifies an SDK field or node without selecting occurrences. Within `WITH Tender`, `FOR .value` and `#{field|name|.value}` both name `BT-720-Tender`. An attribute must have its own SDK field to be mentioned. For example, `Tender.value@currencyID` names `BT-720-Tender-Currency`. A linked property such as `Tender.value:publicationDate` names the field that the SDK links to the tender value.

Direct labels resolve mentions for explicit `field`, `node` and `indicator` asset types and for field shorthands such as `#{name|.value}`. Other asset IDs stay literal. For example, `#{code|name|notice.lots}` uses `notice.lots` as the literal ID. An ID supplied as text when the asset type is computed also stays literal. Indirect labels such as `#{{Buyer[at 1].buyerLegalType}}` still read field values.

After a dot, EFX reads one identifier. An internal hyphen belongs to the name. For example, `.amount-1` reads the property named `amount-1`. Write `.amount - 1` to subtract one.

An anchored subtype such as `BuyerOrganisation` selects the same occurrences as `Organisation[is BuyerOrganisation]`. The subtype filter runs before an index, a predicate or a property read. For example, `BuyerOrganisation[at 1].name` reads the first buyer organisation's name. A `FOR` clause still names the diagnostic field independently of the selection.

The rewriter prefers a shorter anchor when it selects the same occurrences in the same role. For example, `WITH Tender COMPUTE count(Lot)` keeps `Lot` instead of expanding it to `this.NoticeResult.Notice.lots`. Explicit variable references keep their variable.

The rewriter represents references in field notation with `FieldReference` and references in entity notation with `EntityReference`.

Use `EfxTranslator.rewriteExpression`, `rewriteTemplate` or `rewriteRules` with `Notation.ENTITY` or `Notation.FIELD` from `eu.europa.ted.efx.model.references`. Each method returns EFX source. The template and rules methods accept a string or a file path and preserve include directives. A field or node keeps its ID when the rewriter cannot establish an equivalent entity reference. When rewriting to field notation, the rewriter can move an identity or membership condition from an entity back to the field it selects. For example, `Lot[of $id].procurementScope.title` becomes `BT-21-Lot[BT-137-Lot == $id]`. The rewriter uses the same SDK checks in both directions. It keeps the entity reference if moving the condition could select different occurrences.

Get a rewriter from `EfxTranslatorFactory` with `getEfxExpressionRewriter`, `getEfxRulesRewriter` or `getEfxTemplateRewriter`. The rewriter interfaces offer both notation changes and optional predicate simplification. Rules and templates need a script generator. Rewriting requests no markup or validator generator.

Custom rewriters use `@SdkComponent` with `EFX_EXPRESSION_REWRITER`, `EFX_RULES_REWRITER` or `EFX_TEMPLATE_REWRITER`. Supply a public constructor taking `(SymbolResolver, BaseErrorListener)` for expressions or `(SymbolResolver, ScriptGenerator, BaseErrorListener, TranslatorOptions)` for files. The dependency factory receives the same qualifier when it creates the symbol resolver and script generator.

### Optional support for entity notation

`SymbolResolver.getSequenceOrder(DataElement)` supplies the positions of a field or node relative to its parent. The SDK resolver reads them from the Core Library. Other implementations can keep the default `Optional.empty()`. The Toolkit then retains any step whose removal depends on this information.

- **Supply your own repositories** by passing an `SdkBusinessEntityRepository` as the sixth argument to the `SdkSymbolResolver` constructor. When you supply an SDK folder, `SdkSymbolResolver` loads SDK 2 business entities on first use.
- **Support entity notation in a custom `SymbolResolver`** by implementing the lookups below. The default methods let you continue using field notation without implementing these lookups. Return the field or node as a `DataElement`. Return the property's data type and entity type together in `PropertyType(dataType, entityType)`. For example, a reference to a lot has type `new PropertyType("id-ref", "Lot")`. Use the reserved name `_self_` for the reference that supplies inherited properties in polymorphic composition.
- **For a reference**, `getDataElementOfEntityProperty` returns the field storing the identifier. Pass the same path to `getLookupNodeOfEntityProperty` for the target node ID. For example, `notice.result.lotResults.lotReference` gives `DataElement.field("BT-13713-LotResult")` and `"ND-Lot"`. Return `null` when the lookup has no node, even if the entity type has an anchor.

| Information supplied by a custom `SymbolResolver` | Methods |
|---|---|
| Property in the Notice composition | `getDataElementOfEntityProperty`, `getTypeOfEntityProperty` |
| Target node of a reference in the composition | `getLookupNodeOfEntityProperty` |
| Absolute property names for a field or node | `getEntityNotationsOfField`, `getEntityNotationsOfNode` |
| Possible targets of an `id-ref` field and fixed change identifiers | `getReferencedEntityIdsOfField`, `getChangeIdentifierOfEntity` |
| Business entity declarations | `getBaseEntity`, `getAnchorNodeOfEntity`, `getIdentifierFieldOfEntity`, `getPropertiesOfEntity`, `getDeclaringEntityOfEntityProperty` |
| Parent node in the field metadata | `getParentNodeOfNode` |

## Other additions for applications that extend the toolkit

The new overload `SymbolResolver.getAttributeFieldIdOfField(fieldId, attributeName)` returns the field ID for a named attribute. By default, it calls `getAttributeFieldIdOfField(fieldId)` and returns the supplementary attribute field ID only if the name matches. Override the two-argument method to support additional attributes.

`CallStack.getFunction(name, invocation)` reports an unknown function at the supplied call site. The existing `getFunction(name)` uses the current parser context.

The following classes were package-private in 2.0.0-alpha.12. Applications extending the SDK 2 translators can now access them under `eu.europa.ted.efx`.

| Classes | Package |
|---|---|
| `EfxExpressionVisitor`, `TranslatorListener`, `Origin`, `Subexpression`, `Translation` | `translation` |
| `Clause`, `ExpressionConstruct` | `model.constructs` |
| `TemplateNavigationValidator` (formerly `NavigationCheck`) | `model.templates` |

## Deprecations

The following `SymbolResolver` methods are deprecated for removal. Each old name remains available to callers as a default method that delegates to the new name.

| Deprecated method | Replacement |
|---|---|
| `getAttributeNameFromAttributeField(fieldId)` | `getAttributeNameOfAttributeField(fieldId)` |
| `getAttributeFieldCodelistIdFromDataType(dataTypeId)` | `getAttributeFieldCodelistIdOfDataType(dataTypeId)` |

`SymbolResolver.getAbsolutePathOfFieldWithoutTheAttribute(fieldId)` is deprecated for removal. Neither translator calls it. Keep your implementation until the method is removed from the interface. Use `getAbsolutePathOfField(fieldId)` to read the attribute itself.

`SymbolResolver.getAllNoticeSubtypes()` is deprecated for removal. Call `getNoticeSubtypeIds()` when you need the IDs. Its default implementation calls `getAllNoticeSubtypes()`, which implementers must still provide. The rules translator sorts the IDs in SDK order.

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
