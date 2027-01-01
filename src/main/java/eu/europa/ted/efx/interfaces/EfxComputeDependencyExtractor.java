package eu.europa.ted.efx.interfaces;

import java.util.Set;

/**
 * Defines the API of an EFX compute dependency extractor.
 *
 * Includes the fields and codelists read by the expression. Node dependencies are
 * the repeatable groups on each path, including a selected node if it repeats.
 */
public interface EfxComputeDependencyExtractor {

  /**
   * Extracts the fields, nodes and codelists needed by the expression. Adding or removing a
   * repeatable group can affect the result even when the expression only names a field inside it.
   *
   * @param expression A string containing the EFX single expression to analyse.
   * @return An unmodifiable set of field, node and codelist identifiers on which the expression depends.
   */
  Set<String> extractDependencies(final String expression);
}
