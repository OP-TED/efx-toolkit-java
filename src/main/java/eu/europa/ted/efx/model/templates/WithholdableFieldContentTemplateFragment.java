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

import eu.europa.ted.efx.interfaces.MarkupGenerator;
import eu.europa.ted.efx.interfaces.TranslatorContext;

/**
 * What a template displays for a field that can be withheld from publication, with the privacy of
 * the field: an expression block that displays the value of such a field, read directly, or a label
 * block that displays the label of its value, as {@code #value} does.
 */
public class WithholdableFieldContentTemplateFragment extends ContentTemplateFragment {

  private final ContentTemplateFragment fragment;
  private final FieldPrivacy privacy;

  public WithholdableFieldContentTemplateFragment(ContentTemplateFragment fragment,
      FieldPrivacy privacy) {
    this.fragment = fragment;
    this.privacy = privacy;
  }

  @Override
  public Markup render(MarkupGenerator markupGenerator, TranslatorContext translatorContext) {
    return markupGenerator.renderWithholdableField(
        this.fragment.render(markupGenerator, translatorContext), this.privacy, translatorContext);
  }
}
