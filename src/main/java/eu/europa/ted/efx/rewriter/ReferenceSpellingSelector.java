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
package eu.europa.ted.efx.rewriter;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.ParserRuleContext;

import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement;
import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.model.references.FieldReference;
import eu.europa.ted.efx.model.references.EntityReference;
import eu.europa.ted.efx.model.references.Notation;
import eu.europa.ted.efx.references.BusinessEntityResolver;
import eu.europa.ted.efx.references.BusinessEntityResolver.ReceiverReference;
import eu.europa.ted.efx.references.EfxReferenceResolver;
import eu.europa.ted.efx.sdk2.EfxLexer;
import eu.europa.ted.efx.sdk2.EfxParser.ExpressionContext;
import eu.europa.ted.efx.sdk2.EfxParser.ReferenceExpressionContext;
import eu.europa.ted.efx.sdk2.EfxParser;

/**
 * Chooses how to write an EFX reference in the requested notation while preserving
 * the selection in the current context. The rewriters share the same spelling rules.
 * Reverse lookups are cached for the duration of a source conversion.
 */
final class ReferenceSpellingSelector {
  private final EfxReferenceResolver scopes;
  private final BusinessEntityResolver resolver;
  private final Map<String, String> identifiers = new HashMap<>();
  private final List<DataElement> root;
  private final Map<FieldReference, List<EntityReference>> equivalents = new HashMap<>();

  private final Map<DataElement, Optional<EntityReference>> assets = new HashMap<>();

  Optional<String> assetName(DataElement symbol) {
    return this.assets.computeIfAbsent(symbol, this.resolver::findAssetReference).map(asset -> absoluteEntitySpelling(asset.path()));
  }

  private record ReceiverQuery(DataElement scope, List<String> contextPath, List<DataElement> target) {}
  private final Map<ReceiverQuery, Optional<ReceiverReference>> receiverReferences = new HashMap<>();

  ReferenceSpellingSelector(EfxReferenceResolver scopes, String rootId) {
    this.root = List.of(DataElement.node(rootId));
    this.scopes = scopes;
    this.resolver = scopes.resolver();
  }

  /** The reverse lookup supplies one equivalent entity path. The selected role tells
   * a dependent operand which role this spelling establishes, if there is a unique one. */
  record Spelling(String text, EntityReference entityReference, List<String> selectedRole) {
    Spelling(String text, EntityReference entityReference) {
      this(text, entityReference, namesOf(entityReference));
    }

    List<String> fullPath() {
      return namesOf(this.entityReference);
    }

    private static List<String> namesOf(EntityReference entityReference) {
      if (entityReference == null) {
        return null;
      }
      return EntityReference.concatenate(entityReference.context(), entityReference.path());
    }
  }

  private final Map<FieldReference, Optional<Spelling>> anchoredNames = new HashMap<>();

  Spelling noticeSpelling(List<DataElement> target) {
    return this.spell(this.root, List.of(), target, Notation.ENTITY, false, false);
  }

  Spelling anchoredSpelling(List<DataElement> target) {
    return this.anchoredSpelling(this.root.getFirst(), target);
  }

  Spelling anchoredSpelling(DataElement context, List<DataElement> target) {
    var reference = new FieldReference(List.of(context), target);
    return this.anchoredNames.computeIfAbsent(reference,
        id -> this.resolver.findAnchoredReference(context, id.target()).map(this::anchorSpelling)).orElse(null);
  }

  Spelling assetSpelling(DataElement target) {
    return this.resolver.findAnchoredAsset(target).map(this::anchorSpelling).orElse(null);
  }

  private Spelling anchorSpelling(BusinessEntityResolver.AnchoredReference anchor) {
    var text = anchor.type().equals(this.resolver.noticeType()) ? absoluteEntitySpelling(anchor.members())
        : anchor.type() + memberSuffix(anchor.members());
    var names = anchor.selection().entityNotation();
    return new Spelling(text, names == null ? null : new EntityReference(List.of(), names));
  }

  Spelling rootSpelling(List<DataElement> target, boolean absolute) {
    var anchor = absolute ? null : this.anchoredSpelling(target);
    return anchor == null ? this.noticeSpelling(target) : anchor;
  }

  Spelling anchoredSubject(List<DataElement> subject, String member) {
    var target = this.resolver.findAnchoredReference(List.of(DataElement.field(member)));
    if (target.isEmpty()) {
      return null;
    }
    var type = target.get().type();
    var anchor = this.resolver.resolveAnchor(type, List.of());
    if (!subject.equals(anchor.fieldNotation()) || anchor.entityNotation() == null) {
      return null;
    }
    return new Spelling(type, new EntityReference(List.of(), anchor.entityNotation()));
  }

  Spelling spell(List<DataElement> owner, List<String> ownerNames, List<DataElement> path,
      Notation notation, boolean continuation, boolean absoluteIdentifier) {
    var candidates = this.equivalents(owner, path);
    var entityReference = candidates.stream().filter(r -> ownerNames == null || r.context().equals(ownerNames))
        .findFirst().orElse(null);
    if (entityReference == null || ownerNames == null && !this.unambiguousFrom(owner, entityReference)) {
      return null;
    }
    if (notation == Notation.ENTITY) {
      if (!continuation && entityReference.context().isEmpty()) {
        return new Spelling(absoluteEntitySpelling(entityReference.path()), entityReference);
      }
      return entityReference.path().isEmpty() ? null
          : new Spelling(memberName(entityReference.path(), continuation), entityReference);
    }
    return continuation ? null : this.fieldSpelling(path, entityReference, absoluteIdentifier);
  }

  Spelling fieldSpelling(List<DataElement> path, EntityReference entityReference, boolean absolute) {
    // A single node ID is valid. Only id-ref fields can lead to another field.
    if (path.size() > 1) {
      try {
        this.resolver.resolveArrows(path);
      } catch (SymbolResolutionException ex) {
        return null;
      }
    }
    var text = path.stream().map(element -> this.identifier(element.id())).collect(Collectors.joining(" -> "));
    return new Spelling(absolute ? "/" + text : text, entityReference);
  }

  /** Use the grammar to decide if an ID can stand alone, including after a change of SDK. */
  String identifier(String id) {
    return this.identifiers.computeIfAbsent(id, name -> {
      var lexer = new EfxLexer(CharStreams.fromString(name));
      lexer.mode(EfxLexer.EXPRESSION);
      lexer.removeErrorListeners();
      var token = lexer.nextToken();
      if (token.getType() == EfxLexer.DataElementId && !name.startsWith("`") && name.equals(token.getText())) {
        return name;
      }
      return "`" + name.replace("\\", "\\\\").replace("`", "\\`") + "`";
    });
  }

  /** A delimited identifier may contain label separators or spaces. Leave the original
   * mention in place if its field notation would no longer be a single label part. */
  Optional<String> labelIdentifier(String id) {
    var spelling = this.identifier(id);
    var lexer = new EfxLexer(CharStreams.fromString(spelling));
    lexer.pushMode(EfxLexer.LABEL);
    lexer.removeErrorListeners();
    var token = lexer.nextToken();
    return token.getType() == EfxLexer.LabelPart && spelling.equals(token.getText())
        ? Optional.of(spelling) : Optional.empty();
  }

  static String absoluteEntitySpelling(List<String> names) {
    return EntityReference.anchored(names) ? EntityReference.spelling(names) : "notice" + memberSuffix(names);
  }

  /** A continuation already has a receiver. Only a new relative reference needs "this" before a colon. */
  static String memberName(List<String> names, boolean continuation) {
    return continuation ? memberSuffix(names) : relativeName(names);
  }

  static String memberSuffix(List<String> names) {
    if (names.isEmpty()) {
      return "";
    }
    return (names.getFirst().startsWith(":") || names.getFirst().startsWith("@") ? "" : ".") + EntityReference.spelling(names);
  }

  static String relativeName(List<String> names) {
    var suffix = memberSuffix(names);
    return suffix.startsWith(":") ? "this" + suffix : suffix;
  }

  private List<EntityReference> equivalents(List<DataElement> owner, List<DataElement> target) {
    return this.equivalents.computeIfAbsent(new FieldReference(owner, target), this.resolver::toEntityReferences);
  }

  /** A newly written relative member must bind in every equivalent role when the context
   * declaration supplies only an identifier. */
  Spelling spellInScope(List<DataElement> owner, List<String> ownerNames, List<DataElement> target,
      Notation notation, boolean continuation, boolean absoluteIdentifier) {
    if (notation == Notation.ENTITY && !continuation && owner.getLast().kind() == DataElement.Kind.FIELD) {
      return null; // A member read from a primitive must name its owning entity.
    }
    var spelling = this.spell(owner, ownerNames, target, notation, continuation, absoluteIdentifier);
    if (spelling == null || notation == Notation.FIELD || ownerNames != null) {
      return spelling;
    }
    var candidates = this.equivalents(owner, target);
    var roles = this.equivalents(owner, List.of(owner.getLast()));
    return roles.stream().filter(r -> r.path().isEmpty()).allMatch(r ->
        candidates.contains(new EntityReference(r.context(), spelling.entityReference().path()))) ? spelling : null;
  }

  Spelling entityTypeMember(Context scope, List<DataElement> target) {
    return this.entityTypeMember(scope.narrowedEntityType(), target, false);
  }

  Spelling entityTypeMember(String type, List<DataElement> target, boolean continuation) {
    return this.resolver.findEntityTypeMember(type, target)
        .filter(member -> member.owners().isEmpty() && !member.member().path().isEmpty())
        .map(member -> new Spelling(memberName(member.member().path(), continuation), member.member(),
            member.selection().entityNotation())).orElse(null);
  }

  Spelling relativeEntitySpelling(Context scope, List<DataElement> target, boolean variable) {
    var direct = this.spellInScope(scope.fieldNotation(), scope.entityNotation(), target, Notation.ENTITY, false, false);
    return direct != null ? direct : relativeName(this.receiver(scope, target), variable);
  }

  private ReceiverReference receiver(Context scope, List<DataElement> target) {
    var query = new ReceiverQuery(scope.element(), scope.entityNotation(), target);
    return this.receiverReferences.computeIfAbsent(query,
        q -> this.resolver.findReceiverReference(q.scope(), q.contextPath(), q.target())).orElse(null);
  }

  private static Spelling relativeName(ReceiverReference receiver, boolean variable) {
    if (receiver == null) {
      return null;
    }
    var parts = EntityReference.concatenate(receiver.owners(), receiver.member().path());
    if (variable && parts.isEmpty()) {
      return null;
    }
    String prefix = receiver.owners().isEmpty() || variable ? "" : "this";
    String text = parts.isEmpty() ? "this" : prefix + (variable ? memberSuffix(parts) : relativeName(parts));
    return new Spelling(text, receiver.member(), receiver.selection().entityNotation());
  }

  Spelling receiverSpelling(Context scope, List<DataElement> target, boolean variable) {
    var receiver = this.receiver(scope, target);
    var relative = relativeName(receiver, variable);
    // Keep a variable or a direct member. A path shared by several roles must
    // also keep its receiver if the selected role differs from the written path.
    if (variable || receiver == null || receiver.owners().isEmpty()
        || !Objects.equals(relative.fullPath(), relative.selectedRole())) {
      return relative;
    }
    var anchor = this.shorterAnchor(scope, receiver.selection(), relative.text().length());
    return anchor == null ? relative : anchor;
  }

  /** The anchor must select the same occurrences from here and give subsequent members
   * the same role. In particular, it must not introduce an implicit subtype filter. */
  Spelling shorterAnchor(Context scope, Context selection, int length) {
    if (scope.narrowedEntityType() != null || selection.entityNotation() == null) {
      return null;
    }
    var anchor = this.anchoredSpelling(scope.element(), selection.fieldNotation());
    return anchor != null && anchor.text().length() < length && selection.entityNotation().equals(anchor.selectedRole())
        ? anchor : null;
  }

  /** A direct projected field, including an already converted entity spelling. A lookup
   * or a bracket in the subject can change which occurrences reach the predicate. */
  String projectedField(ParserRuleContext subject, Context scope) {
    var base = subject instanceof ReferenceExpressionContext operand ? operand.reference().baseReference()
        : subject instanceof EfxParser.BaseReferenceContext field ? field : null;
    if (base == null) {
      return null;
    }
    if (base.referenceInFieldNotation() != null) {
      return simpleField(base.referenceInFieldNotation(), this.scopes);
    }
    var entityReference = base.referenceInEntityNotation();
    var reference = entityReference == null ? null : entityReference.unqualifiedReferenceInEntityNotation();
    if (reference == null || reference.memberPath() == null
        || EfxReferenceResolver.namesOwner(reference) || reference.variableReference() != null) {
      return null;
    }
    if (EfxReferenceResolver.implicitTypeFilter(reference, this.resolver) != null) {
      return null;
    }
    var bound = EfxReferenceResolver.initial(reference, scope, this.resolver).fieldNotation();
    if (bound.size() > 1 || bound.getLast().kind() == DataElement.Kind.NODE) {
      return null;
    }
    var canonical = scope.narrowedEntityType() == null
        ? this.spellInScope(scope.fieldNotation(), scope.entityNotation(), bound, Notation.ENTITY, false, false)
        : this.entityTypeMember(scope, bound);
    return canonical != null && canonical.entityReference().path().equals(EfxReferenceResolver.names(reference.memberPath()))
        ? bound.getLast().id() : null;
  }

  record SelectedField(Spelling collection, Spelling property, String member) {}

  /** Try each collection on the original route, starting at the field's nearest owner.
   * Moving a predicate must preserve both the selected fields and their predicate values. */
  SelectedField selectedField(Context scope, String target, String member, FieldPredicate.Kind kind,
      boolean absoluteIdentifier) {
    boolean indicator = kind == FieldPredicate.Kind.INDICATOR_EQUALITY;
    if (indicator && (absoluteIdentifier || !this.root.equals(scope.fieldNotation())
        || !this.equivalents(this.root, List.of(DataElement.field(member))).isEmpty())) {
      return null;
    }
    // Keep the receiver, including named owners. Restarting at the notice can select
    // a different occurrence of an ancestor.
    var field = this.relativeEntitySpelling(scope, List.of(DataElement.field(target)), false);
    if (field == null) {
      return null;
    }
    boolean key = kind == FieldPredicate.Kind.KEY_EQUALITY;
    var path = field.entityReference().path();
    for (int length = path.size() - 1; length > 0; length--) {
      var entity = new EntityReference(field.entityReference().context(), path.subList(0, length));
      boolean equivalent = key ? this.resolver.canFilterByInstanceIdentifier(entity, target, member)
          : this.resolver.canFilterByMember(entity, target, member);
      if (!equivalent) {
        continue;
      }
      var ownerPath = this.resolver.toFieldReference(entity).target();
      var selected = indicator ? this.spellAnchoredFilter(ownerPath, target, member)
          : this.spellSelectedField(scope, entity, ownerPath, target, key ? null : member, absoluteIdentifier);
      if (selected != null) {
        return selected;
      }
    }
    return null;
  }

  /** An indicator exposed only by an anchored type requires both properties on that
   * same anchor. Naming the anchor must not add a type filter. */
  private SelectedField spellAnchoredFilter(List<DataElement> node, String fieldId, String memberId) {
    var anchor = this.anchoredSubject(node, memberId);
    if (anchor == null) {
      return null;
    }
    var property = this.entityTypeMember(anchor.text(), List.of(DataElement.field(fieldId)), true);
    var condition = this.entityTypeMember(anchor.text(), List.of(DataElement.field(memberId)), false);
    return property == null || condition == null ? null : new SelectedField(anchor, property, condition.text());
  }

  private SelectedField spellSelectedField(Context scope, EntityReference entity, List<DataElement> ownerPath,
      String target, String memberId, boolean absoluteIdentifier) {
    Spelling selected;
    if (this.root.equals(scope.fieldNotation())) {
      selected = this.rootSpelling(ownerPath, absoluteIdentifier);
    } else {
      var relative = this.relativeEntitySpelling(scope, ownerPath, false);
      if (relative == null || !entity.equals(relative.entityReference())) {
        return null;
      }
      selected = relative;
    }
    if (selected == null) {
      return null;
    }
    var names = selected.fullPath();
    var anchor = names == null ? ownerPath : this.resolver.toFieldReference(new EntityReference(List.of(), names)).target();
    var targetPath = List.of(DataElement.field(target));
    var property = this.spellInScope(anchor, names, targetPath, Notation.ENTITY, true, false);
    if (property == null) {
      return null;
    }
    String member = null;
    if (memberId != null) {
      // Field notation keeps only the physical node at this bracket. Its member
      // must recover the same entity spelling from every role of that node.
      var spelling = this.spellInScope(List.of(ownerPath.getLast()), null, List.of(DataElement.field(memberId)),
          Notation.ENTITY, false, false);
      if (spelling == null) {
        return null;
      }
      member = spelling.text();
    }
    return new SelectedField(selected, property, member);
  }

  private boolean unambiguousFrom(List<DataElement> owner, EntityReference entityReference) {
    try {
      this.resolver.resolveMembers(owner.getLast(), entityReference.path());
      return true;
    } catch (SymbolResolutionException ex) {
      if (ex.getErrorCode() == SymbolResolutionException.ErrorCode.AMBIGUOUS_BUSINESS_ENTITY_PATH
          || ex.getErrorCode() == SymbolResolutionException.ErrorCode.UNRESOLVED_BUSINESS_ENTITY_PATH) {
        return false;
      }
      throw ex;
    }
  }

  static String relativeField(ExpressionContext expression, EfxReferenceResolver scopes) {
    return expression.start == expression.stop ? simpleField(expression, scopes) : null;
  }

  static String simpleField(ExpressionContext expression, EfxReferenceResolver scopes) {
    if (!(expression instanceof ReferenceExpressionContext ref)) {
      return null;
    }
    var base = ref.reference().baseReference();
    return base == null ? null : simpleField(base.referenceInFieldNotation(), scopes);
  }

  private static String simpleField(EfxParser.ReferenceInFieldNotationContext reference, EfxReferenceResolver scopes) {
    if (reference == null || reference.variableReference() != null || reference.id == null) {
      return null;
    }
    var element = scopes.identifier(reference.id);
    return element.kind() == DataElement.Kind.FIELD ? element.id() : null;
  }
}
