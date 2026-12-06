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
package eu.europa.ted.efx.model.templates;

import java.util.List;

import eu.europa.ted.efx.interfaces.MarkupGenerator;
import eu.europa.ted.efx.interfaces.TranslatorContext;

/**
 * The non-disclosure information of fields that can be withheld from publication: what a line that
 * names these fields after MASKED displays in the place of its content when any of them is masked.
 */
public class NonDisclosureInformationContentTemplateFragment extends ContentTemplateFragment {

  private final List<FieldPrivacy> privacies;

  /**
   * @param privacies the privacy of each field, in the order the line names them
   */
  public NonDisclosureInformationContentTemplateFragment(final List<FieldPrivacy> privacies) {
    this.privacies = List.copyOf(privacies);
  }

  @Override
  public Markup render(MarkupGenerator markupGenerator, TranslatorContext translatorContext) {
    return markupGenerator.renderNonDisclosureInformation(this.privacies, translatorContext);
  }
}
