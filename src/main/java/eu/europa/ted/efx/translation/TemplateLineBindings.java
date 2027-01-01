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
package eu.europa.ted.efx.translation;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;

import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.TerminalNode;
import org.antlr.v4.runtime.tree.Trees;

import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.model.identifiers.Variable;
import eu.europa.ted.efx.model.references.EntityReference;
import eu.europa.ted.efx.model.templates.ContentBlock;
import eu.europa.ted.efx.references.EfxReferenceResolver;
import eu.europa.ted.efx.rewriter.EntityTypePredicate;
import eu.europa.ted.efx.sdk2.EfxLexer;
import eu.europa.ted.efx.sdk2.EfxParser.*;

/**
 * Associates each template line with its context, its variable and the line that supplied
 * the selection. For example, two buyers can share an address. A nested address line
 * can still read the legal type of the buyer selected by the enclosing line.
 *
 * The translator reuses a declared variable or creates one when the nested line needs it.
 * The rewriter uses the same bindings to preserve that occurrence when changing notation.
 */
public final class TemplateLineBindings {
  private static final String PREFIX = "efxOwner";
  private final TemplateFileContext file;
  private final EfxReferenceResolver references;
  private final Function<VariableReferenceContext, Context> boundContext;
  private record TextBinding(Context owner, ExpressionContext initializer) {}
  private final Map<Variable, TextBinding> textBindings = new IdentityHashMap<>();
  private final Map<Context, Line> lines = new IdentityHashMap<>();
  private final Map<Token, Line> declarations = new IdentityHashMap<>();
  private final Map<String, Set<Token>> namesInFile = new HashMap<>();
  private int nextName;

  public static final class Line {
    final Context context;
    final ContextDeclarationContext declaration;
    final Line source;
    final Variable declaredVariable;
    ContentBlock block;
    Variable binding;
    private String reservedName;

    Line(Context context, ContextDeclarationContext declaration, Line source, Variable variable) {
      this.context = context;
      this.declaration = declaration;
      this.source = source;
      this.declaredVariable = variable;
      this.binding = variable;
    }

    public void reserveBindingName(String name) { this.reservedName = name; }
    public boolean hasReservedBindingName() { return this.reservedName != null; }

    public Variable binding() { return this.binding; }

    public Context context() { return this.context; }
    public Line enclosing() { return this.source; }
    public boolean hasDeclaredVariable() { return this.declaredVariable != null; }

    public QualifiedReferenceContext selection() {
      return referenceOf(this.declaration);
    }
  }

  public TemplateLineBindings(TemplateFileContext file, EfxReferenceResolver references,
      Function<VariableReferenceContext, Context> boundContext) {
    this.file = file;
    this.boundContext = boundContext;
    this.references = references;
  }

  private static QualifiedReferenceContext referenceOf(ContextDeclarationContext declaration) {
    var init = declaration.contextVariableInitializer();
    return init == null ? declaration.qualifiedReference() : init.qualifiedReference();
  }

  public void declare(Context context, Token origin, ContextDeclarationContext declaration, Context enclosing, Variable variable) {
    var line = this.line(context, declaration, enclosing, variable);
    this.lines.put(context, line);
    if (origin != null) {
      this.declarations.put(origin, line);
    }
  }

  private Line line(Context context, ContextDeclarationContext declaration, Context enclosing, Variable variable) {
    var reference = referenceOf(declaration).reference();
    var attribute = reference.attributeReference();
    var link = attribute == null ? reference.linkedFieldReference() : attribute.linkedFieldReference();
    var base = link != null ? link.baseReference()
        : attribute != null ? attribute.baseReference() : reference.baseReference();
    var entityReference = base == null ? null : base.referenceInEntityNotation();
    var initial = entityReference == null ? null : EfxReferenceResolver.firstEntityReference(entityReference);
    // Walking up and then forward can reach a different instance of the same role.
    boolean relative = reference.start.getType() != EfxLexer.Slash && EfxReferenceResolver.hasRelativeSource(initial);
    var ids = base == null ? null : base.referenceInFieldNotation();
    VariableReferenceContext source = base == null ? null : base.variableReference();
    if (initial != null) {
      source = initial.variableReference();
    } else if (ids != null) {
      source = ids.variableReference();
    }
    var from = source == null ? enclosing : this.boundContext.apply(source);
    return new Line(context, declaration, relative ? this.lines.get(from) : null, variable);
  }

  public void block(Context context, ContentBlock block) {
    var line = this.lines.get(context);
    if (line != null) {
      line.block = block;
    }
  }

  /** Check that the identifier route on the line actually selected the inherited member of its
   * source. A bare address ID can visit unrelated organisations even inside a buyer loop. */
  public boolean followsBranch(Line line, Line source, List<String> selected, List<String> owner) {
    for (; line != source; line = line.source) {
      if (line == null || line.source == null || selected == null) {
        return false;
      }
      if (line.context.symbol().equals(line.source.context.symbol()) && this.selectsDirectly(line)) {
        continue;
      }
      var parent = line.source == source ? owner : line.source.context.entityNotation();
      if (parent == null || selected.size() < parent.size() || !selected.subList(0, parent.size()).equals(parent)) {
        return false;
      }
      if (line.context.entityNotation() == null) {
        var base = line.selection().reference().baseReference();
        var entityReference = base == null ? null : base.referenceInEntityNotation();
        if (entityReference != null && entityReference.qualifiedReferenceInEntityNotation() != null) {
          return false;
        }
        var expected = new EntityReference(parent, selected.subList(parent.size(), selected.size()));
        if (!this.references.resolver().toFieldReference(expected).target().equals(line.context.fieldNotation())) {
          return false;
        }
      }
      selected = parent;
    }
    return true;
  }

  public Line declaredAt(Token token) {
    return this.declarations.get(token);
  }

  public Line lineOf(Context context) {
    return this.lines.get(context);
  }

  public Line lineOf(ParserRuleContext use, Context context, Token origin, Context above) {
    var line = this.lineOf(context);
    return line == null ? this.predicateLine(use, context, origin, above) : line;
  }

  /** Whether these tokens account for every use of a generated name, including its declaration. */
  public boolean accountsForGeneratedName(String name, Set<Token> tokens) {
    if (!name.matches(PREFIX + "[1-9][0-9]*")) {
      return false;
    }
    this.indexNames();
    return tokens.equals(this.namesInFile.get(name));
  }

  private void indexNames() {
    if (this.nextName != 0) {
      return;
    }
    for (var node : Trees.findAllTokenNodes(this.file, EfxLexer.Identifier)) {
      var token = ((TerminalNode) node).getSymbol();
      if (token.getText().startsWith(PREFIX)) {
        this.namesInFile.computeIfAbsent(token.getText(), name -> new HashSet<>()).add(token);
      }
    }
    this.nextName = 1;
  }

  private String freshName() {
    this.indexNames();
    String name;
    do {
      name = PREFIX + this.nextName++;
    } while (this.namesInFile.containsKey(name));
    return name;
  }

  /** A collision-free name shared by every use of this iteration. */
  public String bindingName(Line line) {
    if (line.binding != null) {
      return line.binding.name;
    }
    return line.reservedName == null ? this.freshName() : line.reservedName;
  }

  public Line capture(Token origin, BiFunction<String, Context, Variable> create) {
    var line = this.declarations.get(origin);
    if (line == null || line.block == null) {
      return null;
    }
    if (line.binding == null) {
      line.binding = create.apply(this.bindingName(line), line.context);
      line.block.addVariable(line.binding);
    }
    return line;
  }

  /** A predicate on a line selection runs before that line is declared. Its subject must
   * be the very selection derived from the enclosing line, including for nested predicates. */
  private Line predicateLine(ParserRuleContext use, Context selected, Token origin, Context above) {
    for (var parent = use.getParent(); parent != null; parent = parent.getParent()) {
      if (parent instanceof PredicateFilterContext && parent.getParent() instanceof QualifierContext qualifier) {
        var subject = qualifier.getParent();
        var declaration = subject.getParent();
        if (declaration instanceof ContextVariableInitializerContext) {
          declaration = declaration.getParent();
        }
        if (declaration instanceof ContextDeclarationContext declared && subject.start == origin) {
          return this.line(selected, declared, above, null);
        }
        return null;
      }
    }
    return null;
  }

  /** Each intervening line must select the very same occurrence from its enclosing iteration. */
  public void rememberText(Variable variable, Context owner, ExpressionContext initializer) {
    if (owner != null && owner.isNodeContext()) {
      this.textBindings.put(variable, new TextBinding(owner, initializer));
    }
  }

  /** A variable is a key only when its initializer read the local identity of that occurrence. */
  public Context keyOwner(Variable variable) {
    var binding = this.textBindings.get(variable);
    if (binding == null) {
      return null;
    }
    var owner = binding.owner();
    var resolver = this.references.resolver();
    var field = EntityTypePredicate.localField(binding.initializer(), owner, this.references);
    return field != null && resolver.findInstanceIdentifier(owner.symbol()).filter(field::equals).isPresent()
        ? owner : null;
  }

  public boolean sameKeyOccurrence(ParserRuleContext use, Context selected, Token origin, Context above, Context keyOwner) {
    return this.sameOccurrence(this.predicateLine(use, selected, origin, above), keyOwner);
  }

  private boolean sameOccurrence(Line line, Context keyOwner) {
    while (line != null && line.context != keyOwner) {
      if (line.source == null || !line.context.symbol().equals(line.source.context.symbol()) || !this.selectsDirectly(line)) {
        return false;
      }
      line = line.source;
    }
    return line != null;
  }

  /** Only a direct relative selection can establish physical containment. Predicates and
   * positions narrow that selection. A lookup or a context override can start elsewhere. */
  public boolean selectsDirectly(Line line) {
    var selection = line.selection();
    var base = selection.reference().baseReference();
    if (base == null || selection.qualifier().stream().anyMatch(q -> q.keyLookup() != null)) {
      return false;
    }
    if (base.referenceInFieldNotation() != null) {
      var reference = base.referenceInFieldNotation();
      return line.context.isNodeContext() && reference.id != null
          && reference.Slash() == null && reference.variableReference() == null;
    }
    if (base.variableReference() != null) {
      return true;
    }
    var entityReference = base.referenceInEntityNotation();
    var path = entityReference == null ? null : entityReference.unqualifiedReferenceInEntityNotation();
    if (path == null || path.variableReference() != null || !EfxReferenceResolver.hasRelativeSource(path)) {
      return false;
    }
    return line.context.fieldNotation().size() == 1;
  }

}
