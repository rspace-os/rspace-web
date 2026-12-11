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
  private static final Long DEFAULT_ICON_ID = -1L;
  private static final Long CUSTOM_ICON_ID = 7L;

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
    ApiSampleInfo first = sample(1L, 50L, CUSTOM_ICON_ID);
    ApiSampleInfo second = sample(2L, 50L, CUSTOM_ICON_ID);

    first.buildAndAddInventoryRecordLinks(BASE_URL);
    second.buildAndAddInventoryRecordLinks(BASE_URL);

    assertEquals(linkOf(first, ApiLinkItem.ICON_REL), linkOf(second, ApiLinkItem.ICON_REL));
    assertThat(linkOf(first, ApiLinkItem.ICON_REL)).contains("/sampleTemplates/50/icon/");
  }

  @Test
  public void defaultIconSharesOneLinkAcrossTemplates() {
    ApiSampleInfo fromOneTemplate = sample(1L, 50L);
    ApiSampleInfo fromAnotherTemplate = sample(2L, 60L);
    ApiSampleInfo template = sample(70L, null);
    template.setTemplate(true);

    fromOneTemplate.buildAndAddInventoryRecordLinks(BASE_URL);
    fromAnotherTemplate.buildAndAddInventoryRecordLinks(BASE_URL);
    template.buildAndAddInventoryRecordLinks(BASE_URL);

    String defaultIconLink = linkOf(fromOneTemplate, ApiLinkItem.ICON_REL);
    assertThat(defaultIconLink).endsWith("/sampleTemplates/0/icon/-1");
    assertEquals(defaultIconLink, linkOf(fromAnotherTemplate, ApiLinkItem.ICON_REL));
    assertEquals(defaultIconLink, linkOf(template, ApiLinkItem.ICON_REL));
  }

  @Test
  public void templateIconLinkUsesTemplateOwnId() {
    ApiSampleInfo template = sample(50L, null, CUSTOM_ICON_ID);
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
    ApiInstrumentEntityInfo first = instrument(1L, null);
    ApiInstrumentEntityInfo second = instrument(2L, null);

    first.buildAndAddInventoryRecordLinks(BASE_URL);
    second.buildAndAddInventoryRecordLinks(BASE_URL);

    assertEquals(linkOf(first, ApiLinkItem.ICON_REL), linkOf(second, ApiLinkItem.ICON_REL));
    assertEquals(
        linkOf(first, ApiLinkItem.THUMBNAIL_REL), linkOf(second, ApiLinkItem.THUMBNAIL_REL));
  }

  @Test
  public void instrumentDefaultIconSharesOneLinkAcrossTemplates() {
    ApiInstrumentEntityInfo fromOneTemplate = instrument(1L, 50L);
    ApiInstrumentEntityInfo fromAnotherTemplate = instrument(2L, 60L);

    fromOneTemplate.buildAndAddInventoryRecordLinks(BASE_URL);
    fromAnotherTemplate.buildAndAddInventoryRecordLinks(BASE_URL);

    assertThat(linkOf(fromOneTemplate, ApiLinkItem.ICON_REL))
        .endsWith("/instrumentTemplates/0/icon/-1");
    assertEquals(
        linkOf(fromOneTemplate, ApiLinkItem.ICON_REL),
        linkOf(fromAnotherTemplate, ApiLinkItem.ICON_REL));
  }

  private ApiSampleInfo sample(Long id, Long templateId) {
    return sample(id, templateId, DEFAULT_ICON_ID);
  }

  private ApiSampleInfo sample(Long id, Long templateId, Long iconId) {
    ApiSampleInfo sample = new ApiSampleInfo();
    sample.setId(id);
    sample.setIconId(iconId);
    sample.setTemplateId(templateId);
    return sample;
  }

  private ApiInstrumentEntityInfo instrument(Long id, Long templateId) {
    ApiInstrumentEntityInfo instrument = new ApiInstrumentEntityInfo();
    instrument.setId(id);
    instrument.setIconId(DEFAULT_ICON_ID);
    instrument.setTemplateId(templateId);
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
