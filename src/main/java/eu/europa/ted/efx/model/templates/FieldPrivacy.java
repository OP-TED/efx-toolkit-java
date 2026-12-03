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
package eu.europa.ted.efx.model.templates;

import java.util.Objects;

import eu.europa.ted.efx.model.expressions.PathExpression;
import eu.europa.ted.efx.model.expressions.scalar.BooleanExpression;
import eu.europa.ted.efx.model.expressions.scalar.StringExpression;

/**
 * The privacy of a field that can be withheld from publication, where a template displays it: what
 * each privacy property of the field gives for the occurrences of the field that the template
 * displays. Where the template displays the field read from the context, as {@code ${BT-00-Text}}
 * or {@code $value} do, a template reads the same with {@code BT-00-Text:isWithheld},
 * {@code BT-00-Text:publicationDate} and the other properties of the field. Where it displays the
 * occurrences that a predicate selects, as {@code ${BT-00-Text[BT-00-Code == 'x']}} does,
 * {@link #isMasked()} and {@link #isDisclosed()} look at the values of those occurrences only. For a
 * field that the SDK withholds only for the occurrences that satisfy its withholding condition,
 * {@link #wasWithheld()}, {@link #isWithheld()}, {@link #isMasked()} and {@link #isDisclosed()}
 * concern only the occurrences displayed that satisfy it; for any other field, whether the field was
 * withheld depends on the notice only, and whether it is still withheld also on the current date,
 * compared with its publication date. The privacy code, the
 * publication date and the justification do not depend on the occurrences: the publication date and
 * the justification are the values of the fields linked to the privacy settings of the field, each
 * with the cardinality that its property has where the field is displayed, a sequence when the
 * path to the linked field from there selects several occurrences.
 */
public final class FieldPrivacy {

  private final BooleanExpression wasWithheld;
  private final BooleanExpression isWithheld;
  private final BooleanExpression isMasked;
  private final BooleanExpression isDisclosed;
  private final StringExpression privacyCode;
  private final PathExpression publicationDate;
  private final PathExpression justificationCode;
  private final PathExpression justificationDescription;

  /**
   * @param wasWithheld whether the notice withholds the field: {@code :wasWithheld}
   * @param isWithheld whether the field is still withheld, because its publication date is absent
   *        or has not come: {@code :isWithheld}
   * @param isMasked whether the field was withheld and its value is the privacy mask of its type:
   *        {@code :isMasked}
   * @param isDisclosed whether the field was withheld, its publication date has come and its value
   *        is not masked: {@code :isDisclosed}
   * @param privacyCode the privacy code of the field: {@code :privacyCode}
   * @param publicationDate the date from which the field can be published:
   *        {@code :publicationDate}, with the cardinality of that property
   * @param justificationCode the code of the reason why the field is withheld:
   *        {@code :justificationCode}, with the cardinality of that property
   * @param justificationDescription the description of that reason:
   *        {@code :justificationDescription}, with the cardinality of that property
   */
  public FieldPrivacy(final BooleanExpression wasWithheld, final BooleanExpression isWithheld,
      final BooleanExpression isMasked, final BooleanExpression isDisclosed,
      final StringExpression privacyCode, final PathExpression publicationDate,
      final PathExpression justificationCode, final PathExpression justificationDescription) {
    this.wasWithheld = Objects.requireNonNull(wasWithheld, "wasWithheld");
    this.isWithheld = Objects.requireNonNull(isWithheld, "isWithheld");
    this.isMasked = Objects.requireNonNull(isMasked, "isMasked");
    this.isDisclosed = Objects.requireNonNull(isDisclosed, "isDisclosed");
    this.privacyCode = Objects.requireNonNull(privacyCode, "privacyCode");
    this.publicationDate = Objects.requireNonNull(publicationDate, "publicationDate");
    this.justificationCode = Objects.requireNonNull(justificationCode, "justificationCode");
    this.justificationDescription =
        Objects.requireNonNull(justificationDescription, "justificationDescription");
  }

  /**
   * @return whether the notice withholds the field: {@code :wasWithheld}
   */
  public BooleanExpression wasWithheld() {
    return this.wasWithheld;
  }

  /**
   * @return whether the field is still withheld, because its publication date is absent or has not
   *         come: {@code :isWithheld}
   */
  public BooleanExpression isWithheld() {
    return this.isWithheld;
  }

  /**
   * @return whether the field was withheld and its value is the privacy mask of its type:
   *         {@code :isMasked}
   */
  public BooleanExpression isMasked() {
    return this.isMasked;
  }

  /**
   * @return whether the field was withheld, its publication date has come and its value is not
   *         masked: {@code :isDisclosed}
   */
  public BooleanExpression isDisclosed() {
    return this.isDisclosed;
  }

  /**
   * @return the privacy code of the field: {@code :privacyCode}
   */
  public StringExpression privacyCode() {
    return this.privacyCode;
  }

  /**
   * @return the date from which the field can be published: {@code :publicationDate}, with the
   *         cardinality that this property has where the field is displayed
   */
  public PathExpression publicationDate() {
    return this.publicationDate;
  }

  /**
   * @return the code of the reason why the field is withheld: {@code :justificationCode}, with the
   *         cardinality that this property has where the field is displayed
   */
  public PathExpression justificationCode() {
    return this.justificationCode;
  }

  /**
   * @return the description of the reason why the field is withheld:
   *         {@code :justificationDescription}, with the cardinality that this property has where
   *         the field is displayed
   */
  public PathExpression justificationDescription() {
    return this.justificationDescription;
  }
}
