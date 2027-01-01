package eu.europa.ted.efx.component;

import eu.europa.ted.eforms.sdk.SdkVersion;
import eu.europa.ted.eforms.sdk.component.SdkComponentFactory;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.efx.interfaces.EfxExpressionRewriter;
import eu.europa.ted.efx.interfaces.EfxRulesRewriter;
import eu.europa.ted.efx.interfaces.EfxTemplateRewriter;
import eu.europa.ted.efx.interfaces.EfxExpressionTranslator;
import eu.europa.ted.efx.interfaces.EfxRulesTranslator;
import eu.europa.ted.efx.interfaces.EfxTemplateTranslator;
import eu.europa.ted.efx.interfaces.MarkupGenerator;
import eu.europa.ted.efx.interfaces.ScriptGenerator;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.TranslatorDependencyFactory;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.interfaces.EfxComputeDependencyExtractor;
import eu.europa.ted.efx.interfaces.EfxValidationDependencyExtractor;
import eu.europa.ted.efx.interfaces.ValidatorGenerator;

public class EfxTranslatorFactory extends SdkComponentFactory {
  public static final EfxTranslatorFactory INSTANCE = new EfxTranslatorFactory();

  private EfxTranslatorFactory() {
    super();
  }

  public static EfxExpressionTranslator getEfxExpressionTranslator(final String sdkVersion,
      final TranslatorDependencyFactory factory, TranslatorOptions options) throws InstantiationException {
    return getEfxExpressionTranslator(sdkVersion, "", factory, options);
  }

  public static EfxExpressionTranslator getEfxExpressionTranslator(final String sdkVersion,
      final String qualifier, final TranslatorDependencyFactory factory, TranslatorOptions options)
      throws InstantiationException {

    SymbolResolver symbolResolver = factory.createSymbolResolver(sdkVersion, qualifier);
    ScriptGenerator scriptGenerator = factory.createScriptGenerator(sdkVersion, qualifier, options);

    return EfxTranslatorFactory.INSTANCE.getComponentImpl(new SdkVersion(sdkVersion),
        SdkComponentType.EFX_EXPRESSION_TRANSLATOR, qualifier, EfxExpressionTranslator.class,
        symbolResolver, scriptGenerator, factory.createErrorListener());
  }

  public static EfxTemplateTranslator getEfxTemplateTranslator(final String sdkVersion,
      final TranslatorDependencyFactory factory, TranslatorOptions options) throws InstantiationException {
    return getEfxTemplateTranslator(sdkVersion, "", factory, options);
  }

  public static EfxTemplateTranslator getEfxTemplateTranslator(final String sdkVersion,
      final String qualifier, final TranslatorDependencyFactory factory, TranslatorOptions options)
      throws InstantiationException {

    MarkupGenerator markupGenerator = factory.createMarkupGenerator(sdkVersion, qualifier, options);
    SymbolResolver symbolResolver = factory.createSymbolResolver(sdkVersion, qualifier);
    ScriptGenerator scriptGenerator = factory.createScriptGenerator(sdkVersion, qualifier, options);

    return EfxTranslatorFactory.INSTANCE.getComponentImpl(new SdkVersion(sdkVersion),
        SdkComponentType.EFX_TEMPLATE_TRANSLATOR, qualifier, EfxTemplateTranslator.class,
        markupGenerator, symbolResolver, scriptGenerator, factory.createErrorListener());
  }

  public static EfxRulesTranslator getEfxRulesTranslator(final String sdkVersion,
      final TranslatorDependencyFactory factory, TranslatorOptions options) throws InstantiationException {
    return getEfxRulesTranslator(sdkVersion, "", factory, options);
  }

  public static EfxRulesTranslator getEfxRulesTranslator(final String sdkVersion,
      final String qualifier, final TranslatorDependencyFactory factory, TranslatorOptions options)
      throws InstantiationException {

    ValidatorGenerator validatorGenerator = factory.createValidatorGenerator(sdkVersion, qualifier, options);
    SymbolResolver symbolResolver = factory.createSymbolResolver(sdkVersion, qualifier);
    ScriptGenerator scriptGenerator = factory.createScriptGenerator(sdkVersion, qualifier, options);

    return EfxTranslatorFactory.INSTANCE.getComponentImpl(new SdkVersion(sdkVersion),
        SdkComponentType.EFX_RULES_TRANSLATOR, qualifier, EfxRulesTranslator.class,
        validatorGenerator, symbolResolver, scriptGenerator, factory.createErrorListener());
  }

  /**
   * Choose the default expression rewriter for this SDK.
   *
   * @param sdkVersion the SDK version used to resolve references
   * @param factory supplies the SDK symbols and error listener
   * @return the expression rewriter for this SDK
   * @throws UnsupportedOperationException if the SDK has no default expression rewriter
   * @throws InstantiationException if the registered component cannot be created
   */
  public static EfxExpressionRewriter getEfxExpressionRewriter(String sdkVersion,
      TranslatorDependencyFactory factory) throws InstantiationException {
    return getEfxExpressionRewriter(sdkVersion, "", factory);
  }

  /**
   * Choose an expression rewriter independently of the translator.
   *
   * @param sdkVersion the SDK version used to resolve references
   * @param qualifier the component variant, or an empty string for the default
   * @param factory supplies the SDK symbols and error listener
   * @return the expression rewriter for this SDK
   * @throws IllegalArgumentException if the qualifier is null or the named variant is unavailable
   * @throws UnsupportedOperationException if the SDK has no default expression rewriter
   * @throws InstantiationException if the registered component cannot be created
   */
  public static EfxExpressionRewriter getEfxExpressionRewriter(String sdkVersion, String qualifier,
      TranslatorDependencyFactory factory) throws InstantiationException {
    var type = SdkComponentType.EFX_EXPRESSION_REWRITER;
    var version = rewriterVersion(sdkVersion, type, qualifier);
    return INSTANCE.getComponentImpl(version, type, qualifier, EfxExpressionRewriter.class,
        factory.createSymbolResolver(sdkVersion, qualifier),
        factory.createErrorListener());
  }

  /**
   * Choose the default rules rewriter for this SDK.
   *
   * @param sdkVersion the SDK version used to resolve references
   * @param factory supplies the SDK symbols, script generator and error listener
   * @param options settings for the script generator and included files
   * @return the rules rewriter for this SDK
   * @throws UnsupportedOperationException if the SDK has no default rules rewriter
   * @throws InstantiationException if the registered component cannot be created
   */
  public static EfxRulesRewriter getEfxRulesRewriter(String sdkVersion,
      TranslatorDependencyFactory factory, TranslatorOptions options) throws InstantiationException {
    return getEfxRulesRewriter(sdkVersion, "", factory, options);
  }

  /**
   * Choose a rules rewriter independently of the translator.
   *
   * @param sdkVersion the SDK version used to resolve references
   * @param qualifier the component variant, or an empty string for the default
   * @param factory supplies the SDK symbols, script generator and error listener
   * @param options settings for the script generator and included files
   * @return the rules rewriter for this SDK
   * @throws IllegalArgumentException if the qualifier is null or the named variant is unavailable
   * @throws UnsupportedOperationException if the SDK has no default rules rewriter
   * @throws InstantiationException if the registered component cannot be created
   */
  public static EfxRulesRewriter getEfxRulesRewriter(String sdkVersion, String qualifier,
      TranslatorDependencyFactory factory, TranslatorOptions options) throws InstantiationException {
    var type = SdkComponentType.EFX_RULES_REWRITER;
    var version = rewriterVersion(sdkVersion, type, qualifier);
    return INSTANCE.getComponentImpl(version, type, qualifier, EfxRulesRewriter.class,
        factory.createSymbolResolver(sdkVersion, qualifier),
        factory.createScriptGenerator(sdkVersion, qualifier, options),
        factory.createErrorListener(), options);
  }

  /**
   * Choose the default template rewriter for this SDK.
   *
   * @param sdkVersion the SDK version used to resolve references
   * @param factory supplies the SDK symbols, script generator and error listener
   * @param options settings for the script generator and included files
   * @return the template rewriter for this SDK
   * @throws UnsupportedOperationException if the SDK has no default template rewriter
   * @throws InstantiationException if the registered component cannot be created
   */
  public static EfxTemplateRewriter getEfxTemplateRewriter(String sdkVersion,
      TranslatorDependencyFactory factory, TranslatorOptions options) throws InstantiationException {
    return getEfxTemplateRewriter(sdkVersion, "", factory, options);
  }

  /**
   * Choose a template rewriter independently of the translator.
   *
   * @param sdkVersion the SDK version used to resolve references
   * @param qualifier the component variant, or an empty string for the default
   * @param factory supplies the SDK symbols, script generator and error listener
   * @param options settings for the script generator and included files
   * @return the template rewriter for this SDK
   * @throws IllegalArgumentException if the qualifier is null or the named variant is unavailable
   * @throws UnsupportedOperationException if the SDK has no default template rewriter
   * @throws InstantiationException if the registered component cannot be created
   */
  public static EfxTemplateRewriter getEfxTemplateRewriter(String sdkVersion, String qualifier,
      TranslatorDependencyFactory factory, TranslatorOptions options) throws InstantiationException {
    var type = SdkComponentType.EFX_TEMPLATE_REWRITER;
    var version = rewriterVersion(sdkVersion, type, qualifier);
    return INSTANCE.getComponentImpl(version, type, qualifier, EfxTemplateRewriter.class,
        factory.createSymbolResolver(sdkVersion, qualifier),
        factory.createScriptGenerator(sdkVersion, qualifier, options),
        factory.createErrorListener(), options);
  }

  private static SdkVersion rewriterVersion(String sdkVersion, SdkComponentType type, String qualifier) {
    var version = new SdkVersion(sdkVersion);
    if (qualifier == null) {
      throw new IllegalArgumentException("Use an empty qualifier for the default rewriter.");
    }
    if (INSTANCE.isSupported(version, type, qualifier)) {
      return version;
    }
    if (qualifier.isEmpty()) {
      throw new UnsupportedOperationException("No " + type + " is registered for SDK " + sdkVersion + ".");
    }
    throw new IllegalArgumentException("No " + type + " is registered for SDK " + sdkVersion
        + " and qualifier '" + qualifier + "'.");
  }

  public static EfxComputeDependencyExtractor getEfxComputeDependencyExtractor(final String sdkVersion,
      final TranslatorDependencyFactory factory) throws InstantiationException {
    return getEfxComputeDependencyExtractor(sdkVersion, "", factory);
  }

  public static EfxComputeDependencyExtractor getEfxComputeDependencyExtractor(final String sdkVersion,
      final String qualifier, final TranslatorDependencyFactory factory)
      throws InstantiationException {

    SymbolResolver symbolResolver = factory.createSymbolResolver(sdkVersion, qualifier);

    return EfxTranslatorFactory.INSTANCE.getComponentImpl(new SdkVersion(sdkVersion),
        SdkComponentType.EFX_COMPUTE_DEPENDENCY_EXTRACTOR, qualifier, EfxComputeDependencyExtractor.class,
        symbolResolver, factory.createErrorListener());
  }

  public static EfxValidationDependencyExtractor getEfxValidationDependencyExtractor(final String sdkVersion,
      final TranslatorDependencyFactory factory) throws InstantiationException {
    return getEfxValidationDependencyExtractor(sdkVersion, "", factory);
  }

  public static EfxValidationDependencyExtractor getEfxValidationDependencyExtractor(final String sdkVersion,
      final String qualifier, final TranslatorDependencyFactory factory)
      throws InstantiationException {

    SymbolResolver symbolResolver = factory.createSymbolResolver(sdkVersion, qualifier);

    return EfxTranslatorFactory.INSTANCE.getComponentImpl(new SdkVersion(sdkVersion),
        SdkComponentType.EFX_VALIDATION_DEPENDENCY_EXTRACTOR, qualifier, EfxValidationDependencyExtractor.class,
        symbolResolver, factory.createErrorListener());
  }
}
