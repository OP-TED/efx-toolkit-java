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

import java.util.ArrayList;
import java.util.List;

import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;

import eu.europa.ted.efx.exceptions.EfxCompilationException;
import eu.europa.ted.efx.exceptions.InvalidUsageException;
import eu.europa.ted.efx.exceptions.SdkInconsistencyException;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.exceptions.TypeMismatchException;
import eu.europa.ted.efx.exceptions.TranslatorConfigurationException;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement.Kind;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.model.PrivacySetting;
import eu.europa.ted.efx.model.references.EntityReference;
import eu.europa.ted.efx.model.references.FieldReference;
import eu.europa.ted.efx.sdk2.EfxLexer;
import eu.europa.ted.efx.sdk2.EfxParser.*;
import eu.europa.ted.efx.sdk2.EfxParser;

/**
 * Resolves references in field and entity notation where they appear in the EFX source.
 * The enclosing WITH clause, predicate or context variable determines the starting point.
 * For example, in {@code WITH Lot SELECT .identifier}, the identifier belongs to the current lot.
 *
 * Translators supply their active contexts through {@link Scope}. Standalone rewrites and
 * dependency extraction find the declarations in the parse tree. For entity notation,
 * {@link BusinessEntityResolver} maps the properties to SDK fields and nodes.
 */
public final class EfxReferenceResolver {
  private final SymbolResolver symbols;
  private final Scope scope;
  private BusinessEntityResolver resolver;
  private Binding notice;

  public EfxReferenceResolver(SymbolResolver symbols) {
    this.symbols = symbols;
    this.scope = this::bindingOf;
  }

  public EfxReferenceResolver(SymbolResolver symbols, Scope scope) {
    this.symbols = symbols;
    this.scope = scope;
  }

  /** Field notation alone requires no business entity metadata. */
  public BusinessEntityResolver resolver() {
    if (this.resolver == null) {
      if (this.symbols == null) {
        throw SymbolResolutionException.businessEntitiesUnavailable();
      }
      this.resolver = new BusinessEntityResolver(this.symbols);
    }
    return this.resolver;
  }

  public Binding notice() {
    if (this.notice == null) {
      if (this.symbols == null) {
        throw SymbolResolutionException.businessEntitiesUnavailable();
      }
      this.notice = new Binding(Context.of(List.of(DataElement.node(this.symbols.getRootNodeId())), List.of()), null);
    }
    return this.notice;
  }

  /** Both {@code notice} and the entity name {@code Notice} start at the notice root. */
  public static boolean absolute(Token first, BusinessEntityResolver resolver) {
    return switch (first.getType()) {
      case EfxLexer.Slash, EfxLexer.Notice -> true;
      case EfxLexer.CapitalisedIdentifier -> resolver.noticeType().equals(first.getText());
      default -> false;
    };
  }

  /** Decode an ID token without interpreting it as an expression or an entity path. */
  public static String dataElementId(Token token) {
    String text = token.getText();
    if (!text.startsWith("`")) {
      return text;
    }
    return text.substring(1, text.length() - 1).replace("\\`", "`").replace("\\\\", "\\");
  }

  /** Resolve the decoded ID and locate an unknown ID at its own token, even after a prefix. */
  public DataElement identifier(Token token) {
    try {
      return this.symbols.getDataElement(dataElementId(token));
    } catch (SymbolResolutionException ex) {
      throw ex.at(token);
    }
  }

  public static String keyField(Context subject, ExpressionContext key, BusinessEntityResolver resolver) {
    try {
      return resolver.resolveKeyField(subject.element());
    } catch (SymbolResolutionException ex) {
      throw ex.at(key.getParent());
    }
  }

  public static BusinessEntityResolver.EntityTypeSelection resolveTypeFilter(Context subject,
      EfxParser.TypeFilterContext filter, BusinessEntityResolver resolver) {
    if (!subject.isNodeContext()) {
      throw SymbolResolutionException.invalidRoleFilter(subject.symbol(), filter.type.getText()).at(filter.type);
    }
    try {
      return resolver.resolveTypeFilter(subject.symbol(), subject.entityNotation(),
          subject.narrowedEntityType(), filter.type.getText());
    } catch (SymbolResolutionException ex) {
      throw ex.at(filter.type);
    }
  }

  private static Context afterTypeFilter(Context subject, EfxParser.TypeFilterContext filter, BusinessEntityResolver resolver) {
    return subject.withEntityType(resolveTypeFilter(subject, filter, resolver).narrowedEntityType());
  }

  /** Indices, predicates and key lookups preserve the subject. Only a type filter
   * can expose the members of a subtype. */
  public Context afterQualifiers(Context subject, List<QualifierContext> qualifiers) {
    var result = subject;
    for (var qualifier : qualifiers) {
      if (qualifier.keyLookup() != null) {
        keyField(result, qualifier.keyLookup().key, this.resolver());
      } else if (qualifier.filter() instanceof TypeFilterContext type) {
        result = afterTypeFilter(result, type, this.resolver());
      }
    }
    return result;
  }

  /** A mention names a field or node. Its use determines which is required. */
  public DataElement resolveMention(MentionContext mention) {
    return this.applyLink(this.beforeLink(mention), linkedFieldProperty(mention));
  }

  public static LinkedFieldPropertyContext linkedFieldProperty(MentionContext mention) {
    var ids = mention.mentionInFieldNotation();
    return ids == null ? mention.mentionInEntityNotation().linkedFieldProperty() : ids.linkedFieldProperty();
  }

  /** Preserve the original name for rewriting and dependency extraction.
   * Several fields can share the same linked field. */
  public DataElement beforeLink(MentionContext mention) {
    return this.pathBeforeLink(mention).element();
  }

  /** A semantic assertion reads its subject as an expression. In addition to
   * the path, the starting point and the type filter can restrict its occurrences. */
  public record RuleSubject(Context path, boolean absolute, BusinessEntityResolver.EntityTypeSelection typeFilter) {}

  public RuleSubject ruleSubject(MentionContext mention) {
    var entity = mention.mentionInEntityNotation();
    if (entity == null) {
      return new RuleSubject(this.pathBeforeLink(mention), false, null);
    }
    var resolver = this.resolver();
    boolean rooted = absolute(entity.start, resolver);
    var context = rooted ? this.notice().selection() : this.enclosing(mention, null).selection();
    var target = initial(entity.start, entity.entityName(), entity.memberPath(), context, resolver);
    return new RuleSubject(this.withAttribute(target, entity.attribute()), rooted, typeFilterOf(entity.entityName(), resolver));
  }

  /** A metadata mention names a definition for a diagnostic, label or static property. */
  public Context pathBeforeLink(MentionContext mention) {
    var ids = mention.mentionInFieldNotation();
    var entityReference = mention.mentionInEntityNotation();
    var path = ids == null ? this.resolveMentionInEntityNotation(entityReference) : this.bindingOf(ids.id).selection();
    if (ids == null) {
      selectTarget(path, entityReference.memberPath(), this.resolver());
    }
    return this.withAttribute(path, ids == null ? entityReference.attribute() : ids.attribute());
  }

  private Context withAttribute(Context path, AttributeContext attribute) {
    if (attribute == null) {
      return path;
    }
    var symbol = path.element();
    // A readable XML attribute can be mentioned only if it has an SDK field ID.
    var id = this.symbols != null && symbol.kind() == Kind.FIELD && attribute.name != null
        ? this.attributeFieldId(symbol.id(), attribute) : null;
    if (id == null) {
      throw SymbolResolutionException.unknownSymbol(symbol.id() + attribute.getText()).at(attribute);
    }
    return path.withField(id, path.entityNotation() == null ? null
        : EntityReference.withAttribute(path.entityNotation(), attribute.name.getText()));
  }

  /** A diagnostic needs the final ID even if the behaviour reads the subject through a reference. */
  public DataElement applyLink(DataElement symbol, LinkedFieldPropertyContext link) {
    if (link == null) {
      return symbol;
    }
    if (symbol.kind() != Kind.FIELD) {
      throw TypeMismatchException.fieldMentionRequired(link);
    }
    if (this.symbols == null) {
      throw SymbolResolutionException.unknownSymbol(symbol.id() + link.getText()).at(link);
    }
    return DataElement.field(linkedFieldId(this.symbols, link, symbol.id(), link));
  }

  private Context resolveMentionInEntityNotation(MentionInEntityNotationContext entityReference) {
    var path = entityReference.memberPath();
    if (entityReference.currentNotice() != null) {
      return path == null ? this.notice().selection() : this.resolver().resolveMemberSelection(List.of(), names(path));
    }
    if (entityReference.entityName() != null) {
      return this.resolver().resolveAnchor(entityReference.entityName().getText(), names(path));
    }
    var owner = this.enclosing(entityReference, null).selection();
    if (namesOwner(path)) {
      return namedOwner(path, owner, this.resolver()).target();
    }
    return path == null ? Context.of(List.of(owner.element()), owner.entityNotation(), owner.narrowedEntityType())
        : relativeMember(owner, path, this.resolver());
  }

  /** Read the properties of a path. A named owner precedes the properties it supplies. */
  public static List<String> names(MemberPathContext path) {
    return names(path, null);
  }

  private static List<String> names(MemberPathContext path, List<Token> owners) {
    if (path == null) {
      return List.of();
    }
    var names = new ArrayList<String>();
    for (var member : path.names) {
      if (!EntityReference.entityName(member.getText())) {
        names.add(member.getText());
      } else if (owners != null && names.isEmpty()) {
        owners.add(member);
      } else {
        throw SymbolResolutionException.unresolvedBusinessEntityPath(path.getText()).at(member);
      }
    }
    if (path.entityReferenceProperty() != null) {
      names.add(EntityReference.IDENTIFIER);
    }
    return List.copyOf(names);
  }

  public static TypeFilterContext firstTypeFilter(ParserRuleContext source) {
    QualifierContext first;
    if (source instanceof QualifiedReferenceInEntityNotationContext segment) {
      first = segment.qualifier(0);
    } else {
      var parent = source.getParent();
      if (parent instanceof BaseReferenceContext) {
        parent = parent.getParent();
      }
      if (parent instanceof ReferenceContext) {
        parent = parent.getParent();
      }
      if (parent instanceof ReferenceExpressionContext) {
        parent = parent.getParent();
      }
      first = parent.getRuleContext(QualifierContext.class, 0);
    }
    return first != null && first.filter() instanceof TypeFilterContext type ? type : null;
  }

  /** The initial reference before any qualifiers. */
  public static UnqualifiedReferenceInEntityNotationContext firstEntityReference(ReferenceInEntityNotationContext reference) {
    var qualified = reference.qualifiedReferenceInEntityNotation();
    if (qualified == null) {
      return reference.unqualifiedReferenceInEntityNotation();
    }
    while (qualified.qualifiedReferenceInEntityNotation() != null) {
      qualified = qualified.qualifiedReferenceInEntityNotation();
    }
    return qualified.unqualifiedReferenceInEntityNotation();
  }

  /** The parser nests earlier selections inside later ones. Read them in source order. */
  public static List<QualifiedReferenceInEntityNotationContext> qualifiedEntityReferences(
      ReferenceInEntityNotationContext reference) {
    if (reference.qualifiedReferenceInEntityNotation() == null) {
      return List.of();
    }
    var entityReferences = new ArrayList<QualifiedReferenceInEntityNotationContext>();
    for (var entityReference = reference.qualifiedReferenceInEntityNotation(); entityReference != null;
        entityReference = entityReference.qualifiedReferenceInEntityNotation()) {
      entityReferences.add(entityReference);
    }
    return entityReferences.reversed();
  }

  /** The enclosing reference supplies the members read from the selected entity. */
  public static MemberPathContext followingMembers(QualifiedReferenceInEntityNotationContext entityReference) {
    return entityReference.getParent().getRuleContext(MemberPathContext.class, 0);
  }

  /** Only a relative path can start by naming its immediate enclosing entities. */
  public static boolean namesOwner(UnqualifiedReferenceInEntityNotationContext reference) {
    return reference != null && reference.currentNotice() == null && reference.entityName() == null
        && namesOwner(reference.memberPath());
  }

  private static boolean namesOwner(MemberPathContext path) {
    return path != null && !path.names.isEmpty() && EntityReference.entityName(path.names.getFirst().getText());
  }

  public static BusinessEntityResolver.OwnerSelection namedOwner(UnqualifiedReferenceInEntityNotationContext reference,
      Context context, BusinessEntityResolver resolver) {
    return namedOwner(reference.memberPath(), context, resolver);
  }

  private static BusinessEntityResolver.OwnerSelection namedOwner(MemberPathContext path,
      Context context, BusinessEntityResolver resolver) {
    var owners = new ArrayList<Token>();
    var properties = names(path, owners);
    try {
      var owner = resolver.resolveOwners(context.element(), context.entityNotation(),
          owners.stream().map(Token::getText).toList(), properties);
      return new BusinessEntityResolver.OwnerSelection(selectTarget(owner.target(), path, resolver),
          owner.requiredContext(), owner.selectedBranch());
    } catch (SymbolResolutionException ex) {
      throw ex.at(ex.getParentHop() == 0 ? path.start : owners.get(ex.getParentHop() - 1));
    }
  }

  public static EfxCompilationException missingOwnerOccurrence(UnqualifiedReferenceInEntityNotationContext reference) {
    var owners = new ArrayList<Token>();
    names(reference.memberPath(), owners);
    return SymbolResolutionException.missingOwnerOccurrence(owners.getLast().getText()).at(reference.start);
  }

  /** Read the part of the reference up to the first bracket. */
  public static Context initial(UnqualifiedReferenceInEntityNotationContext reference, Context context,
      BusinessEntityResolver resolver) {
    return reference == null ? Context.of(List.of(context.element()), context.entityNotation(), context.narrowedEntityType())
        : initial(reference.start, reference.entityName(), reference.memberPath(), context, resolver);
  }

  /** Resolve the same unqualified path for an expression or a semantic assertion. */
  private static Context initial(Token start, EntityNameContext anchor, MemberPathContext member,
      Context context, BusinessEntityResolver resolver) {
    if (absolute(start, resolver)) {
      return selectTarget(resolver.resolveMemberSelection(List.of(), names(member)), member, resolver);
    }
    if (anchor != null) {
      return selectTarget(anchored(start, member, context.element(), resolver), member, resolver);
    }
    if (namesOwner(member)) {
      var owner = namedOwner(member, context, resolver);
      if (owner.requiredContext() != null && member.getParent() instanceof MentionInEntityNotationContext) {
        // A rule starts from one WITH occurrence. It has no earlier iteration to capture.
        throw SymbolResolutionException.missingOwnerOccurrence(member.names.getFirst().getText()).at(start);
      }
      return owner.target();
    }
    return member == null ? Context.of(List.of(context.element()), context.entityNotation(), context.narrowedEntityType())
        : continueFrom(context, member, resolver);
  }

  /** An id-ref in entity notation must name its target before the first selection.
   * Only :identifier may read the stored value directly. */
  private static Context selectTarget(Context selection, MemberPathContext member, BusinessEntityResolver resolver) {
    if (member == null || member.entityReferenceProperty() != null || !resolver.multipleTargets(selection.element())) {
      return selection;
    }
    var parent = member.getParent();
    if (parent instanceof UnqualifiedReferenceInEntityNotationContext) {
      parent = parent.getParent();
    }
    var filter = parent instanceof MentionInEntityNotationContext ? null : firstTypeFilter(parent);
    if (filter == null) {
      throw resolver.expectedType(selection.element(), member.names.getLast().getText()).at(member.stop);
    }
    try {
      return resolver.selectTarget(selection, member.names.getLast().getText(), filter.type.getText());
    } catch (SymbolResolutionException ex) {
      throw ex.at(filter.type);
    }
  }

  private static Context relativeMember(Context owner, MemberPathContext member, BusinessEntityResolver resolver) {
    var properties = names(member);
    if (owner.isFieldContext()) {
      throw SymbolResolutionException.memberOfPrimitive(owner.symbol(), properties.getFirst()).at(member.start);
    }
    if (owner.narrowedEntityType() != null) {
      return resolver.resolveAnchor(owner.narrowedEntityType(), properties);
    }
    return owner.entityNotation() == null ? resolver.resolveMemberSelection(owner.element(), properties)
        : resolver.resolveMemberSelection(owner.entityNotation(), properties);
  }

  /** A leading entity name can imply a type filter. A label or diagnostic
   * names the SDK definition independently of the occurrences being tested. */
  public static BusinessEntityResolver.EntityTypeSelection implicitTypeFilter(UnqualifiedReferenceInEntityNotationContext reference,
      BusinessEntityResolver resolver) {
    return reference == null ? null : typeFilterOf(reference.entityName(), resolver);
  }

  private static BusinessEntityResolver.EntityTypeSelection typeFilterOf(EntityNameContext anchor,
      BusinessEntityResolver resolver) {
    return anchor == null ? null : resolver.typeFilterForAnchor(anchor.getText()).orElse(null);
  }

  private static Context anchored(Token type, MemberPathContext members, DataElement context,
      BusinessEntityResolver resolver) {
    try {
      var typeFilter = resolver.typeFilterForAnchor(type.getText());
      if (typeFilter.isPresent()) {
        // Read a member from the filtered occurrence, just as after an explicit [is Entity].
        return members == null ? Context.of(List.of(typeFilter.get().node()), null, type.getText())
            : resolver.resolveAnchor(type.getText(), names(members));
      }
      return resolver.resolveAnchor(context, type.getText(), names(members));
    } catch (SymbolResolutionException ex) {
      throw ex.at(type);
    }
  }

  public static Context continueFrom(Context subject, MemberPathContext members,
      BusinessEntityResolver resolver) {
    return selectTarget(relativeMember(subject, members, resolver), members, resolver);
  }

  /** Resolve the fields of a navigation in order, independently of any predicates. */
  public Context navigation(NavigationContext reference) {
    var fields = new ArrayList<DataElement>();
    for (var operand : reference.navigationOperand()) {
      fields.add(this.identifier(operand.source));
    }
    fields.add(this.identifier(reference.target));
    return Context.of(this.resolver().resolveArrows(fields), null);
  }

  /** A relative arrow can supply an inherited member of its source. Binding.owner
   * checks the complete SDK route before using that occurrence. */
  public Binding navigationBinding(ReferenceInFieldNotationContext reference, Binding source) {
    var selection = this.navigation(reference.navigation());
    var owner = reference.Slash() == null && source != null && source.selection().isNodeContext() ? source : null;
    return new Binding(selection, reference.start, owner, null);
  }

  /** A selected entity and the actual source reference that established its type. */
  public record Binding(Context selection, Token declaration, Binding source, String variable) {
    public Binding(Context selection, Token declaration) {
      this(selection, declaration, null, null);
    }

    public Binding withSelection(Context selected) {
      return new Binding(selected, this.declaration, this.source, this.variable);
    }

    public Binding asVariable(String name) {
      return new Binding(this.selection, this.declaration, this.source, name);
    }

    /** A physical field can be inherited through several subtypes. Recover the logical
     * route only when a predicate names an owner and both sides of the lookup identify
     * a single route. A known source path must agree with that route. */
    public Binding forOwner(UnqualifiedReferenceInEntityNotationContext reference, BusinessEntityResolver resolver) {
      if (this.source == null || !this.source.selection.isNodeContext()
          || this.selection.entityNotation() != null || this.selection.fieldNotation().size() < 2) {
        return this;
      }
      var from = this.source.selection;
      var routes = resolver.toEntityReferences(new FieldReference(from.fieldNotation(), this.selection.fieldNotation()))
          .stream().filter(r -> from.entityNotation() == null || from.entityNotation().equals(r.context())).toList();
      if (routes.size() != 1) {
        return this;
      }
      var route = routes.getFirst();
      var names = EntityReference.concatenate(route.context(), route.path());
      // An arrow still permits the physical owner of the destination field. Use the
      // inherited path only if the expression follows it back to this source.
      var owners = resolver.ownerTypes(names, route.context());
      var requested = reference.memberPath().names.stream().limit(owners.size()).map(Token::getText).toList();
      if (owners.isEmpty() || !owners.equals(requested)) {
        return this;
      }
      var owner = this.source.withSelection(Context.of(from.fieldNotation(), route.context(), from.narrowedEntityType()));
      return new Binding(Context.of(this.selection.fieldNotation(), names, this.selection.narrowedEntityType()),
          this.declaration, owner, this.variable);
    }

    /** Reading an inherited property of a named owner requires the actual source occurrence. */
    public Binding requireOwner(UnqualifiedReferenceInEntityNotationContext reference,
        BusinessEntityResolver.OwnerSelection owner, BusinessEntityResolver resolver) {
      var source = this.owner(owner, resolver);
      if (source == null) {
        throw missingOwnerOccurrence(reference);
      }
      return source;
    }

    /** Follow only relative member selections from the actual source occurrence. */
    public Binding owner(BusinessEntityResolver.OwnerSelection owner, BusinessEntityResolver resolver) {
      var required = owner.requiredContext();
      var branch = owner.selectedBranch();
      for (var child = this; child.source != null && branch != null; child = child.source) {
        var from = child.source;
        var path = from.selection.entityNotation();
        if (path == null) {
          path = resolver.resolveReceiver(from.selection.element(), null).entityNotation();
        }
        if (path == null || path.size() > branch.size() || !branch.subList(0, path.size()).equals(path)) {
          break;
        }
        if (child.selection.entityNotation() == null) {
          // A relative arrow is a source only if it follows the very same SDK relationship.
          var reference = new EntityReference(path, branch.subList(path.size(), branch.size()));
          if (!resolver.toFieldReference(reference).target().equals(child.selection.fieldNotation())) {
            break;
          }
        }
        if (required.equals(path)) {
          return from;
        }
        branch = path;
      }
      return null;
    }
  }

  @FunctionalInterface
  public interface Scope {
    Binding enclosing(ParserRuleContext use, String variable);
  }

  private Binding enclosing(ParserRuleContext use, String variable) {
    var binding = this.scope.enclosing(use, variable);
    if (binding == null) {
      throw SymbolResolutionException.unresolvedBusinessEntityPath(use.getText()).at(use);
    }
    return binding;
  }

  public Context initial(ReferenceInEntityNotationContext reference) {
    return this.initialBinding(reference, firstEntityReference(reference)).selection();
  }

  private Binding initialBinding(ParserRuleContext use, UnqualifiedReferenceInEntityNotationContext reference) {
    if (reference != null && reference.currentNotice() != null && reference.memberPath() == null) {
      return new Binding(this.notice().selection(), use.start);
    }
    var variable = reference == null ? null : reference.variableReference();
    var binding = variable != null ? this.enclosing(use, variable.variableName.getText())
        : absolute(use.start, this.resolver()) ? null : this.enclosing(use, null);
    if (binding != null && namesOwner(reference)) {
      binding = binding.forOwner(reference, this.resolver());
      var resolved = namedOwner(reference, binding.selection(), this.resolver());
      if (resolved.requiredContext() != null) {
        binding.requireOwner(reference, resolved, this.resolver());
      }
      return new Binding(resolved.target(), use.start);
    }
    var owner = binding == null ? this.notice().selection() : binding.selection();
    var selection = initial(reference, owner, this.resolver());
    return new Binding(selection, use.start, hasRelativeSource(reference) ? binding : null, null);
  }

  /** A source fragment can contain a free variable whose entity is known only to its caller. */
  public Binding findEnclosing(ParserRuleContext use, String variable) {
    try {
      return this.enclosing(use, variable);
    } catch (SymbolResolutionException ex) {
      if (ex.getErrorCode() == SymbolResolutionException.ErrorCode.UNRESOLVED_BUSINESS_ENTITY_PATH) {
        return null;
      }
      throw ex;
    }
  }

  private Binding bindingOf(ParserRuleContext use, String variable) {
    for (var child = use; child.getParent() != null; child = child.getParent()) {
      var parent = child.getParent();
      if (variable == null && parent instanceof PredicateFilterContext predicate
          && predicate.getParent() instanceof QualifierContext qualifier) {
        return this.subjectBinding(qualifier);
      }
      if (variable != null && (parent instanceof IterationExpressionContext
          || parent instanceof QuantifiedExpressionContext)) {
        var declarations = parent.getRuleContext(IteratorListContext.class, 0).iteratorExpression();
        for (var iterator : declarations.reversed()) {
          if (iterator.stop.getTokenIndex() >= use.start.getTokenIndex()) {
            continue;
          }
          if (iterator instanceof ContextIteratorContext context && context.variableName.getText().equals(variable)) {
            return this.endpointBinding(context.qualifiedReference()).asVariable(variable);
          }
          if (iterator instanceof ValueIteratorContext value && value.variableName.getText().equals(variable)) {
            throw SymbolResolutionException.unresolvedBusinessEntityPath("$" + variable);
          }
        }
      }
      if (parent instanceof RuleSetContext rules) {
        var declaration = rules.withClause().contextDeclarationBlock().contextDeclaration();
        if (declaration.stop.getTokenIndex() < use.start.getTokenIndex()) {
          var assigned = declaration.contextVariableInitializer();
          if (variable == null || assigned != null && assigned.variableName.getText().equals(variable)) {
            return this.endpointBinding(assigned == null ? declaration.qualifiedReference() : assigned.qualifiedReference());
          }
        }
      }
      if (variable == null && parent instanceof SingleExpressionContext single) {
        // WITH starts at the notice. COMPUTE and SELECT start at the context declared by WITH.
        return child == single.context ? this.notice() : this.endpointBinding(single.context);
      }
    }
    if (variable != null) {
      throw SymbolResolutionException.unresolvedBusinessEntityPath("$" + variable);
    }
    return this.notice();
  }

  public static boolean hasRelativeSource(UnqualifiedReferenceInEntityNotationContext reference) {
    return reference == null || reference.currentNotice() == null && reference.entityName() == null
        && !namesOwner(reference);
  }

  /** Resolve the subject of these qualifiers, including any earlier selections. */
  private Binding beforeQualifiers(QualifiedReferenceInEntityNotationContext entityReference) {
    if (entityReference.unqualifiedReferenceInEntityNotation() != null) {
      return this.initialBinding(entityReference, entityReference.unqualifiedReferenceInEntityNotation());
    }
    return this.memberBinding(entityReference.qualifiedReferenceInEntityNotation(), entityReference.memberPath());
  }

  private Binding memberBinding(QualifiedReferenceInEntityNotationContext entityReference, MemberPathContext members) {
    var binding = this.beforeQualifiers(entityReference);
    var subject = this.afterQualifiers(binding.selection(), entityReference.qualifier());
    return new Binding(continueFrom(subject, members, this.resolver()), members.start, binding.source(), null);
  }

  public Context subjectOf(QualifierContext qualifier) {
    return this.subjectBinding(qualifier).selection();
  }

  private Binding subjectBinding(QualifierContext qualifier) {
    var parent = qualifier.getParent();
    if (parent instanceof NavigationOperandContext operand) {
      // The field before the arrow is a token. The first child rule is the
      // qualifier itself, which cannot supply the context of its own predicate.
      return this.beforeQualifier(this.bindingOf(operand.source), operand.qualifier(), qualifier);
    }
    if (parent instanceof LinkedFieldReferenceContext link) {
      if (link.beforeAttribute.contains(qualifier)) {
        return this.beforeQualifier(this.endpointBinding(link.baseReference()), link.beforeAttribute, qualifier);
      }
      return this.beforeQualifier(this.linkOperand(link), link.beforeLink, qualifier);
    }
    var subject = parent instanceof QualifiedReferenceInEntityNotationContext entityReference
        ? this.beforeQualifiers(entityReference) : this.endpointBinding(parent.getRuleContext(ParserRuleContext.class, 0));
    return this.beforeQualifier(subject, parent.getRuleContexts(QualifierContext.class), qualifier);
  }

  private Binding beforeQualifier(Binding subject, List<QualifierContext> qualifiers, QualifierContext qualifier) {
    return subject.withSelection(this.afterQualifiers(subject.selection(), qualifiers.subList(0, qualifiers.indexOf(qualifier))));
  }

  public Context endpoint(ParserRuleContext selection) {
    return this.endpointBinding(selection).selection();
  }

  /** A field can expose XML attributes without SDK IDs. An attribute itself has no attributes. */
  public String attributeFieldId(String fieldId, AttributeContext attribute) {
    if (this.symbols.isAttributeField(fieldId)) {
      throw InvalidUsageException.attributeOnAttribute(attribute, fieldId);
    }
    return this.symbols.getAttributeFieldIdOfField(fieldId, attribute.name.getText());
  }

  /** An omitted subject reads the attribute of the current field or node. */
  public Context attributeField(AttributeReferenceContext reference) {
    var binding = this.attributeBinding(reference);
    return binding == null ? null : binding.selection();
  }

  private Binding attributeBinding(AttributeReferenceContext reference) {
    var subject = reference.linkedFieldReference() == null ? reference.baseReference() : reference.linkedFieldReference();
    return this.attributeBinding(reference, subject, reference.qualifier(), reference.attribute());
  }

  private Binding attributeBinding(ParserRuleContext use, ParserRuleContext subject, List<QualifierContext> qualifiers,
      AttributeContext attribute) {
    var binding = subject == null ? this.enclosing(use, null) : this.endpointBinding(subject);
    var field = this.afterQualifiers(binding.selection(), qualifiers);
    String id = field.element().kind() == Kind.NODE ? null : this.attributeFieldId(field.symbol(), attribute);
    if (id == null) {
      return null;
    }
    return binding.withSelection(field.withField(id, field.entityNotation() == null ? null
        : EntityReference.withAttribute(field.entityNotation(), attribute.name.getText())));
  }

  private Binding bindingOf(Token id) {
    return new Binding(Context.of(List.of(this.identifier(id)), null), id);
  }

  private Binding endpointBinding(ParserRuleContext selection) {
    if (selection instanceof AttributeReferenceContext reference) {
      var binding = this.attributeBinding(reference);
      if (binding == null) {
        throw SymbolResolutionException.unresolvedBusinessEntityPath(selection.getText());
      }
      return binding;
    }
    if (selection instanceof NavigationContext nav) {
      return new Binding(this.navigation(nav), nav.start);
    }
    if (selection instanceof ReferenceInEntityNotationContext entityReference) {
      return entityReference.qualifiedReferenceInEntityNotation() == null
          ? this.initialBinding(entityReference, entityReference.unqualifiedReferenceInEntityNotation())
          : this.memberBinding(entityReference.qualifiedReferenceInEntityNotation(), entityReference.memberPath());
    }
    if (selection instanceof LinkedFieldReferenceContext link) {
      var source = this.bindingBeforeLink(link);
      var selected = source.selection();
      if (selected.isNodeContext()) {
        throw SymbolResolutionException.unresolvedBusinessEntityPath(link.getText()).at(link);
      }
      String linked = linkedFieldId(this.symbols, link, selected.symbol(), link.linkedFieldProperty());
      return source.withSelection(selected.withField(linked, null));
    }
    var qualifiers = selection.getRuleContexts(QualifierContext.class);
    if (!qualifiers.isEmpty()) {
      var subject = this.endpointBinding(selection.getRuleContext(ParserRuleContext.class, 0));
      return subject.withSelection(this.afterQualifiers(subject.selection(), qualifiers));
    }
    if (selection instanceof VariableReferenceContext variable) {
      return this.enclosing(variable, variable.variableName.getText());
    }
    if (selection instanceof ReferenceInFieldNotationContext reference) {
      var variable = reference.variableReference();
      var source = variable == null ? null : this.enclosing(reference, variable.variableName.getText());
      if (reference.navigation() != null) {
        if (source == null && reference.Slash() == null) {
          source = this.enclosing(reference, null);
        }
        return this.navigationBinding(reference, source);
      }
      return this.bindingOf(reference.id);
    }
    var child = selection.getRuleContext(ParserRuleContext.class, 0);
    if (child == null) {
      throw SymbolResolutionException.unresolvedBusinessEntityPath(selection.getText());
    }
    return this.endpointBinding(child);
  }

  /** The field whose occurrences supply the link, before reading its associated field. */
  public Context fieldBeforeLink(LinkedFieldReferenceContext link) {
    return this.bindingBeforeLink(link).selection();
  }

  private Binding bindingBeforeLink(LinkedFieldReferenceContext link) {
    var source = this.linkOperand(link);
    return source.withSelection(this.afterQualifiers(source.selection(), link.beforeLink));
  }

  private Binding linkOperand(LinkedFieldReferenceContext link) {
    if (link.attribute() == null) {
      return this.endpointBinding(link.baseReference());
    }
    var attribute = this.attributeBinding(link, link.baseReference(), link.beforeAttribute, link.attribute());
    if (attribute == null) {
      throw SymbolResolutionException.unresolvedBusinessEntityPath(link.getText()).at(link.attribute());
    }
    return attribute;
  }

  public static String linkedFieldId(SymbolResolver symbols, ParserRuleContext use, String id, LinkedFieldPropertyContext property) {
    var code = symbols.getPrivacyCodeOfField(id);
    if (code == null || code.isEmpty()) {
      throw InvalidUsageException.fieldNotWithholdable(use, id);
    }
    var setting = linkedSetting(property);
    var linked = symbols.getPrivacySettingOfField(id, setting);
    if (linked == null) {
      throw switch (setting) {
        case PUBLICATION_DATE_FIELD -> SdkInconsistencyException.missingPublicationDateField(id);
        case JUSTIFICATION_CODE_FIELD -> SdkInconsistencyException.missingJustificationCodeField(id);
        case JUSTIFICATION_DESCRIPTION_FIELD -> SdkInconsistencyException.missingJustificationDescriptionField(id);
        default -> TranslatorConfigurationException.unhandledLinkedFieldProperty(property.getText());
      };
    }
    return linked;
  }

  public static PrivacySetting linkedSetting(LinkedFieldPropertyContext ctx) {
    if (ctx.PublicationDate() != null) {
      return PrivacySetting.PUBLICATION_DATE_FIELD;
    }
    if (ctx.JustificationCode() != null) {
      return PrivacySetting.JUSTIFICATION_CODE_FIELD;
    }
    if (ctx.JustificationDescription() != null) {
      return PrivacySetting.JUSTIFICATION_DESCRIPTION_FIELD;
    }
    throw TranslatorConfigurationException.unhandledLinkedFieldProperty(ctx.getText());
  }
}
