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
package eu.europa.ted.efx.references;

import static eu.europa.ted.efx.interfaces.SymbolResolver.DataElement.field;
import static eu.europa.ted.efx.interfaces.SymbolResolver.DataElement.node;

import java.util.HashMap;
import java.util.Map;

import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement;
import eu.europa.ted.efx.interfaces.SymbolResolver.DataElement.Kind;

/**
 * Maps SDK fields and nodes to their positions in the XML structure. The tree includes
 * intermediate XML containers even when the SDK assigns them no node ID.
 *
 * Each business entity resolver builds only the branches it needs. If a position is
 * missing, the resolver cannot use that branch to prove that a shortcut is safe.
 */
final class DataElementTree {
  private static final class Vertex {
    final Vertex parent;
    final int depth;

    Vertex(Vertex parent) {
      this.parent = parent;
      this.depth = parent == null ? 0 : parent.depth + 1;
    }
  }

  private record Step(Vertex parent, int position) {}

  private final SymbolResolver symbols;
  private final Map<DataElement, Vertex> elements = new HashMap<>();
  private final Map<Step, Vertex> steps = new HashMap<>();

  DataElementTree(SymbolResolver symbols) {
    this.symbols = symbols;
  }

  private Vertex vertex(DataElement element) {
    if (!this.elements.containsKey(element)) {
      // A cycle cannot establish a location. Stop if a parent leads back here.
      this.elements.put(element, null);
      this.elements.put(element, this.locate(element));
    }
    return this.elements.get(element);
  }

  private Vertex locate(DataElement element) {
    var order = this.symbols.getSequenceOrder(element);
    if (order.isEmpty()) {
      return null;
    }
    var positions = order.get();
    if (positions.isEmpty()) {
      return element.equals(node(this.symbols.getRootNodeId())) ? new Vertex(null) : null;
    }

    boolean isField = element.kind() == Kind.FIELD;
    if (isField) {
      String owner = this.symbols.getFieldIdOfAttributeField(element.id());
      if (owner != null) {
        // An attribute belongs to one occurrence of the field and has no separate position.
        var base = this.vertex(field(owner));
        return base == null ? null : new Vertex(base);
      }
    }
    String parent = isField ? this.symbols.getParentNodeOfField(element.id())
        : this.symbols.getParentNodeOfNode(element.id());
    var current = parent == null ? null : this.vertex(node(parent));
    if (current == null) {
      return null;
    }
    for (var position : positions) {
      if (position == null || position < 1) {
        return null;
      }
      current = this.steps.computeIfAbsent(new Step(current, position), step -> new Vertex(step.parent()));
    }
    // A lot and a part occupy the same schema position. Keep the shared position
    // but give each declared element its own identity and its own children.
    return new Vertex(current);
  }

  boolean isDescendant(DataElement child, DataElement ancestor) {
    var from = this.vertex(child);
    var to = this.vertex(ancestor);
    if (from == null || to == null || from.depth <= to.depth) {
      return false;
    }
    while (from.depth > to.depth) {
      from = from.parent;
    }
    return from == to;
  }

  /** The direct route goes up to the nearest common container, then down to the target. */
  boolean passesThrough(DataElement source, DataElement intermediate, DataElement target) {
    var from = this.vertex(source);
    var via = this.vertex(intermediate);
    var to = this.vertex(target);
    if (from == null || via == null || to == null) {
      return false;
    }
    while (from != to) {
      if (from == via || to == via) {
        return true;
      }
      if (from.depth > to.depth) {
        from = from.parent;
      } else {
        to = to.parent;
      }
    }
    return from == via;
  }
}
