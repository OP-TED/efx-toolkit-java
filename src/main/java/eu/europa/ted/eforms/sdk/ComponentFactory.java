package eu.europa.ted.eforms.sdk;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import eu.europa.ted.eforms.sdk.component.SdkComponentFactory;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.efx.interfaces.MarkupGenerator;
import eu.europa.ted.efx.interfaces.ScriptGenerator;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.interfaces.ValidatorGenerator;

public class ComponentFactory extends SdkComponentFactory {
  public static final ComponentFactory INSTANCE = new ComponentFactory();

  private ComponentFactory() {
    super();
  }

  private record ResolverKey(String sdkVersion, String qualifier, Path sdkRoot) {
    ResolverKey {
      sdkRoot = (sdkRoot == null ? SdkConstants.DEFAULT_SDK_ROOT : sdkRoot).toAbsolutePath().normalize();
    }
  }

  private static final Map<ResolverKey, SymbolResolver> instances = new HashMap<>();

  /**
   * Reuses the resolver for the same SDK version, qualifier and normalised absolute SDK root.
   *
   * @param sdkVersion Version of the SDK
   * @param sdkRootPath Root folder containing the SDK versions, or null for the default root
   * @return The resolver for this copy of the SDK.
   * @throws InstantiationException If the SDK version is not supported.
   */
  public static SymbolResolver getSymbolResolver(final String sdkVersion, final Path sdkRootPath)
      throws InstantiationException {
    return getSymbolResolver(sdkVersion, "", sdkRootPath);
  }

  /**
   * Reuses the resolver for the same SDK version, qualifier and normalised absolute SDK root.
   *
   * @param sdkVersion Version of the SDK
   * @param qualifier Qualifier to choose between several implementations
   * @param sdkRootPath Root folder containing the SDK versions, or null for the default root
   * @return The resolver for this copy of the SDK.
   * @throws InstantiationException If the SDK version is not supported.
   */
  public static synchronized SymbolResolver getSymbolResolver(final String sdkVersion, final String qualifier,
      final Path sdkRootPath) throws InstantiationException {
    ResolverKey key = new ResolverKey(sdkVersion, qualifier, sdkRootPath);

    // Check if already exists
    SymbolResolver existing = instances.get(key);
    if (existing != null) {
      return existing;
    }

    // Create new instance (this can throw InstantiationException)
    SymbolResolver newInstance =
        ComponentFactory.INSTANCE.getComponentImpl(new SdkVersion(sdkVersion),
        SdkComponentType.SYMBOL_RESOLVER, qualifier, SymbolResolver.class, sdkVersion, sdkRootPath);

    // Store and return
    instances.put(key, newInstance);
    return newInstance;
  }

  public static MarkupGenerator getMarkupGenerator(final String sdkVersion, TranslatorOptions options)
      throws InstantiationException {
    return getMarkupGenerator(sdkVersion, "", options);
  }

  public static MarkupGenerator getMarkupGenerator(final String sdkVersion, final String qualifier,
      TranslatorOptions options) throws InstantiationException {
    return ComponentFactory.INSTANCE.getComponentImpl(new SdkVersion(sdkVersion),
        SdkComponentType.MARKUP_GENERATOR, qualifier, MarkupGenerator.class, options);
  }

  public static ValidatorGenerator getValidatorGenerator(final String sdkVersion,
      TranslatorOptions options) throws InstantiationException {
    return getValidatorGenerator(sdkVersion, "", options);
  }

  public static ValidatorGenerator getValidatorGenerator(final String sdkVersion,
      final String qualifier, TranslatorOptions options) throws InstantiationException {
    return ComponentFactory.INSTANCE.getComponentImpl(new SdkVersion(sdkVersion),
        SdkComponentType.VALIDATOR_GENERATOR, qualifier, ValidatorGenerator.class,
        options);
  }

  public static ScriptGenerator getScriptGenerator(final String sdkVersion, TranslatorOptions options)
      throws InstantiationException {
    return getScriptGenerator(sdkVersion, "", options);
  }

  public static ScriptGenerator getScriptGenerator(final String sdkVersion, final String qualifier,
      TranslatorOptions options) throws InstantiationException {
    return ComponentFactory.INSTANCE.getComponentImpl(new SdkVersion(sdkVersion),
        SdkComponentType.SCRIPT_GENERATOR, qualifier, ScriptGenerator.class, options);
  }
}
