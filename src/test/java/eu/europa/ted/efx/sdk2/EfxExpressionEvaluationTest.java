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
package eu.europa.ted.efx.sdk2;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import eu.europa.ted.efx.EfxTestsBase;

/**
 * Evaluates with Saxon the XPath that EFX expressions are translated to, so that each result shows
 * what the expression means: how it is grouped, by the order of the operators in the grammar, and
 * in the XPath, which keeps that grouping where XPath would group the same operations differently,
 * or would not accept them without parentheses; what an index selects; and what value a context
 * variable gives.
 */
class EfxExpressionEvaluationTest extends EfxTestsBase {

  /**
   * A notice with five values of {@code BT-00-Repeatable-Number}: 1 and 2 are each there twice.
   */
  private static final String NOTICE = "<Notice><PathNode>"
      + "<RepeatableNumberField>1</RepeatableNumberField>"
      + "<RepeatableNumberField>1</RepeatableNumberField>"
      + "<RepeatableNumberField>2</RepeatableNumberField>"
      + "<RepeatableNumberField>2</RepeatableNumberField>"
      + "<RepeatableNumberField>3</RepeatableNumberField>"
      + "</PathNode></Notice>";

  /**
   * A notice with two {@code ND-RepeatableNode}, each with one
   * {@code BT-00-Text-In-Repeatable-Node}: {@code a} in the first and {@code b} in the second.
   */
  private static final String TWO_REPEATABLE_NODES = "<Notice>"
      + "<RepeatableNode><TextField>a</TextField></RepeatableNode>"
      + "<RepeatableNode><TextField>b</TextField></RepeatableNode>"
      + "</Notice>";

  /**
   * A notice whose {@code BT-00-Text} holds {@code abc} with a space before and after it.
   */
  private static final String TEXT_WITH_SPACES = "<Notice><PathNode>"
      + "<TextField> abc </TextField>"
      + "</PathNode></Notice>";

  /**
   * A notice with one {@code BT-00-Repeatable-Number}, whose value is 0. Compared with a boolean,
   * the element is read as its value, 0, which is false.
   */
  private static final String ZERO_NUMBER = "<Notice><PathNode>"
      + "<RepeatableNumberField>0</RepeatableNumberField>"
      + "</PathNode></Notice>";

  /**
   * A notice with date and time fields paired as date-times. {@code BT-00-StartTime:dateTime} is
   * 14 December 2026 at 11:30+01:00, that is 10:30 UTC. The date and the time of
   * {@code BT-00-Zoned-Time:dateTime} carry different timezones: its date-time is 15 December 2026
   * at 10:00+02:00, that is 08:00 UTC, as the timezone of the time is kept. Of the three
   * {@code ND-RepeatableInSubNode}, the second has a date but no time.
   */
  private static final String DATE_TIMES = "<Notice><PathNode>"
      + "<StartDateField>2026-12-14+01:00</StartDateField>"
      + "<StartTimeField>11:30:00+01:00</StartTimeField>"
      + "<ZonedDateField>2026-12-15+01:00</ZonedDateField>"
      + "<ZonedTimeField>10:00:00+02:00</ZonedTimeField>"
      + "</PathNode><SubNode>"
      + "<RepeatableInSubNode><Date>2026-12-14Z</Date><Time>10:00:00Z</Time></RepeatableInSubNode>"
      + "<RepeatableInSubNode><Date>2026-12-15Z</Date></RepeatableInSubNode>"
      + "<RepeatableInSubNode><Date>2026-12-16Z</Date><Time>08:00:00Z</Time></RepeatableInSubNode>"
      + "</SubNode></Notice>";

  /**
   * A notice with two {@code BT-13} date-times, 14 December at 10:00 and 16 December at 08:00
   * UTC, and, in a repeatable node, two {@code BT-23} date-times, 15 and 17 December at 12:00 UTC.
   * Its {@code BT-00-StartDate} has a timezone and its {@code BT-00-StartTime} has none.
   */
  private static final String NESTED_DATE_TIMES = "<Notice><PathNode>"
      + "<StartDateField>2026-03-01+02:00</StartDateField>"
      + "<StartTimeField>10:00:00</StartTimeField>"
      + "</PathNode><SubNode>"
      + "<RepeatableInSubNode><Date>2026-12-14Z</Date><Time>10:00:00Z</Time></RepeatableInSubNode>"
      + "<RepeatableInSubNode><Date>2026-12-16Z</Date><Time>08:00:00Z</Time></RepeatableInSubNode>"
      + "</SubNode><RepeatableNode>"
      + "<RepeatableInRepeatableNode><Date>2026-12-15Z</Date><Time>12:00:00Z</Time></RepeatableInRepeatableNode>"
      + "<RepeatableInRepeatableNode><Date>2026-12-17Z</Date><Time>12:00:00Z</Time></RepeatableInRepeatableNode>"
      + "</RepeatableNode></Notice>";

  @Override
  protected String getSdkVersion() {
    return "eforms-sdk-2.0";
  }

  private void assertResult(final String expected, final String expression) {
    assertResult(expected, expression, NOTICE);
  }

  private void assertResult(final String expected, final String expression, final String notice) {
    assertEquals(expected,
        evaluate(translateComputeExpressionWithContext("ND-Root", expression), notice),
        expression);
  }

  /**
   * Asserts the result of an expression that reads an indicator parameter {@code $p}.
   */
  private void assertResultWithParameter(final String expected, final String expression,
      final String parameterValue) {
    final String withParameter = "WITH ND-Root, indicator:$p COMPUTE " + expression;
    assertEquals(expected, evaluate(translateExpression(withParameter, parameterValue), NOTICE),
        withParameter);
  }

  /**
   * When the date and the time of a date-time carry different timezones, the timezone of the time
   * is kept: 15 December at 10:00+02:00 is 21 hours 30 minutes after 14 December at 11:30+01:00.
   * The date-time is the same whether it is read from the date field or from the time field.
   */
  @Test
  void testDateTime_KeepsTheTimezoneOfTheTime() {
    assertResult("PT21H30M", "BT-00-Zoned-Time:dateTime - BT-00-StartTime:dateTime", DATE_TIMES);
    assertResult("PT21H30M", "BT-00-Zoned-Date:dateTime - BT-00-StartDate:dateTime", DATE_TIMES);
    assertResult("true", "BT-00-Zoned-Date:dateTime == BT-00-Zoned-Time:dateTime", DATE_TIMES);
  }

  /** An occurrence whose date or time is missing gives no date-time. */
  @Test
  void testDateTime_OfEachOccurrenceThatHasADateAndATime() {
    assertResult("2", "count(BT-13-Time:dateTime)", DATE_TIMES);
    assertResult("2", "count(BT-13-Date:dateTime)", DATE_TIMES);
    assertResult("P1DT22H", "BT-13-Date:dateTime[at 2] - BT-13-Date:dateTime[at 1]", DATE_TIMES);
  }

  /** The timezone of the date is always ignored: a time without timezone gives a date-time without one. */
  @Test
  void testDateTime_OfATimeWithoutTimezone_HasNoTimezone() {
    assertResult("2026-03-01T10:00:00", "BT-00-StartTime:dateTime", NESTED_DATE_TIMES);
  }

  /** An index before the property selects the occurrence the date-time is read from. */
  @Test
  void testDateTime_OfAnIndexedOccurrence() {
    assertResult("2026-12-16T08:00:00Z", "BT-13-Time[at 2]:dateTime", NESTED_DATE_TIMES);
    assertResult("2026-12-14T10:00:00Z", "BT-13-Date[at 1]:dateTime", NESTED_DATE_TIMES);
  }

  /**
   * A date-time of a field that may repeat, inside the predicate of another: only the second
   * {@code BT-23} date-time is after both {@code BT-13} date-times.
   */
  @Test
  void testDateTime_InThePredicateOfAnother() {
    assertResult("2026-12-17T12:00:00Z",
        "BT-23-Time[every date-time:$x in BT-13-Time:dateTime satisfies $x < BT-23-Time:dateTime]:dateTime",
        NESTED_DATE_TIMES);
  }

  /** Two iterators, each over the date-times of a field that may repeat. */
  @Test
  void testDateTime_InTwoIterators() {
    assertResult("P1DT2H P3DT2H -PT20H P1DT4H",
        "for date-time:$a in BT-13-Time:dateTime, date-time:$b in BT-23-Time:dateTime return $b - $a",
        NESTED_DATE_TIMES);
  }

  /** Without a date and a time there is no date-time, so a comparison with it is false. */
  @Test
  void testDateTime_OfMissingFields_ComparesAsFalse() {
    assertResult("false", "BT-00-StartTime:dateTime < current-date-time()", NOTICE);
    assertResult("false", "BT-00-StartTime:dateTime >= current-date-time()", NOTICE);
  }

  /**
   * The time between a date-time and now: the start date-time is in the past, and more than a day
   * ago.
   */
  @Test
  void testDateTime_ComparedWithNow() {
    assertResult("true", "current-date-time() - BT-00-StartTime:dateTime >= P0D", DATE_TIMES);
    assertResult("false", "current-date-time() - BT-00-StartTime:dateTime < P1D", DATE_TIMES);
  }

  /**
   * A duration moves a date-time by days, weeks or months, and the date-time keeps its timezone:
   * {@code BT-00-StartTime:dateTime} is 14 December 2026 at 11:30+01:00.
   */
  @Test
  void testDateTimePlusOrMinusDuration_KeepsTheTimezone() {
    assertResult("2026-12-15T11:30:00+01:00", "BT-00-StartTime:dateTime + P1D", DATE_TIMES);
    assertResult("2026-12-15T11:30:00+01:00", "P1D + BT-00-StartTime:dateTime", DATE_TIMES);
    assertResult("2027-01-14T11:30:00+01:00", "BT-00-StartTime:dateTime + P1M", DATE_TIMES);
    assertResult("2026-12-07T11:30:00+01:00",
        "subtract-duration(BT-00-StartTime:dateTime, P1W)", DATE_TIMES);
  }

  /**
   * A duration with hours moves a date-time by its hours too: 36 hours before 14 December at
   * 11:30 is 12 December at 23:30, and the 21 hours 30 minutes between the two date-times of the
   * notice lead from the first to the second.
   */
  @Test
  void testDateTimePlusOrMinusDuration_KeepsTheHours() {
    assertResult("2026-12-12T23:30:00+01:00",
        "BT-00-StartTime:dateTime - day-time-duration('PT36H')", DATE_TIMES);
    assertResult("true",
        "add-duration(BT-00-StartTime:dateTime, BT-00-Zoned-Time:dateTime - BT-00-StartTime:dateTime) == BT-00-Zoned-Time:dateTime",
        DATE_TIMES);
  }

  /**
   * A month added to 31 January ends on the last day of February, at the same time of day, as for
   * dates.
   */
  @Test
  void testDateTimePlusAMonth_EndsOnTheLastDayOfTheMonth() {
    assertResult("2024-02-29T10:00:00Z", "BT-00-StartTime:dateTime + P1M",
        "<Notice><PathNode><StartDateField>2024-01-31Z</StartDateField>"
            + "<StartTimeField>10:00:00Z</StartTimeField></PathNode></Notice>");
  }

  /** A date-time without a timezone stays without one when it is moved. */
  @Test
  void testDateTimeWithoutTimezonePlusDuration_HasNoTimezone() {
    assertResult("2026-03-02T10:00:00", "BT-00-StartTime:dateTime + P1D", NESTED_DATE_TIMES);
  }

  /**
   * Without a date and a time there is no date-time, and nothing to move: a comparison is false.
   */
  @Test
  void testDateTimeOfMissingFieldsPlusDuration_ComparesAsFalse() {
    assertResult("false", "BT-00-StartTime:dateTime + P1D < current-date-time()", NOTICE);
    assertResult("false", "BT-00-StartTime:dateTime + P1D >= current-date-time()", NOTICE);
  }

  /** Each date-time of a list is moved in an iteration. */
  @Test
  void testDateTimesOfAListPlusDuration_InAnIteration() {
    assertResult("2026-12-15T10:00:00Z 2026-12-17T08:00:00Z",
        "for date-time:$d in BT-13-Time:dateTime return $d + P1D", DATE_TIMES);
  }

  /**
   * The parts of a date-time are read in its own timezone: {@code BT-00-StartTime:dateTime} is 14
   * December 2026 at 11:30+01:00, and {@code BT-00-Zoned-Time:dateTime} is 15 December 2026 at
   * 10:00+02:00, which is 08:00 UTC.
   */
  @Test
  void testPartsOfADateTime_InItsTimezone() {
    assertResult("2026", "year(BT-00-StartTime:dateTime)", DATE_TIMES);
    assertResult("12", "month(BT-00-StartTime:dateTime)", DATE_TIMES);
    assertResult("14", "day(BT-00-StartTime:dateTime)", DATE_TIMES);
    assertResult("11", "hours(BT-00-StartTime:dateTime)", DATE_TIMES);
    assertResult("30", "minutes(BT-00-StartTime:dateTime)", DATE_TIMES);
    assertResult("0", "seconds(BT-00-StartTime:dateTime)", DATE_TIMES);
    assertResult("10", "hours(BT-00-Zoned-Time:dateTime)", DATE_TIMES);
    assertResult("15", "day(BT-00-Zoned-Time:dateTime)", DATE_TIMES);
  }

  /**
   * A date-time literal is the same moment as a date-time read from the notice when they are the
   * same moment, whatever their timezones: 14 December 2026 at 11:30+01:00 is 10:30 UTC.
   */
  @Test
  void testDateTimeLiteral_ComparedWithADateTimeOfTheNotice() {
    assertResult("true", "BT-00-StartTime:dateTime == 2026-12-14T10:30:00Z", DATE_TIMES);
    assertResult("true", "BT-00-StartTime:dateTime < 2026-12-14T11:30:00Z", DATE_TIMES);
    assertResult("2026-12-18T10:00:00Z", "2026-12-17T10:00:00Z + P1D");
  }

  /** A date-time read from text, and written as text, in the form of a literal. */
  @Test
  void testDateTimeConversions_ToAndFromText() {
    assertResult("true",
        "date-time('2026-12-14T11:30:00+01:00') == BT-00-StartTime:dateTime", DATE_TIMES);
    assertResult("2026-12-14T11:30:00+01:00", "text(BT-00-StartTime:dateTime)", DATE_TIMES);
  }

  /**
   * A text may give a date-time without a timezone, or with fractions of a second, and a date-time
   * without a timezone is written without one.
   */
  @Test
  void testDateTimeConversions_WithoutTimezoneOrWithFractions() {
    assertResult("2026-03-01T10:00:00", "text(BT-00-StartTime:dateTime)", NESTED_DATE_TIMES);
    assertResult("2026-12-17T10:00:00", "text(date-time('2026-12-17T10:00:00'))");
    assertResult("0.5", "seconds(date-time('2026-12-17T10:00:00.5Z'))");
  }

  /** A negative duration in weeks moves a date or a date-time back. */
  @Test
  void testNegativeWeeks_MoveBack() {
    assertResult("2026-12-07T11:30:00+01:00", "BT-00-StartTime:dateTime + -P1W", DATE_TIMES);
    assertResult("2026-12-21T11:30:00+01:00", "BT-00-StartTime:dateTime - -P1W", DATE_TIMES);
    assertResult("2026-12-07T11:30:00+01:00",
        "add-duration(BT-00-StartTime:dateTime, -P1W)", DATE_TIMES);
    assertResult("2026-12-07+01:00", "BT-00-StartDate + -P1W", DATE_TIMES);
  }

  /** The start date-time of the notice, 14 December 2026, is more than a day before now. */
  @Test
  void testDateTime_ComparedWithNowMovedBack() {
    assertResult("true", "BT-00-StartTime:dateTime < current-date-time() - P1D", DATE_TIMES);
    assertResult("false", "BT-00-StartTime:dateTime >= current-date-time() - P1D", DATE_TIMES);
  }

  /**
   * Durations of hours compare by their hours: comparing them by adding them to a date would keep
   * only whole days.
   */
  @Test
  void testDurationComparison_KeepsTheHours() {
    assertResult("true", "day-time-duration('PT1H') < day-time-duration('PT23H')");
    assertResult("true", "day-time-duration('PT25H') > P1D");
    assertResult("false", "day-time-duration('PT1H') == day-time-duration('PT23H')");
  }

  /**
   * A membership test is translated to an XPath comparison, which cannot be an operand of another
   * comparison without parentheses. The two groupings give different results.
   */
  @Test
  void testMembershipAndComparison_BothGroupings() {
    assertResult("false", "(FALSE == TRUE) not in [TRUE, FALSE]");
    assertResult("true", "FALSE == (TRUE not in [TRUE, FALSE])");
    assertResult("true", "TRUE in [TRUE] in [TRUE]");
  }

  /**
   * A condition binds tighter than a comparison, on either side of it:
   * {@code TRUE == 3 in BT-00-Repeatable-Number} compares {@code TRUE} with the result of
   * {@code 3 in BT-00-Repeatable-Number}.
   */
  @Test
  void testConditionBeforeComparison_In() {
    assertResult("true", "TRUE == 3 in BT-00-Repeatable-Number");
    assertResult("true", "3 in BT-00-Repeatable-Number == TRUE");
    assertResult("true", "TRUE != 3 not in BT-00-Repeatable-Number");
    assertResult("true", "3 not in BT-00-Repeatable-Number != TRUE");
  }

  @Test
  void testConditionBeforeComparison_UniqueIn() {
    assertResult("true", "TRUE == 3 is unique in BT-00-Repeatable-Number");
    assertResult("true", "3 is unique in BT-00-Repeatable-Number == TRUE");
    assertResult("true", "TRUE != 3 is not unique in BT-00-Repeatable-Number");
    assertResult("true", "3 is not unique in BT-00-Repeatable-Number != TRUE");
  }

  @Test
  void testConditionBeforeComparison_Empty() {
    assertResult("true", "TRUE == BT-00-Repeatable-Text is empty");
    assertResult("true", "BT-00-Repeatable-Text is empty == TRUE");
    assertResult("true", "TRUE != BT-00-Repeatable-Text is not empty");
    assertResult("true", "BT-00-Repeatable-Text is not empty != TRUE");
  }

  @Test
  void testConditionBeforeComparison_Duplicates() {
    assertResult("true", "TRUE == BT-00-Repeatable-Number has duplicates");
    assertResult("true", "BT-00-Repeatable-Number has duplicates == TRUE");
    assertResult("true", "TRUE != BT-00-Repeatable-Number has no duplicates");
    assertResult("true", "BT-00-Repeatable-Number has no duplicates != TRUE");
  }

  @Test
  void testConditionBeforeComparison_Like() {
    assertResult("true", "TRUE == 'a' like 'a'");
    assertResult("true", "'a' like 'a' == TRUE");
    assertResult("true", "TRUE != 'a' not like 'a'");
    assertResult("true", "'a' not like 'a' != TRUE");
  }

  @Test
  void testConditionBeforeComparison_Present() {
    assertResult("true", "TRUE == BT-00-Repeatable-Number is present", ZERO_NUMBER);
    assertResult("true", "BT-00-Repeatable-Number is present == TRUE", ZERO_NUMBER);
    assertResult("true", "TRUE != BT-00-Repeatable-Number is not present", ZERO_NUMBER);
    assertResult("true", "BT-00-Repeatable-Number is not present != TRUE", ZERO_NUMBER);
  }

  /**
   * Comparisons are read from the left; XPath does not chain them.
   */
  @Test
  void testComparisonsReadFromTheLeft() {
    assertResult("true", "1 == 1 == TRUE");
    assertResult("true", "1 == 2 == FALSE");
    assertResult("true", "1 < 2 == TRUE");
  }

  /**
   * {@code every}, {@code some} and {@code for} extend as far to the right as they can, so they
   * can be the right operand of an operation. XPath accepts them there in parentheses only.
   */
  @Test
  void testPrefixExpressionAsAnOperand() {
    assertResult("false", "TRUE and every number:$x in [1, 2] satisfies $x > 1");
    assertResult("true", "FALSE or some number:$x in [1, 2] satisfies $x > 1");
    assertResult("true", "FALSE == every number:$x in [1, 2] satisfies $x > 1");
    assertResult("true", "3 in for number:$x in [1, 2] return $x + 1");
  }

  /**
   * The expression after {@code return} extends as far to the right as it can, so a condition
   * after it is tested for each value: {@code for number:$x in [1, 2] return 1 has duplicates}
   * gives {@code false} twice. Applied to the whole sequence, the condition gives one value.
   */
  @Test
  void testReturnExtendsToTheRight() {
    assertResult("false false", "for number:$x in [1, 2] return 1 has duplicates");
    assertResult("true", "(for number:$x in [1, 2] return 1) has duplicates");
    assertResult("", "for text:$x in BT-00-Repeatable-Text return $x is empty");
    assertResult("true", "(for text:$x in BT-00-Repeatable-Text return $x) is empty");
  }

  @Test
  void testElseExtendsToTheRight() {
    assertResult("true", "if TRUE then TRUE else FALSE == FALSE");
    assertResult("false", "(if TRUE then TRUE else FALSE) == FALSE");
    assertResult("1", "if TRUE then 1 else 2 + 3");
    assertResult("4", "(if TRUE then 1 else 2) + 3");
  }

  /**
   * The expression after {@code else} extends as far to the right as it can, also when the
   * operand after the operator is a variable.
   */
  @Test
  void testElseExtendsToTheRight_VariableOperand() {
    assertResultWithParameter("true", "if TRUE then TRUE else FALSE == $p", "FALSE");
    assertResultWithParameter("false", "(if TRUE then TRUE else FALSE) == $p", "FALSE");
    assertResultWithParameter("true", "if TRUE then TRUE else FALSE and $p", "FALSE");
    assertResultWithParameter("false", "(if TRUE then TRUE else FALSE) and $p", "FALSE");
  }

  /**
   * The expression after {@code satisfies} extends as far to the right as it can. The notice has
   * no {@code BT-00-Repeatable-Text}, so {@code every} gives {@code true} and {@code some} gives
   * {@code false}, whatever follows {@code satisfies}: a {@code not in} applied to the whole
   * quantified expression gives the opposite.
   */
  @Test
  void testSatisfiesExtendsToTheRight() {
    assertResult("true", "every text:$x in BT-00-Repeatable-Text satisfies FALSE not in [TRUE]");
    assertResult("false", "(every text:$x in BT-00-Repeatable-Text satisfies FALSE) not in [TRUE]");
    assertResult("false", "some text:$x in BT-00-Repeatable-Text satisfies FALSE not in [TRUE]");
    assertResult("true", "(some text:$x in BT-00-Repeatable-Text satisfies FALSE) not in [TRUE]");
  }

  /**
   * The expression after {@code satisfies} extends as far to the right as it can, also when the
   * list after {@code not in} holds a variable.
   */
  @Test
  void testSatisfiesExtendsToTheRight_VariableInTheList() {
    assertResultWithParameter("true",
        "every text:$x in BT-00-Repeatable-Text satisfies FALSE not in [$p]", "TRUE");
    assertResultWithParameter("false",
        "(every text:$x in BT-00-Repeatable-Text satisfies FALSE) not in [$p]", "TRUE");
    assertResultWithParameter("false",
        "some text:$x in BT-00-Repeatable-Text satisfies FALSE not in [$p]", "TRUE");
    assertResultWithParameter("true",
        "(some text:$x in BT-00-Repeatable-Text satisfies FALSE) not in [$p]", "TRUE");
  }

  /**
   * A function or a property that is translated to an operation keeps the grouping of a call.
   */
  @Test
  void testCallTranslatedToAnOperation() {
    assertResult("4", "2 * count-duplicates(BT-00-Repeatable-Number)");
    assertResult("4", "count-duplicates(BT-00-Repeatable-Number) * 2");
    assertResult("1", "get-duplicates(BT-00-Repeatable-Number)[at 1]");
    assertResult("true", "empty('a') == FALSE");
    assertResult("true", "BT-00-Repeatable-Text:isWithheld == FALSE");
  }

  /**
   * {@code is unique in} is translated to a predicate after the sequence it searches.
   */
  @Test
  void testUniqueValueCondition_SequenceBeforeAPredicate() {
    assertResult("false", "1 is unique in 1 + 1");
    assertResult("true", "-1 is unique in -1");
    assertResult("true", "2 is unique in for number:$x in [1, 2] return $x");
  }

  /**
   * A value passed for a parameter keeps its grouping: the negative number before the predicate
   * that {@code is unique in} is translated to is put in parentheses.
   */
  @Test
  void testUniqueValueCondition_NegativeParameterValue() {
    assertEquals("true", evaluate(
        translateExpression("WITH ND-Root, number:$p COMPUTE -1 is unique in $p", "-1"), NOTICE));
  }

  /**
   * Additions and multiplications keep their grouping, with or without parentheses.
   */
  @Test
  void testArithmetic() {
    assertResult("-4", "1 - 2 - 3");
    assertResult("2", "1 - (2 - 3)");
    assertResult("2", "1 - -1");
    assertResult("9", "(1 + 2) * 3");
  }

  /**
   * Additions and subtractions of durations are read from the left, as those of numbers are.
   */
  @Test
  void testDurationArithmetic() {
    assertResult("P2D", "P1D - P2D + P3D");
    assertResult("-P4D", "P1D - (P2D + P3D)");
  }

  /**
   * An index selects the nth element of the whole sequence, also before {@code :rawValue}, and
   * not the nth element under each parent: {@code [at 2]} selects the field of the second
   * {@code ND-RepeatableNode}.
   */
  @Test
  void testIndexBeforeRawValue_CountsAcrossParents() {
    assertResult("a", "BT-00-Text-In-Repeatable-Node[at 1]:rawValue", TWO_REPEATABLE_NODES);
    assertResult("b", "BT-00-Text-In-Repeatable-Node[at 2]:rawValue", TWO_REPEATABLE_NODES);
  }

  /**
   * A field context variable used as a value gives the value of its field, with its spaces
   * normalised, as the field itself does.
   */
  @Test
  void testContextVariableComparedWithText() {
    assertResult("true", "for context:$c in BT-00-Text return $c == 'abc'", TEXT_WITH_SPACES);
    assertResult("true", "BT-00-Text == 'abc'", TEXT_WITH_SPACES);
  }
}
