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
package eu.europa.ted.efx.model.references;

import java.util.ArrayList;
import java.util.List;

/**
 * A property in the SDK's Notice composition. The symbol resolver uses an absolute
 * name such as "notice.lots.identifier". The list contains the property names below
 * the root, in this case "lots" and "identifier".
 */
public final class PropertyPath {
  private static final String ROOT = "notice";
  public static final PropertyPath NOTICE = new PropertyPath(ROOT, List.of());

  private final String notation;
  private final List<String> names;

  private PropertyPath(String notation, List<String> names) {
    this.notation = notation;
    this.names = names;
  }

  /**
   * Builds a path from an absolute name such as "notice.lots.identifier".
   * @throws IllegalArgumentException if the name is null, relative or contains an invalid property name
   */
  public static PropertyPath fromString(String notation) {
    if (ROOT.equals(notation)) {
      return NOTICE;
    }
    if (notation == null || !notation.startsWith(ROOT + ".")) {
      throw new IllegalArgumentException("Expected an absolute SDK property path: " + notation);
    }
    var names = List.of(notation.substring(ROOT.length() + 1).split("\\.", -1));
    names.forEach(PropertyPath::requireName);
    return new PropertyPath(notation, names);
  }

  /**
   * Builds a path from the property names below the Notice. An empty list denotes the Notice itself.
   * @throws IllegalArgumentException if the list is null or contains a null or invalid property name
   */
  public static PropertyPath fromList(List<String> names) {
    if (names == null) {
      throw new IllegalArgumentException("Missing SDK property names");
    }
    if (names.isEmpty()) {
      return NOTICE;
    }
    names.forEach(PropertyPath::requireName);
    var properties = List.copyOf(names);
    return new PropertyPath(ROOT + "." + String.join(".", properties), properties);
  }

  private static void requireName(String name) {
    if (name == null || name.isBlank() || name.indexOf('.') >= 0 || name.indexOf(':') >= 0 || name.indexOf('@') >= 0) {
      throw new IllegalArgumentException("Invalid SDK property name: " + name);
    }
  }

  public String asString() {
    return this.notation;
  }

  public List<String> asList() {
    return this.names;
  }

  /** @return the enclosing path, or null for the Notice itself */
  public PropertyPath getParent() {
    if (this.names.isEmpty()) {
      return null;
    }
    return this.names.size() == 1 ? NOTICE
        : new PropertyPath(this.notation.substring(0, this.notation.lastIndexOf('.')), this.names.subList(0, this.names.size() - 1));
  }

  /** @return the final property name, or null for the Notice itself */
  public String getPropertyName() {
    return this.names.isEmpty() ? null : this.names.getLast();
  }

  public PropertyPath child(String name) {
    requireName(name);
    var path = new ArrayList<String>(this.names.size() + 1);
    path.addAll(this.names);
    path.add(name);
    return new PropertyPath(this.notation + "." + name, List.copyOf(path));
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof PropertyPath path && this.notation.equals(path.notation);
  }

  @Override
  public int hashCode() {
    return this.notation.hashCode();
  }

  @Override
  public String toString() {
    return this.notation;
  }
}
