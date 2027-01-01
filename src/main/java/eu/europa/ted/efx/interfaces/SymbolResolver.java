/*
 * Copyright 2022 European Union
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
package eu.europa.ted.efx.interfaces;

import static eu.europa.ted.efx.exceptions.TranslatorConfigurationException.invalidEntityDeclaration;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import eu.europa.ted.eforms.sdk.entity.SdkNoticeSubtype;
import eu.europa.ted.efx.exceptions.SdkInconsistencyException;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.exceptions.TranslatorConfigurationException;
import eu.europa.ted.efx.model.PrivacySetting;
import eu.europa.ted.efx.model.expressions.PathExpression;
import eu.europa.ted.efx.model.types.FieldTypes;

/**
 * Looks up fields, nodes, codelists and business entities for EFX translators.
 *
 * Return null for an absent optional value and an empty list for a search with no matches.
 * For example, a known field may have no codelist. The translator decides whether a particular
 * use of the field requires one.
 *
 * For an unknown ID supplied by the caller, throw {@link SymbolResolutionException} using
 * {@link SymbolResolutionException#unknownSymbol(String)} or
 * {@link SymbolResolutionException#unknownCodelist(String)}. If the SDK itself refers to
 * missing or inconsistent metadata, throw {@link SdkInconsistencyException}. Both exceptions
 * are unchecked. The method signatures document when to use them.
 *
 * Applications using only field notation can omit the SDK 2 lookups for entity notation.
 * An absolute reference in entity notation follows a published composition path such as {@code notice.lots.identifier}.
 * Entity names in these methods are SDK type IDs. An unknown entity raises a symbol resolution
 * error. A known entity may have no base entity, node anchor or instance identifier.
 *
 * Composition lookups describe the finite paths published under {@code notice}. A property
 * declared on a type can be absent at a particular occurrence. For a reference, the property
 * supplies the field storing the identifier and its lookup supplies the target node.
 *
 * Every class of the paths a resolver returns, the toolkit's own or a subclass of them, must have
 * a public constructor that takes the path's script alone. The translators and their script
 * generator build expressions of the class of a path with that constructor, around the scripts
 * they compose.
 *
 * A resolver raises a new exception for each error. The translators write the position of an
 * error in the EFX source into the exception (see
 * {@link eu.europa.ted.efx.exceptions.EfxCompilationException}), so an exception raised again would
 * give the position of the first error.
 */
public interface SymbolResolver {

  /**
   * A field or node named by its SDK identifier.
   *
   * @param id the identifier as stored in the SDK
   * @param kind whether the identifier names a field or a node
   */
  record DataElement(String id, Kind kind) {
    /** The kind of SDK definition that the ID names. */
    public enum Kind {
      /** A field, for example {@code BT-137-Lot}. */
      FIELD,
      /** A node, for example {@code ND-Lot}. */
      NODE
    }

    /**
     * Describes a known field without looking it up in the SDK.
     *
     * @param id the SDK field ID
     * @return the supplied ID marked as a field
     */
    public static DataElement field(String id) { return new DataElement(id, Kind.FIELD); }

    /**
     * Describes a known node without looking it up in the SDK.
     *
     * @param id the SDK node ID
     * @return the supplied ID marked as a node
     */
    public static DataElement node(String id) { return new DataElement(id, Kind.NODE); }
  }

  /**
   * Looks up an ID in the SDK to find out whether it names a field or a node.
   * For example, {@code BT-137-Lot} names a field and {@code ND-Lot} names a node.
   * Use the SDK definitions to determine the kind, even when the ID follows a familiar pattern.
   *
   * @param id the ID as stored in the SDK, without EFX delimiters or escaping
   * @return the ID and its kind
   * @throws SymbolResolutionException if neither a field nor a node has this ID
   * @throws SdkInconsistencyException if a field and a node share this ID
   */
  DataElement getDataElement(String id) throws SymbolResolutionException, SdkInconsistencyException;

  /**
   * Gives the positions of the XML elements between the declared parent node and this field
   * or node, including the final element. Each position is relative to the preceding step.
   * For example, {@code [9, 10]} means the ninth position under the parent, then the tenth
   * position inside that element. An attribute has the same positions as its owning element.
   *
   * The rewriter uses these positions to check whether two paths select the same occurrences.
   * Different roles of the same XML element can share a position.
   *
   * @param element the SDK field or node to locate
   * @return the sequence of positive positions, {@code Optional.of(List.of())} for the root,
   *         or {@code Optional.empty()} if the SDK supplies no ordering information
   * @throws SymbolResolutionException if the resolver cannot find the field or node
   */
  default Optional<List<Integer>> getSequenceOrder(DataElement element) throws SymbolResolutionException {
    return Optional.empty();
  }

  /**
   * Describes the value of a property. A primitive property has a data type, a contained
   * entity has an entity type, and a reference has both. For example, a reference to a lot
   * has data type {@code id-ref} and entity type {@code Lot}. An {@code id-ref} without an
   * entity type is a primitive value.
   *
   * @param dataType the SDK data type, or {@code null} for a contained entity
   * @param entityType the contained or referenced entity type, or {@code null} for a primitive
   */
  record PropertyType(String dataType, String entityType) {}

  /**
   * Finds the field or node the SDK assigns to a property at the given place in the notice.
   * A primitive property gives its field. A contained entity gives its node. A reference gives
   * the field that stores the identifier.
   *
   * For example, {@code notice.result.lotResults.lotReference} gives the field
   * {@code BT-13713-LotResult} on the lot result. To find the lots to search, pass the same
   * path to {@link #getLookupNodeOfEntityProperty(String)}.
   *
   * @param absoluteEntityNotation a path starting with {@code notice}, or {@code notice} itself
   * @return the field or node, or {@code null} if the path is unknown or has no field or node
   * @throws SymbolResolutionException if business entity metadata is unavailable
   */
  default DataElement getDataElementOfEntityProperty(String absoluteEntityNotation)
      throws SymbolResolutionException {
    throw SymbolResolutionException.businessEntitiesUnavailable();
  }

  /**
   * Lists all paths from the notice to properties that use this field. If the field stores
   * a reference, return the path of the reference property itself. For instance,
   * {@code BT-13713-LotResult} gives {@code notice.result.lotResults.lotReference}.
   * The translator adds {@code :identifier} when the expression reads the stored identifier.
   *
   * @param fieldId the SDK field ID
   * @return absolute property paths in notice composition order, or an empty list if no
   *         property uses the field
   * @throws SymbolResolutionException if the field is unknown or business entity metadata is unavailable
   */
  default List<String> getEntityNotationsOfField(String fieldId) throws SymbolResolutionException {
    throw SymbolResolutionException.businessEntitiesUnavailable();
  }

  /**
   * Lists the paths that use this node, including references that look for a target here.
   * For example, {@code ND-Lot} can occur both at {@code notice.lots} and as the lookup node
   * of {@code notice.result.lotResults.lotReference}. Include internal SDK properties and
   * the path {@code notice} for the root.
   *
   * @param nodeId the SDK node ID
   * @return absolute paths in notice composition order, or an empty list if no path uses the node
   * @throws SymbolResolutionException if the node is unknown or business entity metadata is unavailable
   * @throws SdkInconsistencyException if the SDK has no root node
   */
  default List<String> getEntityNotationsOfNode(String nodeId)
      throws SymbolResolutionException, SdkInconsistencyException {
    throw SymbolResolutionException.businessEntitiesUnavailable();
  }

  /**
   * Describes what the property holds at this path, even if it has no field or node.
   * For example, {@code notice.lots} contains instances of {@code Lot}, whereas
   * {@code notice.result.lotResults.lotReference} holds an {@code id-ref} to a {@code Lot}.
   * Use the target type selected by the lookup. The reserved property {@code _self_}
   * refers to the immediate base entity in a polymorphic composition.
   *
   * @param absoluteEntityNotation a path starting with {@code notice}, or {@code notice} itself
   * @return the data type, entity type or both, or {@code null} if there is no such path
   * @throws SymbolResolutionException if business entity metadata is unavailable
   * @throws SdkInconsistencyException if the SDK gives an incomplete reference declaration
   */
  default PropertyType getTypeOfEntityProperty(String absoluteEntityNotation)
      throws SymbolResolutionException, SdkInconsistencyException {
    throw SymbolResolutionException.businessEntitiesUnavailable();
  }

  /**
   * Finds the node where this reference looks for matching instances.
   * For {@code notice.result.lotResults.lotReference}, the lookup node is {@code ND-Lot}.
   * The translator compares the stored reference with the field returned by
   * {@link #getIdentifierFieldOfTargetEntity(String)} on each candidate lot.
   *
   * @param absoluteEntityNotation the absolute path of the reference property
   * @return the lookup node ID, or {@code null} if the path is unknown or has no lookup node.
   *         Do not substitute the entity type's anchor when a lookup has no node.
   * @throws SymbolResolutionException if business entity metadata is unavailable
   */
  default String getLookupNodeOfEntityProperty(String absoluteEntityNotation)
      throws SymbolResolutionException {
    throw SymbolResolutionException.businessEntitiesUnavailable();
  }

  /**
   * Finds the entity type from which this type directly inherits its properties.
   * For example, {@code Buyer} derives from {@code BuyerOrganisation}, which in turn
   * derives from {@code Organisation}. For {@code Buyer}, return {@code BuyerOrganisation}.
   *
   * @param entityName the SDK entity type ID
   * @return the immediate base type ID, or {@code null} if the entity has no base type
   * @throws SymbolResolutionException if the entity is unknown or business entity metadata is unavailable
   */
  default String getBaseEntity(String entityName) throws SymbolResolutionException {
    throw SymbolResolutionException.businessEntitiesUnavailable();
  }

  /**
   * Finds the XML node the SDK declares for instances of this entity type.
   * For example, each {@code Lot} starts at {@code ND-Lot}. To find the node specified
   * by a particular reference, use {@link #getLookupNodeOfEntityProperty(String)}.
   *
   * @param entityName the SDK entity type ID
   * @return the declared node ID, or {@code null} if the type has no anchor node
   * @throws SymbolResolutionException if the entity is unknown or business entity metadata is unavailable
   */
  default String getAnchorNodeOfEntity(String entityName) throws SymbolResolutionException {
    throw SymbolResolutionException.businessEntitiesUnavailable();
  }

  /**
   * Returns the identifier field declared on this entity type itself.
   * For example, {@code Tenderer} declares no identifier, so this method returns
   * {@code null}. A tenderer still stores its organisation's identifier. To find the
   * field to compare when following a reference, use {@link #getIdentifierFieldOfTargetEntity(String)}.
   *
   * @param entityName the SDK entity type ID
   * @return the declared field ID, or {@code null} if the type declares no identifier field
   * @throws SymbolResolutionException if the entity is unknown or business entity metadata is unavailable
   */
  default String getIdentifierFieldOfEntity(String entityName) throws SymbolResolutionException {
    throw SymbolResolutionException.businessEntitiesUnavailable();
  }

  /**
   * Finds the field to read on each candidate when following a reference.
   * For example, a lot result stores a lot ID in {@code BT-13713-LotResult}.
   * Calling this method with {@code Lot} returns {@code BT-137-Lot}. Compare the values
   * of these two fields to find the matching lot.
   *
   * For {@code Tenderer}, compare the organisation ID stored on each tenderer in
   * {@code OPT-300-Tenderer}. This method returns that field even though
   * {@link #getIdentifierFieldOfEntity(String) getIdentifierFieldOfEntity("Tenderer")}
   * returns {@code null}.
   *
   * The default checks the role's {@code _self_} field at its anchor, then the declared
   * identifier. It repeats these checks on base types as needed. If a role has no anchor and
   * only its composition identifies the field, override this method to supply the ID.
   *
   * @param targetEntity the SDK entity type to find, for example {@code Lot} or {@code Tenderer}
   * @return the field ID to compare, or {@code null} if no such field exists on the target
   * @throws SymbolResolutionException if the entity is unknown or business entity metadata is unavailable
   * @throws TranslatorConfigurationException if role definitions disagree or the hierarchy has a cycle
   * @throws SdkInconsistencyException if a required SDK definition is incomplete
   */
  default String getIdentifierFieldOfTargetEntity(String targetEntity)
      throws SymbolResolutionException, TranslatorConfigurationException, SdkInconsistencyException {
    var anchor = this.getAnchorNodeOfEntity(targetEntity);
    var visited = new HashSet<String>();
    for (String type = targetEntity; type != null;) {
      if (!visited.add(type)) {
        throw invalidEntityDeclaration(type, "Cyclic parent declaration.");
      }
      var base = this.getBaseEntity(type);
      var field = anchor == null || base == null ? null : this.roleIdentifierField(anchor, type, base);
      if (field == null) {
        field = this.getIdentifierFieldOfEntity(type);
      }
      if (field != null) {
        return anchor == null || this.isFieldWithinNode(field, anchor) ? field : null;
      }
      type = base;
    }
    return null;
  }

  /**
   * Finds the field where this role stores its link to its immediate base entity.
   * All occurrences of the role at the same node must agree on this field.
   *
   * @param anchor the node on which the role occurs
   * @param type the entity type that plays the role
   * @param base the immediate base type that the role refers to
   * @return the field ID for {@code _self_}, or {@code null} if no such field is mapped
   */
  private String roleIdentifierField(String anchor, String type, String base) {
    var role = new PropertyType(null, type);
    var reference = new PropertyType(FieldTypes.ID_REF.getName(), base);
    String field = null;
    for (var path : this.getEntityNotationsOfNode(anchor)) {
      if (!role.equals(this.getTypeOfEntityProperty(path))) {
        continue;
      }
      var self = path + "._self_";
      var link = this.getTypeOfEntityProperty(self);
      if (link == null) {
        continue;
      }
      if (!reference.equals(link)) {
        throw invalidEntityDeclaration(self, "Expected a reference to the immediate base entity.");
      }
      var candidate = this.getDataElementOfEntityProperty(self);
      if (candidate == null) {
        continue;
      }
      if (candidate.kind() != DataElement.Kind.FIELD || field != null && !field.equals(candidate.id())) {
        throw invalidEntityDeclaration(self, "Expected one target identifier field for " + type + ".");
      }
      field = candidate.id();
    }
    return field;
  }

  /**
   * Walks from the field's parent to the root to check whether the field lies under the
   * target node. A field in another branch cannot identify an occurrence at this node.
   *
   * @param field the SDK field ID to check
   * @param anchor the node ID to look for among the field's ancestors
   * @return whether the field lies under that node
   */
  private boolean isFieldWithinNode(String field, String anchor) {
    var visited = new HashSet<String>();
    for (var node = this.getParentNodeOfField(field); node != null; node = this.getParentNodeOfNode(node)) {
      if (anchor.equals(node)) {
        return true;
      }
      if (!visited.add(node)) {
        throw invalidEntityDeclaration(node, "Cyclic parent declaration.");
      }
    }
    return false;
  }

  /**
   * Lists the entity types whose identifiers this field may store.
   * For example, {@code BT-13714-Tender} can refer to a {@code LotsGroup} or a {@code Lot}.
   * Return all the permitted types, even when one property uses only one of them.
   *
   * @param fieldId the SDK ID of the field that stores the reference
   * @return the target type IDs in SDK order, or an empty list if no targets are specified
   * @throws SymbolResolutionException if the field is unknown
   */
  default List<String> getReferencedEntityIdsOfField(String fieldId) throws SymbolResolutionException {
    return List.of();
  }

  /**
   * Finds the fixed identifier used for this type in a change notice.
   * For example, {@code BUYER} identifies all buyers together. A lot uses its own instance
   * identifier, so this method returns {@code null} for {@code Lot}.
   *
   * @param entityName the SDK entity type ID
   * @return the fixed change identifier, or {@code null} if the type has none or uses
   *         its instance identifier instead
   * @throws SymbolResolutionException if the entity is unknown or business entity metadata is unavailable
   * @see #getIdentifierFieldOfTargetEntity(String)
   */
  default String getChangeIdentifierOfEntity(String entityName) throws SymbolResolutionException {
    return null;
  }

  /**
   * Lists the property names available on the entity, including inherited properties.
   * For example, {@code Buyer} has its own {@code buyerLegalType} and inherits {@code name}.
   * Include {@code _self_} when present. A reference contributes one property name,
   * even when the SDK stores its lookup details separately.
   *
   * @param entityName the SDK entity type ID
   * @return the property names, or an empty list for an entity with no properties
   * @throws SymbolResolutionException if the entity is unknown or business entity metadata is unavailable
   */
  default List<String> getPropertiesOfEntity(String entityName) throws SymbolResolutionException {
    throw SymbolResolutionException.businessEntitiesUnavailable();
  }

  /**
   * Finds the entity type that declares the property visible on the given type.
   * For {@code Buyer}, the property {@code name} is declared by {@code Organisation},
   * whereas {@code buyerLegalType} is declared by {@code Buyer} itself.
   *
   * @param entityName the SDK entity type on which to look up the property
   * @param propertyName a single property name, such as {@code name}
   * @return the declaring entity type ID, or {@code null} if the property is absent
   * @throws SymbolResolutionException if the entity is unknown or business entity metadata is unavailable
   */
  default String getDeclaringEntityOfEntityProperty(String entityName, String propertyName)
      throws SymbolResolutionException {
    throw SymbolResolutionException.businessEntitiesUnavailable();
  }

  /**
   * Finds the immediate parent of a node in the SDK's XML hierarchy.
   * For example, the parent of {@code ND-Lot} is {@code ND-Root}. Dependency extraction
   * follows these links to find repeatable groups that contain the node.
   *
   * @param nodeId the SDK node ID
   * @return its parent node ID, or {@code null} for the root node
   * @throws SymbolResolutionException if the node is unknown or the resolver does not support this lookup
   */
  default String getParentNodeOfNode(String nodeId) throws SymbolResolutionException {
    throw SymbolResolutionException.businessEntitiesUnavailable();
  }

  /**
   * Gets the identifier of the parent node of the given field.
   * 
   * This information is typically retrieved directly from the eForms SDK.
   * 
   * @param fieldId The identifier of the field to look for.
   * @return The identifier of the parent node of the given field.
   * @throws SymbolResolutionException if the field ID is unknown.
   */
  public String getParentNodeOfField(final String fieldId) throws SymbolResolutionException;

  /**
   * Gets the path that can be used to locate the given field in the data source, relative to
   * another given path.
   * 
   * The "path" points to a location in the data source. The path will be eventually used to
   * retrieve the data from the data source. Typically, the data source is an XML file, in which
   * case the path should be an XPath. If the data source is a JSON file, then the path should be a
   * JsonPath. If you intend to use a function call to retrieve the data from the data source then
   * that is what you should return as path. In general keep in mind that the path is used as target
   * language script.
   *
   * @param fieldId The identifier of the field to look for.
   * @param contextPath The path relative to which we expect to find the return value.
   * @return The path to the given field relative to the given contextPath.
   * @throws SymbolResolutionException if the field ID is unknown.
   * @throws SdkInconsistencyException if the field type is invalid or the SDK has no root node.
   * @deprecated Use {@link #getRelativePathOfField(String, String)} instead.
   */
  @Deprecated(since = "2.0.0-alpha.6", forRemoval = true)
  public PathExpression getRelativePathOfField(final String fieldId,
      final PathExpression contextPath) throws SymbolResolutionException, SdkInconsistencyException;

  /**
   * Gets the path that can be used to locate the given field in the data source, relative to the
   * given context (node or field).
   *
   * @param fieldId The identifier of the field to look for.
   * @param contextId The identifier of the context node or field.
   * @return The path to the given field relative to the given context.
   * @throws SymbolResolutionException if the field or context ID is unknown.
   * @throws SdkInconsistencyException if the field type is invalid or the SDK has no root node.
   */
  public PathExpression getRelativePathOfField(final String fieldId, final String contextId)
      throws SymbolResolutionException, SdkInconsistencyException;

  /**
   * Gets the path that can be used to locate the given node in the data source, relative to another
   * given path.
   *
   * See {@link #getRelativePathOfField(String, PathExpression)} for a description of the concept of "path".
   *
   * @param nodeId The identifier of the node to look for.
   * @param contextPath The path relative to which we expect to find the return value.
   * @return The path to the given node relative to the given context path.
   * @throws SymbolResolutionException if the node ID is unknown.
   * @throws SdkInconsistencyException if the SDK has no root node.
   * @deprecated Use {@link #getRelativePathOfNode(String, String)} instead.
   */
  @Deprecated(since = "2.0.0-alpha.6", forRemoval = true)
  public PathExpression getRelativePathOfNode(final String nodeId,
      final PathExpression contextPath) throws SymbolResolutionException, SdkInconsistencyException;

  /**
   * Gets the path that can be used to locate the given node in the data source, relative to the
   * given context (node or field).
   *
   * @param nodeId The identifier of the node to look for.
   * @param contextId The identifier of the context node or field.
   * @return The path to the given node relative to the given context.
   * @throws SymbolResolutionException if the node or context ID is unknown.
   * @throws SdkInconsistencyException if the SDK has no root node.
   */
  public PathExpression getRelativePathOfNode(final String nodeId, final String contextId)
      throws SymbolResolutionException, SdkInconsistencyException;

  /**
   * Converts an absolute path to a relative path based on the given context.
   *
   * @param absolutePath The absolute path to convert.
   * @param contextPath The context path to make the result relative to.
   * @return The path relative to the given context.
   * @deprecated Use {@link ScriptGenerator#contextualizePath(PathExpression, PathExpression)} instead.
   *             Path contextualization is target-language-specific and belongs on ScriptGenerator.
   */
  @Deprecated(forRemoval = true)
  public PathExpression getRelativePath(PathExpression absolutePath, PathExpression contextPath);

  /**
   * Gets the absolute path that can be used to locate a field in the data source.
   * For an attribute field the path includes the attribute, for example {@code /@currencyID}.
   * 
   * See {@link #getRelativePathOfField(String, PathExpression)} for a description of the concept of "path".
   * 
   * @param fieldId The identifier of the field to look for.
   * @return The absolute path to the field as a PathExpression.
   * @throws SymbolResolutionException if the field ID is unknown.
   * @throws SdkInconsistencyException if the field type is invalid or the SDK has no root node.
   */
  public PathExpression getAbsolutePathOfField(final String fieldId)
      throws SymbolResolutionException, SdkInconsistencyException;

  /**
   * Gets the absolute path that can be used to locate a node in the data source.
   * 
   * See {@link #getRelativePathOfField(String, PathExpression)} for a description of the concept of "path".
   * 
   * @param nodeId The identifier of the node to look for.
   * @return The absolute path to the node as a PathExpression.
   * @throws SymbolResolutionException if the node ID is unknown.
   * @throws SdkInconsistencyException if the SDK has no root node.
   */
  public PathExpression getAbsolutePathOfNode(final String nodeId)
      throws SymbolResolutionException, SdkInconsistencyException;

  /**
   * Gets the type of the given field.
   * 
   * This information is typically retrieved directly from the eForms SDK.
   * 
   * @param fieldId The identifier of the field to look for.
   * @return The type of the field as a string.
   * @throws SymbolResolutionException if the field ID is unknown.
   */
  public String getTypeOfField(final String fieldId) throws SymbolResolutionException;

  /**
   * Gets the codelist associated with the given field. If the codelist is a tailored codelist then
   * this method will return the identifier of its parent codelist.
   *
   * This information is typically retrieved directly from the eForms SDK.
   * 
   * @param fieldId The identifier of the field to look for.
   * @return The root codelist ID, or null if the field has no codelist.
   * @throws SymbolResolutionException if the field ID is unknown.
   * @throws SdkInconsistencyException if the field refers to a missing codelist.
   */
  public String getRootCodelistOfField(final String fieldId)
      throws SymbolResolutionException, SdkInconsistencyException;

  /**
   * Gets a boolean value indicating whether or not the given field points to
   * an @attribute.
   * 
   * @param fieldId The identifier of the field to look for.
   * @return True if the field points to an @attribute, false otherwise.
   * @throws SymbolResolutionException if the field ID is unknown.
   */
  public boolean isAttributeField(final String fieldId) throws SymbolResolutionException;

  /**
   * Returns the XML attribute name represented by a field.
   * For example, {@code BT-720-Tender-Currency} represents {@code currencyID} on the tender amount.
   *
   * @param fieldId the SDK field ID
   * @return the attribute name without the {@code @} prefix, or {@code null} if the field
   *         represents an element
   * @throws SymbolResolutionException if the field is unknown
   */
  public String getAttributeNameOfAttributeField(final String fieldId)
      throws SymbolResolutionException;

  /**
   * Returns the XML attribute name represented by a field.
   *
   * @param fieldId the SDK field ID
   * @return the name without the {@code @} prefix, or {@code null} for an element
   * @throws SymbolResolutionException if the field is unknown
   * @deprecated Use {@link #getAttributeNameOfAttributeField(String)}.
   */
  @Deprecated(since = "2.0.0", forRemoval = true)
  default String getAttributeNameFromAttributeField(final String fieldId)
      throws SymbolResolutionException {
    return this.getAttributeNameOfAttributeField(fieldId);
  }

  /**
   * Gets the identifier of the attribute field of the given field: the field that holds the
   * supplementary component of its value, as the data type of the field defines it. The
   * supplementary component is the attribute that completes the value, such as the currency of an
   * amount.
   *
   * @param fieldId The identifier of the field to look for.
   * @return The supplementary attribute field ID, or null if the field has none.
   * @throws SymbolResolutionException if the field ID is unknown.
   * @throws SdkInconsistencyException if the field refers to an unknown data type.
   */
  public String getAttributeFieldIdOfField(final String fieldId)
      throws SymbolResolutionException, SdkInconsistencyException;

  /**
   * Finds the SDK field that represents the named XML attribute of a field.
   * For example, the {@code currencyID} attribute of {@code BT-720-Tender} is
   * {@code BT-720-Tender-Currency}. The default checks the supplementary attribute
   * returned by {@link #getAttributeFieldIdOfField(String)}. Override this method to
   * support additional attributes.
   *
   * @param fieldId the SDK ID of the field that owns the attribute
   * @param attributeName the attribute name without the {@code @} prefix
   * @return the attribute field ID, or {@code null} if the SDK defines no field for this attribute
   * @throws SymbolResolutionException if the field is unknown
   * @throws SdkInconsistencyException if the field refers to an unknown data type
   */
  default String getAttributeFieldIdOfField(String fieldId, String attributeName)
      throws SymbolResolutionException, SdkInconsistencyException {
    String attribute = this.getAttributeFieldIdOfField(fieldId);
    return attribute != null && attributeName.equals(this.getAttributeNameOfAttributeField(attribute)) ? attribute : null;
  }

  /**
   * Gets the identifier of the field that holds the given attribute field.
   *
   * @param fieldId The identifier of the attribute field.
   * @return The identifier of the field that the attribute belongs to, or null if the given field is
   *         not an attribute of another field.
   * @throws SymbolResolutionException if the field ID is unknown.
   */
  public String getFieldIdOfAttributeField(final String fieldId) throws SymbolResolutionException;

  /**
   * Gets the date field that the SDK pairs with a time field, so that the two give a date-time.
   *
   * @param fieldId The identifier of the time field.
   * @return The identifier of its date field, or null if the field has none.
   * @throws SymbolResolutionException if the field ID is unknown.
   */
  public String getDateFieldIdOfTimeField(final String fieldId) throws SymbolResolutionException;

  /**
   * Gets the time field that the SDK pairs with a date field, so that the two give a date-time.
   *
   * @param fieldId The identifier of the date field.
   * @return The identifier of its time field, or null if the field has none.
   * @throws SymbolResolutionException if the field ID is unknown.
   */
  public String getTimeFieldIdOfDateField(final String fieldId) throws SymbolResolutionException;

  /**
   * Gets the absolute path of the given field, without the attribute part.
   * This method is meant to be used with fields that point to an @attribute.
   * If the given field does not point to an @attribute then this method returns
   * the same as {@link #getAbsolutePathOfField}
   * 
   * @param fieldId The identifier of the field to look for.
   * @return The absolute path of the given field, without the attribute part.
   * @throws SymbolResolutionException if the field ID is unknown.
   * @throws SdkInconsistencyException if the field type is invalid or the SDK has no root node.
   * @deprecated Use {@link #getAbsolutePathOfField(String)} for the complete field path.
   *             Neither EFX translator needs a separate path to the owning element.
   */
  @Deprecated(since = "2.0.0", forRemoval = true)
  public PathExpression getAbsolutePathOfFieldWithoutTheAttribute(final String fieldId)
      throws SymbolResolutionException, SdkInconsistencyException;

  /**
   * Gets the list of all codes in a given codelist as a list of strings.
   * 
   * This information is typically retrieved directly from the eForms SDK.
   * 
   * @param codelistId The identifier of the codelist to expand.
   * @return The list of codes in the given codelist.
   * @throws SymbolResolutionException if the codelist ID is unknown.
   */
  public List<String> expandCodelist(final String codelistId) throws SymbolResolutionException;

  /**
   * Lists the notice subtypes a rule can apply to. The rules translator uses this list
   * to expand {@code IN *} to all the notice subtypes in the SDK.
   *
   * @return all valid notice subtype IDs, in any order
   */
  default List<String> getNoticeSubtypeIds() {
    return this.getAllNoticeSubtypes().stream().map(SdkNoticeSubtype::getId).toList();
  }

  /**
   * Gets all valid notice subtypes.
   *
   * @return List of notice subtypes
   * @deprecated Use {@link #getNoticeSubtypeIds()}.
   */
  @Deprecated(since = "2.0.0", forRemoval = true)
  public List<SdkNoticeSubtype> getAllNoticeSubtypes();

  /**
   * Determines if a field reference would return multiple values when evaluated from a given
   * context.
   *
   * A field is considered repeatable from a context if:
   * 1. The field itself is marked as repeatable, OR
   * 2. Any node between the field's parent and the context (exclusive) is repeatable
   *
   * @param fieldId The identifier of the field to check.
   * @param contextNodeId The identifier of the context node, or null for root context.
   * @return true if the field would return multiple values from the given context.
   * @throws SymbolResolutionException if the field or context ID is unknown.
   * @throws SdkInconsistencyException if the SDK has no root node.
   */
  public boolean isFieldRepeatableFromContext(final String fieldId, final String contextNodeId)
      throws SymbolResolutionException, SdkInconsistencyException;

  /**
   * Determines if a node reference would return multiple values when evaluated from a given
   * context.
   *
   * A node is considered repeatable from a context if:
   * 1. The node itself is marked as repeatable, OR
   * 2. Any ancestor node between the node and the context (exclusive) is repeatable
   *
   * @param nodeId The identifier of the node to check.
   * @param contextNodeId The identifier of the context node, or null for root context.
   * @return true if the node would return multiple values from the given context.
   * @throws SymbolResolutionException if the node or context ID is unknown.
   * @throws SdkInconsistencyException if the SDK has no root node.
   */
  public boolean isNodeRepeatableFromContext(final String nodeId, final String contextNodeId)
      throws SymbolResolutionException, SdkInconsistencyException;

  /**
   * Gets the identifier of the root node.
   *
   * @return The root node ID (e.g., "ND-Root").
   * @throws SdkInconsistencyException if the SDK has no root node.
   */
  public String getRootNodeId() throws SdkInconsistencyException;

  /**
   * Gets the absolute path to the root node.
   *
   * @return The absolute path of the root node as a PathExpression.
   * @throws SdkInconsistencyException if the SDK has no root node.
   */
  public PathExpression getRootPath() throws SdkInconsistencyException;

  /**
   * Gets the privacy code of the given field. The privacy code is a value from a codelist that
   * groups fields into withholding categories. Its presence indicates that the field is
   * withholdable.
   *
   * @param fieldId The identifier of the field to look for.
   * @return The privacy code (e.g., "cod-bus"), or null if the field is not withholdable.
   * @throws SymbolResolutionException if the field ID is unknown.
   */
  public String getPrivacyCodeOfField(final String fieldId) throws SymbolResolutionException;

  /**
   * Gets the withholding condition of the given field, as the SDK writes it. The condition is an
   * EFX expression that says, for one occurrence of the field, whether the privacy code of the field
   * applies to that occurrence. The SDK gives it for the fields whose privacy code applies only to
   * some of their occurrences, such as the name of an organisation, which can be withheld only when
   * the organisation is a tenderer or a subcontractor.
   *
   * @param fieldId The identifier of the field to look for.
   * @return The EFX text of the condition (e.g., "WITH BT-500-Organization-Company COMPUTE
   *         (OPT-200-Organization-Company in OPT-300-Tenderer or OPT-200-Organization-Company in
   *         OPT-301-Tenderer-SubCont)"), or null if the field has none.
   * @throws SymbolResolutionException if the field ID is unknown.
   */
  public String getWithholdingConditionOfField(final String fieldId) throws SymbolResolutionException;

  /**
   * Gets the identifier of a companion privacy field associated with the given field.
   * Companion fields carry the runtime privacy state (withholding flag, publication date,
   * justification) for a withholdable field.
   *
   * @param fieldId The identifier of the withholdable field.
   * @param privacyField The type of companion field to look up.
   * @return The identifier of the companion field, or null if the field has no privacy settings.
   * @throws SymbolResolutionException if the field ID is unknown.
   */
  public String getPrivacySettingOfField(final String fieldId, final PrivacySetting privacyField)
      throws SymbolResolutionException;

  /**
   * Gets the privacy masking value for the given field.
   * The masking value depends on the field's type (e.g. "unpublished" for text fields,
   * "1970-01-01Z" for date fields, "-1" for numeric fields).
   *
   * @param fieldId The identifier of the field to look for.
   * @return The masking value as a string.
   * @throws SymbolResolutionException if the field ID is unknown.
   * @throws SdkInconsistencyException if the field refers to an unknown data type.
   */
  public String getPrivacyMask(final String fieldId)
      throws SymbolResolutionException, SdkInconsistencyException;

  /**
   * Looks up the root codelist for the attribute that completes a value of this type.
   * For example, a duration has a unit. Calling this method with {@code duration} returns
   * {@code timeperiod}. A particular unit field may use a tailored list derived from it.
   *
   * @param dataTypeId the SDK data type name, as returned by {@link #getTypeOfField(String)}
   * @return the root codelist ID, or {@code null} if the data type has no supplementary
   *         attribute or the attribute does not use a codelist
   * @throws SymbolResolutionException if the data type is unknown
   * @throws SdkInconsistencyException if the supplementary attribute has an unknown data type
   */
  public String getAttributeFieldCodelistIdOfDataType(final String dataTypeId)
      throws SymbolResolutionException, SdkInconsistencyException;

  /**
   * Looks up the root codelist for the attribute that completes a value of this type.
   *
   * @param dataTypeId the SDK data type name, for example {@code duration}
   * @return the root codelist ID, or {@code null} if no such codelist applies
   * @throws SymbolResolutionException if the data type is unknown
   * @throws SdkInconsistencyException if the supplementary attribute has an unknown data type
   * @deprecated Use {@link #getAttributeFieldCodelistIdOfDataType(String)}.
   */
  @Deprecated(since = "2.0.0", forRemoval = true)
  default String getAttributeFieldCodelistIdFromDataType(final String dataTypeId)
      throws SymbolResolutionException, SdkInconsistencyException {
    return this.getAttributeFieldCodelistIdOfDataType(dataTypeId);
  }
}
