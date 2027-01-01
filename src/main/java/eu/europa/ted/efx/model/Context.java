/*
 * Copyright 2022 European Union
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
package eu.europa.ted.efx.model;

import java.util.ArrayList;
import java.util.List;

import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement;
import eu.europa.ted.efx.model.expressions.PathExpression;
import eu.europa.ted.efx.model.identifiers.Variable;

/**
 * Used to store an evaluation context.
 * 
 * The context is stored both as an absolute and a relative path. The object also preserves the
 * symbol that was used to create the context as well as the type of that symbol (field or node).
 * 
 * This class is declared as abstract because it is only meant to be instantiated through its two
 * subclasses {@link FieldContext} and {@link NodeContext}. This makes instantiation more readable
 * and adds type safety at compile-time.
 */
public abstract class Context {

  /**
   * Instantiate this class to create a context from a field identifier.
   */
  public static class FieldContext extends Context {

    private FieldContext(List<DataElement> fields, List<String> properties, String type,
        PathExpression absolute, PathExpression relative, Variable variable) {
      super(fields, properties, type, absolute, relative, variable);
    }

    public FieldContext(final String fieldId, final PathExpression absolutePath,
        final PathExpression relativePath, final Variable variable) {
      super(fieldId, absolutePath, relativePath, variable);
    }

    public FieldContext(final String fieldId, final PathExpression absolutePath,
        final PathExpression relativePath) {
      super(fieldId, absolutePath, relativePath);
    }

    public FieldContext(final String fieldId, final PathExpression absolutePath,
        final Variable variable) {
      super(fieldId, absolutePath, variable);
    }

    public FieldContext(final String fieldId, final PathExpression absolutePath) {
      super(fieldId, absolutePath);
    }
  }

  /**
   * Instantiate this class to create a context from a node identifier.
   */
  public static class NodeContext extends Context {

    private NodeContext(List<DataElement> fields, List<String> properties, String type,
        PathExpression absolute, PathExpression relative, Variable variable) {
      super(fields, properties, type, absolute, relative, variable);
    }

    public NodeContext(final String nodeId, final PathExpression absolutePath,
        final PathExpression relativePath) {
      super(nodeId, absolutePath, relativePath);
    }

    public NodeContext(final String nodeId, final PathExpression absolutePath, final Variable variable) {
      super(nodeId, absolutePath, variable);
    }

    public NodeContext(final String nodeId, final PathExpression absolutePath) {
      super(nodeId, absolutePath);
    }
  }

  private final List<DataElement> fieldNotation;
  private final PathExpression absolutePath;
  private final PathExpression relativePath;
  private final Variable variable;
  private final List<String> entityNotation;
  private final String narrowedEntityType;
  private final Reads reads = new Reads();

  protected Context(final String symbol, final PathExpression absolutePath,
      final PathExpression relativePath, final Variable variable) {
    this.variable = variable;
    this.entityNotation = null;
    this.narrowedEntityType = null;
    this.fieldNotation = List.of(this instanceof NodeContext ? DataElement.node(symbol) : DataElement.field(symbol));
    this.absolutePath = absolutePath;
    this.relativePath = relativePath == null ? absolutePath : relativePath;
  }

  protected Context(final String symbol, final PathExpression absolutePath,
      final PathExpression relativePath) {
    this(symbol, absolutePath, relativePath, null);
  }

  protected Context(final String symbol, final PathExpression absolutePath,
      final Variable variable) {
    this(symbol, absolutePath, absolutePath, variable);
  }

  protected Context(final String symbol, final PathExpression absolutePath) {
    this(symbol, absolutePath, absolutePath);
  }

  public boolean isFieldContext() {
    return this instanceof FieldContext;
  }

  public boolean isNodeContext() {
    return this instanceof NodeContext;
  }

  public Variable variable() {
    return variable;
  }

  /** A field or node in EFX, before a target-language address is requested. */
  public static Context of(List<DataElement> fields, List<String> properties) {
    return of(fields, properties, null);
  }

  public static Context of(List<DataElement> fields, List<String> properties, String type) {
    return switch (fields.getLast().kind()) {
      case FIELD -> new FieldContext(fields, properties, type, null, null, null);
      case NODE -> new NodeContext(fields, properties, type, null, null, null);
    };
  }

  private Context(List<DataElement> fields, List<String> properties, String type,
      PathExpression absolute, PathExpression relative, Variable variable) {
    this.fieldNotation = List.copyOf(fields);
    this.entityNotation = properties == null ? null : List.copyOf(properties);
    this.narrowedEntityType = type;
    this.absolutePath = absolute;
    this.relativePath = relative == null ? absolute : relative;
    this.variable = variable;
  }

  /** Give this context its translated addresses without losing the source of the selection. */
  public Context withPaths(PathExpression absolute, PathExpression relative, Variable variable) {
    return switch (this.element().kind()) {
      case FIELD -> new FieldContext(this.fieldNotation, this.entityNotation,
          this.narrowedEntityType, absolute, relative, variable);
      case NODE -> new NodeContext(this.fieldNotation, this.entityNotation,
          this.narrowedEntityType, absolute, relative, variable);
    };
  }

  /** Select the attribute or linked field of the same occurrences. */
  public Context withField(String id, List<String> properties) {
    var fields = new ArrayList<>(this.fieldNotation);
    fields.set(fields.size() - 1, DataElement.field(id));
    return of(fields, properties);
  }

  /**
   * @return the field and node IDs in the order the reference follows them
   */
  public List<DataElement> fieldNotation() {
    return this.fieldNotation;
  }

  /**
   * @return the parts of the corresponding reference in entity notation, or {@code null}
   *         if the field or node does not identify a unique path
   */
  public List<String> entityNotation() {
    return this.entityNotation;
  }

  /**
   * A type filter can change which properties the translator can use while the XML node
   * stays the same. For example, {@code Organisation[is BuyerOrganisation]} selects
   * organisations for which the translator can resolve {@code .isGroupLead}.
   *
   * @return the more specific entity type, or {@code null} if no narrowing was needed
   */
  public String narrowedEntityType() {
    return this.narrowedEntityType;
  }

  /**
   * Records the result of a type filter without changing the path to the selected node.
   *
   * @param entityType the entity type established by the filter, or {@code null} if the
   *        path already identifies the type
   * @return a new context for resolving properties of the selected entity type
   * @throws IllegalStateException if the context identifies a field
   */
  public Context withEntityType(String entityType) {
    if (!this.isNodeContext()) {
      throw new IllegalStateException("Only a node can be filtered by business entity.");
    }
    return new NodeContext(this.fieldNotation, this.entityNotation, entityType, this.absolutePath,
        this.relativePath, this.variable);
  }

  /**
   * Gets the [field or node] identifier that was used to create this context.
   * 
   * @return the [field or node] identifier that was used to create this context.
   */
  public String symbol() {
    return this.element().id();
  }

  /** The context already establishes which kind of symbol was selected. */
  public DataElement element() {
    return this.fieldNotation.getLast();
  }

  /**
   * The absolute path of the context is needed when we want to create a new context relative to
   * this one.
   * 
   * @return the absolute path of the context.
   */
  public PathExpression absolutePath() {
    return absolutePath;
  }

  /**
   * Gets the relative path of the context.
   * 
   * @return the relative path of the context.
   */
  public PathExpression relativePath() {
    return relativePath;
  }

  /**
   * @return the reads made while this context is the current one
   */
  public Reads reads() {
    return this.reads;
  }
}
