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

import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.references.EfxReferenceResolver;
import eu.europa.ted.efx.sdk2.EfxLexer;
import eu.europa.ted.efx.sdk2.EfxParser.*;

/** A predicate whose lookup value remains in scope when the subject changes from a field
 * to its owning entity. Membership keeps the full sequence of values of its member. */
record FieldPredicate(ReferenceExpressionContext member, ExpressionContext value, Kind kind) {
  public enum Kind { KEY_EQUALITY, MEMBERSHIP, INDICATOR_EQUALITY }

  public static FieldPredicate match(ExpressionContext condition) {
    if (condition instanceof MembershipConditionContext test && test.modifier == null) {
      return matchOperands(test.expression(1), test.expression(0), true);
    }
    if (condition instanceof ComparisonExpressionContext comparison && comparison.operator.getText().equals("==")) {
      var match = matchOperands(comparison.expression(0), comparison.expression(1), false);
      return match != null ? match : matchOperands(comparison.expression(1), comparison.expression(0), false);
    }
    return null;
  }

  private static FieldPredicate matchOperands(ExpressionContext member, ExpressionContext value, boolean membership) {
    if (!(member instanceof ReferenceExpressionContext reference)) {
      return null;
    }
    if (!membership && value instanceof LiteralExpressionContext literal && literal.literal().booleanLiteral() != null) {
      return new FieldPredicate(reference, value, Kind.INDICATOR_EQUALITY);
    }
    if (!independentValue(value)) {
      return null;
    }
    return new FieldPredicate(reference, value, membership ? Kind.MEMBERSHIP : Kind.KEY_EQUALITY);
  }

  /** A literal or a variable keeps its value when the predicate changes context. */
  static boolean independentValue(ExpressionContext value) {
    return value instanceof ReferenceExpressionContext ref && ref.reference().baseReference() != null
        && ref.reference().baseReference().variableReference() != null
        || value.start == value.stop && (value.start.getType() == EfxLexer.StringLiteral
            || value.start.getType() == EfxLexer.UuidV4Literal);
  }

  SourceEdits.Replacement replacement(String memberSpelling) {
    return this.kind != Kind.KEY_EQUALITY ? new SourceEdits.Replacement(this.member.start, this.member.stop, memberSpelling)
        : new SourceEdits.Replacement(this.member.getParent().start, this.member.getParent().stop, this.selector());
  }

  String selector() {
    return "of " + this.value.getText();
  }

  /** A direct member of the subject, including a stored identifier, keeps its
   * field ID when the predicate moves. Following another reference would not. */
  String localField(Context subject, EfxReferenceResolver scopes) {
    var base = this.member.reference().baseReference();
    var entityReference = base == null ? null : base.referenceInEntityNotation();
    if (entityReference == null) {
      return ReferenceSpellingSelector.relativeField(this.member, scopes);
    }
    var reference = entityReference.unqualifiedReferenceInEntityNotation();
    if (reference == null || reference.start.getType() != EfxLexer.Dot || reference.memberPath() == null
        || EfxReferenceResolver.namesOwner(reference)) {
      return null;
    }
    var selected = EfxReferenceResolver.initial(reference, subject, scopes.resolver());
    return selected.isFieldContext() && selected.fieldNotation().size() == 1 ? selected.symbol() : null;
  }

  public boolean selectsIdentityOf(Context subject, EfxReferenceResolver scopes) {
    return this.kind == Kind.KEY_EQUALITY && subject != null && subject.isNodeContext()
        && scopes.resolver().findInstanceIdentifier(subject.symbol()).filter(id -> id.equals(this.localField(subject, scopes))).isPresent();
  }
}
