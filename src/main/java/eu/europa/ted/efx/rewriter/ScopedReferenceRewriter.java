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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.TerminalNode;
import org.antlr.v4.runtime.tree.Trees;

import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.model.references.EntityReference;
import eu.europa.ted.efx.model.references.Notation;
import eu.europa.ted.efx.references.BusinessEntityResolver;
import eu.europa.ted.efx.references.EfxReferenceResolver.Binding;
import eu.europa.ted.efx.references.EfxReferenceResolver;
import eu.europa.ted.efx.rewriter.ReferenceSpellingSelector.Spelling;
import eu.europa.ted.efx.rewriter.SourceEdits.Replacement;
import eu.europa.ted.efx.sdk2.EfxLexer;
import eu.europa.ted.efx.sdk2.EfxParser;
import eu.europa.ted.efx.sdk2.EfxParser.*;

/** Edits references at their parse-tree positions, using the entity scope of each operand. */
public final class ScopedReferenceRewriter {
  /** A type filter changes the type in scope. Reparse it once before simplifying field predicates. */
  public enum Pass { REFERENCES, SIMPLIFY, AFTER_TYPE_FILTER }

  private final BiConsumer<ParserRuleContext, List<DataElement>> enclosingRead;
  private final EfxReferenceResolver scopes;
  private final SymbolResolver symbols;
  private final SourceEdits edits;
  private final Notation notation;
  private final BusinessEntityResolver resolver;
  private final ReferenceSpellingSelector references;
  private final Binding root;
  private final Map<Token, Context> proposedContexts = new IdentityHashMap<>();
  private final Set<ReferenceExpressionContext> movedPredicateMembers = new HashSet<>();
  private final boolean simplifyPredicates;
  private boolean standalone;
  private QualifiedReferenceContext plainHeader;

  Notation notation() {
    return this.notation;
  }

  EfxReferenceResolver scopes() { return this.scopes; }

  BusinessEntityResolver resolver() {
    return this.resolver;
  }

  ReferenceSpellingSelector spellings() { return this.references; }

  SourceEdits edits() {
    return this.edits;
  }

  List<String> proposedBranch(Token declaration) {
    var selected = this.proposedContexts.get(declaration);
    return selected == null ? null : selected.entityNotation();
  }

  ScopedReferenceRewriter(SymbolResolver symbols, EfxReferenceResolver scopes, SourceEdits edits, Notation notation,
      boolean simplifyPredicates) {
    this(symbols, scopes, edits, notation, simplifyPredicates, (use, target) -> {});
  }

  public ScopedReferenceRewriter(SymbolResolver symbols, EfxReferenceResolver scopes, SourceEdits edits, Notation notation,
      boolean simplifyPredicates, BiConsumer<ParserRuleContext, List<DataElement>> enclosingRead) {
    this.simplifyPredicates = simplifyPredicates;
    this.enclosingRead = enclosingRead;
    this.symbols = symbols;
    this.scopes = scopes;
    this.edits = edits;
    this.notation = Objects.requireNonNull(notation);
    this.resolver = scopes.resolver();
    this.references = new ReferenceSpellingSelector(scopes, symbols.getRootNodeId());
    this.root = scopes.notice();
  }

  public void rewrite(ParserRuleContext ctx) {
    if (this.plainHeader != null && Trees.isAncestorOf(this.plainHeader, ctx)) {
      return;
    }
    if (!this.edits.owns(ctx.start)) {
      if (ctx instanceof ReferenceInEntityNotationContext entityReference && this.edits.inInput(ctx.start)) {
        this.retainMemberScopes(entityReference);
      }
      return;
    }
    if (ctx instanceof SingleExpressionContext single) {
      this.standalone = true;
      var header = single.context;
      var selection = this.scopes.endpoint(header);
      if (!this.requiresStepwiseRewrite(header)) {
        this.rewriteHeader(header, selection);
        this.plainHeader = header;
      }
    } else if (ctx instanceof MentionContext mention
        && mention.getParent() instanceof StaticFieldPropertyExpressionContext) {
      this.rewriteFieldMention(mention);
    } else if (ctx instanceof AttributeReferenceContext attribute && attribute.qualifier().isEmpty()) {
      this.rewriteAttribute(attribute, attribute.baseReference());
    } else if (ctx instanceof LinkedFieldReferenceContext link && link.attribute() != null && link.beforeAttribute.isEmpty()) {
      this.rewriteAttribute(link, link.baseReference());
    } else if (this.simplifyPredicates && this.notation == Notation.ENTITY && ctx instanceof QualifiedExpressionContext filter) {
      this.rewriteFieldPredicate(filter.expression(), filter.qualifier());
    } else if (this.simplifyPredicates && this.notation == Notation.ENTITY
        && ctx instanceof InstanceFieldPropertyExpressionContext property) {
      // Only move predicates in expressions. MASKED, INDEX and indirect labels also take a qualified field.
      var operand = property.qualifiedReference();
      if (operand.reference().baseReference() != null && !operand.qualifier().isEmpty()) {
        this.rewriteFieldPredicate(operand.reference().baseReference(), operand.qualifier(0));
      }
    } else if (this.simplifyPredicates && ctx instanceof ComparisonExpressionContext comparison && ctx.getParent() instanceof PredicateFilterContext) {
      var match = FieldPredicate.match(comparison);
      if (match != null && match.selectsIdentityOf(selectionOf(this.owner(ctx, false, null)), this.scopes)) {
        this.edits.replace(new Replacement(comparison.start, comparison.stop, match.selector()));
      }
    } else if (ctx instanceof ReferenceInEntityNotationContext entityReference) {
      this.rewriteReference(entityReference, null, List.of());
    } else if (ctx instanceof ReferenceInFieldNotationContext reference) {
      var use = useOf(reference);
      if (use instanceof ReferenceExpressionContext operand && this.movedPredicateMembers.contains(operand)) {
        return;
      }
      if (reference.navigation() == null) {
        this.rewriteSymbol(use, reference.variableReference(), reference.id);
      } else {
        this.rewriteNavigation(use, reference.variableReference(), reference.navigation());
      }
    }
  }

  /** Keep the use of the reference so a whole display or label can use its shorthand. */
  private static ParserRuleContext useOf(ParserRuleContext notation) {
    var base = notation.getParent();
    if (base.getParent() instanceof ReferenceContext reference) {
      return reference.getParent() instanceof ReferenceExpressionContext expression ? expression : reference;
    }
    return base;
  }

  private void rewriteAttribute(ParserRuleContext use, ParserRuleContext subject) {
    if (subject == null) {
      return;
    }
    var scope = selectionOf(this.owner(use, false, null));
    if (subject.start == subject.stop && (subject.start.getType() == EfxLexer.This ||
        subject.start.getType() == EfxLexer.DataElementId && scope != null
            && scope.symbol().equals(EfxReferenceResolver.dataElementId(subject.start)))) {
      this.edits.replace(new Replacement(subject.start, subject.stop, ""));
    }
  }

  private static Context selectionOf(Binding binding) {
    return binding == null ? null : binding.selection();
  }

  private Binding owner(ParserRuleContext use, boolean absolute, VariableReferenceContext variable) {
    if (absolute) {
      return this.root;
    }
    var binding = this.scopes.findEnclosing(use, variable == null ? null : variable.variableName.getText());
    var scope = selectionOf(binding);
    if (scope == null) {
      return null;
    }
    if (this.root.selection().symbol().equals(scope.symbol())) {
      // The default scope outside a context starts at the root. A template line
      // can supply the current notice even when it has no WITH token.
      return binding == this.root ? this.root : binding.withSelection(this.root.selection());
    }
    var names = scope.entityNotation();
    var path = names == null ? List.of(scope.element())
        : this.resolver.toFieldReference(new EntityReference(List.of(), names)).target();
    return binding.withSelection(Context.of(path, names, scope.narrowedEntityType()));
  }

  private Spelling fromNotice(Binding binding, List<DataElement> target, boolean absolute) {
    var spelling = this.references.rootSpelling(target, absolute);
    if (absolute || spelling == null || spelling.entityReference() == null) {
      return spelling;
    }
    // At the top level, the notice itself is named "notice". Its members are
    // relative to it whether the notice context was implicit or declared.
    if (target.equals(this.root.selection().fieldNotation())) {
      return binding == this.root ? spelling : new Spelling("this", spelling.entityReference());
    }
    return spelling.text().startsWith("notice.")
        ? new Spelling(ReferenceSpellingSelector.relativeName(spelling.entityReference().path()), spelling.entityReference()) : spelling;
  }

  /** Let the navigation rewriter recover the type selected by each arrow, even in a
   * standalone WITH. Qualified references and type filters also need their intermediate scopes. */
  private boolean requiresStepwiseRewrite(QualifiedReferenceContext header) {
    return !Trees.findAllRuleNodes(header, EfxParser.RULE_navigation).isEmpty()
        || !Trees.findAllRuleNodes(header, EfxParser.RULE_qualifier).isEmpty()
        || header.start.getType() == EfxLexer.CapitalisedIdentifier && this.resolver.typeFilterForAnchor(header.start.getText()).isPresent();
  }

  private void rewriteHeader(QualifiedReferenceContext source, Context header) {
    // A reference can reach the same node as a direct selection. Keep the route
    // so the reverse rewrite recovers the business entity that supplied the context.
    var path = header.fieldNotation();
    boolean absolute = EfxReferenceResolver.absolute(source.start, this.resolver)
        && !path.equals(this.root.selection().fieldNotation());
    var canonical = this.fromNotice(this.root, path, absolute);
    if (canonical == null || source.start.getType() == EfxLexer.CapitalisedIdentifier && header.entityNotation() == null
        && !source.getText().equals(canonical.text())
        || header.entityNotation() != null && !header.entityNotation().equals(canonical.fullPath())) {
      return;
    }
    var spelling = this.notation == Notation.ENTITY ? canonical
        : this.references.fieldSpelling(path, canonical.entityReference(), absolute);
    if (spelling != null && this.edits.replaceReference(List.of(new Replacement(source.start, source.stop, spelling.text())))) {
      this.propose(source.start, path, canonical);
    }
  }

  /** A direct node followed immediately by its type filter has a shorter entity name.
   * Keep the filter in place after any other selection, including an index or an absolute path. */
  private Replacement initialSpelling(ParserRuleContext source, Token last, String text, DataElement element) {
    var first = source.start;
    if (this.notation == Notation.ENTITY && first == last && element.kind() == DataElement.Kind.NODE
        && (first.getType() == EfxLexer.DataElementId || first.getType() == EfxLexer.CapitalisedIdentifier)
        && !text.equals("this") && !text.startsWith(".")) {
      var typeFilter = EfxReferenceResolver.firstTypeFilter(source instanceof ReferenceInEntityNotationContext entity
          ? EfxReferenceResolver.firstEntityReference(entity).getParent() : source);
      if (typeFilter != null && !typeFilter.type.getText().equals(first.getText())
          && this.resolver.typeFilterForAnchor(typeFilter.type.getText()).filter(r -> element.equals(r.node())).isPresent()) {
        return new Replacement(first, typeFilter.getParent().stop, typeFilter.type.getText());
      }
    }
    return new Replacement(first, last, text);
  }

  private void rewriteSymbol(ParserRuleContext ctx, VariableReferenceContext variable, Token end) {
    var binding = this.owner(ctx, ctx.start.getType() == EfxLexer.Slash, variable);
    var scope = selectionOf(binding);
    if (scope == null) {
      return;
    }
    var element = this.scopes.identifier(end);
    String symbol = element.id();
    if (this.notation == Notation.ENTITY && ctx.start == ctx.stop && symbol.equals(scope.symbol())) {
      if (ctx.getParent() instanceof FormattedValueExpressionBlockContext block && block.formatOptions() == null) {
        this.edits.replace(new Replacement(block.start, block.stop, "$value"));
        return;
      }
      if (ctx.getParent() instanceof QualifiedReferenceContext field && field.qualifier().isEmpty()
          && field.getParent() instanceof ShorthandIndirectLabelIdContext label
          && label.getParent() instanceof LabelReferenceContext block && block.pluraliser == null) {
        this.edits.replace(new Replacement(block.start, block.stop, "#value"));
        return;
      }
    }
    if (variable == null && binding != this.root && ctx.start == end && scope.element().kind() == DataElement.Kind.FIELD) {
      if (symbol.equals(scope.symbol()) && this.notation == Notation.ENTITY) {
        this.edits.replaceReference(List.of(new Replacement(end, end, "this")));
        return;
      }
      if (element.kind() == DataElement.Kind.FIELD && this.symbols.isAttributeField(symbol)
          && scope.symbol().equals(this.symbols.getFieldIdOfAttributeField(symbol))
          && (ctx instanceof ReferenceExpressionContext || ctx instanceof ReferenceContext
              || ctx.getParent() instanceof LinkedFieldReferenceContext)) {
        String name = this.symbols.getAttributeNameOfAttributeField(symbol);
        // A resolver may know the attribute field by ID only. Keep the ID in that case.
        if (symbol.equals(this.symbols.getAttributeFieldIdOfField(scope.symbol(), name))) {
          this.edits.replaceReference(List.of(new Replacement(end, end, "@" + name)));
        }
        return;
      }
    }
    var target = List.of(element);
    if (this.notation == Notation.FIELD) {
      this.retainRoleForMember(binding, target, variable != null);
      return;
    }
    var result = this.spellSymbol(binding, target, variable != null, ctx.start.getType() == EfxLexer.Slash);
    // A bare relative node ID can select the current occurrence even when the SDK
    // has no entity name for it. Preserve any role established by a declaration.
    if (result == null && binding != this.root && variable == null && ctx.start == end
        && scope.element().kind() == DataElement.Kind.NODE && symbol.equals(scope.symbol())
        && !this.hasFilteredAnchor(scope) && scope.entityNotation() == null && this.proposedBranch(binding.declaration()) == null) {
      this.edits.replaceReference(List.of(new Replacement(end, end, "this")));
      return;
    }
    if (result == null && binding != this.root && variable == null && ctx.start == end && scope.element().kind() == DataElement.Kind.NODE) {
      this.enclosingRead.accept(ctx, target);
    }
    if (result != null && (variable == null || !result.entityReference().path().isEmpty() || result.text().startsWith("."))) {
      if (this.edits.replaceReference(List.of(this.initialSpelling(ctx, end, this.spellingOf(variable, result), target.getFirst())))) {
        this.propose(ctx.start, target, result);
        this.propose(end, target, result);
      }
    }
  }

  /** Distinguish a filter on a shared node from a filter that chooses a reference target. */
  private boolean hasFilteredAnchor(Context scope) {
    return scope.narrowedEntityType() != null && this.resolver.typeFilterForAnchor(scope.narrowedEntityType()).isPresent();
  }

  private Spelling spellSymbol(Binding binding, List<DataElement> target, boolean variable, boolean absolute) {
    var scope = binding.selection();
    // A bare node ID retains the node's declared type. In a filtered context, "this"
    // would narrow it before any of the author's qualifiers have been applied.
    if (!absolute && !variable && scope.element().equals(target.getFirst()) && this.hasFilteredAnchor(scope)) {
      return this.references.anchoredSpelling(scope.element(), target);
    }
    Spelling result;
    if (scope.narrowedEntityType() != null) {
      result = this.references.entityTypeMember(scope, target);
    } else if (!variable && scope.fieldNotation().equals(this.root.selection().fieldNotation())) {
      result = this.fromNotice(binding, target, absolute);
    } else {
      result = this.references.spellInScope(scope.fieldNotation(), scope.entityNotation(), target, this.notation, false, false);
    }
    return result == null && binding != this.root ? this.receiverSpelling(binding, target, variable) : result;
  }

  boolean rewriteCapturedMember(ParserRuleContext use, List<DataElement> target, Spelling member, String variable) {
    if (!this.edits.replaceReference(List.of(new Replacement(use.start, use.stop, "$" + variable + member.text())))) {
      return false;
    }
    this.propose(use.start, target, member);
    return true;
  }

  /** Rewrite the field name while preserving its link to a privacy setting. */
  public void rewriteFieldMention(MentionContext mention) {
    var link = EfxReferenceResolver.linkedFieldProperty(mention);
    var end = link == null ? mention.stop : beforeLink(link);
    this.rewriteMention(mention, end, this.scopes.beforeLink(mention));
  }

  public void rewriteRuleSubject(MentionContext subject, DataElement endpoint) {
    this.rewriteMention(subject, subject.stop, endpoint);
  }

  /** A semantic subject selects occurrences. Use the ordinary field rewriter
   * for an ID, and keep an entity path if a bare ID would lose the selection. */
  public void rewriteSemanticSubject(MentionContext mention, EfxReferenceResolver.RuleSubject subject) {
    if (!this.edits.owns(mention.start)) {
      return;
    }
    var ids = mention.mentionInFieldNotation();
    if (ids != null) {
      this.rewriteSymbol(mention, null, ids.id);
      return;
    }
    if (this.notation != Notation.FIELD || subject.typeFilter() != null || subject.path().fieldNotation().size() != 1) {
      return;
    }
    var scope = selectionOf(this.owner(mention, false, null));
    if (scope == null || subject.absolute() && !scope.symbol().equals(this.symbols.getRootNodeId())) {
      return;
    }
    var link = EfxReferenceResolver.linkedFieldProperty(mention);
    var end = link == null ? mention.stop : beforeLink(link);
    this.edits.replaceReference(List.of(new Replacement(mention.start, end,
        this.references.identifier(subject.path().symbol()))));
  }

  private void rewriteMention(ParserRuleContext subject, Token end, DataElement endpoint) {
    String symbol = endpoint.id();
    if (!this.edits.owns(subject.start)) {
      return;
    }
    if (this.notation == Notation.FIELD) {
      this.edits.replace(new Replacement(subject.start, end, this.references.identifier(symbol)));
      return;
    }
    var target = List.of(endpoint);
    var scope = selectionOf(this.owner(subject, false, null));
    if (scope != null && !scope.symbol().equals(this.symbols.getRootNodeId())) {
      if (symbol.equals(scope.symbol())) {
        this.edits.replace(new Replacement(subject.start, end, "this"));
        return;
      }
      var member = scope.narrowedEntityType() == null
          ? this.references.spellInScope(scope.fieldNotation(), scope.entityNotation(), target, this.notation, false, false)
          : this.references.entityTypeMember(scope, target);
      if (member != null) {
        this.edits.replace(new Replacement(subject.start, end, member.text()));
        return;
      }
    }
    var anchor = this.references.assetSpelling(endpoint);
    if (anchor != null) {
      this.edits.replace(new Replacement(subject.start, end, anchor.text()));
    } else {
      this.references.assetName(endpoint).ifPresent(name ->
          this.edits.replace(new Replacement(subject.start, end, name)));
    }
  }

  /** A direct label has a single token in the template, even for an entire entity path. */
  public void rewriteLabelAsset(Token id, DataElement symbol) {
    if (!this.edits.owns(id)) {
      return;
    }
    var spelling = this.notation == Notation.FIELD ? this.references.labelIdentifier(symbol.id())
        : this.references.assetName(symbol);
    spelling.ifPresent(name -> this.edits.replace(new Replacement(id, id, name)));
  }

  private void propose(Token declaration, List<DataElement> target, Spelling spelling) {
    this.propose(declaration, target, spelling.selectedRole());
  }

  void propose(Token declaration, List<DataElement> target, List<String> branch) {
    if (this.notation == Notation.ENTITY) {
      this.proposedContexts.put(declaration, Context.of(target, branch));
    }
  }

  private Spelling receiverSpelling(Binding binding, List<DataElement> target, boolean variable) {
    var scope = binding.selection();
    var spelling = this.references.receiverSpelling(scope, target, variable);
    var proposed = this.proposedContexts.get(binding.declaration());
    if (scope.entityNotation() == null && proposed != null && proposed.entityNotation() != null
        && proposed.symbol().equals(scope.symbol())) {
      // Check the relative name under the proposed WITH as well as the original one.
      var named = this.references.receiverSpelling(proposed, target, variable);
      if (named != null && spelling != null && named.text().equals(spelling.text())) {
        return named;
      }
      if (named != null || spelling != null) {
        // An explicit anchor is independent of the role supplied by the declaration.
        var anchor = variable ? null : this.references.anchoredSpelling(scope.element(), target);
        if (anchor != null) {
          return anchor;
        }
        this.edits.retain(binding.declaration());
        return spelling;
      }
    }
    return spelling == null && !variable ? this.references.anchoredSpelling(scope.element(), target) : spelling;
  }

  /** Keep an explicit context when its physical ID would lose the role needed to
   * recover a member on the return trip. A bare ID never supplies that role. */
  private void retainRoleForMember(Binding binding, List<DataElement> target, boolean variable) {
    var selected = binding.selection();
    if (binding.declaration() == null || selected.entityNotation() == null || selected.narrowedEntityType() != null) {
      return;
    }
    var original = this.references.relativeEntitySpelling(selected, target, variable);
    var physical = Context.of(List.of(selected.element()), null);
    var unqualified = this.references.relativeEntitySpelling(physical, target, variable);
    if (original != null && (unqualified == null || !original.text().equals(unqualified.text()))) {
      this.edits.retain(binding.declaration());
    }
  }

  private String spellingOf(VariableReferenceContext variable, Spelling result) {
    if (variable == null) {
      return result.text();
    }
    if (this.notation == Notation.ENTITY && result.text().startsWith(".")) {
      return variable.getText() + result.text();
    }
    return variable.getText() + (this.notation == Notation.FIELD ? "::" + result.text()
        : ReferenceSpellingSelector.memberSuffix(result.entityReference().path()));
  }

  private void retainMemberScopes(ReferenceInEntityNotationContext reference) {
    var initial = EfxReferenceResolver.firstEntityReference(reference);
    var binding = this.owner(reference, EfxReferenceResolver.absolute(reference.start, this.resolver),
        initial.variableReference());
    if (binding == null) {
      return;
    }
    if (binding != this.root && initial.memberPath() != null && !EfxReferenceResolver.namesOwner(initial)) {
      this.edits.retain(binding.declaration());
    }
    if (reference.qualifiedReferenceInEntityNotation() != null) {
      this.edits.retain(reference.start);
    }
  }

  /** Follow the same references from the original context. A predicate on a stored
   * identifier must stay on that field, before the lookup. */
  private void rewriteNavigation(ParserRuleContext use, VariableReferenceContext variable, NavigationContext navigation) {
    if (this.notation == Notation.FIELD
        || navigation.navigationOperand().stream().anyMatch(operand -> !operand.qualifier().isEmpty())) {
      return;
    }
    var target = this.scopes.navigation(navigation);
    boolean rooted = use.start.getType() == EfxLexer.Slash;
    var binding = this.owner(use, rooted, variable);
    var scope = selectionOf(binding);
    if (scope == null) {
      return;
    }
    var fields = target.fieldNotation();
    var text = new StringBuilder();
    int start = 0;
    for (int i = 0; i < fields.size(); i++) {
      boolean last = i == fields.size() - 1;
      if (!last && !this.resolver.multipleTargets(fields.get(i))) {
        continue;
      }
      var part = fields.subList(start, i + 1);
      // After a type filter the preceding segment already names the selected entity.
      boolean continuation = start > 0;
      var spelling = continuation ? this.references.entityTypeMember(scope.narrowedEntityType(), part, true)
          : scope.fieldNotation().equals(this.root.selection().fieldNotation()) && variable == null
              ? this.fromNotice(binding, part, rooted)
              : this.references.relativeEntitySpelling(scope, part, variable != null);
      if (spelling == null) {
        return;
      }
      String name = continuation ? spelling.text() : this.spellingOf(variable, spelling);
      if (last) {
        text.append(name);
        if (this.edits.replaceReference(List.of(new Replacement(use.start, navigation.target, text.toString())))) {
          this.propose(use.start, fields, spelling);
        }
        return;
      }
      // The name of the source field ends with :identifier. Following the arrow
      // selects the referenced entity instead, before its members are read.
      if (!name.endsWith(EntityReference.IDENTIFIER)) {
        return;
      }
      var next = this.resolver.referenceFrom(fields.get(i), fields.get(i + 1));
      text.append(name, 0, name.length() - EntityReference.IDENTIFIER.length())
          .append("[is ").append(next.entityType()).append("]");
      scope = Context.of(List.of(next.node()), List.of(next.entityType()), next.entityType());
      start = i + 1;
    }
  }

  /** A template or rule supplies the contexts it just translated. A standalone expression
   * obtains them from its own WITH clause and variables. */
  public void rewriteReference(ReferenceInEntityNotationContext reference, Context first, List<Binding> continuations) {
    if (!this.edits.owns(reference.start)) {
      if (this.edits.inInput(reference.start)) {
        this.retainMemberScopes(reference);
      }
      return;
    }
    if (useOf(reference) instanceof ReferenceExpressionContext operand
        && this.movedPredicateMembers.contains(operand)) {
      return;
    }
    if (!this.edits.replaces(reference.start, reference.stop) && !this.rewriteEntityReference(reference, first, continuations)) {
      this.retainMemberScopes(reference);
    }
  }

  private boolean rewriteEntityReference(ReferenceInEntityNotationContext reference, Context first, List<Binding> continuations) {
    var initial = EfxReferenceResolver.firstEntityReference(reference);
    var variable = initial.variableReference();
    var members = initial.memberPath();
    boolean rooted = EfxReferenceResolver.absolute(reference.start, this.resolver);
    // An owner across a lookup needs the route that supplied this occurrence, including each arrow.
    boolean namesOwner = EfxReferenceResolver.namesOwner(initial);
    var binding = namesOwner && this.standalone
        ? this.scopes.findEnclosing(reference, variable == null ? null : variable.variableName.getText())
        : this.owner(reference, rooted, variable);
    if (namesOwner && this.standalone && binding != null) {
      binding = binding.forOwner(initial, this.resolver);
    }
    var scope = selectionOf(binding);
    if (scope == null) {
      return false;
    }
    var typeFilter = EfxReferenceResolver.implicitTypeFilter(initial, this.resolver);
    if (typeFilter != null) {
      var segment = first == null ? EfxReferenceResolver.initial(initial, scope, this.resolver) : first;
      var spelling = this.typeFilterSpelling(typeFilter, scope, segment, members);
      return spelling != null && this.rewriteSegments(reference, segment, spelling, null, continuations);
    }
    if (this.notation == Notation.FIELD && this.restoreFieldPredicate(reference, scope, first, rooted)) {
      return true;
    }
    if (namesOwner) {
      if (first == null) {
        var resolved = EfxReferenceResolver.namedOwner(initial, scope, this.resolver);
        if (resolved.requiredContext() != null && this.standalone) {
          var source = binding.requireOwner(initial, resolved, this.resolver);
          // A standalone WITH has no variable to qualify an identifier inside another focus.
          // Keep the explicit owner there. A named iterator can use its existing binding.
          return source.variable() == null || this.rewriteCaptured(reference, source.variable(), resolved.target(), continuations);
        }
        first = resolved.target();
      }
      if (this.isTypedReference(first)) {
        return this.notation == Notation.ENTITY || this.rewriteTypedNavigation(reference, first, variable, rooted);
      }
      if (this.notation == Notation.ENTITY) {
        if (variable == null) {
          // A named owner always gets an explicit "this" in the rewritten expression.
          int ownerLength = "this".length() + members.getText().length();
          var anchor = this.references.shorterAnchor(scope, first, ownerLength);
          if (anchor != null) {
            return this.rewriteSegments(reference, first, anchor, null, continuations);
          }
          if (initial.currentContext() == null) {
            this.edits.prefix(reference.start, "this");
          }
        }
        return true;
      }
      var spelling = this.references.fieldSpelling(first.fieldNotation(), null, false);
      if (spelling != null) {
        this.retainRoleForMember(binding, first.fieldNotation(), variable != null);
        return this.rewriteSegments(reference, first, spelling, variable, continuations);
      }
      return false;
    }
    var segment = first != null ? first
        : EfxReferenceResolver.initial(initial, scope, this.resolver);
    if (this.isTypedReference(segment)) {
      return this.notation == Notation.ENTITY || this.rewriteTypedNavigation(reference, segment, variable, rooted);
    }
    boolean receiver = initial.currentContext() != null;
    boolean namedRoot = initial.entityName() != null && !rooted;
    if (this.notation == Notation.FIELD && !rooted && !namedRoot && members != null) {
      this.retainRoleForMember(binding, segment.fieldNotation(), variable != null);
    }
    // Only the top-level notice declaration has an implicit root. Inside a selection
    // even the notice itself must keep its absolute path.
    boolean absolute = rooted && (this.notation == Notation.ENTITY
        || !segment.fieldNotation().equals(this.root.selection().fieldNotation()) || this.scopes.findEnclosing(reference, null) != this.root);
    Spelling spelling;
    if (this.notation == Notation.ENTITY && (receiver && members == null || namedRoot)) {
      if (segment.entityNotation() == null) {
        return false;
      }
      // An anchor can be a short name for the same branch under notice. Retain
      // the anchor when it supplies a different role to the following selection.
      Spelling canonical = null;
      if (namedRoot) {
        canonical = scope.fieldNotation().equals(this.root.selection().fieldNotation())
            ? this.references.anchoredSpelling(segment.fieldNotation()) : this.receiverSpelling(binding, segment.fieldNotation(), false);
      }
      if (canonical != null && Objects.equals(canonical.fullPath(), segment.entityNotation())) {
        spelling = canonical;
      } else {
        var prefix = reference.start.getText();
        var suffix = ReferenceSpellingSelector.memberSuffix(EfxReferenceResolver.names(members));
        spelling = new Spelling(prefix + suffix, new EntityReference(List.of(), segment.entityNotation()));
      }
    } else {
      spelling = this.spellSegment(scope, segment, members, false, absolute);
      if (spelling == null && this.notation == Notation.ENTITY && !rooted && binding != this.root) {
        spelling = this.receiverSpelling(binding, segment.fieldNotation(), variable != null);
      }
      if (spelling == null && this.notation == Notation.FIELD && (namedRoot || receiver)) {
        var names = segment.entityNotation();
        spelling = this.references.fieldSpelling(segment.fieldNotation(),
            names == null ? null : new EntityReference(List.of(), names), absolute);
      }
    }
    if (spelling == null || variable != null && !receiver
        && spelling.entityReference() != null && spelling.entityReference().path().isEmpty()
        && !spelling.text().startsWith(".")) {
      return false;
    }
    return this.rewriteSegments(reference, segment, spelling, variable, continuations);
  }

  private boolean isTypedReference(Context context) {
    var path = context.fieldNotation();
    return context.narrowedEntityType() != null && path.size() > 1 && this.resolver.multipleTargets(path.get(path.size() - 2));
  }

  /** An arrow can replace a type filter only when its destination field selects
   * exactly that entity. Further qualifiers on the entity must stay in place. */
  private boolean rewriteTypedNavigation(ReferenceInEntityNotationContext reference, Context source,
      VariableReferenceContext variable, boolean rooted) {
    var fields = new ArrayList<DataElement>();
    var parts = EfxReferenceResolver.qualifiedEntityReferences(reference);
    if (parts.isEmpty()) {
      return false;
    }
    for (var part : parts) {
      if (part.qualifier().size() != 1 || !(part.qualifier(0).filter() instanceof TypeFilterContext type)
          || !this.isTypedReference(source)) {
        return false;
      }
      var path = source.fieldNotation();
      fields.addAll(path.subList(0, path.size() - 1));
      var selected = this.scopes.afterQualifiers(source, part.qualifier());
      var members = EfxReferenceResolver.followingMembers(part);
      var next = EfxReferenceResolver.continueFrom(selected, members, this.resolver);
      var destination = next.fieldNotation().getFirst();
      if (destination.kind() != DataElement.Kind.FIELD
          || !type.type.getText().equals(this.resolver.referenceFrom(fields.getLast(), destination).entityType())) {
        return false;
      }
      source = next;
    }
    fields.addAll(source.fieldNotation());
    var spelling = this.references.fieldSpelling(fields, null, rooted);
    return spelling != null && this.edits.replaceReference(List.of(
        new Replacement(reference.start, reference.stop, this.spellingOf(variable, spelling))));
  }

  /** An implicit subtype filter must precede every authored member, index and predicate. */
  private Spelling typeFilterSpelling(BusinessEntityResolver.EntityTypeSelection typeFilter, Context scope, Context segment,
      MemberPathContext members) {
    var names = segment.entityNotation();
    var entityReference = names == null ? null : new EntityReference(List.of(), names);
    String filter = "[is " + typeFilter.narrowedEntityType() + "]";
    if (this.notation == Notation.ENTITY) {
      // An entity name starts from its anchor. "this" retains the current entity type.
      boolean useThis = scope.element().equals(typeFilter.node()) && !this.hasFilteredAnchor(scope);
      var name = useThis ? "this" + filter : typeFilter.narrowedEntityType();
      return new Spelling(name + ReferenceSpellingSelector.memberSuffix(EfxReferenceResolver.names(members)), entityReference);
    }
    // A type filter can select a node. It cannot turn that node into an id-ref.
    return members == null ? new Spelling(this.references.identifier(typeFilter.node().id()) + filter, entityReference) : null;
  }

  public boolean rewriteCaptured(ReferenceInEntityNotationContext reference, String variable,
      Context target, List<Binding> continuations) {
    if (this.notation != Notation.FIELD) {
      return true;
    }
    var names = target.entityNotation() == null ? null : new EntityReference(List.of(), target.entityNotation());
    var spelling = this.references.fieldSpelling(target.fieldNotation(), names, false);
    if (spelling == null) {
      return false;
    }
    return this.rewriteSegments(reference, target,
        new Spelling("$" + variable + "::" + spelling.text(), names), null, continuations);
  }

  /** Keep the linked field suffix, including any whitespace before its colon. */
  private static Token beforeLink(LinkedFieldPropertyContext link) {
    ParserRuleContext part = link;
    while (part.getParent().getChild(0) == part) {
      part = part.getParent();
    }
    var parent = part.getParent();
    var previous = parent.getChild(parent.getChildCount() - 2);
    return previous instanceof ParserRuleContext rule ? rule.stop : ((TerminalNode) previous).getSymbol();
  }

  private boolean rewriteSegments(ReferenceInEntityNotationContext reference, Context segment, Spelling spelling,
      VariableReferenceContext variable, List<Binding> continuations) {
    // Selecting an entity and then reading a member cannot be expressed as a field arrow.
    if (this.notation == Notation.FIELD && reference.qualifiedReferenceInEntityNotation() != null) {
      return false;
    }
    var parts = new ArrayList<Replacement>();
    var contexts = new ArrayList<Binding>();
    contexts.add(new Binding(Context.of(segment.fieldNotation(), spelling.selectedRole()), reference.start));
    var initial = EfxReferenceResolver.firstEntityReference(reference);
    parts.add(this.initialSpelling(reference, initial.stop, this.spellingOf(variable, spelling), segment.element()));
    int index = 0;
    for (var boundary : EfxReferenceResolver.qualifiedEntityReferences(reference)) {
      var tail = EfxReferenceResolver.followingMembers(boundary);
      var translated = continuations.isEmpty() ? null : continuations.get(index++);
      // Resolve the member on the role selected by the author.
      var subject = segment.entityNotation() != null || segment.narrowedEntityType() != null
          ? segment : Context.of(segment.fieldNotation(), spelling.fullPath());
      var selected = translated == null ? this.scopes.afterQualifiers(subject, boundary.qualifier())
          : translated.source().selection();
      var names = selected.entityNotation();
      if (names == null && selected.element().equals(subject.element())) {
        names = subject.entityNotation();
      }
      // An anchor can have several composition paths. In that case spellInScope
      // requires the member to resolve identically across the matching roles.
      var anchor = names == null ? selected.fieldNotation()
          : this.resolver.toFieldReference(new EntityReference(List.of(), names)).target();
      var scope = Context.of(anchor, names, selected.narrowedEntityType());
      segment = translated == null ? EfxReferenceResolver.continueFrom(selected, tail, this.resolver) : translated.selection();
      if (this.isTypedReference(segment)) {
        return false;
      }
      spelling = this.spellSegment(scope, segment, tail, true, false);
      if (spelling == null) {
        return false;
      }
      contexts.add(new Binding(Context.of(segment.fieldNotation(), spelling.selectedRole()), tail.start));
      parts.add(new Replacement(boundary.qualifier().getLast().stop, tail.stop, spelling.text(), true));
    }
    if (!this.edits.replaceReference(parts)) {
      return false;
    }
    if (this.notation == Notation.ENTITY) {
      contexts.forEach(context -> this.proposedContexts.put(context.declaration(), context.selection()));
    }
    return true;
  }

  private Spelling spellSegment(Context scope, Context segment, MemberPathContext members,
      boolean continuation, boolean absoluteIdentifier) {
    var entityType = scope.narrowedEntityType();
    if (entityType == null && scope.entityNotation() != null && scope.entityNotation().size() == 1
        && EntityReference.anchored(scope.entityNotation())) {
      entityType = scope.entityNotation().getFirst();
    }
    if (entityType != null && !absoluteIdentifier) {
      if (this.notation == Notation.ENTITY) {
        return this.references.entityTypeMember(entityType, segment.fieldNotation(), continuation);
      }
      return this.references.fieldSpelling(segment.fieldNotation(), null, absoluteIdentifier);
    }
    if (this.notation == Notation.ENTITY && segment.entityNotation() != null && scope.entityNotation() != null) {
      // An entity type can expose different members from another type bound to
      // the same XML node. Keep that type for predicates, variables and later references.
      var path = EfxReferenceResolver.names(members);
      var text = absoluteIdentifier ? ReferenceSpellingSelector.absoluteEntitySpelling(path)
          : ReferenceSpellingSelector.memberName(path, continuation);
      return new Spelling(text, new EntityReference(scope.entityNotation(), path));
    }
    return this.references.spellInScope(scope.fieldNotation(), scope.entityNotation(), segment.fieldNotation(), this.notation, continuation,
        absoluteIdentifier);
  }

  /** Reverse a selection on an entity only when the forward simplification of the
   * field predicate would select the same owner, member and field in this context. */
  private boolean restoreFieldPredicate(ReferenceInEntityNotationContext reference, Context scope,
      Context first, boolean absolute) {
    var projection = reference.qualifiedReferenceInEntityNotation();
    if (projection == null || projection.qualifier().size() != 1) {
      return false;
    }
    var initial = projection.unqualifiedReferenceInEntityNotation();
    if (initial == null || initial.variableReference() != null) {
      return false;
    }
    var parent = reference.getParent().getParent();
    if (parent instanceof ReferenceContext use && use.getParent() instanceof QualifiedReferenceContext qualified) {
      var clause = qualified.getParent();
      if (clause instanceof MaskedFieldsContext || clause instanceof ShorthandIndirectLabelIdContext) {
        return false;
      }
    } else if (!(parent instanceof ReferenceContext || parent instanceof AttributeReferenceContext)) {
      return false;
    }
    var filter = projection.qualifier(0).filter();
    var lookup = projection.qualifier(0).keyLookup();
    var condition = filter instanceof PredicateFilterContext test
        ? FieldPredicate.match(test.predicate) : null;
    if (lookup != null) {
      if (!FieldPredicate.independentValue(lookup.key)) {
        return false;
      }
    } else if (condition == null || !this.simplifyPredicates && condition.kind() != FieldPredicate.Kind.MEMBERSHIP) {
      return false;
    }

    var owner = first != null ? first : EfxReferenceResolver.initial(initial, scope, this.resolver);
    if (!owner.isNodeContext()) {
      return false;
    }
    var field = EfxReferenceResolver.continueFrom(owner, reference.memberPath(), this.resolver);
    if (!field.isFieldContext() || field.fieldNotation().size() != 1) {
      return false;
    }
    var kind = lookup == null ? condition.kind() : FieldPredicate.Kind.KEY_EQUALITY;
    String memberId = lookup == null ? condition.localField(owner, this.scopes)
        : this.resolver.findInstanceIdentifier(owner.symbol()).orElse(null);
    if (memberId == null) {
      return false;
    }
    var selected = this.references.selectedField(scope, field.symbol(), memberId, kind, absolute);
    var prefix = initial.memberPath();
    String collection = (reference.start.getType() == EfxLexer.Dot ? "" : reference.start.getText())
        + (prefix == null ? "" : prefix.getText());
    if (selected == null || !collection.equals(selected.collection().text())
        || !reference.memberPath().getText().equals(selected.property().text())
        || selected.member() != null && !condition.member().getText().equals(selected.member())) {
      return false;
    }

    // Keep the value and the surrounding text in place. Only "of" or the
    // tested member changes inside the brackets.
    var target = new Replacement(reference.start, prefix == null ? reference.start : prefix.stop,
        (absolute ? "/" : "") + this.references.identifier(field.symbol()));
    var predicate = lookup == null
        ? new Replacement(condition.member().start, condition.member().stop, this.references.identifier(memberId))
        : new Replacement(lookup.Of().getSymbol(), lookup.Of().getSymbol(), this.references.identifier(memberId) + " ==");
    var suffix = new Replacement(reference.memberPath().start, reference.memberPath().stop, "");
    if (!this.edits.replaceReference(List.of(target, predicate, suffix))) {
      return false;
    }
    if (condition != null) {
      this.movedPredicateMembers.add(condition.member());
    }
    return true;
  }

  /** Move the predicate when the resolver proves that both subjects read the same member values. */
  private void rewriteFieldPredicate(ParserRuleContext subject, QualifierContext qualifier) {
    if (!(qualifier.filter() instanceof PredicateFilterContext filter)) {
      return;
    }
    var match = FieldPredicate.match(filter.predicate);
    if (match == null) {
      return;
    }
    boolean absolute = EfxReferenceResolver.absolute(subject.start, this.resolver);
    var scope = selectionOf(this.owner(subject, absolute, null));
    if (scope == null) {
      return;
    }
    String target = this.references.projectedField(subject, scope);
    if (target == null) {
      return;
    }
    var member = ReferenceSpellingSelector.relativeField(match.member(), this.scopes);
    if (member == null) {
      return;
    }
    var selected = this.references.selectedField(scope, target, member, match.kind(), absolute);
    if (selected != null) {
      if (this.edits.replaceReference(List.of(new Replacement(subject.start, subject.stop, selected.collection().text()),
          match.replacement(selected.member()),
          new Replacement(qualifier.stop, qualifier.stop, qualifier.stop.getText() + selected.property().text())))) {
        // This operand now reads from the collection. Revisiting it in the original
        // field scope could incorrectly retain the subject that established that scope.
        this.movedPredicateMembers.add(match.member());
        this.propose(subject.start, List.of(DataElement.field(target)), selected.property());
      }
    }
  }

}
