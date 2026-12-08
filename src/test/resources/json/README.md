# SDK 2 Test Data

This folder contains mock data for testing EFX SDK version 2 functionality.

## Node Hierarchy

```
ND-Root (non-rep)
|
+-- ND-SubNode (non-rep)
|   +-- ND-SubSubNode (non-rep)          <- non-rep in non-rep
|   +-- ND-SubSubNode2 (non-rep)         <- non-rep in non-rep (sibling)
|   +-- ND-RepeatableInSubNode (REP)     <- rep in non-rep
|   +-- ND-RepeatableInSubNode2 (REP)    <- rep in non-rep (sibling)
|
+-- ND-RepeatableNode (REP)
|   +-- ND-NonRepeatableSubNode (non-rep)       <- non-rep in rep
|   |   +-- ND-RepeatableSubSubNode (REP)       <- rep in non-rep in rep
|   +-- ND-NonRepeatableSubNode2 (non-rep)      <- non-rep in rep (sibling)
|   +-- ND-RepeatableInRepeatableNode (REP)     <- rep in rep
|   +-- ND-RepeatableInRepeatableNode2 (REP)    <- rep in rep (sibling)
|   +-- ND-PrivacyInRepeatableNode (non-rep)   <- privacy code 'test-priv' (text + date fields)
|   +-- ND-PrivacyInRepeatableNode2 (non-rep)  <- privacy code 'num-priv' (number field)
```

## Repeatability Coverage

The structure covers all 4 parent/child repeatability combinations:

| Parent Type | Child Type | Nodes |
|-------------|------------|-------|
| Non-rep | Non-rep | ND-SubSubNode, ND-SubSubNode2 |
| Non-rep | Rep | ND-RepeatableInSubNode, ND-RepeatableInSubNode2 |
| Rep | Non-rep | ND-NonRepeatableSubNode, ND-NonRepeatableSubNode2 |
| Rep | Rep | ND-RepeatableInRepeatableNode, ND-RepeatableInRepeatableNode2 |

Sibling pairs enable cross-branch backtracking tests.

## Field Naming Convention

Fields use the pattern `BT-XY-Type` where:
- **X** = Branch (1 = ND-SubNode branch, 2 = ND-RepeatableNode branch)
- **Y** = Node within branch (1-4 for children of each branch, 5 for deeper nesting)
- **Type** = Data type (Text, TextMultilingual, Indicator, Number, Date, Time, Measure)

| Prefix | Parent Node | Repeatability from Root |
|--------|-------------|------------------------|
| BT-00-* | ND-Root | scalar |
| BT-11-* | ND-SubSubNode | scalar |
| BT-12-* | ND-SubSubNode2 | scalar |
| BT-13-* | ND-RepeatableInSubNode | SEQUENCE (self-rep) |
| BT-14-* | ND-RepeatableInSubNode2 | SEQUENCE (self-rep) |
| BT-21-* | ND-NonRepeatableSubNode | SEQUENCE (ancestor-rep) |
| BT-22-* | ND-NonRepeatableSubNode2 | SEQUENCE (ancestor-rep) |
| BT-23-* | ND-RepeatableInRepeatableNode | SEQUENCE (self + ancestor) |
| BT-24-* | ND-RepeatableInRepeatableNode2 | SEQUENCE (self + ancestor) |
| BT-25-* | ND-RepeatableSubSubNode | SEQUENCE (self + ancestor) |

## Privacy Test Data

As in SDK 2, the disclosure data is given once for the whole notice, not per field. A field that
can be withheld names its disclosure group in `disclosureControl.groupId`, and the SDK field
repository links it to the four notice-level disclosure fields:

| Field ID | Purpose | Type | Parent node |
|----------|---------|------|-------------|
| BT-195-notice | Identifier of an undisclosed group | code | ND-UndisclosedGroupReference |
| BT-196-notice | Justification description | text-multilingual | ND-NondisclosureJustification |
| BT-197-notice | Justification code | code | ND-NondisclosureJustification |
| BT-198-notice | Disclosure date | date | ND-NoticeInformationNondisclosure |

The nodes: `ND-NoticeInformationNondisclosure` (parent `ND-Root`, element
`NoticeInformationNondisclosure`) holds `ND-UndisclosedGroupReference` (repeatable, element
`NondisclosureReference`) and `ND-NondisclosureJustification` (element `NondisclosureJustification`).

The test data has no `specialPurpose` map, like the SDK 2 files, so the repository uses these four
identifiers by default.

Fields that can be withheld:

| Field ID | Type | Disclosure group |
|----------|------|------------------|
| BT-00-Text-In-Repeatable-Node | text | test-priv |
| BT-00-Date-In-Repeatable-Node | date | test-priv |
| BT-00-Number-In-Repeatable-Node | number | num-priv |
| BT-00-Conditional-In-Repeatable-Node | text, withheld only where its withholding condition is true (`BT-00-Text-In-Repeatable-Node == 'x'`) | test-priv |
| BT-00-Code-In-Repeatable-Node | code | code-priv |
| BT-00-Indicator-In-Repeatable-Node | indicator | code-priv |
| BT-00-Conditional-Code-In-Repeatable-Node | code, withheld only where its withholding condition is true (`BT-00-Text-In-Repeatable-Node == 'x'`) | test-priv |
| BT-00-Amount-In-Repeatable-Node | amount, with a unit (its currency, `BT-00-Amount-In-Repeatable-Node-Currency`) | amount-priv |
| BT-00-Repeatable-Text | text (repeatable) | rep-text-priv |
| BT-00-Text-Multilingual | text-multilingual | ml-text-priv |

`BT-00-Text-In-Repeatable-Node` and `BT-00-Date-In-Repeatable-Node` share a group, which tests
that several fields can share one and that the mask depends on the type (string mask
`'unpublished'` versus date mask `'1970-01-01Z'`).

The nodes `ND-PrivacyInRepeatableNode`, `ND-PrivacyInRepeatableNode2`, `ND-PrivacyForRepeatableText`
and `ND-PrivacyForMultilingualText`, and their fields `BT-195(BT-00)-…` to `BT-198(BT-00)-…`, come
from the per-field model of SDK 1. They are no longer disclosure fields; some tests still use them
as ordinary nodes and fields with predicates in their XPath.

## Files

- `2.0/fields/fwd/nodes.json` and `2.0/fields/fwd/fields.json` - Node and field definitions with XPath expressions, in the fwd format of SDK 2
- `2.0/fields/fwd/data-types.json` - An exact copy of the data types of SDK 2
- `1.0/fields/fields.json` - Node and field definitions of SDK 1, in its fields.json format

## Test Scenarios Enabled

1. **Scalar vs SEQUENCE resolution** - Fields in non-rep vs rep contexts
2. **Ancestor repeatability** - Fields under repeatable ancestors
3. **Cross-branch navigation** - Paths that backtrack through parent nodes
4. **Multiple data types** - Each node has fields of 7 different types
5. **Privacy settings** - Fields with privacy metadata (withheld/disclosed conditions)
