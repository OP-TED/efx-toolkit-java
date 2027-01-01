# Interfaces

Use [`TranslatorDependencyFactory`](TranslatorDependencyFactory.java) to supply the translator with a symbol resolver, the generators it needs and an error listener.

| Interface | What to supply |
|---|---|
| [`SymbolResolver`](SymbolResolver.java) | Metadata lookups and paths to the notice data. Use [`SdkSymbolResolver`](../../eforms/sdk/SdkSymbolResolver.java) for SDK metadata and XML notices. |
| [`ScriptGenerator`](ScriptGenerator.java) | Expressions in your target language. Use [`XPathScriptGenerator`](../xpath/XPathScriptGenerator.java) for XPath. |
| [`MarkupGenerator`](MarkupGenerator.java) | Markup for view templates in your output format. |
| [`ValidatorGenerator`](ValidatorGenerator.java) | Validation files for a set of rules. Use [`SchematronGenerator`](../../eforms/sdk/schematron/SchematronGenerator.java) for Schematron. |

## Reporting lookup results

Implement `getDataElement` even for applications that use only field notation. The compiler supplies the ID exactly as stored, without EFX delimiters or escaping. Look it up in the field and node metadata. Return `DataElement.field(id)` or `DataElement.node(id)` regardless of how the ID is spelled. If both exist, throw `SdkInconsistencyException.ambiguousDataElementId(id)`.

Implement both attribute lookups under their new names. The deprecated methods delegate to these implementations.

| Required method | Returns | Deprecated name |
|---|---|---|
| `getAttributeNameOfAttributeField(fieldId)` | The attribute name without `@`, or `null` for a field that is not an attribute | `getAttributeNameFromAttributeField` |
| `getAttributeFieldCodelistIdOfDataType(dataTypeId)` | The root codelist ID of the supplementary attribute, or `null` when it has no codelist | `getAttributeFieldCodelistIdFromDataType` |

Return the complete path of an attribute field from `getAbsolutePathOfField` and `getRelativePathOfField`. For example, the path of `BT-720-Tender-Currency` ends in `cbc:PayableAmount/@currencyID`. Neither translator calls `getAbsolutePathOfFieldWithoutTheAttribute`. The deprecated method remains part of the interface until its removal.

EFX 2 reads the attribute on the path the expression selected. EFX 1 calls `ScriptGenerator.contextualizeAttributePath` for attribute values and indirect labels. Its default implementation calls `contextualizePath`. The EFX 1 XPath generator keeps the original spelling by making the owning element relative to the context before appending the attribute. This works even when the SDK has no field ID for the owning element.

For a known field with no codelist, `getRootCodelistOfField` returns `null`. If a template needs the codelist to display a code label, the translator reports the missing metadata. For a known field or node with no entity notation, return an empty list.

The [`SymbolResolver`](SymbolResolver.java) signatures list the unchecked exceptions for each lookup. Use the factory methods on the exception classes.

| Situation | Example |
|---|---|
| The caller supplies an unknown field ID | `throw SymbolResolutionException.unknownSymbol(fieldId);` |
| The caller asks to expand an unknown codelist | `throw SymbolResolutionException.unknownCodelist(codelistId);` |
| A field in the SDK refers to a missing codelist | `throw SdkInconsistencyException.unknownCodelist(fieldId, codelistId);` |

Create a fresh exception for each failure. The translator can attach the location of the EFX reference to a `SymbolResolutionException`.

## Supporting entity notation in SDK 2

If your application uses only field notation, keep the default implementations of the entity notation methods. To support entity notation, supply the SDK metadata through `SymbolResolver`. The translator resolves references and applies subtype filters. It uses the same field and node addresses for both notations.

Return the data type and the entity type independently in `PropertyType(dataType, entityType)`.

| Property | Result |
|---|---|
| A primitive value | `new PropertyType("text", null)` |
| A structural property | `new PropertyType(null, "Lot")` |
| A reference to a lot | `new PropertyType("id-ref", "Lot")` |
| A standalone identifier reference | `new PropertyType("id-ref", null)` |

Pass the same absolute property path to both methods. `getDataElementOfEntityProperty` returns the field or node at that path. For a reference, this is the field storing the identifier. `getLookupNodeOfEntityProperty` returns the node ID from the corresponding lookup in the composition.

| Property path | `getDataElementOfEntityProperty` | `getLookupNodeOfEntityProperty` |
|---|---|---|
| `notice.lots` | `DataElement.node("ND-Lot")` | `null` |
| `notice.lots.identifier` | `DataElement.field("BT-137-Lot")` | `null` |
| `notice.result.lotResults.lotReference` | `DataElement.field("BT-13713-LotResult")` | `"ND-Lot"` |
| `notice.buyers._self_` | `DataElement.field("OPT-300-Procedure-Buyer")` | `"ND-Organization"` |
| `notice.result.tenders.lotReference` | `DataElement.field("BT-13714-Tender")` | `null` |

Return `null` for an unknown path. For a known property, return its type even when a binding is missing. Return `null` for each missing binding independently. A standalone `id-ref` has a field and no lookup.

A lookup can identify a node for an entity that has no anchor. If the lookup has no node ID, return `null` even if the entity has an anchor. The stored identifier remains available through `:identifier`. For example, `Tender.lotReference:identifier` reads the value in the tender, while `Tender.lotReference[is Lot].identifier` selects the identifier of the lot.

- **Reference targets** come from the field's `referencedBusinessEntityIds`. Return the complete list in `getReferencedEntityIdsOfField`, even when the composition gives only one node. For example, `BT-13714-Tender` can reference `LotsGroup` and `Lot`. Return an empty list when the field supplies no targets.
- **Matching a reference** uses `getIdentifierFieldOfTargetEntity(targetEntity)`. Supply the field ID to compare on an instance of that concrete entity, or `null` if it has no such field. The default uses the bound `_self_` field at the entity's node or an identifier declaration on the entity or a base entity. For example, `getIdentifierFieldOfEntity("Tenderer")` returns `null` because the entity declares no identifier. `getIdentifierFieldOfTargetEntity("Tenderer")` returns `"OPT-300-Tenderer"`, the tenderer's reference to its organisation. For a role with no anchor whose field is given only by the composition, supply the field ID directly.
- **Fixed change identifiers** come from `changeIdentification.changeIdentifier`. In `getChangeIdentifierOfEntity`, return that value only when the entity uses a fixed change identifier. Return `null` when it uses its instance identifier or has no change identifier. For example, `getChangeIdentifierOfEntity("Buyer")` returns `"BUYER"` for all buyers, while `getIdentifierFieldOfTargetEntity("Buyer")` returns `"OPT-300-Procedure-Buyer"` for an individual buyer. For `Lot`, the methods return `null` and `"BT-137-Lot"` respectively.
- **Reverse lookups** must return absolute names starting at `notice`, in composition order. Include the same reference path in `getEntityNotationsOfField` for its stored identifier and in `getEntityNotationsOfNode` for its target.
- **Entity declarations** include inherited properties. In `getPropertiesOfEntity`, list each reference once, including `_self_` where the SDK defines it. Use the corresponding `_lookup_…_` entry to identify the target node.
- **Inheritance** comes from the entity hierarchy. Return the SDK identifier of the immediate base entity from `getBaseEntity`, or `null` if there is none. For polymorphic composition, expose the reference to the immediate base entity under the reserved name `_self_`, regardless of how your data source names it. For example, `notice.buyers._self_` has type `new PropertyType("id-ref", "BuyerOrganisation")`. Another reference to the same entity type retains its own name. EFX authors access inherited properties directly.
- **Attribute lookups** use `getAttributeFieldIdOfField(fieldId)` for the supplementary attribute and `getAttributeFieldIdOfField(fieldId, attributeName)` for a named attribute. The default two-argument method checks the supplementary attribute’s name. Override it if your data source supports additional attributes.

## Supplying structural metadata

`getSequenceOrder(DataElement)` returns an optional list of positive positions from the declared parent to a field or node. Each number is relative to the preceding step. The root has a present, empty list. An attribute has the order of its element. `getFieldIdOfAttributeField` identifies that element.

The default `Optional.empty()` means that the information is unavailable. Use it when your data source cannot supply the complete sequence. If you supply positions, use the same positions for shared intermediate containers. Distinct selections can share a position, as lots and parts do. Keep the metadata consistent with the bindings in your resolver.

The translator and rewriter use these relationships to decide whether changing a route would preserve the selected occurrences. Your resolver only supplies the metadata.

## Following a reference

For `SubContractor.mainContractors.isLeader`, the target is a tenderer. The same organisation can be a tenderer in several parties. Resolve these paths for each selected main contractor ID.

| Resolver call | What the path selects |
|---|---|
| `getRelativePathOfField("OPT-301-Tenderer-MainCont", "OPT-301-Tenderer-MainCont")` | The current field, which stores the organisation ID |
| `getRelativePathOfNode("ND-TenderingParty", "OPT-301-Tenderer-MainCont")` | The tendering party containing this field |
| `getRelativePathOfNode("ND-Tenderer", "ND-TenderingParty")` | The tenderers in that party |
| `getRelativePathOfField("OPT-300-Tenderer", "ND-Tenderer")` | The organisation ID stored on each tenderer in `_self_` |

The parent comes from `getParentNodeOfNode("ND-Tenderer")`. When implementing `ScriptGenerator.joinPaths`, evaluate the second path relative to each occurrence selected by the first. Return each selected node once in document order. Two nodes with equal identifiers are still distinct occurrences.
