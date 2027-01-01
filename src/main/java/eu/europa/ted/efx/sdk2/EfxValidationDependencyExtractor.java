package eu.europa.ted.efx.sdk2;

import java.io.IOException;
import java.nio.file.Path;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTreeWalker;

import eu.europa.ted.eforms.sdk.component.SdkComponent;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.efx.exceptions.InvalidUsageException;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.includes.FileSystemIncludedFileResolver;
import eu.europa.ted.efx.includes.IncludeProcessor;
import eu.europa.ted.efx.interfaces.IncludedFileResolver;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement.Kind;
import eu.europa.ted.efx.model.dependencies.DependencyGraph;
import eu.europa.ted.efx.model.dependencies.DependencySet;
import eu.europa.ted.efx.model.dependencies.RuleDependency;
import eu.europa.ted.efx.model.dependencies.TargetDependencies;
import eu.europa.ted.efx.parser.EfxErrorReportingLexer;
import eu.europa.ted.efx.parser.EfxErrorStrategy;
import eu.europa.ted.efx.references.EfxReferenceResolver;
import eu.europa.ted.efx.sdk2.EfxParser.*;

/**
 * Extracts field and node dependencies from an EFX rules file and builds a
 * {@link DependencyGraph}.
 *
 * Each rule starts with the dependencies of its rule set's WITH clause. A WHEN
 * condition contributes to its own rule and to the rule set's OTHERWISE, if present.
 * Reads in an assertion or report contribute only to the rule that contains them.
 *
 * The extractor uses the dependency stack from {@link EfxComputeDependencyExtractor}.
 * It pushes a frame when a rule set or rule starts. When a rule ends, it pops the
 * frame and records the dependencies under the rule's target and ID. When the rule
 * set ends, it pops the remaining frame for that set.
 */
@SdkComponent(versions = {"2"}, componentType = SdkComponentType.EFX_VALIDATION_DEPENDENCY_EXTRACTOR)
public class EfxValidationDependencyExtractor extends EfxComputeDependencyExtractor
    implements eu.europa.ted.efx.interfaces.EfxValidationDependencyExtractor {

  private DependencyGraph graph;
  private DependencySet fallbackConditions;

  public EfxValidationDependencyExtractor(final SymbolResolver symbolResolver,
      final BaseErrorListener errorListener) {
    super(symbolResolver, errorListener);
  }

  /** Never return a validation graph that silently omits an unresolved dependency. */
  @Override
  void unresolvedReference(Token start, SymbolResolutionException error) {
    throw error.at(start);
  }

  // #region Public API --------------------------------------------------------

  @Override
  public DependencyGraph extractDependencyGraph(final String rules) {
    return this.extractFromCharStream(CharStreams.fromString(rules));
  }

  @Override
  public DependencyGraph extractDependencyGraph(final Path pathname) throws IOException {
    final Path baseDir = pathname.toAbsolutePath().getParent();
    final IncludedFileResolver resolver = new FileSystemIncludedFileResolver(baseDir);
    final CharStream raw = CharStreams.fromPath(pathname);
    final CharStream resolved = new IncludeProcessor(resolver).resolve(raw);
    return this.extractFromCharStream(resolved);
  }

  // #endregion Public API

  // #region Parsing -----------------------------------------------------------

  private DependencyGraph extractFromCharStream(final CharStream input) {
    this.graph = new DependencyGraph();
    this.startExtraction();

    final EfxLexer lexer = new EfxErrorReportingLexer(input);
    final CommonTokenStream tokens = new CommonTokenStream(lexer);
    final EfxParser parser = new EfxParser(tokens);
    parser.setErrorHandler(new EfxErrorStrategy());

    if (this.errorListener != null) {
      lexer.removeErrorListeners();
      lexer.addErrorListener(this.errorListener);
      parser.removeErrorListeners();
      parser.addErrorListener(this.errorListener);
    }

    final RulesFileContext rulesFile = parser.rulesFile();
    if (rulesFile.validationStage().isEmpty()) {
      throw InvalidUsageException.emptyRulesFile();
    }
    new ParseTreeWalker().walk(this, rulesFile);

    this.graph.computeRequiredBy();
    return this.graph;
  }

  // #endregion Parsing

  // #region Scope lifecycle ----------------------------------------------------

  @Override
  public void enterValidationStage(final ValidationStageContext ctx) {
    final DependencySet stageFrame = new DependencySet();
    stageFrame.addAll(this.stack.peek());
    this.stack.push(stageFrame);
  }

  @Override
  public void exitValidationStage(final ValidationStageContext ctx) {
    this.stack.pop();
  }

  @Override
  public void enterRuleSet(final RuleSetContext ctx) {
    final DependencySet ruleSetFrame = new DependencySet();
    ruleSetFrame.addAll(this.stack.peek());
    this.stack.push(ruleSetFrame);
    this.fallbackConditions = ctx.fallbackRule() == null ? null : new DependencySet();
  }

  @Override
  public void exitRuleSet(final RuleSetContext ctx) {
    this.fallbackConditions = null;
    this.stack.pop();
  }

  // #endregion Scope lifecycle

  // #region Rule lifecycle ----------------------------------------------------

  @Override
  public void enterSimpleRule(final SimpleRuleContext ctx) {
    this.pushRuleFrame();
  }

  @Override
  public void exitSimpleRule(final SimpleRuleContext ctx) {
    var assertion = ctx.assertClause();
    this.commitRule(ctx.asClause(), ctx.forClause(), ctx.scopeClause(),
        assertion == null ? null : assertion.behaviour());
  }

  @Override
  public void enterConditionalRule(final ConditionalRuleContext ctx) {
    this.pushRuleFrame();
  }

  @Override
  public void enterWhenClause(final WhenClauseContext ctx) {
    if (this.fallbackConditions != null) {
      this.stack.push(new DependencySet());
    }
  }

  @Override
  public void exitWhenClause(final WhenClauseContext ctx) {
    if (this.fallbackConditions != null) {
      // OTHERWISE applies when all the conditions are false. Keep their reads
      // before each rule adds its own test and excludes its own target.
      var condition = this.stack.pop();
      this.stack.peek().addAll(condition);
      this.fallbackConditions.addAll(condition);
    }
  }

  @Override
  public void exitConditionalRule(final ConditionalRuleContext ctx) {
    var assertion = ctx.assertClause();
    this.commitRule(ctx.asClause(), ctx.forClause(), ctx.scopeClause(),
        assertion == null ? null : assertion.behaviour());
  }

  @Override
  public void enterFallbackRule(final FallbackRuleContext ctx) {
    this.pushRuleFrame();
    this.stack.peek().addAll(this.fallbackConditions);
  }

  @Override
  public void exitFallbackRule(final FallbackRuleContext ctx) {
    var assertion = ctx.otherwiseAssertClause();
    this.commitRule(ctx.asClause(), ctx.forClause(), ctx.scopeClause(),
        assertion == null ? null : assertion.behaviour());
  }

  private void pushRuleFrame() {
    final DependencySet ruleFrame = new DependencySet();
    ruleFrame.addAll(this.stack.peek());
    this.stack.push(ruleFrame);
  }

  private boolean isPostOnly(final ScopeClauseContext scopeClause) {
    return scopeClause != null
        && scopeClause.scopeAnnotation() != null
        && scopeClause.scopeAnnotation().POST() != null;
  }

  /** Only a semantic assertion without VIA reads the subject named by FOR. */
  private DataElement collectSubject(MentionContext mention, BehaviourContext behaviour) {
    try {
      if (behaviour == null || behaviour.getToken(EfxParser.VIA, 0) != null) {
        return this.references.resolveMention(mention);
      }
      var read = this.references.ruleSubject(mention);
      var link = EfxReferenceResolver.linkedFieldProperty(mention);
      var asset = this.references.applyLink(read.path().element(), link);
      this.collectImplicitTypeFilter(read.typeFilter());
      this.collect(read.path());
      if (link != null) {
        this.stack.peek().addField(asset.id());
      }
      return asset;
    } catch (SymbolResolutionException ex) {
      throw ex.at(mention);
    }
  }

  private void commitRule(final AsClauseContext asClause, final ForClauseContext forClause,
      final ScopeClauseContext scopeClause, final BehaviourContext behaviour) {
    var asset = this.collectSubject(forClause.mention(), behaviour);
    final DependencySet ruleDeps = this.stack.pop();
    // POST rules still have to resolve, even though they have no entry in the editor's index.
    if (this.isPostOnly(scopeClause)) {
      return;
    }
    final String ruleId = asClause.ruleId().getText().replaceAll("^\"|\"$", "");

    String targetId = asset.id();
    boolean targetIsField = asset.kind() == Kind.FIELD;

    // Keep the enclosing groups of a subject even when the subject is itself the target.
    this.completeDependencies(ruleDeps);
    ruleDeps.removeField(targetId);
    ruleDeps.removeNode(targetId);

    if (ruleDeps.isEmpty()) {
      return;
    }

    final TargetDependencies target = targetIsField
        ? this.graph.getOrCreateFieldEntry(targetId)
        : this.graph.getOrCreateNodeEntry(targetId);

    target.addAssertDependency(new RuleDependency(ruleId, ruleDeps.getFieldIds(), ruleDeps.getNodeIds(), ruleDeps.getCodelistNames()));
  }

  // #endregion Rule lifecycle
}
