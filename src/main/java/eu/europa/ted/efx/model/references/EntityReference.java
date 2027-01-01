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
import java.util.Arrays;
import java.util.List;

/**
 * An EFX entity reference and the context from which it is evaluated.
 * A linked field and an attribute each have their own place in the path. For example,
 * {@code .lotReference:identifier@schemeName} has the parts {@code lotReference},
 * {@code :identifier} and {@code @schemeName}. The SDK property name is always unchanged.
 */
public record EntityReference(List<String> context, List<String> path) {
  public static final String IDENTIFIER = ":identifier";

  public EntityReference {
    context = parts(context);
    path = parts(path);
  }

  /** Accept a qualified name supplied as a single string by a caller or a label asset. */
  public static List<String> parts(List<String> names) {
    for (var name : names) {
      if (name.indexOf(':', 1) >= 0 || name.indexOf('@', 1) >= 0) {
        return names.stream().flatMap(n -> Arrays.stream(n.split("(?=[:@])"))).toList();
      }
    }
    return List.copyOf(names);
  }

  /** A capitalised first component names an entity anchor. */
  public static boolean anchored(List<String> path) {
    return !path.isEmpty() && entityName(path.getFirst());
  }

  /** An entity name denotes an anchor at the start of a path or an owner after a dot. */
  public static boolean entityName(String name) {
    return !name.isEmpty() && Character.isUpperCase(name.charAt(0));
  }

  public static List<String> concatenate(List<String> context, List<String> members) {
    if (members.isEmpty()) {
      return context;
    }
    var names = new ArrayList<>(context);
    names.addAll(members);
    return List.copyOf(names);
  }

  public static List<String> withAttribute(List<String> path, String name) {
    return concatenate(path, List.of("@" + name));
  }

  /** Count the members in EFX. A linked field or attribute qualifies the preceding member. */
  public static int memberCount(List<String> names) {
    int count = 0;
    for (var name : names) {
      if (count == 0 || !name.startsWith(":") && !name.startsWith("@")) {
        count++;
      }
    }
    return count;
  }

  /** Render the EFX punctuation only when writing a reference. */
  public static String spelling(List<String> names) {
    var text = new StringBuilder();
    for (var name : names) {
      if (!text.isEmpty() && !name.startsWith(":") && !name.startsWith("@")) {
        text.append('.');
      }
      text.append(name);
    }
    return text.toString();
  }
}
