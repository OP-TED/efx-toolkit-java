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
package eu.europa.ted.efx.references;

import static eu.europa.ted.efx.exceptions.TranslatorConfigurationException.invalidEntityDeclaration;
import static eu.europa.ted.efx.interfaces.SymbolResolver.DataElement.field;
import static eu.europa.ted.efx.interfaces.SymbolResolver.DataElement.node;
import static eu.europa.ted.efx.model.references.PropertyPath.NOTICE;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;

import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement.Kind;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement;
import eu.europa.ted.efx.interfaces.SymbolResolver.PropertyType;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.model.references.FieldReference;
import eu.europa.ted.efx.model.references.EntityReference;
import eu.europa.ted.efx.model.references.PropertyPath;
import eu.europa.ted.efx.model.types.FieldTypes;

/** Resolves references using the composition and the SDK's physical field and node bindings. */
public final class BusinessEntityResolver {
  private final SymbolResolver symbols;

  /** A reference starting at an anchored business entity. */
  public record AnchoredReference(String type, List<String> members, Context selection) {}

  /** A named owner can require the occurrence on which an inherited property was selected. */
  public record OwnerSelection(Context target, List<String> requiredContext, List<String> selectedBranch) {}

  /** A relative spelling with the nearest owner first. The selection carries the business
   * role established by the complete spelling for subsequent properties. */
  public record ReceiverReference(List<String> owners, EntityReference member, Context selection) {
    public ReceiverReference {
      owners = List.copyOf(owners);
    }
  }

  /**
   * Describes how to select nodes of the requested entity type.
   *
   * @param node the SDK node to filter
   * @param narrowedEntityType the more specific type in scope, or {@code null} if none is needed
   * @param identities the SDK properties whose references identify matching occurrences,
   *        or an empty list if the type is already known
   */
  public record EntityTypeSelection(DataElement node, String narrowedEntityType, List<PropertyPath> identities) {}

  /** A reference selects a node by its instance identifier or by a fixed section identifier. */
  public record ReferenceTarget(String entityType, DataElement node, String identifierField,
      String changeIdentifier) {}

  private static final String SELF = "_self_";
  private static final String IDENTIFIER = EntityReference.IDENTIFIER;
  // Reuse the answers for this resolver only. Each SDK and custom symbol resolver
  // supplies its own types and inverse mappings.
  private final Map<String, Optional<String>> anchorsRequiringTypeFilter = new HashMap<>();
  private final Map<PropertyPath, PropertyType> propertyTypes = new HashMap<>();
  private final Map<DataElement, List<PropertyPath>> propertiesBySymbol = new HashMap<>();
  private final DataElementTree structure;
  private final Map<String, List<String>> ancestry = new HashMap<>();

  public BusinessEntityResolver(SymbolResolver symbols) {
    this.symbols = symbols;
    this.structure = new DataElementTree(symbols);
    var noticeType = this.propertyType(NOTICE);
    if (noticeType == null || noticeType.entityType() == null || noticeType.dataType() != null
        || !node(symbols.getRootNodeId()).equals(symbols.getDataElementOfEntityProperty(NOTICE.asString()))) {
      throw invalidEntityDeclaration(NOTICE.asString(), "Expected an entity at the root node.");
    }
  }

  /** The type of the singleton notice, as declared by the symbol resolver. */
  public String noticeType() {
    return this.propertyType(NOTICE).entityType();
  }

  private PropertyType propertyType(PropertyPath property) {
    return this.propertyTypes.computeIfAbsent(property, path -> this.symbols.getTypeOfEntityProperty(path.asString()));
  }

  private PropertyType fieldType(String fieldId) {
    return new PropertyType(this.symbols.getTypeOfField(fieldId), null);
  }

  private String entityOf(PropertyPath property) {
    var type = this.propertyType(property);
    return type == null ? null : type.entityType();
  }

  /** The element at the property itself, including the field that stores an id-ref. */
  private DataElement dataElement(PropertyPath property) {
    if (property == null) {
      return null;
    }
    var element = this.symbols.getDataElementOfEntityProperty(property.asString());
    if (element == null) {
      return null;
    }
    var expected = this.propertyType(property).dataType() == null ? Kind.NODE : Kind.FIELD;
    if (element.kind() != expected) {
      throw invalidEntityDeclaration(property.asString(), "The binding does not match the property type.");
    }
    return element;
  }

  /** A structural property supplies its own node. A reference reaches its node through its lookup. */
  private DataElement entityNode(PropertyPath property) {
    if (!this.reference(property)) {
      return this.dataElement(property);
    }
    var id = this.symbols.getLookupNodeOfEntityProperty(property.asString());
    return id == null ? null : node(id);
  }

  private static boolean internal(String name) {
    return name.startsWith("_") && name.endsWith("_");
  }

  private static boolean reference(PropertyType type) {
    return type.entityType() != null && FieldTypes.ID_REF.getName().equals(type.dataType());
  }

  private boolean reference(PropertyPath property) {
    return reference(this.propertyType(property));
  }

  private PropertyPath supertypeReference(PropertyPath owner) {
    var type = this.propertyType(owner);
    if (type.entityType() == null || reference(type)) {
      return null;
    }
    var baseEntity = this.symbols.getBaseEntity(type.entityType());
    if (baseEntity == null) {
      return null;
    }
    var self = owner.child(SELF);
    var link = this.propertyType(self);
    if (link == null) {
      return null;
    }
    if (!reference(link) || !baseEntity.equals(link.entityType())) {
      throw invalidEntityDeclaration(self.asString(), "Expected a reference to the immediate base entity.");
    }
    return self;
  }

  /** A role may have been selected directly or reached by following a reference. */
  private PropertyPath roleIdentifier(PropertyPath selection) {
    var definition = this.membersOf(selection);
    return definition == null ? null : this.supertypeReference(definition);
  }

  private String declaredBy(PropertyPath property) {
    var owner = property.getParent();
    if (owner == null) {
      return null;
    }
    var entity = this.entityOf(owner);
    var declaring = this.symbols.getDeclaringEntityOfEntityProperty(entity, property.getPropertyName());
    return entity.equals(declaring) ? null : declaring;
  }

  private PropertyPath membersOf(PropertyPath property) {
    var type = this.propertyType(property);
    if (type.entityType() == null) {
      return null;
    }
    return reference(type) && !SELF.equals(property.getPropertyName()) ? this.definitionOf(property) : property;
  }

  private List<PropertyPath> propertiesOf(DataElement symbol) {
    return this.propertiesBySymbol.computeIfAbsent(symbol, this::readProperties);
  }

  private List<PropertyPath> readProperties(DataElement symbol) {
    var names = switch (symbol.kind()) {
      case FIELD -> this.symbols.getEntityNotationsOfField(symbol.id());
      case NODE -> this.symbols.getEntityNotationsOfNode(symbol.id());
    };
    var result = new ArrayList<PropertyPath>();
    for (String name : names) {
      final PropertyPath property;
      try {
        property = PropertyPath.fromString(name);
      } catch (IllegalArgumentException invalidName) {
        throw invalidEntityDeclaration(name, "Expected an absolute property name.");
      }
      var type = this.propertyType(property);
      if (type == null) {
        throw invalidEntityDeclaration(property.asString(), "Unknown property.");
      }
      if (!SELF.equals(property.getPropertyName()) &&
          property.asList().stream().anyMatch(BusinessEntityResolver::internal)) {
        continue;
      }
      var bound = symbol.kind() == Kind.NODE ? this.entityNode(property) : this.dataElement(property);
      if (!symbol.equals(bound)) {
        throw invalidEntityDeclaration(property.asString(), "The property is not bound to " + symbol.id() + ".");
      }
      result.add(property);
    }
    return List.copyOf(result);
  }

  private List<PropertyPath> propertiesOfNode(String id) {
    return this.propertiesOf(node(id));
  }

  private List<String> entityPath(PropertyPath property) {
    if (SELF.equals(property.getPropertyName())) {
      String type = this.entityOf(property);
      var node = this.entityNode(property);
      return node != null && node.id().equals(this.symbols.getAnchorNodeOfEntity(type)) ? List.of(type) : null;
    }
    return property.asList();
  }

  /** A reference selects an entity defined at another property of the notice. */
  private PropertyPath definitionOf(PropertyPath property) {
    var target = this.entityNode(property);
    if (target == null) {
      return null;
    }
    var candidates = this.propertiesOf(target);
    for (var type : this.hierarchy(this.entityOf(property))) {
      PropertyPath match = null;
      for (var candidate : candidates) {
        if (!type.equals(this.entityOf(candidate)) || this.reference(candidate)) {
          continue;
        }
        if (this.symbols.getPropertiesOfEntity(type).stream().noneMatch(n -> !internal(n)
            && this.propertyType(candidate.child(n)) != null)) {
          continue;
        }
        if (match != null) {
          return null;
        }
        match = candidate;
      }
      if (match != null) {
        return match;
      }
    }
    return null;
  }

  private List<String> hierarchy(String type) {
    var types = new LinkedHashSet<String>();
    for (; type != null; type = this.symbols.getBaseEntity(type)) {
      if (!types.add(type)) {
        throw invalidEntityDeclaration(type, "Cyclic parent declaration.");
      }
    }
    return List.copyOf(types);
  }

  private Context notice() {
    return Context.of(List.of(node(this.symbols.getRootNodeId())), List.of());
  }

  /** Convert a context and its member to EFX field notation. */
  public FieldReference toFieldReference(EntityReference reference) {
    var context = this.resolve(this.notice(), List.of(), reference.context());
    var target = this.resolve(context, reference.context(), reference.path());
    return new FieldReference(context.fieldNotation(), target.fieldNotation());
  }

  /** Resolve a path segment without losing the entity that supplies its members. */
  Context resolveMemberSelection(List<String> owner, List<String> members) {
    var target = this.resolve(this.resolve(owner), owner, members);
    return selection(owner, members, target);
  }

  /** A canonical name for an SDK asset. A label or diagnostic needs its identity even when
   * evaluating that path would require a lookup. */
  public Optional<EntityReference> findAssetReference(DataElement symbol) {
    try {
      if (symbol.kind() == Kind.FIELD) {
        this.symbols.getParentNodeOfField(symbol.id());
      } else {
        this.symbols.getParentNodeOfNode(symbol.id());
      }
    } catch (SymbolResolutionException ex) {
      if (ex.getErrorCode() == SymbolResolutionException.ErrorCode.UNKNOWN_SYMBOL) {
        return Optional.empty();
      }
      throw ex;
    }
    var direct = this.toEntityReferences(new FieldReference(this.notice().element(), symbol))
        .stream().filter(reference -> reference.context().isEmpty()).findFirst();
    if (direct.isPresent()) {
      return direct;
    }
    String base = symbol.kind() == Kind.FIELD ? this.symbols.getFieldIdOfAttributeField(symbol.id()) : null;
    if (base != null) {
      var owner = this.findAssetReference(field(base));
      if (owner.isPresent()) {
        var path = EntityReference.withAttribute(owner.get().path(), this.symbols.getAttributeNameOfAttributeField(symbol.id()));
        var target = this.traverse(this.notice(), path);
        if (target != null && symbol.equals(target.element())) {
          return Optional.of(new EntityReference(List.of(), path));
        }
      }
    }
    var elements = this.propertiesOf(symbol);
    return elements.stream().map(p -> this.entityPath(p, symbol.kind())).filter(Objects::nonNull)
        .filter(path -> {
          var target = this.traverse(this.notice(), path);
          return target != null && symbol.equals(target.element());
        })
        .min(Comparator.<List<String>>comparingInt(EntityReference::memberCount)
            .thenComparing(EntityReference::spelling))
        .map(path -> new EntityReference(List.of(), path));
  }

  private Context resolve(List<String> entityPath) {
    return this.resolve(this.notice(), List.of(), EntityReference.parts(entityPath));
  }

  private Context resolve(Context start, List<String> context, List<String> names) {
    if (start.entityNotation().isEmpty() && EntityReference.anchored(names)) {
      return this.anchored(names.getFirst(), names.subList(1, names.size()), true);
    }
    Context position = this.traverse(start, names);
    if (position == null) {
      var path = EntityReference.concatenate(List.of(NOTICE.asString()), EntityReference.concatenate(context, names));
      throw SymbolResolutionException.unresolvedBusinessEntityPath(EntityReference.spelling(path));
    }
    return position;
  }

  /** Resolve an EFX reference in its original context. Keep
   * the physical scope when a logical group has no node of its own. */
  private Context traverse(DataElement start, PropertyPath property, List<String> names, boolean anchored) {
    if (names.isEmpty()) {
      return Context.of(List.of(start), property.asList());
    }
    if (start.kind() == Kind.FIELD) {
      return null;
    }
    var fields = new ArrayList<DataElement>();
    var type = this.propertyType(property);
    var target = start;
    var scope = this.scopeOf(target);
    DataElement selected = anchored ? scope : null;
    for (int i = 0; i < names.size(); i++) {
      String member = names.get(i);
      if (member.startsWith("@")) {
        if (target == null || target.kind() != Kind.FIELD) {
          return null;
        }
        var id = this.symbols.getAttributeFieldIdOfField(target.id(), member.substring(1));
        if (id == null) {
          return null;
        }
        target = field(id);
        type = this.fieldType(id);
        continue;
      }
      if (internal(member) || type.entityType() == null) {
        return null;
      }
      if (IDENTIFIER.equals(member)) {
        // A reference immediately followed by :identifier still denotes its source field.
        // At the start of a new path the context is already the selected entity.
        var source = i > 0 && reference(type) ? property : this.roleIdentifier(property);
        target = this.dataElement(source);
        if (target == null) {
          return null;
        }
        this.retainOwner(fields, selected, this.scopeOf(target));
        property = source;
        type = this.fieldType(target.id());
        continue;
      }

      // A reference is a leaf in the SDK. Continue at the referenced entity.
      var owner = this.memberOwner(property, type, member);
      if (owner == null) {
        return null;
      }
      var ownerType = reference(type) && !SELF.equals(property.getPropertyName()) ? this.propertyType(owner) : type;
      property = owner.child(member);
      type = this.propertyType(property);
      if (type == null) {
        return null;
      }

      // A property of the role itself is local. Its inherited members belong to
      // the entity identified by the role's reference to its supertype.
      var declaring = this.symbols.getDeclaringEntityOfEntityProperty(ownerType.entityType(), member);
      if (declaring != null && !declaring.equals(ownerType.entityType())
          && !reference(ownerType)) {
        var role = this.supertypeReference(owner);
        if (role != null && this.hierarchy(this.entityOf(role)).contains(declaring)) {
          scope = this.follow(role, this.dataElement(role), fields, selected);
          if (scope == null) {
            return null;
          }
          selected = null;
        }
      }

      if (reference(type)) {
        if (i + 1 < names.size() && IDENTIFIER.equals(names.get(i + 1))) {
          // :identifier reads the stored value even when there is no target node.
          continue;
        }
        var source = this.dataElement(property);
        if (source != null && this.multipleTargets(source)) {
          if (i + 1 < names.size()) {
            throw this.expectedType(source, member);
          }
          // The type filter supplies the destination. Read the stored ID here,
          // in the source context, before selecting any target nodes.
          this.retainOwner(fields, selected, this.scopeOf(source));
          target = source;
          break;
        }
        target = this.follow(property, source, fields, selected);
        if (target == null) {
          return null;
        }
        scope = target;
        selected = null;
      } else {
        target = this.dataElement(property);
        if (target != null) {
          var destination = this.scopeOf(target);
          this.retainOwner(fields, selected, destination);
          selected = target.kind() == Kind.NODE && (selected != null || !destination.equals(scope)) ? target : null;
          scope = destination;
        }
      }
    }
    if (target == null) {
      return null;
    }
    fields.add(target);
    return Context.of(fields, property.asList());
  }

  private Context traverse(Context start, List<String> names) {
    return this.traverse(start.element(), PropertyPath.fromList(start.entityNotation()), names, false);
  }

  private PropertyPath memberOwner(PropertyPath property, PropertyType type, String member) {
    if (!reference(type)) {
      return property;
    }
    var child = property.child(member);
    if (this.propertyType(child) != null) {
      throw invalidEntityDeclaration(child.asString(), "A reference must end at its target node.");
    }
    var definition = this.definitionOf(property);
    if (!SELF.equals(property.getPropertyName())
        || definition != null && this.propertyType(definition.child(member)) != null) {
      return definition;
    }
    // A role can expose inherited members that aren't expanded at the target node.
    var role = property.getParent();
    var inherited = role.child(member);
    return this.symbols.getPropertiesOfEntity(type.entityType()).contains(member)
        && this.propertyType(inherited) != null && this.inheritsFrom(inherited, type.entityType()) ? role : null;
  }

  /** Preserve a selected node when the next property lies outside its subtree. */
  private void retainOwner(List<DataElement> fields, DataElement selected, DataElement destination) {
    if (selected != null && !this.within(destination, selected)) {
      fields.add(selected);
    }
  }

  private DataElement follow(PropertyPath property, DataElement source, List<DataElement> fields, DataElement selected) {
    var target = this.entityNode(property);
    if (source == null || !this.hasIdentifier(property, target)) {
      return null;
    }
    this.retainOwner(fields, selected, this.scopeOf(source));
    fields.add(source);
    return target;
  }

  /** Resolve property names from a physical context when the author supplied only its identifier. */
  public List<DataElement> resolveMembers(DataElement context, List<String> properties) {
    return this.resolveMemberSelection(context, properties).fieldNotation();
  }

  /** Also return the selected branch when the enclosing identifier establishes its role. */
  public Context resolveMemberSelection(DataElement context, List<String> members) {
    var properties = EntityReference.parts(members);
    var elements = this.occurrences(context);
    var matches = new ArrayList<Context>();
    // Ordinary references to the same entity at this node read the same definition.
    // Polymorphic roles can each expose different members, so check them individually.
    var targets = new LinkedHashSet<String>();
    for (var element : elements) {
      var type = this.propertyType(element);
      if (reference(type) && !SELF.equals(element.getPropertyName()) && !targets.add(type.entityType())) {
        continue;
      }
      var target = this.traverse(context, element, properties, false);
      if (target != null) {
        matches.add(selection(this.entityPath(element), properties, target));
      }
    }
    var selected = uniqueSelection(context.id() + "." + EntityReference.spelling(properties), matches);
    // A partial match or several references to one target cannot establish a unique branch.
    return matches.size() == elements.size() ? selected : Context.of(selected.fieldNotation(), null);
  }

  /** Start at the node declared by an anchored entity type. */
  public Context resolveAnchor(String typeName, List<String> properties) {
    return this.anchored(typeName, EntityReference.parts(properties), false);
  }

  /** Select the anchor from the current occurrence, then its properties from that anchor. */
  Context resolveAnchor(DataElement context, String typeName, List<String> properties) {
    return this.fromAnchor(context, typeName, this.resolveAnchor(typeName, properties));
  }

  private Context fromAnchor(DataElement context, String type, Context selection) {
    if (context.equals(this.notice().element())) {
      return selection;
    }
    var anchor = node(this.symbols.getAnchorNodeOfEntity(type));
    return this.throughOwner(context, anchor, selection);
  }

  private Context anchored(String type, List<String> properties, boolean sdkContext) {
    return this.anchored(type, properties, sdkContext, this.anchorElements(type));
  }

  private Context anchored(String type, List<String> properties, boolean sdkContext, List<PropertyPath> elements) {
    var matches = new ArrayList<Context>();
    Context selected = null;
    if (properties.isEmpty() || IDENTIFIER.equals(properties.getFirst())
        || this.symbols.getPropertiesOfEntity(type).contains(properties.getFirst())) {
      for (var element : elements) {
        var target = this.traverse(this.entityNode(element), element, properties, true);
        if (target != null) {
          matches.add(selection(this.entityPath(element), properties, target));
          selected = target;
        }
      }
    }
    var spelling = EntityReference.spelling(EntityReference.concatenate(List.of(type), properties));
    var result = uniqueSelection(spelling, matches);
    return sdkContext ? selected : result;
  }

  private List<PropertyPath> anchorElements(String type) {
    var node = this.symbols.getAnchorNodeOfEntity(type);
    if (node == null) {
      throw SymbolResolutionException.unanchoredBusinessEntity(type);
    }
    this.hierarchy(type);
    var elements = this.propertiesOfNode(node).stream()
        .filter(o -> type.equals(this.entityOf(o))).toList();
    // A reference to a type is another route to its anchor. Use the defining
    // element when available so later members retain that type's structural context.
    var definitions = elements.stream().filter(element -> !this.reference(element)).toList();
    return definitions.isEmpty() ? elements : definitions;
  }

  /** Check whether the entity shares its anchor and needs a type filter.
   * Resolve the identifier fields only when the expression selects that type. */
  private Optional<String> anchorRequiringTypeFilter(String type) {
    return this.anchorsRequiringTypeFilter.computeIfAbsent(type, name -> {
      var id = this.symbols.getAnchorNodeOfEntity(name);
      if (id == null) {
        return Optional.empty();
      }
      var elements = this.propertiesOfNode(id);
      if (elements.stream().allMatch(p -> this.isSubtype(this.entityOf(p), name))
          || elements.stream().noneMatch(p -> this.referencesEntityType(p, id, name))) {
        return Optional.empty();
      }
      return Optional.of(id);
    });
  }

  public Optional<EntityTypeSelection> typeFilterForAnchor(String type) {
    return this.anchorRequiringTypeFilter(type).map(id -> this.resolveTypeFilter(id, null, null, type));
  }

  /** The closest declared anchor from which the same navigation steps reach the target. */
  public Optional<AnchoredReference> findAnchoredReference(List<DataElement> pathFromNotice) {
    return this.findAnchoredReference(this.notice().element(), pathFromNotice);
  }

  /** An anchor is equivalent only if it preserves the selection in the actual context. */
  public Optional<AnchoredReference> findAnchoredReference(DataElement context, List<DataElement> pathFromContext) {
    return this.closestAnchor(context, pathFromContext, type -> this.anchorRequiringTypeFilter(type).isEmpty());
  }

  /** A FOR clause identifies the diagnostic field independently of the occurrences being tested. */
  public Optional<AnchoredReference> findAnchoredAsset(DataElement target) {
    return this.closestAnchor(this.notice().element(), List.of(target), type -> true);
  }

  private Optional<AnchoredReference> closestAnchor(DataElement context, List<DataElement> pathFromContext,
      java.util.function.Predicate<String> eligible) {
    var wanted = this.normalize(pathFromContext, context);
    var absolute = this.namesOf(wanted);
    var matches = new ArrayList<AnchoredReference>();
    int shortest = Integer.MAX_VALUE;
    for (var type : this.anchorsOf(wanted)) {
      // A leading notice is absolute. It cannot spell a relative read inside another entity.
      if (!eligible.test(type) || type.equals(this.noticeType()) && !context.equals(this.notice().element())) {
        continue;
      }
      var elements = this.anchorElements(type);
      var paths = new LinkedHashSet<List<String>>();
      for (var element : elements) {
        paths.addAll(this.relativeNames(this.entityNode(element), element, wanted, absolute));
      }
      for (var path : paths) {
        // Keep ties for the canonical spelling. A longer path cannot be the closest anchor.
        int length = EntityReference.memberCount(path);
        if (length > shortest) {
          continue;
        }
        try {
          var selection = this.fromAnchor(context, type, this.anchored(type, path, false, elements));
          if (wanted.equals(selection.fieldNotation())) {
            shortest = length;
            matches.add(new AnchoredReference(type, path, selection));
          }
        } catch (SymbolResolutionException ex) {
          if (ex.getErrorCode() != SymbolResolutionException.ErrorCode.AMBIGUOUS_BUSINESS_ENTITY_PATH
              && ex.getErrorCode() != SymbolResolutionException.ErrorCode.UNRESOLVED_BUSINESS_ENTITY_PATH) {
            throw ex;
          }
        }
      }
    }
    return matches.stream().min(Comparator.comparingInt((AnchoredReference a) -> EntityReference.memberCount(a.members()))
        // A shared node by itself supplies no evidence for a more specific role.
        .thenComparing(a -> EntityReference.anchored(a.selection().entityNotation() == null
            ? List.of() : a.selection().entityNotation()))
        .thenComparing(AnchoredReference::type)
        .thenComparing(a -> EntityReference.spelling(a.members())));
  }

  /** The anchor must reach the first selection. After a lookup, the target belongs to
   * another branch and cannot establish where this path starts. */
  private Set<String> anchorsOf(List<DataElement> path) {
    var first = path.getFirst();
    var occurrences = this.occurrences(first);
    var candidates = new LinkedHashSet<PropertyPath>();
    for (var occurrence : occurrences) {
      // The id-ref belongs to its owner. Following it leads to a different branch.
      var member = first.kind() == Kind.FIELD ? occurrence.getParent() : occurrence;
      while (member != null && candidates.add(member) && !this.reference(member)) {
        member = member.getParent();
      }
    }
    var anchors = new LinkedHashSet<String>();
    var nodes = new LinkedHashSet<DataElement>();
    for (var candidate : candidates) {
      var bound = this.entityNode(candidate);
      if (bound != null && nodes.add(bound)) {
        var names = bound.equals(first) ? occurrences : this.propertiesOf(bound);
        var entities = names.stream().map(this::entityOf).distinct().toList();
        for (var entity : entities) {
          if (bound.id().equals(this.symbols.getAnchorNodeOfEntity(entity))) {
            anchors.add(entity);
          }
        }
      }
      var self = this.supertypeReference(candidate);
      if (self != null) {
        var parent = this.entityOf(self);
        if (!anchors.contains(parent) && this.symbols.getAnchorNodeOfEntity(parent) != null) {
          anchors.add(parent);
        }
      }
    }
    return anchors;
  }

  private static Context selection(List<String> owner, List<String> members, Context target) {
    if (!members.isEmpty() && IDENTIFIER.equals(members.getFirst())) {
      // The accessor starts a new path on the current role. Appending it to the path
      // that reached this role would instead name the incoming reference field.
      owner = PropertyPath.fromList(target.entityNotation()).getParent().asList();
    }
    return Context.of(target.fieldNotation(), owner == null ? null : EntityReference.concatenate(owner, members));
  }

  private static Context uniqueSelection(String spelling, List<Context> matches) {
    if (matches.isEmpty()) {
      throw SymbolResolutionException.unresolvedBusinessEntityPath(spelling);
    }
    var paths = matches.stream().map(Context::fieldNotation).distinct().toList();
    if (paths.size() > 1) {
      throw SymbolResolutionException.ambiguousBusinessEntityPath(spelling, paths.toString());
    }
    var names = matches.getFirst().entityNotation();
    return Context.of(paths.getFirst(), matches.stream().allMatch(m -> Objects.equals(names, m.entityNotation())) ? names : null);
  }

  /** Only a bound containing element can be recovered from the current element. */
  private PropertyPath structuralParent(PropertyPath child, Kind kind) {
    var parent = kind == Kind.NODE && this.reference(child) ? null : child.getParent();
    if (parent == null) {
      return null;
    }
    var scope = this.scopeOf(this.dataElement(child));
    if (this.within(scope, this.entityNode(parent))) {
      return parent;
    }
    // A role can expose a field on the organisation it references. Once that field is
    // selected, its receiver is the containing organisation element.
    var polymorphic = this.supertypeReference(parent);
    if (kind == Kind.FIELD && polymorphic != null
        && this.within(scope, this.entityNode(polymorphic)) && this.inheritsFrom(child, this.entityOf(polymorphic))) {
      return polymorphic;
    }
    return null;
  }

  /** A node omitted from the composition can belong to a containing business entity.
   * A reference to that same node does not establish a business role. */
  private List<PropertyPath> containingOwners(DataElement node) {
    for (var id : this.ancestors(node)) {
      if (id.equals(node.id())) {
        continue;
      }
      var parent = node(id);
      var elements = this.propertiesOfNode(parent.id());
      if (elements.isEmpty()) {
        continue;
      }
      // The declared ancestors already give the structural owners. A sibling that
      // shares a position in the schema is never an ancestor.
      var definitions = this.definitionsOf(elements);
      if (definitions.stream().anyMatch(Objects::isNull)
          || definitions.stream().map(this::entityOf).distinct().count() > 1) {
        throw ambiguousContainingOwner(node.id(), elements).atParentHop(1);
      }
      return definitions;
    }
    return List.of();
  }

  private List<PropertyPath> definitionsOf(List<PropertyPath> elements) {
    return elements.stream().map(e -> this.reference(e) ? this.definitionOf(e) : e).distinct().toList();
  }

  private static SymbolResolutionException ambiguousContainingOwner(String contextId, List<PropertyPath> candidates) {
    return SymbolResolutionException.ambiguousBusinessEntityPath(contextId,
        candidates.toString());
  }

  /** Entity names along the composition from a selected occurrence up to the specified ancestor. */
  public List<String> ownerTypes(List<String> selected, List<String> ancestor) {
    var child = PropertyPath.fromList(this.resolve(selected).entityNotation());
    var owner = EntityReference.parts(ancestor);
    var names = new ArrayList<String>();
    for (var parent = child.getParent(); parent != null; parent = parent.getParent()) {
      names.add(this.entityOf(parent));
      if (owner.equals(this.entityPath(parent))) {
        return List.copyOf(names);
      }
    }
    return List.of();
  }

  public OwnerSelection resolveOwners(DataElement context, List<String> contextPath, List<String> ownerTypes,
      List<String> members) {
    var properties = EntityReference.parts(members);
    String contextId = context.id();
    List<PropertyPath> candidates;
    if (contextPath == null) {
      candidates = this.occurrences(context);
    } else {
      var selected = this.resolve(contextPath);
      if (!context.equals(selected.element())) {
        throw SymbolResolutionException.unresolvedBusinessEntityPath(contextId);
      }
      candidates = List.of(PropertyPath.fromList(selected.entityNotation()));
    }

    int firstHop = 0;
    if (contextPath == null && context.kind() == Kind.NODE && candidates.isEmpty() && !ownerTypes.isEmpty()) {
      candidates = this.containingOwners(context);
      if (!candidates.isEmpty()) {
        if (!this.entityOf(candidates.getFirst()).equals(ownerTypes.getFirst())) {
          throw SymbolResolutionException.wrongStructuralOwner(contextId, ownerTypes.getFirst()).atParentHop(1);
        }
        firstHop = 1;
      }
    }

    var matches = new ArrayList<Context>();
    var origins = new ArrayList<List<String>>();
    var branches = new ArrayList<List<String>>();
    int deepest = 0;
    for (var candidate : candidates) {
      var child = candidate;
      PropertyPath required = null;
      int i = firstHop;
      for (; i < ownerTypes.size(); i++) {
        var parent = child.getParent();
        var structural = this.structuralParent(child, i == 0 ? context.kind() : Kind.NODE);
        String type = ownerTypes.get(i);
        if (parent == null || this.entityNode(parent) == null || !this.entityOf(parent).equals(type)) {
          // A role can expose a field located on its referenced organisation. Its
          // physical owner is available even when no iteration captured the role.
          if (structural == null || !this.entityOf(structural).equals(type)) {
            break;
          }
          parent = structural;
        }
        if (!Objects.equals(structural, parent)) {
          var polymorphic = this.supertypeReference(parent);
          // A physically inferred owner carries no captured role from a lookup.
          if (firstHop != 0 || polymorphic == null || !this.inheritsFrom(child, this.entityOf(polymorphic))) {
            break;
          }
          required = parent;
        }
        child = parent;
      }
      deepest = Math.max(deepest, i);
      if (i == ownerTypes.size() && i != 0) {
        var match = this.memberSelection(required == null ? context : this.entityNode(required), child, properties, i);
        if (match != null) {
          matches.add(match);
          origins.add(required == null ? null : this.entityPath(required));
          branches.add(firstHop == 0 ? this.entityPath(candidate, context.kind()) : null);
        }
      }
    }
    if (deepest < ownerTypes.size()) {
      throw SymbolResolutionException.wrongStructuralOwner(contextId, ownerTypes.get(deepest)).atParentHop(deepest + 1);
    }
    // Two composition paths may define the same type at the same node. A member or a
    // further owner hop available on only one path cannot choose between them.
    if (firstHop != 0 && !matches.isEmpty() && matches.size() != candidates.size()) {
      throw ambiguousContainingOwner(contextId, candidates);
    }
    var spelling = String.join(".", ownerTypes) + "." + EntityReference.spelling(properties);
    var selected = uniqueSelection(spelling, matches);
    if (origins.stream().distinct().count() > 1) {
      throw SymbolResolutionException.ambiguousBusinessEntityPath(spelling, origins.toString());
    }
    return new OwnerSelection(selected, origins.getFirst(), branches.stream().distinct().count() == 1 ? branches.getFirst() : null);
  }

  /** The current node, or the containing entity of a field used for an identity selection. */
  public Context resolveReceiver(DataElement context, List<String> entityPath) {
    var matches = this.receiversOf(context, entityPath).stream()
        .map(receiver -> this.memberSelection(context, receiver, List.of(), 0)).toList();
    return uniqueSelection(context.id(), matches);
  }

  private Context memberSelection(DataElement context, PropertyPath receiver,
      List<String> properties, int parentHops) {
    var node = this.entityNode(receiver);
    var target = this.traverse(node, receiver, properties, false);
    if (target == null) {
      return null;
    }
    if (context.kind() == Kind.FIELD || parentHops != 0) {
      target = this.throughOwner(context, node, target);
    }
    return selection(this.entityPath(receiver), properties, target);
  }

  /** Keep the owner when a direct read would stay inside a selected child or field. */
  private Context throughOwner(DataElement context, DataElement owner, Context target) {
    if (this.sameSelectionThroughOwner(context, owner, target.fieldNotation().getFirst())
        || this.selectsCurrentField(context, owner, target)) {
      return target;
    }
    var identifiers = new ArrayList<>(target.fieldNotation());
    identifiers.addFirst(owner);
    return Context.of(identifiers, target.entityNotation(), target.narrowedEntityType());
  }

  /** From a selected field, its owner's property identifies that very occurrence when the
   * SDK allows at most one element on the whole branch. Its attributes inherit that bound. */
  private boolean selectsCurrentField(DataElement context, DataElement owner, Context target) {
    if (context.kind() != Kind.FIELD || target.element().kind() != Kind.FIELD || target.fieldNotation().size() > 1) {
      return false;
    }
    String id = context.id();
    String base = this.symbols.getFieldIdOfAttributeField(id);
    String element = base == null ? id : base;
    String selected = target.element().id();
    return (element.equals(selected) || element.equals(this.symbols.getFieldIdOfAttributeField(selected)))
        && this.within(this.scopeOf(field(element)), owner)
        && !this.symbols.isFieldRepeatableFromContext(element, owner.id())
        && !FieldTypes.TEXT_MULTILINGUAL.getName().equals(this.symbols.getTypeOfField(element));
  }

  /** Establish the receiver before inspecting its properties. A member present on only one
   * candidate cannot disambiguate a physical identifier with two logical owners. */
  private List<PropertyPath> receiversOf(DataElement context, List<String> entityPath) {
    if (entityPath != null) {
      var selected = this.resolve(entityPath);
      if (!context.equals(selected.element())) {
        throw SymbolResolutionException.unresolvedBusinessEntityPath(context.id() + " at " + entityPath);
      }
      var property = PropertyPath.fromList(selected.entityNotation());
      if (context.kind() == Kind.NODE) {
        return List.of(property);
      }
      var parent = this.structuralParent(property, Kind.FIELD);
      if (parent != null) {
        return List.of(parent);
      }
    }
    var elements = this.occurrences(context);
    return this.checkOwners(context.id(), context.kind() == Kind.FIELD ? this.structuralParents(elements, Kind.FIELD) : elements, 0);
  }

  private List<PropertyPath> occurrences(DataElement symbol) {
    var elements = this.propertiesOf(symbol);
    String base = symbol.kind() == Kind.FIELD ? this.symbols.getFieldIdOfAttributeField(symbol.id()) : null;
    if (base == null) {
      return elements;
    }
    var combined = new ArrayList<>(elements);
    combined.addAll(this.propertiesOf(field(base)));
    return combined;
  }

  private List<PropertyPath> structuralParents(List<PropertyPath> children, Kind kind) {
    return children.stream().map(child -> this.structuralParent(child, kind))
        .filter(Objects::nonNull).distinct().toList();
  }

  private List<PropertyPath> checkOwners(String contextId,
      List<PropertyPath> receivers, int hop) {
    var ids = receivers.stream().map(r -> this.entityNode(r).id()).distinct().toList();
    if (ids.size() > 1) {
      throw SymbolResolutionException.ambiguousBusinessEntityPath(contextId, String.join(", ", ids)).atParentHop(hop);
    }
    return receivers;
  }

  /** Find a member of this entity or a structural ancestor that selects the same occurrences as the field or node ID. */
  public Optional<ReceiverReference> findReceiverReference(DataElement context, List<String> contextPath,
      List<DataElement> target) {
    var wanted = this.normalize(target, context);
    try {
      var receivers = this.receiversOf(context, contextPath);
      var owners = new ArrayList<String>();
      int hops = 0;
      if (receivers.isEmpty() && contextPath == null && context.kind() == Kind.NODE) {
        receivers = this.containingOwners(context);
        hops = 1;
      }
      for (; !receivers.isEmpty(); hops++) {
        if (hops > 0 || context.kind() == Kind.FIELD) {
          var types = receivers.stream().map(this::entityOf).distinct().toList();
          if (types.size() == 1) {
            owners.add(types.getFirst());
          } else {
            var definitions = receivers.stream().map(this::definitionOf).distinct().toList();
            if (definitions.size() != 1 || definitions.getFirst() == null) {
              break;
            }
            owners.add(this.entityOf(definitions.getFirst()));
          }
        }
        var match = this.equivalentMember(context, contextPath, receivers, owners, hops, wanted);
        if (match.isPresent()) {
          return match;
        }
        receivers = this.checkOwners(context.id(), this.structuralParents(receivers, Kind.NODE), hops + 1);
      }
    } catch (SymbolResolutionException ex) {
      if (ex.getErrorCode() != SymbolResolutionException.ErrorCode.AMBIGUOUS_BUSINESS_ENTITY_PATH) {
        throw ex;
      }
    }
    return Optional.empty();
  }

  private Optional<ReceiverReference> equivalentMember(DataElement context, List<String> contextPath,
      List<PropertyPath> receivers, List<String> owners, int hops, List<DataElement> wanted) {
    var receiver = receivers.getFirst();
    if (this.entityPath(receiver) == null) {
      return Optional.empty();
    }
    var node = this.entityNode(receiver);
    // The forward binding may explicitly select the receiver to recover all translations
    // of a name. Search for the member there, then validate the complete route below.
    var member = wanted.size() > 1 && wanted.getFirst().equals(node) ? wanted.subList(1, wanted.size()) : wanted;
    var candidates = this.find(node, receiver, member, this.namesOf(member)).keySet().stream()
        .sorted(Comparator.<List<String>>comparingInt(EntityReference::memberCount)
            .thenComparing(EntityReference::spelling)).toList();
    for (var path : candidates) {
      boolean equivalent = receivers.stream().allMatch(role -> {
        var selection = this.memberSelection(context, role, path, hops);
        return selection != null && wanted.equals(this.normalize(selection.fieldNotation(), context));
      });
      if (!equivalent) {
        continue;
      }
      var memberReference = new EntityReference(this.entityPath(receiver), path);
      if (owners.isEmpty()) {
        var role = path.isEmpty() ? this.resolveReceiver(context, contextPath).entityNotation()
            : contextPath == null ? null : this.memberSelection(context, receiver, path, hops).entityNotation();
        return Optional.of(new ReceiverReference(owners, memberReference, Context.of(wanted, role)));
      }
      // A physically containing node can also play a different logical role. Bind
      // the proposed names exactly as the compiler will before emitting them.
      try {
        var named = this.resolveOwners(context, contextPath, owners, path);
        if (named.requiredContext() == null && wanted.equals(this.normalize(named.target().fieldNotation(), context))) {
          return Optional.of(new ReceiverReference(owners, memberReference, named.target()));
        }
      } catch (SymbolResolutionException ex) {
        if (ex.getErrorCode() != SymbolResolutionException.ErrorCode.INVALID_STRUCTURAL_PARENT
            && ex.getErrorCode() != SymbolResolutionException.ErrorCode.UNRESOLVED_BUSINESS_ENTITY_PATH
            && ex.getErrorCode() != SymbolResolutionException.ErrorCode.AMBIGUOUS_BUSINESS_ENTITY_PATH) {
          throw ex;
        }
      }
    }
    return Optional.empty();
  }

  private boolean inheritsFrom(PropertyPath property, String type) {
    var declared = this.declaredBy(property);
    return declared != null && this.hierarchy(type).contains(declared);
  }

  private DataElement scopeOf(DataElement element) {
    if (element == null || element.kind() == Kind.NODE) {
      return element;
    }
    String parent = this.symbols.getParentNodeOfField(element.id());
    if (parent == null) {
      throw invalidEntityDeclaration(element.id(), "Missing parent node.");
    }
    return node(parent);
  }

  /** Only paths that cross a structural boundary need an ancestry check. */
  private List<String> ancestors(DataElement node) {
    if (node == null) {
      return List.of();
    }
    return this.ancestry.computeIfAbsent(node.id(), id -> {
      var chain = new LinkedHashSet<String>();
      for (String current = id; current != null;) {
        if (!chain.add(current)) {
          throw invalidEntityDeclaration(current, "Cyclic parent declaration.");
        }
        try {
          String parent = this.symbols.getParentNodeOfNode(current);
          if (parent == null && !current.equals(this.symbols.getRootNodeId())) {
            throw invalidEntityDeclaration(current, "Missing parent node.");
          }
          current = parent;
        } catch (SymbolResolutionException ex) {
          if (ex.getErrorCode() != SymbolResolutionException.ErrorCode.UNKNOWN_SYMBOL || id.equals(current)) {
            throw ex;
          }
          throw invalidEntityDeclaration(id, "Unknown parent node '" + current + "'.");
        }
      }
      return List.copyOf(chain);
    });
  }

  private boolean within(DataElement node, DataElement ancestor) {
    return ancestor != null && this.ancestors(node).contains(ancestor.id());
  }

  private boolean hasIdentifier(PropertyPath reference, DataElement target) {
    if (target == null) {
      return false;
    }
    String key = this.instanceKey(reference);
    return key != null && this.within(this.scopeOf(field(key)), target);
  }

  /** A node is identified by its key field. An id-ref field is filtered by its own value. */
  public String resolveKeyField(DataElement subject) {
    if (subject.kind() == Kind.NODE) {
      return this.findInstanceIdentifier(subject.id())
          .orElseThrow(() -> SymbolResolutionException.noInstanceIdentifier(subject.id()));
    }
    if (FieldTypes.ID_REF.getName().equals(this.symbols.getTypeOfField(subject.id()))) {
      return subject.id();
    }
    throw SymbolResolutionException.noInstanceIdentifier(subject.id());
  }

  private boolean isSubtype(String type, String ancestor) {
    return this.hierarchy(type).contains(ancestor);
  }

  /** A reference to a subtype also identifies an occurrence of each of its supertypes. */
  private boolean referencesEntityType(PropertyPath property, String nodeId, String typeName) {
    if (!SELF.equals(property.getPropertyName())) {
      return false;
    }
    var type = this.entityOf(property);
    return nodeId.equals(this.symbols.getAnchorNodeOfEntity(type)) && this.isSubtype(type, typeName);
  }

  public EntityTypeSelection resolveTypeFilter(String nodeId, List<String> entityPath,
      String currentEntityType, String typeName) {
    var supertypes = this.hierarchy(typeName);
    var elements = this.propertiesOfNode(nodeId);
    var subject = entityPath == null ? null : PropertyPath.fromList(this.resolve(entityPath).entityNotation());
    var sourceType = currentEntityType != null ? currentEntityType
        : subject == null ? null : this.entityOf(subject);
    if (elements.isEmpty() || sourceType != null && !this.isSubtype(sourceType, typeName)
        && !supertypes.contains(sourceType)) {
      throw SymbolResolutionException.invalidRoleFilter(nodeId, typeName);
    }

    // The node or a previous filter may already establish the requested type.
    if (currentEntityType != null && this.isSubtype(sourceType, typeName)
        || elements.stream().allMatch(o -> this.isSubtype(this.entityOf(o), typeName))) {
      return new EntityTypeSelection(node(nodeId), currentEntityType, List.of());
    }

    // Shared anchors identify candidate nodes only. Test their own keys against the
    // identity sources in the notice, without following a lookup to another occurrence.
    if (!nodeId.equals(this.symbols.getAnchorNodeOfEntity(typeName))) {
      throw SymbolResolutionException.invalidRoleFilter(nodeId, typeName);
    }
    var identities = new ArrayList<PropertyPath>();
    for (var property : elements) {
      if (this.referencesEntityType(property, nodeId, typeName)) {
        if (this.dataElement(property) == null || !this.isLocalKey(this.instanceKey(property), this.entityNode(property))) {
          throw SymbolResolutionException.invalidRoleFilter(nodeId, typeName);
        }
        this.addReference(identities, property);
      }
    }
    if (identities.isEmpty()) {
      throw SymbolResolutionException.invalidRoleFilter(nodeId, typeName);
    }
    return new EntityTypeSelection(node(nodeId), typeName, List.copyOf(identities));
  }

  /** Find the unique entity type whose membership test uses exactly these fields and this key. */
  public Optional<String> findEntityTypeByMembership(String nodeId, List<String> entityPath, String currentEntityType,
      String keyField, Set<String> sourceFields) {
    if (sourceFields.isEmpty()) {
      return Optional.empty();
    }
    String match = null;
    var candidateTypes = this.propertiesOfNode(nodeId).stream()
        .filter(p -> SELF.equals(p.getPropertyName())).map(this::entityOf).distinct().toList();
    for (var type : candidateTypes) {
      EntityTypeSelection selection;
      try {
        selection = this.resolveTypeFilter(nodeId, entityPath, currentEntityType, type);
      } catch (SymbolResolutionException ex) {
        if (ex.getErrorCode() == SymbolResolutionException.ErrorCode.INVALID_ROLE_FILTER) {
          continue;
        }
        throw ex;
      }
      var identities = selection.identities();
      if (identities.isEmpty() || identities.stream().anyMatch(id -> !keyField.equals(this.instanceKey(id)))) {
        continue;
      }
      var identityFields = identities.stream().map(this::dataElement).map(DataElement::id)
          .collect(java.util.stream.Collectors.toSet());
      if (identityFields.equals(sourceFields)) {
        if (match != null) {
          return Optional.empty();
        }
        match = type;
      }
    }
    return Optional.ofNullable(match);
  }

  private boolean isLocalKey(String key, DataElement node) {
    return key != null && this.within(this.scopeOf(field(key)), node) && !this.symbols.isFieldRepeatableFromContext(key, node.id());
  }

  /** A relative member common to every SDK occurrence of a narrowed type at its anchor. */
  public Optional<ReceiverReference> findEntityTypeMember(String typeName, List<DataElement> target) {
    var receivers = this.anchorElements(typeName);
    if (receivers.isEmpty()) {
      return Optional.empty();
    }
    var anchor = node(this.symbols.getAnchorNodeOfEntity(typeName));
    return this.equivalentMember(anchor, null, receivers, List.of(), 0, this.normalize(target, anchor));
  }

  /** The single locally bound instance identifier shared by all entity types on this node. */
  public Optional<String> findInstanceIdentifier(String nodeId) {
    String identifier = null;
    for (var element : this.propertiesOfNode(nodeId)) {
      var id = this.instanceKey(element);
      var node = this.entityNode(element);
      if (!this.isLocalKey(id, node) || identifier != null && !identifier.equals(id)) {
        return Optional.empty();
      }
      identifier = id;
    }
    return Optional.ofNullable(identifier);
  }

  /** Whether each projected field reads precisely the same member values as its owning entity. */
  public boolean canFilterByMember(EntityReference entity, String fieldId, String memberId) {
    var context = this.traverse(this.notice(), entity.context());
    var owner = context == null ? null : this.traverse(context, entity.path());
    var node = owner == null ? null : owner.element();
    var field = field(fieldId);
    var member = field(memberId);
    return node != null && node.kind() == Kind.NODE && owner.fieldNotation().size() == 1
        && this.within(this.scopeOf(field), node) && this.within(this.scopeOf(member), node)
        && this.structure.passesThrough(context.element(), node, field)
        && this.structure.passesThrough(field, node, member);
  }

  /** Whether a field's equality predicate on the given key can be applied to its entity
   * before reading the field, preserving the correlation between individual occurrences. */
  public boolean canFilterByInstanceIdentifier(EntityReference entity, String fieldId, String keyId) {
    var context = this.traverse(this.notice(), entity.context());
    var target = context == null ? null : this.traverse(context, entity.path());
    var node = target == null ? null : target.element();
    var field = field(fieldId);
    if (node == null || node.kind() != Kind.NODE || !this.singleBranch(this.scopeOf(field), node)
        || this.findInstanceIdentifier(node.id()).filter(keyId::equals).isEmpty()) {
      return false;
    }
    var key = field(keyId);
    var common = this.commonAncestor(this.scopeOf(field), this.scopeOf(key));
    return common != null && this.structure.passesThrough(field, common, key)
        && this.structure.passesThrough(context.element(), node, field);
  }

  private DataElement commonAncestor(DataElement left, DataElement right) {
    var parents = this.ancestors(right);
    for (String id : this.ancestors(left)) {
      if (parents.contains(id)) {
        return node(id);
      }
    }
    return null;
  }

  private boolean singleBranch(DataElement child, DataElement owner) {
    return this.within(child, owner) && !this.symbols.isNodeRepeatableFromContext(child.id(), owner.id());
  }

  public boolean canReadFieldFromNotice(DataElement context, String fieldId) {
    return this.canReadFromNotice(context, field(fieldId));
  }

  public boolean canReadFromNotice(DataElement context, DataElement target) {
    return this.sameSelectionThroughOwner(context, node(this.symbols.getRootNodeId()), target);
  }

  private boolean sameSelectionThroughOwner(DataElement context, DataElement owner, DataElement target) {
    if (context.equals(owner) || target.equals(owner)) {
      return true;
    }
    if (this.structure.passesThrough(context, owner, target)) {
      return true;
    }
    var common = this.commonAncestor(this.scopeOf(context), this.scopeOf(target));
    if (common == null || common.equals(owner) || !this.singleBranch(common, owner)
        || target.equals(common)) {
      return false;
    }
    if (context.equals(common)) {
      // A single occurrence below the owner is the same node in every role.
      // The member has already been resolved to a specific field or node.
      return this.structure.isDescendant(context, owner) && this.structure.isDescendant(target, context);
    }
    return this.structure.passesThrough(context, common, target);
  }

  public boolean canReadThroughContainer(String enclosingId, DataElement container, DataElement target) {
    return container.kind() == Kind.NODE && this.within(this.scopeOf(target), container)
        && this.singleBranch(container, node(enclosingId));
  }

  /** The field to match on an instance of the property's target entity. */
  public String instanceKey(PropertyPath property) {
    var entity = this.entityOf(property);
    return entity == null ? null : this.symbols.getIdentifierFieldOfTargetEntity(entity);
  }

  public boolean multipleTargets(DataElement source) {
    return source.kind() == Kind.FIELD && this.symbols.getReferencedEntityIdsOfField(source.id()).size() > 1;
  }

  SymbolResolutionException expectedType(DataElement source, String property) {
    return SymbolResolutionException.referenceTypeRequired(property, this.symbols.getReferencedEntityIdsOfField(source.id()));
  }

  /** Resolve the type requested by [is ...] against the field's own list of permitted targets. */
  Context selectTarget(Context source, String property, String entity) {
    if (!this.symbols.getReferencedEntityIdsOfField(source.symbol()).contains(entity)) {
      throw this.expectedType(source.element(), property);
    }
    return Context.of(append(source.fieldNotation(), this.referenceTarget(entity).node()), List.of(entity), entity);
  }

  private ReferenceTarget referenceTarget(String entity) {
    var anchor = this.symbols.getAnchorNodeOfEntity(entity);
    if (anchor == null) {
      throw SymbolResolutionException.unanchoredBusinessEntity(entity);
    }
    var fixed = this.symbols.getChangeIdentifierOfEntity(entity);
    var key = fixed == null ? this.symbols.getIdentifierFieldOfTargetEntity(entity) : null;
    if (fixed == null && (key == null || !this.within(this.scopeOf(field(key)), node(anchor)))) {
      throw SymbolResolutionException.noInstanceIdentifier(entity);
    }
    return new ReferenceTarget(entity, node(anchor), key, fixed);
  }

  /** Each arrow follows an id-ref field, including a reference to a supertype. */
  public List<DataElement> resolveArrows(List<DataElement> fields) {
    if (fields.size() < 2) {
      throw new IllegalArgumentException("An arrow needs a source and a target.");
    }
    for (var operand : fields) {
      if (operand.kind() == Kind.NODE) {
        throw SymbolResolutionException.nodeInNavigation(operand.id());
      }
    }
    for (int i = 1; i < fields.size(); i++) {
      var source = fields.get(i - 1);
      var target = fields.get(i);
      if (!FieldTypes.ID_REF.getName().equals(this.symbols.getTypeOfField(source.id()))) {
        throw SymbolResolutionException.unresolvedBusinessEntityPath(source.id() + " -> " + target.id());
      }
      this.referenceFrom(source, target);
    }
    return List.copyOf(fields);
  }

  /** One source field can occur in several branches of the same composition. */
  private void addReference(List<PropertyPath> references, PropertyPath property) {
    for (var other : references) {
      if (this.dataElement(property).equals(this.dataElement(other))
          && this.entityNode(property).equals(this.entityNode(other))
          && this.instanceKey(property).equals(this.instanceKey(other))) {
        return;
      }
    }
    references.add(property);
  }

  /** An explicit type filter has already chosen the destination. An arrow needs
   * the destination field to identify which entity supplies it. */
  public ReferenceTarget referenceFrom(Context selection, int index) {
    var path = selection.fieldNotation();
    if (index == path.size() - 2 && selection.isNodeContext() && selection.narrowedEntityType() != null) {
      return this.referenceTarget(selection.narrowedEntityType());
    }
    return this.referenceFrom(path.get(index), path.get(index + 1));
  }

  /** Find the reference used to reach a target in the physical model.
   * An entity property can itself return a node, even though -> only accepts fields. */
  public ReferenceTarget referenceFrom(DataElement source, DataElement target) {
    var destination = this.scopeOf(target);
    String arrow = source.id() + " -> " + target.id();
    if (this.multipleTargets(source)) {
      // The nearest permitted anchor owns the field. For example, a touchpoint
      // is nested inside an organisation but has its own identifier.
      var types = this.symbols.getReferencedEntityIdsOfField(source.id());
      for (var ancestor : this.ancestors(destination)) {
        var matches = types.stream().filter(t -> ancestor.equals(this.symbols.getAnchorNodeOfEntity(t))).toList();
        if (matches.size() > 1) {
          throw SymbolResolutionException.ambiguousBusinessEntityPath(arrow, String.join(", ", matches));
        }
        if (!matches.isEmpty()) {
          return this.referenceTarget(matches.getFirst());
        }
      }
      throw SymbolResolutionException.unresolvedBusinessEntityPath(arrow);
    }
    var matches = new ArrayList<PropertyPath>();
    for (var property : this.propertiesOf(source)) {
      if (this.reference(property)) {
        var node = this.entityNode(property);
        if (this.within(destination, node) && this.hasIdentifier(property, node)) {
          this.addReference(matches, property);
        }
      }
    }
    if (matches.size() > 1) {
      var alternatives = new StringJoiner(", ");
      matches.stream().map(PropertyPath::asString).forEach(alternatives::add);
      throw SymbolResolutionException.ambiguousBusinessEntityPath(arrow, alternatives.toString());
    }
    if (matches.isEmpty()) {
      throw SymbolResolutionException.unresolvedBusinessEntityPath(arrow);
    }
    var property = matches.getFirst();
    return new ReferenceTarget(this.entityOf(property), this.entityNode(property), this.instanceKey(property), null);
  }

  /**
   * Returns entity paths that reproduce both field notation paths after folding redundant descendant
   * selections. Every lookup is retained. Prefer the shortest path, then lexicographic order.
   * @param reference the starting context and target in field notation
   * @return the matching contextual entity references, empty if the SDK supplies none
   */
  public List<EntityReference> toEntityReferences(FieldReference reference) {
    List<EntityReference> matches = new ArrayList<>();
    List<DataElement> contextPath = this.normalize(reference.context(), this.notice().element());
    List<DataElement> targetPath = this.normalize(reference.target(), contextPath.getLast());
    var targetCandidates = this.namesOf(targetPath);
    var contextCandidates = contextPath.equals(targetPath) ? targetCandidates : this.namesOf(contextPath);
    for (var context : this.find(this.notice().element(), NOTICE, contextPath, contextCandidates).entrySet()) {
      var start = context.getValue();
      var property = PropertyPath.fromList(start.entityNotation());
      for (var target : this.find(start.element(), property, targetPath, targetCandidates).keySet()) {
        matches.add(new EntityReference(context.getKey(), target));
      }
    }
    matches.sort(Comparator.comparingInt((EntityReference r) ->
        EntityReference.memberCount(r.context()) + EntityReference.memberCount(r.path()))
        .thenComparing(r -> EntityReference.spelling(r.context()))
        .thenComparing(r -> EntityReference.spelling(r.path())));
    return List.copyOf(matches);
  }

  /** Fold explicit downward node selections just as entity traversal folds consecutive descendants. */
  private List<DataElement> normalize(List<DataElement> path, DataElement start) {
    if (path.size() == 1) {
      return path;
    }
    var retained = new ArrayList<DataElement>();
    DataElement anchor = start.kind() == Kind.NODE ? start : null;
    for (int i = 0; i < path.size() - 1; i++) {
      var current = path.get(i);
      var next = path.get(i + 1);
      if (current.kind() == Kind.NODE) {
        if (current.equals(anchor) || this.within(current, anchor) && this.within(this.scopeOf(next), current)) {
          continue;
        }
        anchor = current;
      } else {
        anchor = null;
        if (next.kind() == Kind.NODE && i + 2 < path.size()) {
          anchor = this.referenceFrom(current, next).node();
        }
      }
      retained.add(current);
    }
    retained.add(path.getLast());
    return List.copyOf(retained);
  }

  /** Check every proposed spelling against the ordinary forward interpretation. */
  private Map<List<String>, Context> find(DataElement start, PropertyPath property,
      List<DataElement> wanted, Set<List<String>> absolute) {
    var matches = new LinkedHashMap<List<String>, Context>();
    for (var names : this.relativeNames(start, property, wanted, absolute)) {
      var resolved = this.traverse(start, property, names, false);
      if (resolved != null && wanted.equals(resolved.fieldNotation())) {
        matches.put(names, resolved);
      }
    }
    return matches;
  }

  /** Gather possible names before evaluating them. An anchor with several occurrences
   * must evaluate each name once across all of them to detect ambiguity. */
  private Set<List<String>> relativeNames(DataElement start, PropertyPath property,
      List<DataElement> wanted, Set<List<String>> absolute) {
    var paths = new LinkedHashSet<List<String>>();
    if (wanted.size() == 1 && wanted.getLast().equals(start)) {
      paths.add(List.of());
    }
    if (absolute.isEmpty() || start.kind() == Kind.FIELD) {
      return paths;
    }
    var owner = this.membersOf(property);
    if (owner == null) {
      return paths;
    }
    if (SELF.equals(owner.getPropertyName())) {
      // The SDK can publish an inherited member on the role or on its supertype.
      paths.addAll(this.relativeNames(owner.getParent(), absolute));
      paths.addAll(this.relativeNames(this.definitionOf(owner), absolute));
    } else {
      paths.addAll(this.relativeNames(owner, absolute));
    }
    return paths;
  }

  /** A reference has two SDK bindings. Only its field is written with :identifier. */
  private List<String> entityPath(PropertyPath property, Kind kind) {
    if (kind == Kind.NODE) {
      return this.entityPath(property);
    }
    if (!this.reference(property)) {
      return property.asList();
    }
    var owner = SELF.equals(property.getPropertyName()) ? property.getParent() : property;
    return append(owner.asList(), IDENTIFIER);
  }

  private Set<List<String>> relativeNames(PropertyPath owner, Set<List<String>> paths) {
    var result = new LinkedHashSet<List<String>>();
    if (owner == null) {
      return result;
    }
    var prefix = this.entityPath(owner);
    int length = prefix.size();
    for (var path : paths) {
      if (path.size() > length && path.subList(0, length).equals(prefix)) {
        result.add(List.copyOf(path.subList(length, path.size())));
      }
    }
    return result;
  }

  /** A direct node selection cannot include an identifier lookup. An attribute
   * can have its own property, a spelling on its base field, or both. */
  private Set<List<String>> targetNames(List<DataElement> path) {
    var target = path.getLast();
    var paths = new LinkedHashSet<List<String>>();
    for (var match : this.propertiesOf(target)) {
      if (target.kind() == Kind.FIELD) {
        paths.add(this.entityPath(match, Kind.FIELD));
        continue;
      }
      if (!SELF.equals(match.getPropertyName()) && (!this.reference(match) || path.size() > 1)) {
        paths.add(match.asList());
      }
    }
    if (target.kind() == Kind.FIELD) {
      var base = this.symbols.getFieldIdOfAttributeField(target.id());
      if (base != null) {
        String attribute = this.symbols.getAttributeNameOfAttributeField(target.id());
        for (var match : this.propertiesOf(field(base))) {
          paths.add(EntityReference.withAttribute(this.entityPath(match, Kind.FIELD), attribute));
        }
      }
    }
    return paths;
  }

  /** Work backwards from the target. For each reference, replace the target entity's
   * absolute prefix with the property that references it. Structural selections and
   * inherited members are already represented in the published names. */
  private Set<List<String>> namesOf(List<DataElement> path) {
    var paths = this.targetNames(path);
    for (int i = path.size() - 2; i >= 0; i--) {
      var id = path.get(i);
      if (paths.isEmpty()) {
        break;
      }
      if (id.kind() == Kind.NODE) {
        continue;
      }
      if (this.multipleTargets(id)) {
        // A type filter separates the reference from its target's members.
        // The rewriter spells the two parts in their respective contexts.
        return Set.of();
      }
      var prefixed = new LinkedHashSet<List<String>>();
      for (var reference : this.propertiesOf(id)) {
        if (!this.reference(reference) || !this.hasIdentifier(reference, this.entityNode(reference))) {
          continue;
        }
        if (SELF.equals(reference.getPropertyName())) {
          prefixed.addAll(paths);
          continue;
        }
        // The reference can select the target itself, without reading any of its members.
        if (paths.contains(this.entityPath(reference))) {
          prefixed.add(this.entityPath(reference));
        }
        for (var member : this.relativeNames(this.definitionOf(reference), paths)) {
          prefixed.add(EntityReference.concatenate(this.entityPath(reference), member));
        }
      }
      paths = prefixed;
    }
    return paths;
  }

  private static <T> List<T> append(List<T> path, T step) {
    List<T> result = new ArrayList<>(path);
    result.add(step);
    return List.copyOf(result);
  }
}
