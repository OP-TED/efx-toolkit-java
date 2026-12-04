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
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.apache.commons.lang3.Validate;

import eu.europa.ted.eforms.sdk.component.SdkComponent;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.eforms.sdk.entity.SdkCodelist;
import eu.europa.ted.eforms.sdk.entity.SdkDataType;
import eu.europa.ted.eforms.sdk.entity.SdkField;
import eu.europa.ted.eforms.sdk.entity.SdkNode;
import eu.europa.ted.eforms.sdk.entity.SdkNoticeSubtype;
import eu.europa.ted.eforms.sdk.repository.SdkDataTypeRepository;
import eu.europa.ted.eforms.sdk.repository.SdkFieldRepository;
import eu.europa.ted.eforms.sdk.repository.SdkNodeRepository;
import eu.europa.ted.eforms.sdk.repository.SdkRepositoryFactory;

/**
 * A {@link XPathSymbolResolver} that resolves symbols with the repositories of an SDK: read from
 * an SDK directory on the filesystem, or given by the application, which can obtain them from the
 * content of the SDK files.
 * <p>
 * All symbol resolution logic lives in {@link XPathSymbolResolver}. What this class adds is the
 * loading strategy: the SDK repositories and the eager wiring of the entity graph.
 */
@SdkComponent(versions = { "1", "2" }, componentType = SdkComponentType.SYMBOL_RESOLVER)
public class SdkSymbolResolver extends XPathSymbolResolver {
  protected SdkFieldRepository fieldById;

  protected SdkNodeRepository nodeById;

  protected Map<String, SdkCodelist> codelistById;

  protected Map<String, SdkNoticeSubtype> noticeTypesById;

  protected SdkDataTypeRepository dataTypeById;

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
    this.nodeById = Validate.notNull(nodes, "Undefined nodes");
    this.fieldById = Validate.notNull(fields, "Undefined fields");
    // A view, not a copy, as the folder constructor keeps the repository that reads each code list
    // when it is first asked for.
    this.codelistById =
        Collections.unmodifiableMap(Validate.notNull(codelists, "Undefined code lists"));
    this.noticeTypesById =
        noticeTypes == null ? Map.of() : Collections.unmodifiableMap(noticeTypes);
    this.dataTypeById = Validate.notNull(dataTypes, "Undefined data types");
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

  @Override
  public List<SdkNoticeSubtype> getAllNoticeSubtypes() {
    return List.copyOf(this.noticeTypesById.values());
  }
}
