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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PropertyPathTest {

  @Test
  void bothRepresentationsIdentifyTheSameProperty() {
    var names = new ArrayList<>(List.of("result", "lotResults", "lotReference"));
    var fromList = PropertyPath.fromList(names);
    var fromString = PropertyPath.fromString("notice.result.lotResults.lotReference");
    names.clear();

    assertEquals(fromString, fromList);
    assertEquals("notice.result.lotResults.lotReference", fromList.asString());
    assertEquals(List.of("result", "lotResults", "lotReference"), fromString.asList());
    assertEquals("BT-13713-LotResult", Map.of(fromList, "BT-13713-LotResult").get(fromString));
    assertThrows(UnsupportedOperationException.class, () -> fromString.asList().clear());
    assertThrows(UnsupportedOperationException.class, () -> fromList.asList().clear());
  }

  @Test
  void parentsAndChildrenPreserveTheNoticeRoot() {
    var root = PropertyPath.NOTICE;
    assertEquals(root, PropertyPath.fromList(List.of()));
    assertEquals(root, PropertyPath.fromString("notice"));
    assertNull(root.getParent());
    assertNull(root.getPropertyName());

    var buyers = root.child("buyers");
    var self = PropertyPath.fromString("notice.buyers._self_");
    assertEquals("_self_", self.getPropertyName());
    assertEquals(self, buyers.child("_self_"));
    assertEquals(buyers, self.getParent());
    assertEquals(root, buyers.getParent());
  }

  @Test
  void bothFactoriesRejectInvalidNames() {
    for (var name : List.of("lots.identifier", "notice.", "notice..lots", "notice.lots.",
        "notice.lots.identifier@schemeName", "notice.result.lotResults.lotReference:identifier")) {
      assertThrows(IllegalArgumentException.class, () -> PropertyPath.fromString(name), name);
    }
    for (var name : List.of("", "lots.identifier", "identifier@schemeName", "lotReference:identifier")) {
      assertThrows(IllegalArgumentException.class, () -> PropertyPath.fromList(List.of(name)));
      assertThrows(IllegalArgumentException.class, () -> PropertyPath.NOTICE.child(name));
    }
  }

  @Test
  void bothFactoriesRejectNullInput() {
    assertThrows(IllegalArgumentException.class, () -> PropertyPath.fromString(null));
    assertThrows(IllegalArgumentException.class, () -> PropertyPath.fromList(null));
    assertThrows(IllegalArgumentException.class, () -> PropertyPath.fromList(Arrays.asList("lots", null)));
  }
}
