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

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;

import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.model.references.FieldReference;
import eu.europa.ted.efx.model.references.Notation;
import eu.europa.ted.efx.references.BusinessEntityResolver;
import eu.europa.ted.efx.references.EfxReferenceResolver.Binding;
import eu.europa.ted.efx.sdk2.EfxParser.*;
import eu.europa.ted.efx.translation.TemplateLineBindings.Line;
import eu.europa.ted.efx.translation.TemplateLineBindings;

/** Rewrites template references using the enclosing iterations and variables in scope on each line. */
public final class TemplateReferenceRewriter {
  private final TemplateLineBindings lines;
  private final ScopedReferenceRewriter rewriter;
  private final SymbolResolver symbols;
  private final Map<Line, Set<Token>> capturedUses = new IdentityHashMap<>();
  private final Map<Line, Set<Token>> foldedUses = new IdentityHashMap<>();

  public TemplateReferenceRewriter(TemplateLineBindings lines, ScopedReferenceRewriter rewriter,
      SymbolResolver symbols) {
    this.lines = lines;
    this.rewriter = rewriter;
    this.symbols = symbols;
  }

  public void writeCapturedOwner(ReferenceInEntityNotationContext use, Line owner, Context target, List<Binding> continuations) {
    var edits = this.rewriter.edits();
    if (this.rewriter.notation() != Notation.FIELD || !edits.owns(use.start)
        || (!owner.hasDeclaredVariable() && !edits.owns(owner.selection().start))) {
      return;
    }
    var name = this.lines.bindingName(owner);
    boolean rewritten = this.rewriter.rewriteCaptured(use, name, target, continuations);
    if (rewritten && !owner.hasDeclaredVariable()) {
      this.capturedUses.computeIfAbsent(owner, ignored -> new HashSet<>()).add(use.start);
    }
  }

  public void rewriteFromEnclosing(ParserRuleContext use, Context selected, Token origin, Context above,
      List<DataElement> target) {
    var line = this.lines.lineOf(use, selected, origin, above);
    var resolver = this.rewriter.resolver();
    var edits = this.rewriter.edits();
    for (; line != null && line.enclosing() != null; line = line.enclosing()) {
      var enclosing = line.enclosing();
      if (!enclosing.context().isNodeContext() || !this.lines.selectsDirectly(line)
          || !resolver.canReadThroughContainer(enclosing.context().symbol(), line.context().element(), target.getLast())) {
        return;
      }
      var declaration = enclosing.selection().start;
      if (enclosing.context().symbol().equals(this.symbols.getRootNodeId()) || !edits.owns(declaration)) {
        continue;
      }
      var spelling = this.rewriter.spellings().spellInScope(List.of(enclosing.context().element()),
          enclosing.context().entityNotation(), target, Notation.ENTITY, false, false);
      if (spelling == null || !spelling.text().startsWith(".")) {
        continue;
      }
      var name = this.lines.bindingName(enclosing);
      if (this.rewriter.rewriteCapturedMember(use, target, spelling, name)) {
        enclosing.reserveBindingName(name);
        if (!enclosing.hasDeclaredVariable()) {
          edits.prefix(declaration, "context:$" + name + " = ");
        }
      }
      return;
    }
  }

  public boolean rewriteOwnerVariable(ParserRuleContext use, Context selected, Token origin, Context above,
      Function<VariableReferenceContext, Context> boundContext) {
    if (this.rewriter.notation() != Notation.ENTITY) {
      return false;
    }
    if (!(use instanceof ReferenceInFieldNotationContext reference) || reference.variableReference() == null) {
      return false;
    }
    var variable = reference.variableReference();
    var navigation = reference.navigation();
    if (navigation != null && navigation.navigationOperand().stream().anyMatch(operand -> !operand.qualifier().isEmpty())) {
      return false;
    }
    var target = navigation == null
        ? List.of(this.rewriter.scopes().identifier(reference.id))
        : this.rewriter.scopes().navigation(navigation).fieldNotation();
    var from = boundContext.apply(variable);
    return from != null && this.fold(use, this.lines.lineOf(use, selected, origin, above), from, variable, target);
  }

  /** Fold a captured identifier read only when the relative route and the declaration of
   * the variable prove it denotes exactly the named owner of this iteration. */
  private boolean fold(ParserRuleContext use, Line current, Context variableContext, VariableReferenceContext variable,
      List<DataElement> target) {
    var source = this.lines.lineOf(variableContext);
    if (source == null || current == null || !source.hasDeclaredVariable()) {
      return false;
    }
    var enclosing = current.enclosing();
    while (enclosing != null && enclosing != source) {
      enclosing = enclosing.enclosing();
    }
    if (enclosing == null) {
      return false;
    }
    var branch = this.branchOf(current);
    var owner = this.branchOf(source);
    if (branch == null || owner == null) {
      return false;
    }
    var resolver = this.rewriter.resolver();
    if (!this.lines.followsBranch(current, source, branch, owner)) {
      return false;
    }
    var types = resolver.ownerTypes(branch, owner);
    if (types.isEmpty()) {
      return false;
    }
    var named = resolver.toEntityReferences(new FieldReference(List.of(source.context().element()), target));
    for (var member : named) {
      if (!member.context().equals(owner)) {
        continue;
      }
      BusinessEntityResolver.OwnerSelection resolved;
      try {
        resolved = resolver.resolveOwners(current.context().element(), branch, types, member.path());
      } catch (SymbolResolutionException ex) {
        // An ordinary context variable may come from across a reference, outside structural ownership.
        continue;
      }
      if (!owner.equals(resolved.requiredContext()) || !resolved.target().fieldNotation().equals(target)) {
        continue;
      }
      var name = "." + String.join(".", types) + ReferenceSpellingSelector.memberSuffix(member.path());
      if (this.rewriter.edits().replaceReference(List.of(new SourceEdits.Replacement(use.start, use.stop, name)))) {
        this.rewriter.propose(use.start, target, resolved.target().entityNotation());
        this.foldedUses.computeIfAbsent(source, ignored -> new HashSet<>()).add(variable.variableName);
        return true;
      }
    }
    return false;
  }

  private List<String> branchOf(Line line) {
    if (line.context().entityNotation() != null) {
      return line.context().entityNotation();
    }
    var proposed = this.rewriter.proposedBranch(line.selection().start);
    if (proposed == null && line.enclosing() != null && this.lines.selectsDirectly(line)
        && line.context().symbol().equals(line.enclosing().context().symbol())) {
      return this.branchOf(line.enclosing());
    }
    return proposed;
  }

  public void finish() {
    // A child can require an earlier entity reference to stay in entity notation.
    // Bind the owner only if a surviving rewrite still refers to the variable.
    this.capturedUses.forEach((owner, uses) -> {
      if (uses.stream().anyMatch(this.rewriter.edits()::rewrites)) {
        this.rewriter.edits().prefix(owner.selection().start, "context:$" + this.lines.bindingName(owner) + " = ");
      }
    });
    this.foldedUses.forEach((line, tokens) -> {
      if (!line.hasReservedBindingName()) {
        var init = (ContextVariableInitializerContext) line.selection().getParent();
        tokens.add(init.variableName);
        if (this.lines.accountsForGeneratedName(init.variableName.getText(), tokens)) {
          this.rewriter.edits().removeBinding(init.start, line.selection().start);
        }
      }
    });
  }
}
