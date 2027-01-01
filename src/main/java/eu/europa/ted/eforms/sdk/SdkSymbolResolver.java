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
package eu.europa.ted.eforms.sdk;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.apache.commons.lang3.Validate;

import eu.europa.ted.eforms.sdk.component.SdkComponent;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.eforms.sdk.entity.SdkBusinessEntity;
import eu.europa.ted.eforms.sdk.entity.SdkBusinessEntityProperty;
import eu.europa.ted.eforms.sdk.entity.SdkBusinessEntityProperty.ContainedEntity;
import eu.europa.ted.eforms.sdk.entity.SdkBusinessEntityProperty.Primitive;
import eu.europa.ted.eforms.sdk.entity.SdkBusinessEntityProperty.ReferencedEntity;
import eu.europa.ted.eforms.sdk.entity.SdkCodelist;
import eu.europa.ted.eforms.sdk.entity.SdkDataType;
import eu.europa.ted.eforms.sdk.entity.SdkField;
import eu.europa.ted.eforms.sdk.entity.SdkNode;
import eu.europa.ted.eforms.sdk.entity.SdkNoticeSubtype;
import eu.europa.ted.eforms.sdk.entity.XsdPosition;
import eu.europa.ted.eforms.sdk.repository.SdkBusinessEntityRepository;
import eu.europa.ted.eforms.sdk.repository.SdkDataTypeRepository;
import eu.europa.ted.eforms.sdk.repository.SdkFieldRepository;
import eu.europa.ted.eforms.sdk.repository.SdkNodeRepository;
import eu.europa.ted.eforms.sdk.repository.SdkRepositoryFactory;
import eu.europa.ted.efx.exceptions.SdkInconsistencyException;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.model.references.PropertyPath;
import eu.europa.ted.efx.model.types.FieldTypes;

/**
 * A {@link XPathSymbolResolver} that resolves symbols with the repositories of an SDK: read from
 * an SDK directory on the filesystem, or given by the application, which can obtain them from the
 * content of the SDK files.
 *
 * The SDK 2 repositories also supply the business entity declarations used for entity notation.
 */
@SdkComponent(versions = { "1", "2" }, componentType = SdkComponentType.SYMBOL_RESOLVER)
public class SdkSymbolResolver extends XPathSymbolResolver {
  protected SdkFieldRepository fieldById;

  protected SdkNodeRepository nodeById;

  protected Map<String, SdkCodelist> codelistById;

  protected Map<String, SdkNoticeSubtype> noticeTypesById;

  protected SdkDataTypeRepository dataTypeById;

  private Supplier<SdkBusinessEntityRepository> entityRepository;
  private SdkBusinessEntityRepository businessEntities;

  /**
   * Protected constructor for subclasses that load data differently (e.g., test mocks).
   * Subclasses must populate the field/node/codelist maps themselves.
   */
  protected SdkSymbolResolver() {
  }

  /**
   * Creates a symbol resolver by loading SDK metadata from the given path.
   *
   * @param sdkVersion  The version of the SDK.
   * @param sdkRootPath The path to the root of the SDK.
   * @throws InstantiationException If the SDK version is not supported.
   */
  public SdkSymbolResolver(final String sdkVersion, final Path sdkRootPath)
      throws InstantiationException {
    this.loadMapData(sdkVersion, sdkRootPath);
  }

  /**
   * Creates a symbol resolver from the repositories of an SDK that the application gives, for an
   * application that has no SDK folder but the content of the SDK files. The application obtains
   * the nodes, the fields, the data types and the notice subtypes from {@link SdkRepositoryFactory}
   * with that content ({@code getSdkNodeRepositoryFromJson} and the other {@code ...FromJson}
   * methods). It builds the map of code lists itself from the code list files: one
   * {@link eu.europa.ted.eforms.sdk.entity.SdkEntityFactory#getSdkCodelist} per list, with the
   * parent list of a tailored list, which the file gives as its {@code eFormsParentId}.
   *
   * <p>
   * The resolver reads the given maps; it does not copy them. Do not change them afterwards. As the
   * resolver that reads an SDK folder, it is not safe for use by several threads at once: it fills
   * caches of its own and of the nodes it is given. Use one resolver, with its own repositories,
   * per thread, or synchronise the translations.
   * </p>
   *
   * @param nodes The nodes of the SDK.
   * @param fields The fields of the SDK, linked to the nodes.
   * @param codelists The code lists of the SDK, by identifier.
   * @param noticeTypes The notice subtypes of the SDK, by identifier. Null for none: then the
   *        templates and expressions can be translated, but not the rules of an EFX-2 rule set,
   *        which select notice subtypes.
   * @param dataTypes The data types of the SDK.
   */
  public SdkSymbolResolver(final SdkNodeRepository nodes, final SdkFieldRepository fields,
      final Map<String, ? extends SdkCodelist> codelists,
      final Map<String, ? extends SdkNoticeSubtype> noticeTypes,
      final SdkDataTypeRepository dataTypes) {
    this(nodes, fields, codelists, noticeTypes, dataTypes, null);
  }

  /** Builds the resolver from the application's repositories, including its SDK 2 composition. */
  public SdkSymbolResolver(final SdkNodeRepository nodes, final SdkFieldRepository fields,
      final Map<String, ? extends SdkCodelist> codelists,
      final Map<String, ? extends SdkNoticeSubtype> noticeTypes,
      final SdkDataTypeRepository dataTypes, final SdkBusinessEntityRepository entities) {
    this.nodeById = Validate.notNull(nodes, "Undefined nodes");
    this.fieldById = Validate.notNull(fields, "Undefined fields");
    // A view, not a copy, as the folder constructor keeps the repository that reads each code list
    // when it is first asked for.
    this.codelistById =
        Collections.unmodifiableMap(Validate.notNull(codelists, "Undefined code lists"));
    this.noticeTypesById =
        noticeTypes == null ? Map.of() : Collections.unmodifiableMap(noticeTypes);
    this.dataTypeById = Validate.notNull(dataTypes, "Undefined data types");
    if (entities != null) {
      this.entityRepository = () -> entities;
    }
  }

  protected void loadMapData(final String sdkVersion, final Path sdkRootPath)
      throws InstantiationException {
    final SdkVersion version = new SdkVersion(sdkVersion);

    // Load nodes first (fields depend on nodes for parent wiring)
    this.nodeById = SdkRepositoryFactory.getSdkNodeRepository(version, sdkRootPath);

    // Load fields with parent node wiring
    this.fieldById =
        SdkRepositoryFactory.getSdkFieldRepository(version, sdkRootPath, this.nodeById);

    this.codelistById = SdkRepositoryFactory.getSdkCodelistRepository(version, sdkRootPath);
    this.noticeTypesById =
        SdkRepositoryFactory.getSdkNoticeTypeRepository(version, sdkRootPath);
    this.dataTypeById = SdkRepositoryFactory.getSdkDataTypeRepository(version, sdkRootPath);
    this.businessEntities = null;
    this.entityRepository = "2".equals(version.getMajor()) ? () -> {
      try {
        return SdkRepositoryFactory.getSdkBusinessEntityRepository(version, sdkRootPath, this.fieldById, this.nodeById);
      } catch (InstantiationException ex) {
        throw SymbolResolutionException.businessEntitiesUnavailable(ex);
      }
    } : null;
  }

  private SdkBusinessEntityRepository entities() {
    if (this.entityRepository == null) {
      throw SymbolResolutionException.businessEntitiesUnavailable();
    }
    if (this.businessEntities == null) {
      this.businessEntities = this.entityRepository.get();
    }
    return this.businessEntities;
  }

  private SdkBusinessEntity entity(String name) {
    var entity = this.entities().getBusinessEntities().get(name);
    if (entity == null) {
      throw SymbolResolutionException.unknownSymbol(name);
    }
    return entity;
  }

  private SdkBusinessEntityProperty noticeProperty(String notation) {
    final PropertyPath path;
    try {
      path = PropertyPath.fromString(notation);
    } catch (IllegalArgumentException invalidName) {
      return null;
    }
    return this.entities().getNoticeProperty(path.asList());
  }

  @Override
  public Optional<List<Integer>> getSequenceOrder(DataElement element) {
    final List<XsdPosition> order;
    if (element.kind() == DataElement.Kind.NODE) {
      var node = this.resolveNode(element.id());
      if (node == null) {
        throw SymbolResolutionException.unknownSymbol(element.id());
      }
      if (node.getParentId() == null) {
        return Optional.of(List.of());
      }
      order = node.getXsdSequenceOrder();
    } else {
      var field = this.resolveField(element.id());
      if (field == null) {
        throw SymbolResolutionException.unknownSymbol(element.id());
      }
      order = field.getXsdSequenceOrder();
    }
    return order.isEmpty() ? Optional.empty()
        : Optional.of(order.stream().map(XsdPosition::position).toList());
  }

  @Override
  public DataElement getDataElementOfEntityProperty(String absoluteEntityNotation) {
    if (PropertyPath.NOTICE.asString().equals(absoluteEntityNotation)) {
      var root = this.entities().getNotice().getNode();
      return root == null ? null : DataElement.node(root.getId());
    }
    return switch (this.noticeProperty(absoluteEntityNotation)) {
      case null -> null;
      case Primitive p -> fieldElement(p.getField());
      case ReferencedEntity p -> fieldElement(p.getReferenceField());
      case ContainedEntity p -> p.getNode() == null ? null
          : DataElement.node(p.getNode().getId());
    };
  }

  private static DataElement fieldElement(SdkField field) {
    return field == null ? null : DataElement.field(field.getId());
  }

  @Override
  public String getLookupNodeOfEntityProperty(String absoluteEntityNotation) {
    if (this.noticeProperty(absoluteEntityNotation) instanceof ReferencedEntity reference) {
      var node = reference.getNode();
      return node == null ? null : node.getId();
    }
    return null;
  }

  @Override
  public List<String> getEntityNotationsOfField(String fieldId) {
    if (this.resolveField(fieldId) == null) {
      throw SymbolResolutionException.unknownSymbol(fieldId);
    }
    return this.entities().getPropertiesForField(fieldId).stream().map(SdkSymbolResolver::entityNotation).toList();
  }

  @Override
  public List<String> getEntityNotationsOfNode(String nodeId) {
    if (this.resolveNode(nodeId) == null) {
      throw SymbolResolutionException.unknownSymbol(nodeId);
    }
    var paths = new ArrayList<String>();
    if (this.getRootNodeId().equals(nodeId)) {
      paths.add(PropertyPath.NOTICE.asString());
    }
    this.entities().getPropertiesForNode(nodeId).forEach(property -> paths.add(entityNotation(property)));
    return List.copyOf(paths);
  }

  private static String entityNotation(SdkBusinessEntityProperty property) {
    return PropertyPath.fromList(property.getPath()).asString();
  }

  @Override
  public PropertyType getTypeOfEntityProperty(String absoluteEntityNotation) {
    if (PropertyPath.NOTICE.asString().equals(absoluteEntityNotation)) {
      return new PropertyType(null, this.entities().getNotice().getId());
    }
    return switch (this.noticeProperty(absoluteEntityNotation)) {
      case null -> null;
      // ECL requires an id-ref declaration for every reference, including _self_.
      case ReferencedEntity p ->
          new PropertyType(FieldTypes.ID_REF.getName(), p.getEntityType().getId());
      case ContainedEntity p -> new PropertyType(null, p.getEntityType().getId());
      case Primitive p -> primitiveType(p, absoluteEntityNotation);
    };
  }

  private static PropertyType primitiveType(Primitive property, String absoluteEntityNotation) {
    var dataType = property.getDataType();
    if (FieldTypes.ID_REF.getName().equals(dataType) && property.getDeclaredDataType() == null) {
      throw SdkInconsistencyException.missingReferenceType(absoluteEntityNotation);
    }
    return new PropertyType(dataType, null);
  }

  @Override
  public String getBaseEntity(String entityName) {
    var baseEntity = this.entity(entityName).getBaseEntity();
    return baseEntity == null ? null : baseEntity.getId();
  }

  @Override
  public String getAnchorNodeOfEntity(String entityName) {
    var node = this.entity(entityName).getNode();
    return node == null ? null : node.getId();
  }

  @Override
  public String getChangeIdentifierOfEntity(String entityName) {
    var change = this.entity(entityName).getChangeIdentification();
    return change == null || !Boolean.TRUE.equals(change.identifyInChangeNotice())
        || Boolean.TRUE.equals(change.useInstanceIdentifier()) ? null : change.changeIdentifier();
  }

  @Override
  public String getIdentifierFieldOfEntity(String entityName) {
    var key = this.entity(entityName).getInstanceIdentifier();
    return key == null || key.identifierField() == null ? null : key.identifierField().getId();
  }

  @Override
  public String getIdentifierFieldOfTargetEntity(String targetEntity) {
    var entity = this.entity(targetEntity);
    var field = this.entities().getTargetIdentifierField(entity.getId());
    return field == null ? null : field.getId();
  }

  @Override
  public List<String> getPropertiesOfEntity(String entityName) {
    return List.copyOf(this.entity(entityName).getProperties().keySet());
  }

  @Override
  public String getDeclaringEntityOfEntityProperty(String entityName, String propertyName) {
    var property = this.entity(entityName).getProperty(propertyName);
    return property == null ? null : property.getDeclaringEntity().getId();
  }

  @Override
  protected SdkField fieldById(final String fieldId) {
    return this.fieldById.get(fieldId);
  }

  @Override
  protected SdkNode nodeById(final String nodeId) {
    return this.nodeById.get(nodeId);
  }

  @Override
  protected SdkCodelist codelistById(final String codelistId) {
    return this.codelistById.get(codelistId);
  }

  @Override
  protected SdkDataType dataTypeById(final String dataTypeId) {
    return this.dataTypeById.get(dataTypeId);
  }

  @Override
  protected Collection<SdkNode> allNodes() {
    return this.nodeById.values();
  }

  /** @deprecated Use {@link #getNoticeSubtypeIds()}. */
  @Override
  @Deprecated(since = "2.0.0", forRemoval = true)
  public List<SdkNoticeSubtype> getAllNoticeSubtypes() {
    return List.copyOf(this.noticeTypesById.values());
  }
}
