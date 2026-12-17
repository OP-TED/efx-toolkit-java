package eu.europa.ted.efx.sdk2;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.misc.ParseCancellationException;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.antlr.v4.runtime.tree.TerminalNode;
import eu.europa.ted.eforms.sdk.component.SdkComponent;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.exceptions.ThrowingErrorListener;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.model.PrivacySetting;
import eu.europa.ted.efx.model.dependencies.DependencySet;
import eu.europa.ted.efx.sdk2.EfxParser.*;

/**
 * Extracts field and node identifiers referenced in an EFX single expression.
 *
 * This listener walks the parse tree and collects every field and node identifier it encounters
 * into a stack of {@link DependencySet} frames. Some properties and attribute steps of a field read
 * other fields that the expression does not name: these fields are collected too, from the symbols
 * of the SDK.
 *
 * Subclasses push and pop frames at the appropriate boundaries to group dependencies by scope.
 */
@SdkComponent(versions = {"2"}, componentType = SdkComponentType.EFX_COMPUTE_DEPENDENCY_EXTRACTOR)
public class EfxComputeDependencyExtractor extends EfxBaseListener
    implements eu.europa.ted.efx.interfaces.EfxComputeDependencyExtractor {

  protected final BaseErrorListener errorListener;
  protected final Deque<DependencySet> stack = new ArrayDeque<>();

  /**
   * Gives the fields that the properties and attribute steps of a field read without naming them:
   * the field that {@code :dateTime} pairs a date or time field with, the fields linked to the
   * privacy settings of a field, the fields of its withholding condition, and the field of an
   * attribute.
   */
  private final SymbolResolver symbolResolver;

  /**
   * The fields whose withholding conditions are being read. A withholding condition must not use a
   * privacy property, which reads a withholding condition in turn; if the SDK does so, as in a
   * condition of a field that uses a property of the field itself, or two conditions that use
   * properties of each other's fields, a condition is not read again while it is being read.
   */
  private final Set<String> withholdingConditionsBeingRead = new HashSet<>();

  /**
   * @param symbolResolver the symbols of the SDK, which give the fields that the properties and
   *        attribute steps of a field read without naming them; every other identifier is collected
   *        as written. It may be {@code null}, and then only the identifiers written are collected.
   * @param errorListener the listener told of syntax errors, or {@code null}
   */
  public EfxComputeDependencyExtractor(final SymbolResolver symbolResolver,
      final BaseErrorListener errorListener) {
    this.symbolResolver = symbolResolver;
    this.errorListener = errorListener;
  }

  @Override
  public Set<String> extractDependencies(final String expression) {
    this.stack.clear();
    this.stack.push(new DependencySet());
    new ParseTreeWalker().walk(this, parseSingleExpression(expression, this.errorListener));
    return this.stack.pop().allIds();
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
  public void enterSingleExpression(final SingleExpressionContext ctx) {
    final TerminalNode fieldId = ctx.FieldId();
    if (fieldId != null) {
      this.stack.peek().addField(fieldId.getText());
      return;
    }

    final TerminalNode nodeId = ctx.NodeId();
    if (nodeId != null) {
      this.stack.peek().addNode(nodeId.getText());
    }
  }

  @Override
  public void enterSimpleFieldReference(final SimpleFieldReferenceContext ctx) {
    this.stack.peek().addField(ctx.FieldId().getText());
  }

  /**
   * A field mention is followed by {@code :isWithholdable} or {@code :privacyCode}, which come from
   * the SDK: nothing is read from the notice, not even the field that a linked field property after
   * the field names. The field written is still collected.
   */
  @Override
  public void enterFieldMention(final FieldMentionContext ctx) {
    this.stack.peek().addField(ctx.FieldId().getText());
  }

  /**
   * A linked field property, as in {@code BT-161-NoticeResult:publicationDate}, reads the field
   * linked to the privacy settings of the field written, which it does not name.
   */
  @Override
  public void enterLinkedFieldReference(final LinkedFieldReferenceContext ctx) {
    this.addLinkedField(ctx.simpleFieldReference().fieldId.getText(), ctx.linkedFieldProperty());
  }

  /**
   * {@code :wasWithheld} reads the field that lists the privacy codes that the notice withholds,
   * and the fields of the withholding condition of the field.
   */
  @Override
  public void enterFieldWasWithheldProperty(final FieldWasWithheldPropertyContext ctx) {
    this.addPrivacyFields(ctx.withholdableField(), false);
  }

  /**
   * {@code :isWithheld} reads what {@code :wasWithheld} reads, and the date from which the field
   * can be published.
   */
  @Override
  public void enterFieldIsWithheldProperty(final FieldIsWithheldPropertyContext ctx) {
    this.addPrivacyFields(ctx.withholdableField(), true);
  }

  /**
   * {@code :isDisclosed} reads what {@code :wasWithheld} reads, the date from which the field can be
   * published, and the field itself, written in the expression.
   */
  @Override
  public void enterFieldIsDisclosedProperty(final FieldIsDisclosedPropertyContext ctx) {
    this.addPrivacyFields(ctx.withholdableField(), true);
  }

  /**
   * {@code :isMasked} reads what {@code :wasWithheld} reads, and the field itself, written in the
   * expression.
   */
  @Override
  public void enterFieldIsMaskedProperty(final FieldIsMaskedPropertyContext ctx) {
    this.addPrivacyFields(ctx.withholdableField(), false);
  }

  /**
   * An attribute step, as in {@code BT-27-Procedure/@currencyID}, reads the field of the attribute,
   * which it does not name, when the attribute is the one that the data type of the field defines.
   */
  @Override
  public void enterAttributeExpression(final AttributeExpressionContext ctx) {
    if (ctx.attributeName == null) {
      return; // A syntax error, which the error listener reports.
    }
    this.firstFieldReadIn(ctx.expression())
        .ifPresent(fieldId -> this.addAttributeField(fieldId, ctx.attributeName.getText()));
  }

  /**
   * A selector of an attribute, as in {@code SELECT BT-27-Procedure/@currencyID}, selects the field
   * of the attribute, which it does not name, when the attribute is the one that the data type of
   * the field defines.
   */
  @Override
  public void enterAttributeReference(final AttributeReferenceContext ctx) {
    if (ctx.attributeName == null) {
      return; // A syntax error, which the error listener reports.
    }
    this.firstFieldReadIn(ctx.fieldContext())
        .ifPresent(fieldId -> this.addAttributeField(fieldId, ctx.attributeName.getText()));
  }

  @Override
  public void enterSimpleNodeReference(final SimpleNodeReferenceContext ctx) {
    this.stack.peek().addNode(ctx.NodeId().getText());
  }

  @Override
  public void enterCodelistReference(final CodelistReferenceContext ctx) {
    if (ctx.codelistName != null) {
      this.stack.peek().addCodelist(ctx.codelistName.getText());
    }
  }

  /**
   * {@code :dateTime} reads the date field and the time field of a pair, but names only one of
   * them: the field that the sub-expression before it reads, its first field or the field that a
   * linked field property after it names, as in {@code BT-05(b)-notice:dateTime} or
   * {@code BT-131(t)-Lot[...]:dateTime}. The other is collected too. A field that the SDK does not
   * know is left to the translation, which reports it.
   */
  @Override
  public void enterDateTimeExpression(final DateTimeExpressionContext ctx) {
    if (this.symbolResolver == null) {
      return;
    }
    this.firstFieldReadIn(ctx.expression()).ifPresent(fieldId -> {
      try {
        final String dateFieldId = this.symbolResolver.getDateFieldIdOfTimeField(fieldId);
        if (dateFieldId != null) {
          this.stack.peek().addField(dateFieldId);
        }
        final String timeFieldId = this.symbolResolver.getTimeFieldIdOfDateField(fieldId);
        if (timeFieldId != null) {
          this.stack.peek().addField(timeFieldId);
        }
      } catch (SymbolResolutionException unknownField) {
        // Not a field of the SDK: the translation of the expression reports it.
      }
    });
  }

  /**
   * Collects the field that a linked field property reads: the field linked to the privacy settings
   * of the field written. A field that the SDK does not know, or that has no such link, is left to
   * the translation, which reports it.
   *
   * @param fieldId the field written
   * @param property the linked field property after it, or {@code null}
   */
  private void addLinkedField(final String fieldId, final LinkedFieldPropertyContext property) {
    final PrivacySetting setting = property == null ? null : privacySettingOf(property);
    if (setting == null || this.symbolResolver == null) {
      return;
    }
    this.addPrivacySettingField(fieldId, setting);
  }

  /**
   * @param property a linked field property
   * @return the privacy setting that names the field it reads, or {@code null} for a property this
   *         extractor does not know, which the translation rejects
   */
  private static PrivacySetting privacySettingOf(final LinkedFieldPropertyContext property) {
    if (property.PublicationDate() != null) {
      return PrivacySetting.PUBLICATION_DATE_FIELD;
    }
    if (property.JustificationCode() != null) {
      return PrivacySetting.JUSTIFICATION_CODE_FIELD;
    }
    if (property.JustificationDescription() != null) {
      return PrivacySetting.JUSTIFICATION_DESCRIPTION_FIELD;
    }
    return null;
  }

  /**
   * Collects the fields that a privacy property reads besides the field written: the field that
   * lists the privacy codes that the notice withholds, the date from which the field can be
   * published if the property depends on it, and the fields of the withholding condition of the
   * field. A field that the SDK does not know is left to the translation, which reports it.
   *
   * @param field the field written before the property
   * @param readsPublicationDate whether the property depends on the date from which the field can
   *        be published
   */
  private void addPrivacyFields(final WithholdableFieldContext field,
      final boolean readsPublicationDate) {
    if (this.symbolResolver == null) {
      return;
    }
    final String fieldId = field.simpleFieldReference().fieldId.getText();
    this.addPrivacySettingField(fieldId, PrivacySetting.PRIVACY_CODE_FIELD);
    if (readsPublicationDate) {
      this.addPrivacySettingField(fieldId, PrivacySetting.PUBLICATION_DATE_FIELD);
    }
    this.addWithholdingConditionFields(fieldId);
  }

  /**
   * @param fieldId a field that can be withheld
   * @param setting the field linked to its privacy settings that is read
   */
  private void addPrivacySettingField(final String fieldId, final PrivacySetting setting) {
    try {
      final String linkedFieldId = this.symbolResolver.getPrivacySettingOfField(fieldId, setting);
      if (linkedFieldId != null) {
        this.stack.peek().addField(linkedFieldId);
      }
    } catch (SymbolResolutionException unknownField) {
      // Not a field of the SDK: the translation of the expression reports it.
    }
  }

  /**
   * Collects the fields, nodes and codelists of the withholding condition of a field, which the
   * privacy properties of the field evaluate. The condition is an expression of the SDK: it is
   * parsed as the translator parses it, so that a syntax error in it is not reported as one of the
   * expression being read. A condition that cannot be read is left to the translation, which
   * reports it.
   *
   * @param fieldId a field that can be withheld
   */
  private void addWithholdingConditionFields(final String fieldId) {
    if (!this.withholdingConditionsBeingRead.add(fieldId)) {
      return;
    }
    try {
      final String condition = this.symbolResolver.getWithholdingConditionOfField(fieldId);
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
    } catch (ParseCancellationException unreadable) {
      // An unknown field (SymbolResolutionException) or a syntax error thrown by the
      // ThrowingErrorListener: both are ParseCancellationExceptions, and the translation of the
      // expression reports either.
    } finally {
      this.withholdingConditionsBeingRead.remove(fieldId);
    }
  }

  /**
   * Collects the field of an attribute of a field, when the attribute is the one that the data type
   * of the field defines to complete its value, such as the currency of an amount. Any other
   * attribute has no field of its own in a correctly encoded SDK.
   *
   * @param fieldId the field
   * @param attributeName the name of the attribute
   */
  private void addAttributeField(final String fieldId, final String attributeName) {
    if (this.symbolResolver == null) {
      return;
    }
    try {
      final String attributeFieldId = this.symbolResolver.getAttributeFieldIdOfField(fieldId);
      if (attributeName.equals(
          this.symbolResolver.getAttributeNameFromAttributeField(attributeFieldId))) {
        this.stack.peek().addField(attributeFieldId);
      }
    } catch (SymbolResolutionException noAttributeField) {
      // The field is not known, or has no field for its attribute: it is the only one read.
    }
  }

  /**
   * Gives the field that the first field reference in a sub-expression reads: the field written,
   * or the field that a linked field property after it names, as in
   * {@code BT-00-Text:justificationCode}, which reads the justification code field.
   *
   * @param tree a sub-expression
   * @return the field read, or nothing if the sub-expression has no field reference, or if the
   *         field is unknown, has no such linked field or is followed by a linked field property
   *         that the translation rejects
   */
  private Optional<String> firstFieldReadIn(final ParseTree tree) {
    final Optional<String> fieldId = firstFieldIdOf(tree);
    final LinkedFieldReferenceContext reference = firstLinkedFieldReferenceIn(tree);
    if (fieldId.isEmpty() || reference == null || reference.linkedFieldProperty() == null
        || this.symbolResolver == null
        || !fieldId.get().equals(reference.simpleFieldReference().fieldId.getText())) {
      return fieldId;
    }
    final PrivacySetting setting = privacySettingOf(reference.linkedFieldProperty());
    if (setting == null) {
      return Optional.empty();
    }
    try {
      return Optional.ofNullable(this.symbolResolver.getPrivacySettingOfField(fieldId.get(),
          setting));
    } catch (SymbolResolutionException unknownField) {
      return Optional.empty();
    }
  }

  /**
   * @param tree a sub-expression
   * @return the first reference to a field in it, or {@code null}
   */
  private static LinkedFieldReferenceContext firstLinkedFieldReferenceIn(final ParseTree tree) {
    if (tree instanceof LinkedFieldReferenceContext) {
      return (LinkedFieldReferenceContext) tree;
    }
    for (int i = 0; i < tree.getChildCount(); i++) {
      final LinkedFieldReferenceContext reference = firstLinkedFieldReferenceIn(tree.getChild(i));
      if (reference != null) {
        return reference;
      }
    }
    return null;
  }

  /**
   * @param tree a sub-expression
   * @return the first field identifier written in it, if any
   */
  private static Optional<String> firstFieldIdOf(final ParseTree tree) {
    if (tree instanceof TerminalNode) {
      final TerminalNode terminal = (TerminalNode) tree;
      return terminal.getSymbol().getType() == EfxParser.FieldId
          ? Optional.of(terminal.getText())
          : Optional.empty();
    }
    for (int i = 0; i < tree.getChildCount(); i++) {
      final Optional<String> fieldId = firstFieldIdOf(tree.getChild(i));
      if (fieldId.isPresent()) {
        return fieldId;
      }
    }
    return Optional.empty();
  }

  // #endregion Listener methods
}
