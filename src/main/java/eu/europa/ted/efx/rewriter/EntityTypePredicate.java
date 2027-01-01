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

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement;
import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.references.EfxReferenceResolver;
import eu.europa.ted.efx.sdk2.EfxLexer;
import eu.europa.ted.efx.sdk2.EfxParser.*;

/**
 * Recognises membership tests equivalent to an entity type filter.
 * For example, checking whether an organisation's ID occurs among all buyer IDs
 * can be written as {@code [is BuyerOrganisation]}.
 */
public final class EntityTypePredicate {
  private EntityTypePredicate() {}

  /**
   * Tries the type filters first. A later test for a different subtype can still need
   * the original base type. In that case, keep the original membership tests.
   *
   * @param references edits that change the reference notation
   * @param typeFilters edits that replace membership tests with type filters, or {@code null}
   *        when simplification is disabled
   * @param rewrite rewrites the references after applying the type filters
   * @return the rewritten EFX source
   */
  public static String apply(SourceEdits references, SourceEdits typeFilters, Function<String, String> rewrite) {
    if (typeFilters != null && typeFilters.hasEdits()) {
      try {
        return rewrite.apply(typeFilters.apply());
      } catch (SymbolResolutionException ex) {
        if (ex.getErrorCode() != SymbolResolutionException.ErrorCode.INVALID_ROLE_FILTER
            && ex.getErrorCode() != SymbolResolutionException.ErrorCode.UNRESOLVED_BUSINESS_ENTITY_PATH) {
          throw ex;
        }
      }
    }
    return references.apply();
  }

  private static ExpressionContext ungroup(ExpressionContext term) {
    while (term instanceof ParenthesizedExpressionContext group) {
      term = group.expression();
    }
    return term;
  }

  public static void rewriteMembership(ExpressionContext condition, Supplier<Context> scope,
      EfxReferenceResolver scopes, SourceEdits edits, Predicate<VariableReferenceContext> isCandidateKey) {
    if (!edits.owns(condition.start) || !mayBeMembership(condition)) {
      return;
    }
    var candidate = scope.get();
    if (candidate != null) {
      var entityType = match(condition, candidate, scopes, isCandidateKey);
      if (entityType != null) {
        edits.replace(new SourceEdits.Replacement(condition.start, condition.stop, "is " + entityType));
      }
    }
  }

  private static boolean mayBeMembership(ExpressionContext condition) {
    return condition instanceof MembershipConditionContext || condition instanceof LogicalOrConditionContext
        || condition instanceof ParenthesizedExpressionContext group && mayBeMembership(group.expression());
  }

  private static String match(ExpressionContext condition, Context candidate, EfxReferenceResolver scopes,
      Predicate<VariableReferenceContext> isCandidateKey) {
    if (candidate.element().kind() != DataElement.Kind.NODE) {
      return null;
    }
    var key = scopes.resolver().findInstanceIdentifier(candidate.symbol());
    if (key.isEmpty()) {
      return null;
    }
    Set<String> sources = new LinkedHashSet<>();
    if (!collect(condition, candidate, scopes, key.get(), isCandidateKey, sources)) {
      return null;
    }
    return scopes.resolver().findEntityTypeByMembership(candidate.symbol(), candidate.entityNotation(),
        candidate.narrowedEntityType(), key.get(), sources).orElse(null);
  }

  /** Each alternative must compare the same local key to a notice-wide source.
   * The sources must match the complete set of identifiers for exactly one entity type. */
  private static boolean collect(ExpressionContext condition, Context candidate,
      EfxReferenceResolver scopes, String key, Predicate<VariableReferenceContext> isCandidateKey,
      Set<String> sources) {
    var inner = ungroup(condition);
    if (inner instanceof LogicalOrConditionContext or) {
      return or.expression().stream().allMatch(term ->
          collect(term, candidate, scopes, key, isCandidateKey, sources));
    }
    if (!(inner instanceof MembershipConditionContext test) || test.modifier != null
        || !(test.expression(0) instanceof ReferenceExpressionContext operand)) {
      return false;
    }
    var base = operand.reference().baseReference();
    var variable = base == null ? null : base.variableReference();
    if (variable == null ? !key.equals(localField(operand, candidate, scopes)) : !isCandidateKey.test(variable)) {
      return false;
    }
    String field = noticeWideField(test.expression(1), candidate, scopes);
    if (field == null) {
      return false;
    }
    sources.add(field);
    return true;
  }

  private static String noticeWideField(ExpressionContext source, Context candidate, EfxReferenceResolver scopes) {
    var resolver = scopes.resolver();
    var field = ReferenceSpellingSelector.simpleField(source, scopes);
    if (field != null) {
      boolean noticeWide = source.start.getType() == EfxLexer.Slash
          || resolver.canReadFieldFromNotice(candidate.element(), field);
      return noticeWide ? field : null;
    }
    if (!(source instanceof ReferenceExpressionContext operand)) {
      return null;
    }
    var base = operand.reference().baseReference();
    var entityReference = base == null ? null : base.referenceInEntityNotation();
    var reference = entityReference == null ? null : entityReference.unqualifiedReferenceInEntityNotation();
    if (reference == null || reference.variableReference() != null) {
      return null;
    }
    if (EfxReferenceResolver.implicitTypeFilter(reference, resolver) != null) {
      return null;
    }
    Context bound;
    if (EfxReferenceResolver.namesOwner(reference)) {
      var owner = EfxReferenceResolver.namedOwner(reference, candidate, resolver);
      if (owner.requiredContext() != null) {
        return null;
      }
      bound = owner.target();
    } else {
      bound = EfxReferenceResolver.initial(reference, candidate, resolver);
    }
    field = bound.symbol();
    return bound.element().kind() == DataElement.Kind.FIELD && bound.fieldNotation().size() == 1
        && (EfxReferenceResolver.absolute(reference.start, resolver) || resolver.canReadFieldFromNotice(candidate.element(), field)) ? field : null;
  }

  public static String localField(ExpressionContext expression, Context candidate, EfxReferenceResolver scopes) {
    if (expression instanceof ReferenceExpressionContext operand) {
      var base = operand.reference().baseReference();
      var entityReference = base == null ? null : base.referenceInEntityNotation();
      var reference = entityReference == null ? null : entityReference.unqualifiedReferenceInEntityNotation();
      if (reference != null && (reference.start.getType() == EfxLexer.Dot || reference.currentContext() != null)
          && reference.memberPath() != null && !EfxReferenceResolver.namesOwner(reference)) {
        var path = EfxReferenceResolver.initial(reference, candidate, scopes.resolver()).fieldNotation();
        return path.size() == 1 ? path.getLast().id() : null;
      }
    }
    return ReferenceSpellingSelector.relativeField(expression, scopes);
  }
}
