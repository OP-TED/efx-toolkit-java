package eu.europa.ted.efx.sdk2;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.misc.ParseCancellationException;
import org.antlr.v4.runtime.tree.ErrorNode;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.ParseTreeProperty;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.antlr.v4.runtime.tree.TerminalNode;

import eu.europa.ted.eforms.sdk.component.SdkComponent;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.efx.exceptions.InvalidUsageException;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.exceptions.ThrowingErrorListener;
import eu.europa.ted.efx.exceptions.TranslatorConfigurationException;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement.Kind;
import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.model.PrivacySetting;
import eu.europa.ted.efx.model.dependencies.DependencySet;
import eu.europa.ted.efx.parser.EfxErrorReportingLexer;
import eu.europa.ted.efx.parser.EfxErrorStrategy;
import eu.europa.ted.efx.references.BusinessEntityResolver;
import eu.europa.ted.efx.references.EfxReferenceResolver;
import eu.europa.ted.efx.sdk2.EfxParser.*;

/**
 * Extracts field and node identifiers referenced in an EFX single expression.
 *
 * This listener walks the parse tree and collects every field and node identifier it encounters
 * into a stack of {@link DependencySet} frames. A change to the number of occurrences of
 * any repeatable ancestor can affect a selection, even when the expression omits that node.
 *
 * Subclasses push and pop frames at the appropriate boundaries to group dependencies by scope.
 */
@SdkComponent(versions = {"2"}, componentType = SdkComponentType.EFX_COMPUTE_DEPENDENCY_EXTRACTOR)
public class EfxComputeDependencyExtractor extends EfxBaseListener
    implements eu.europa.ted.efx.interfaces.EfxComputeDependencyExtractor {

  protected final BaseErrorListener errorListener;
  protected final Deque<DependencySet> stack = new ArrayDeque<>();
  protected final SymbolResolver symbols;
  protected EfxReferenceResolver references;
  // Associate a bound attribute with this use of its subject. Other uses may read the field itself.
  private ParseTreeProperty<String> attributes;
  private final Set<String> unresolvedIds = new LinkedHashSet<>();
  private final Set<String> withholdingConditionsBeingRead = new HashSet<>();
  private final Map<String, List<String>> repeatableContainers = new HashMap<>();

  /**
   * @param symbolResolver identifies each field or node and supplies implicit dependencies
   * @param errorListener the listener told of syntax errors, or {@code null}
   */
  public EfxComputeDependencyExtractor(final SymbolResolver symbolResolver,
      final BaseErrorListener errorListener) {
    this.errorListener = errorListener;
    this.symbols = Objects.requireNonNull(symbolResolver, "Dependency extraction requires a symbol resolver.");
  }

  protected void startExtraction() {
    this.references = new EfxReferenceResolver(this.symbols);
    this.attributes = new ParseTreeProperty<>();
    this.unresolvedIds.clear();
    this.repeatableContainers.clear();
    this.stack.clear();
    this.stack.push(new DependencySet());
  }

  @Override
  public Set<String> extractDependencies(final String expression) {
    this.startExtraction();

    new ParseTreeWalker().walk(this, parseSingleExpression(expression, this.errorListener));
    var dependencies = this.stack.pop();
    this.completeDependencies(dependencies);
    var ids = dependencies.allIds();
    if (this.unresolvedIds.isEmpty()) {
      return ids;
    }
    var result = new LinkedHashSet<>(ids);
    result.addAll(this.unresolvedIds);
    return Collections.unmodifiableSet(result);
  }

  /** Structural changes come from repeatable groups. Start at the node itself for
   * a node read, or its containing node for a field read, and walk the same path. */
  final void completeDependencies(DependencySet dependencies) {
    dependencies.removeNode(this.symbols.getRootNodeId());
    var starts = new LinkedHashSet<>(dependencies.getNodeIds());
    for (var field : dependencies.getFieldIds()) {
      starts.add(this.symbols.getParentNodeOfField(field));
    }
    for (var node : starts) {
      if (node == null) {
        continue;
      }
      var groups = this.repeatableContainers.computeIfAbsent(node, this::findRepeatableContainers);
      if (!groups.contains(node)) {
        dependencies.removeNode(node);
      }
      groups.forEach(dependencies::addNode);
    }
  }

  private List<String> findRepeatableContainers(String first) {
    var chain = new LinkedHashSet<String>();
    for (var node = first; node != null; node = this.symbols.getParentNodeOfNode(node)) {
      if (!chain.add(node)) {
        throw TranslatorConfigurationException.invalidEntityDeclaration(node, "Cyclic parent declaration.");
      }
    }
    if (!chain.getLast().equals(this.symbols.getRootNodeId())) {
      throw TranslatorConfigurationException.invalidEntityDeclaration(chain.getLast(), "Missing parent node.");
    }
    // Test each node relative to its immediate parent. From the root even a single
    // occurrence inside a repeatable group can look repeatable.
    var result = new ArrayList<String>();
    var child = chain.removeFirst();
    for (var parent : chain) {
      if (this.symbols.isNodeRepeatableFromContext(child, parent)) {
        result.add(child);
      }
      child = parent;
    }
    return List.copyOf(result);
  }

  /**
   * @param expression a single expression
   * @param errorListener the listener told of syntax errors, or {@code null} to keep those of ANTLR
   * @return its parse tree
   */
  private static ParseTree parseSingleExpression(final String expression,
      final BaseErrorListener errorListener) {
    final EfxLexer lexer = new EfxErrorReportingLexer(CharStreams.fromString(expression));
    final CommonTokenStream tokens = new CommonTokenStream(lexer);
    final EfxParser parser = new EfxParser(tokens);
    parser.setErrorHandler(new EfxErrorStrategy());

    if (errorListener != null) {
      lexer.removeErrorListeners();
      lexer.addErrorListener(errorListener);
      parser.removeErrorListeners();
      parser.addErrorListener(errorListener);
    }

    return parser.singleExpression();
  }

  // #region Listener methods --------------------------------------------------

  @Override
  public void enterReferenceInEntityNotation(final ReferenceInEntityNotationContext ctx) {
    try {
      this.collectEntityReference(ctx);
    } catch (SymbolResolutionException ex) {
      switch (ex.getErrorCode()) {
        case UNKNOWN_SYMBOL, INVALID_STRUCTURAL_PARENT, UNRESOLVED_BUSINESS_ENTITY_PATH ->
            this.unresolvedReference(ctx.start, ex);
        default -> throw ex.at(ctx);
      }
    }
  }

  @Override
  public void enterNavigation(final NavigationContext ctx) {
    // The terminals also supply the explicit dependencies of an unfinished navigation.
    if (ctx.target != null && ctx.target.getTokenIndex() >= 0) {
      this.collectImplicit(ctx.start, () -> this.collectReferences(this.references.navigation(ctx)));
    }
  }

  private void collectEntityReference(ReferenceInEntityNotationContext ctx) {
    // Collect the same fields and nodes as the equivalent field notation.
    // An anchor contributes a node only when the selection selects that node.
    var selection = this.references.initial(ctx);
    this.collectImplicitTypeFilter(EfxReferenceResolver.implicitTypeFilter(
        EfxReferenceResolver.firstEntityReference(ctx), this.references.resolver()));
    for (var entityReference : EfxReferenceResolver.qualifiedEntityReferences(ctx)) {
      this.collect(selection);
      var selected = this.references.afterQualifiers(selection, entityReference.qualifier());
      var members = EfxReferenceResolver.followingMembers(entityReference);
      selection = EfxReferenceResolver.continueFrom(selected, members, this.references.resolver());
    }
    var attribute = this.attributes.removeFrom(ctx);
    this.collect(attribute == null ? selection : selection.withField(attribute, null));
  }

  @Override
  public void enterLinkedFieldReference(final LinkedFieldReferenceContext ctx) {
    if (ctx.linkedFieldProperty() == null || ctx.attribute() != null && ctx.attribute().name == null) {
      return;
    }
    this.collectImplicit(ctx.start, () -> {
      var source = this.references.fieldBeforeLink(ctx);
      if (ctx.attribute() != null) {
        this.collectAttribute(source, ctx.baseReference(), ctx.beforeAttribute);
      }
      this.addPrivacySettingField(source.symbol(), EfxReferenceResolver.linkedSetting(ctx.linkedFieldProperty()));
    });
  }

  /** The metadata depends on the named field. No notice values or join keys are read. */
  @Override
  public void enterStaticFieldPropertyExpression(StaticFieldPropertyExpressionContext ctx) {
    var mention = ctx.mention();
    if (mention == null || mention.mentionInFieldNotation() == null && mention.mentionInEntityNotation() == null) {
      return;
    }
    var ids = mention.mentionInFieldNotation();
    if (ids != null) {
      this.collectId(ids.id, () -> this.references.beforeLink(mention));
      return;
    }
    this.collectImplicit(ctx.start, () -> {
      var target = this.references.beforeLink(mention);
      if (target.kind() == Kind.FIELD) {
        this.stack.peek().addField(target.id());
      }
    });
  }

  @Override
  public void enterAttributeReference(AttributeReferenceContext ctx) {
    if (ctx.attribute() == null || ctx.attribute().name == null) {
      return;
    }
    this.collectImplicit(ctx.start, () -> {
      var attribute = this.references.attributeField(ctx);
      if (attribute != null) {
        this.collectAttribute(attribute, ctx.baseReference(), ctx.qualifier());
      } else if (ctx.baseReference() == null && ctx.linkedFieldReference() == null) {
        // An unbound @name depends on its owner. An implicit owner has no reference to visit.
        var owner = this.references.findEnclosing(ctx, null);
        if (owner != null) {
          this.collect(owner.selection());
        }
      }
    });
  }

  private void collectAttribute(Context attribute, BaseReferenceContext subject, List<QualifierContext> qualifiers) {
    // Each predicate contributes its own reads, including any use of the field's value.
    // Other qualifiers can depend on the field occurrences themselves, as in [at 1].
    boolean predicatesOnly = qualifiers.stream().allMatch(q -> q.filter() instanceof PredicateFilterContext);
    var direct = predicatesOnly ? directField(subject) : null;
    if (direct == null) {
      this.collect(attribute);
    } else {
      this.attributes.put(direct, attribute.symbol());
    }
  }

  /** The field reference to replace with its bound attribute for this occurrence only. */
  private static ParseTree directField(BaseReferenceContext subject) {
    if (subject == null) {
      return null;
    }
    var ids = subject.referenceInFieldNotation();
    if (ids == null) {
      return subject.referenceInEntityNotation();
    }
    return ids.navigation() == null ? ids.DataElementId() : ids.navigation().DataElementId();
  }

  @Override
  public void enterQualifier(QualifierContext ctx) {
    if (ctx.keyLookup() != null) {
      this.collectImplicit(ctx.start, () ->
          this.collectIdentity(this.references.subjectOf(ctx), ctx.keyLookup().key));
    } else if (ctx.filter() instanceof TypeFilterContext type) {
      this.collectImplicit(ctx.start, () -> this.collectTypeFilterFields(
          EfxReferenceResolver.resolveTypeFilter(this.references.subjectOf(ctx), type, this.references.resolver())));
    }
  }

  // A name such as BuyerOrganisation implies both the organisation node and a type filter.
  final void collectImplicitTypeFilter(BusinessEntityResolver.EntityTypeSelection typeFilter) {
    if (typeFilter != null) {
      this.stack.peek().addNode(typeFilter.node().id());
      this.collectTypeFilterFields(typeFilter);
    }
  }

  // Both forms compare the selected node's identifier with the references that establish its type.
  private void collectTypeFilterFields(BusinessEntityResolver.EntityTypeSelection typeFilter) {
    for (var identity : typeFilter.identities()) {
      var field = this.symbols.getDataElementOfEntityProperty(identity.asString());
      this.stack.peek().addField(field.id());
      this.stack.peek().addField(this.references.resolver().instanceKey(identity));
    }
  }

  private void collectIdentity(Context collection, ExpressionContext key) {
    this.stack.peek().addField(EfxReferenceResolver.keyField(collection, key, this.references.resolver()));
    if (collection.isNodeContext()) {
      this.stack.peek().addNode(collection.symbol());
    }
  }

  final void collect(Context selection) {
    this.collectReferences(selection);
    if (selection.isNodeContext()) {
      this.stack.peek().addNode(selection.symbol());
    } else {
      this.stack.peek().addField(selection.symbol());
    }
  }

  protected void collectReferences(Context selection) {
    var dependencies = this.stack.peek();
    var fields = selection.fieldNotation();
    for (int i = 0; i + 1 < fields.size(); i++) {
      var from = fields.get(i);
      if (from.kind() == Kind.NODE) {
        dependencies.addNode(from.id());
      } else {
        var resolver = this.references.resolver();
        dependencies.addField(from.id());
        this.collectTarget(resolver.referenceFrom(selection, i));
      }
    }
  }

  private void collectTarget(BusinessEntityResolver.ReferenceTarget target) {
    this.stack.peek().addNode(target.node().id());
    if (target.identifierField() != null) {
      this.stack.peek().addField(target.identifierField());
    }
  }

  @Override
  public void visitTerminal(TerminalNode node) {
    // Mentions are handled by their use. FOR names the target of a rule.
    Token id = node.getSymbol();
    if (id.getType() != EfxLexer.DataElementId || node.getParent() instanceof MentionInFieldNotationContext) {
      return;
    }
    var attribute = this.attributes.removeFrom(node);
    if (attribute != null) {
      this.stack.peek().addField(attribute);
    } else {
      this.collectId(id, () -> this.references.identifier(id));
    }
  }

  /** Keep IDs already written while the author is typing a reference. */
  @Override
  public void visitErrorNode(ErrorNode node) {
    Token id = node.getSymbol();
    if (!this.stack.isEmpty() && id.getType() == EfxLexer.DataElementId) {
      this.collectId(id, () -> this.references.identifier(id));
    }
  }

  private void collectId(Token id, Supplier<DataElement> lookup) {
    if (id == null || id.getTokenIndex() < 0) {
      return;
    }
    try {
      var element = lookup.get();
      if (element.kind() == Kind.FIELD) {
        this.stack.peek().addField(element.id());
      } else {
        this.stack.peek().addNode(element.id());
      }
    } catch (SymbolResolutionException ex) {
      if (ex.getErrorCode() != SymbolResolutionException.ErrorCode.UNKNOWN_SYMBOL) {
        throw ex;
      }
      this.unknownId(id, ex);
    }
  }

  /** An editor can still use the other references in an unfinished expression.
   * Validation overrides this policy because a partial graph can miss a trigger. */
  void unresolvedReference(Token start, SymbolResolutionException error) {
    // Continue walking the expression. Explicit IDs are collected separately.
  }

  /** The flat expression result can retain an unknown ID without guessing its kind. */
  protected void unknownId(Token id, SymbolResolutionException error) {
    this.unresolvedReference(id, error);
    this.unresolvedIds.add(EfxReferenceResolver.dataElementId(id));
  }

  @Override
  public void enterCodelistReference(final CodelistReferenceContext ctx) {
    if (ctx.codelistName != null) {
      this.stack.peek().addCodelist(ctx.codelistName.getText());
    }
  }

  @Override
  public void enterInstanceFieldPropertyExpression(final InstanceFieldPropertyExpressionContext ctx) {
    var property = ctx.instanceFieldProperty();
    if (property == null || property.name == null) {
      return;
    }
    var field = ctx.qualifiedReference();
    switch (property.name.getType()) {
      case EfxLexer.DateTimeProperty -> this.addPairedField(field);
      case EfxLexer.WasWithheld, EfxLexer.IsMasked -> this.addPrivacyFields(field, false);
      // The disclosure decision also reads the date from which publication is allowed.
      case EfxLexer.IsWithheld, EfxLexer.IsDisclosed -> this.addPrivacyFields(field, true);
    }
  }

  /** Properties and selectors can introduce dependencies beyond the IDs in the source. */
  private void collectImplicit(Token start, Runnable read) {
    try {
      read.run();
    } catch (SymbolResolutionException ex) {
      this.unresolvedReference(start, ex);
    } catch (InvalidUsageException invalidOperand) {
      // The translator checks how the operand is used.
    }
  }

  private void addPairedField(final QualifiedReferenceContext field) {
    this.collectImplicit(field.start, () -> {
      var selected = this.references.endpoint(field);
      if (selected.isFieldContext()) {
        String date = this.symbols.getDateFieldIdOfTimeField(selected.symbol());
        String time = this.symbols.getTimeFieldIdOfDateField(selected.symbol());
        if (date != null) {
          this.stack.peek().addField(date);
        }
        if (time != null) {
          this.stack.peek().addField(time);
        }
      }
    });
  }

  private void addPrivacyFields(final QualifiedReferenceContext field,
      final boolean readsPublicationDate) {
    this.collectImplicit(field.start, () -> {
      final String fieldId = this.references.endpoint(field).symbol();
      this.addPrivacySettingField(fieldId, PrivacySetting.PRIVACY_CODE_FIELD);
      if (readsPublicationDate) {
        this.addPrivacySettingField(fieldId, PrivacySetting.PUBLICATION_DATE_FIELD);
      }
      this.addWithholdingConditionFields(fieldId);
    });
  }

  /**
   * @param fieldId a field that can be withheld
   * @param setting the field linked to its privacy settings that is read
   */
  private void addPrivacySettingField(final String fieldId, final PrivacySetting setting) {
    final String linkedFieldId = this.symbols.getPrivacySettingOfField(fieldId, setting);
    if (linkedFieldId != null) {
      this.stack.peek().addField(linkedFieldId);
    }
  }

  /**
   * Collects the fields, nodes and codelists of the withholding condition of a field, which the
   * privacy properties of the field evaluate. The condition is an expression of the SDK: it is
   * parsed as the translator parses it, so that a syntax error in it is not reported as one of the
   * expression being read. Symbol errors follow the same policy as in the outer expression.
   *
   * @param fieldId a field that can be withheld
   */
  private void addWithholdingConditionFields(final String fieldId) {
    if (!this.withholdingConditionsBeingRead.add(fieldId)) {
      return;
    }
    try {
      final String condition = this.symbols.getWithholdingConditionOfField(fieldId);
      if (condition != null) {
        final DependencySet conditionFrame = new DependencySet();
        this.stack.push(conditionFrame);
        try {
          new ParseTreeWalker().walk(this,
              parseSingleExpression(condition, ThrowingErrorListener.INSTANCE));
        } finally {
          this.stack.pop();
        }
        this.stack.peek().addAll(conditionFrame);
      }
    } catch (SymbolResolutionException unresolved) {
      // The condition has its own source coordinates. Locate its use in the outer rule separately.
      throw SymbolResolutionException.inWithholdingCondition(fieldId, unresolved);
    } catch (ParseCancellationException unreadable) {
      // The translator reports syntax errors in the SDK condition.
    } finally {
      this.withholdingConditionsBeingRead.remove(fieldId);
    }
  }

  // #endregion Listener methods
}
