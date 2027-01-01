package eu.europa.ted.efx.sdk2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import eu.europa.ted.efx.EfxTestsBase;
import eu.europa.ted.efx.exceptions.InvalidUsageException;
import eu.europa.ted.efx.exceptions.ThrowingErrorListener;
import eu.europa.ted.efx.mock.DependencyFactoryMock;
import eu.europa.ted.efx.model.dependencies.DependencyGraph;

class EfxValidationDependencyExtractorTest extends EfxTestsBase {

  private static final String SDK_VERSION = "eforms-sdk-2.0";
  private EfxValidationDependencyExtractor extractor;

  @Override
  protected String getSdkVersion() {
    return SDK_VERSION;
  }

  @BeforeEach
  void setUp() {
    this.extractor = new EfxValidationDependencyExtractor(
        DependencyFactoryMock.INSTANCE.createSymbolResolver(SDK_VERSION, ""),
        ThrowingErrorListener.INSTANCE);
  }

  private String readResource(final String testMethodName, final String filename)
      throws IOException {
    String resourcePath = "/eu/europa/ted/efx/sdk2/EfxValidationDependencyExtractorTest/"
        + testMethodName + "/" + filename;
    try (InputStream stream = getClass().getResourceAsStream(resourcePath)) {
      if (stream == null) {
        throw new IOException("Resource not found: " + resourcePath);
      }
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private void assertDependencyGraph(final String testName) throws IOException {
    String input = this.readResource(testName, "input.efx");
    DependencyGraph graph = this.extractor.extractDependencyGraph(input);
    String actual = graph.toJson();
    String expected = this.readResource(testName, "expected.json");
    assertEquals(expected.stripTrailing(), actual.stripTrailing(),
        "Dependency graph mismatch for " + testName);
  }

  // #region: Basic rules ------------------------------------------------------

  @Test
  void testSimpleRule() throws IOException {
    assertDependencyGraph("testSimpleRule");
  }

  @Test
  void testMultipleRules_SameTarget() throws IOException {
    assertDependencyGraph("testMultipleRules_SameTarget");
  }

  /** A rule that reads a date-time depends on the date field paired with the time field. */
  @Test
  void testDateTime() throws IOException {
    assertDependencyGraph("testDateTime");
  }

  /**
   * A privacy property reads the fields linked to the privacy settings of its field and the fields
   * of its withholding condition, and an attribute step reads the field of the attribute.
   */
  @Test
  void testPropertiesAndAttributes() throws IOException {
    assertDependencyGraph("testPropertiesAndAttributes");
  }

  @Test
  void testMultipleRules_DifferentTargets() throws IOException {
    assertDependencyGraph("testMultipleRules_DifferentTargets");
  }

  @Test
  void testConditionalRule() throws IOException {
    assertDependencyGraph("testConditionalRule");
  }

  @Test
  void otherwiseReportReadsAllConditionsButNoEarlierTests() {
    var graph = this.extractor.extractDependencyGraph("""
        ---- STAGE test ----
        WITH ND-SubNode
          WHEN BT-00-Code in [...accessibility]
            ASSERT BT-00-Text is present AS ERROR R-AAA-001 FOR BT-00-Code IN 1;
          WHEN BT-00-Text-In-Repeatable-Node is present
            REPORT BT-00-Number > 0 AS ERROR R-AAA-002 FOR BT-00-Phone IN 2;
          OTHERWISE REPORT BT-00-Indicator == TRUE AS ERROR R-AAA-003 FOR BT-00-Email IN 1;
        """);
    var first = graph.getOrCreateFieldEntry("BT-00-Code").getAssertDependencies().getFirst();
    assertEquals(Set.of("BT-00-Text"), first.getFields());
    var second = graph.getOrCreateFieldEntry("BT-00-Phone").getAssertDependencies().getFirst();
    assertEquals(Set.of("BT-00-Text-In-Repeatable-Node", "BT-00-Number"), second.getFields());
    assertEquals(Set.of(), second.getCodelists());
    var fallback = graph.getOrCreateFieldEntry("BT-00-Email").getAssertDependencies().getFirst();
    assertEquals(Set.of("BT-00-Code", "BT-00-Text-In-Repeatable-Node", "BT-00-Indicator"), fallback.getFields());
    assertEquals(Set.of("ND-RepeatableNode"), fallback.getNodes());
    assertEquals(Set.of("accessibility"), fallback.getCodelists());
  }

  @Test
  void onlyConditionsOfTheSameRuleSetReachASemanticFallback() {
    var graph = this.extractor.extractDependencyGraph("""
        ---- STAGE test ----
        WITH ND-Root
          WHEN BT-00-Text is present
            ASSERT TRUE AS ERROR R-AAA-001 FOR BT-00-Number IN * SCOPE @POST;
          OTHERWISE ASSERT IS NOT EMPTY AS ERROR R-AAA-002 FOR BT-00-Text-In-Repeatable-Node IN *;
        WITH ND-Root
          WHEN BT-00-Indicator == TRUE
            ASSERT TRUE AS ERROR R-AAA-003 FOR BT-00-Phone IN *;
          OTHERWISE ASSERT IS NOT PRESENT AS ERROR R-AAA-004 FOR BT-00-Email IN *;
        """);
    var first = graph.getOrCreateFieldEntry("BT-00-Text-In-Repeatable-Node").getAssertDependencies().getFirst();
    assertEquals(Set.of("BT-00-Text"), first.getFields());
    assertEquals(Set.of("ND-RepeatableNode"), first.getNodes());
    assertEquals(Set.of("BT-00-Text-In-Repeatable-Node"),
        graph.getOrCreateFieldEntry("BT-00-Text").getRequiredByAssertFields());
    var second = graph.getOrCreateFieldEntry("BT-00-Email").getAssertDependencies().getFirst();
    assertEquals(Set.of("BT-00-Indicator"), second.getFields());
    assertEquals(Set.of(), second.getNodes());
  }

  @Test
  void aFixedNodeCanBeAValidationTargetWithoutBeingATrigger() {
    var graph = this.extractor.extractDependencyGraph("""
        ---- STAGE test ----
        WITH ND-Root
          ASSERT ND-NonRepeatableSubNode is present AS ERROR R-AAA-001 FOR ND-SubNode IN *;
        """);
    var target = graph.getOrCreateNodeEntry("ND-SubNode");
    assertEquals(Set.of("ND-RepeatableNode"), target.getAssertDependencies().getFirst().getNodes());
    assertEquals(Set.of("ND-SubNode"), graph.getOrCreateNodeEntry("ND-RepeatableNode").getRequiredByAssertNodes());
    assertEquals(2, graph.getNodeEntries().size());
  }

  @Test
  void testNodeTarget() throws IOException {
    assertDependencyGraph("testNodeTarget");
  }

  // #endregion: Basic rules

  // #region: Context variations -----------------------------------------------

  @Test
  void testContextOverride() throws IOException {
    assertDependencyGraph("testContextOverride");
  }

  @Test
  void testContextVariable() throws IOException {
    assertDependencyGraph("testContextVariable");
  }

  // #endregion: Context variations

  // #region: Field reference variations ---------------------------------------

  @Test
  void testAbsoluteFieldReference() throws IOException {
    assertDependencyGraph("testAbsoluteFieldReference");
  }

  @Test
  void testFieldWithPredicate() throws IOException {
    assertDependencyGraph("testFieldWithPredicate");
  }

  // #endregion: Field reference variations

  // #region: Behaviours -------------------------------------------------------

  // A rule written with a behaviour has the dependencies of the rule written with the expression
  // that the behaviour stands for. The test extracts the graph of the same rules twice: written
  // with behaviours (input.efx), and written with these expressions (expressions.efx).

  @Test
  void testBehaviours() throws IOException {
    assertDependencyGraph("testBehaviours");
    assertEquals(
        this.extractor.extractDependencyGraph(this.readResource("testBehaviours", "expressions.efx"))
            .toJson(),
        this.extractor.extractDependencyGraph(this.readResource("testBehaviours", "input.efx"))
            .toJson(),
        "The rules written with behaviours and with expressions should have the same dependencies");
  }

  // #endregion: Behaviours

  // #region: Structure --------------------------------------------------------

  @Test
  void testMultipleStages() throws IOException {
    assertDependencyGraph("testMultipleStages");
  }

  @Test
  void testGlobalAndStageVariables() throws IOException {
    assertDependencyGraph("testGlobalAndStageVariables");
  }

  // #endregion: Structure

  // #region: Rules file without a stage ---------------------------------------

  @Test
  void testEmptyRulesFile_IsRejected() {
    assertEmptyRulesFile("");
  }

  @Test
  void testRulesFileWithoutAStage_IsRejected() {
    assertEmptyRulesFile("LET text : $testVar = \"test-value\";");
  }

  private void assertEmptyRulesFile(final String rules) {
    InvalidUsageException exception = assertThrows(InvalidUsageException.class,
        () -> this.extractor.extractDependencyGraph(rules));
    assertEquals(InvalidUsageException.ErrorCode.EMPTY_RULES_FILE, exception.getErrorCode());
    assertEquals("Rules file must contain at least one validation stage.",
        exception.getMessage());
  }

  // #endregion: Rules file without a stage

  // #region: Comprehensive ----------------------------------------------------

  @Test
  void testComprehensive() throws IOException {
    assertDependencyGraph("testComprehensive");
  }

  // #endregion: Comprehensive
}
