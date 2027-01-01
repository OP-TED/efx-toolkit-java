package eu.europa.ted.efx.interfaces;

import java.io.IOException;
import java.nio.file.Path;

import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.model.dependencies.DependencyGraph;

/**
 * Defines the API of an EFX validation dependency extractor.
 *
 * Extracts validation dependencies in both directions. Node dependencies are the repeatable
 * groups on each path read by the rule, including the path to a semantic assertion's subject.
 * A field or node can be a validation target even when it is excluded from its own dependencies.
 */
public interface EfxValidationDependencyExtractor {

  /**
   * Extracts a dependency graph from the given EFX rules string.
   *
   * @param rules A string containing EFX validation rules.
   * @return A {@link DependencyGraph} mapping each rule's target to its dependencies.
   * @throws SymbolResolutionException if a field, node or entity reference cannot be resolved.
   */
  DependencyGraph extractDependencyGraph(final String rules);

  /**
   * Extracts a dependency graph from an EFX rules file.
   *
   * @param pathname The path to the EFX rules file.
   * @return A {@link DependencyGraph} mapping each rule's target to its dependencies.
   * @throws SymbolResolutionException if a field, node or entity reference cannot be resolved.
   * @throws IOException If the file cannot be read.
   */
  DependencyGraph extractDependencyGraph(final Path pathname) throws IOException;
}
