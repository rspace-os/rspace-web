package com.researchspace.api.v1.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.web.util.UriComponentsBuilder;

/** Records showing the same icon must share its URL so the browser fetches it once. */
public class ApiSampleInfoIconLinkTest {

  private static final UriComponentsBuilder BASE_URL =
      UriComponentsBuilder.fromHttpUrl("http://localhost:8080/api/inventory/v1");

  @Test
  public void samplesWithoutTemplateAndSameIconShareIconLink() {
    ApiSampleInfo first = sample(1L, null);
    ApiSampleInfo second = sample(2L, null);

    first.buildAndAddInventoryRecordLinks(BASE_URL);
    second.buildAndAddInventoryRecordLinks(BASE_URL);

    assertEquals(linkOf(first, ApiLinkItem.ICON_REL), linkOf(second, ApiLinkItem.ICON_REL));
    assertEquals(
        linkOf(first, ApiLinkItem.THUMBNAIL_REL), linkOf(second, ApiLinkItem.THUMBNAIL_REL));
  }

  @Test
  public void samplesFromSameTemplateShareIconLinkWithTemplatePath() {
    ApiSampleInfo first = sample(1L, 50L);
    ApiSampleInfo second = sample(2L, 50L);

    first.buildAndAddInventoryRecordLinks(BASE_URL);
    second.buildAndAddInventoryRecordLinks(BASE_URL);

    assertEquals(linkOf(first, ApiLinkItem.ICON_REL), linkOf(second, ApiLinkItem.ICON_REL));
    assertThat(linkOf(first, ApiLinkItem.ICON_REL)).contains("/sampleTemplates/50/icon/");
  }

  @Test
  public void templateIconLinkUsesTemplateOwnId() {
    ApiSampleInfo template = sample(50L, null);
    template.setTemplate(true);

    template.buildAndAddInventoryRecordLinks(BASE_URL);

    assertThat(linkOf(template, ApiLinkItem.ICON_REL)).contains("/sampleTemplates/50/icon/");
  }

  /** Same order as the controllers: the manager clears the view, then links are built. */
  @Test
  public void publicViewHasNoIconLink() {
    ApiSampleInfo sample = sample(1L, 50L);
    assertTrue(sample.isPublicReadItem());

    sample.clearPropertiesForPublicView();
    sample.buildAndAddInventoryRecordLinks(BASE_URL);
    sample.removeImageLinksForLimitedView();

    assertThat(sample.getLinks()).noneMatch(l -> ApiLinkItem.ICON_REL.equals(l.getRel()));
    assertThat(sample.getLinks()).noneMatch(l -> l.getLink().contains("/sampleTemplates/50/"));
  }

  @Test
  public void instrumentsWithoutTemplateAndSameIconShareIconLink() {
    ApiInstrumentEntityInfo first = instrument(1L);
    ApiInstrumentEntityInfo second = instrument(2L);

    first.buildAndAddInventoryRecordLinks(BASE_URL);
    second.buildAndAddInventoryRecordLinks(BASE_URL);

    assertEquals(linkOf(first, ApiLinkItem.ICON_REL), linkOf(second, ApiLinkItem.ICON_REL));
    assertEquals(
        linkOf(first, ApiLinkItem.THUMBNAIL_REL), linkOf(second, ApiLinkItem.THUMBNAIL_REL));
  }

  private ApiSampleInfo sample(Long id, Long templateId) {
    ApiSampleInfo sample = new ApiSampleInfo();
    sample.setId(id);
    sample.setIconId(-1L);
    sample.setTemplateId(templateId);
    return sample;
  }

  private ApiInstrumentEntityInfo instrument(Long id) {
    ApiInstrumentEntityInfo instrument = new ApiInstrumentEntityInfo();
    instrument.setId(id);
    instrument.setIconId(-1L);
    return instrument;
  }

  private String linkOf(ApiInventoryRecordInfo rec, String rel) {
    return rec.getLinks().stream()
        .filter(l -> rel.equals(l.getRel()))
        .map(ApiLinkItem::getLink)
        .findFirst()
        .orElseThrow();
  }
}
