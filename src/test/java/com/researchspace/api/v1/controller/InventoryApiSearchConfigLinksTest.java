package com.researchspace.api.v1.controller;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.api.v1.model.ApiInventorySearchResult;
import com.researchspace.api.v1.model.ApiLinkItem;
import java.net.URI;
import java.net.URLDecoder;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.web.util.UriComponentsBuilder;

class InventoryApiSearchConfigLinksTest {

  /** Tetramethylammonium: the '+' is a positive charge. */
  private static final String CHARGED_SMILES = "C[N+](C)(C)C";

  /** Query parameters as a servlet container reads them: form decoding, where '+' is a space. */
  private static Map<String, String> paramsAsServerReads(String link) {
    return Arrays.stream(URI.create(link).getRawQuery().split("&"))
        .map(pair -> pair.split("=", 2))
        .collect(
            Collectors.toMap(
                pair -> URLDecoder.decode(pair[0], UTF_8),
                pair -> pair.length > 1 ? URLDecoder.decode(pair[1], UTF_8) : ""));
  }

  @Test
  void everyNavigationLinkSendsBackTheChargedStructureUnchanged() {
    InventoryApiSearchConfig config = new InventoryApiSearchConfig();
    config.setChemQuery(CHARGED_SMILES);
    config.setChemSearchType("EXACT");
    ApiInventorySearchResult result = new ApiInventorySearchResult();
    result.setTotalHits(50L);
    result.setPageNumber(2);

    result.addNavigationLinks(
        UriComponentsBuilder.fromUriString("https://myrspace"),
        new InventoryApiPaginationCriteria(2, 10, null),
        config);

    List<ApiLinkItem> links = result.getLinks();
    assertThat(links)
        .extracting(ApiLinkItem::getRel)
        .contains(
            ApiLinkItem.SELF_REL,
            ApiLinkItem.PREV_REL,
            ApiLinkItem.FIRST_REL,
            ApiLinkItem.NEXT_REL,
            ApiLinkItem.LAST_REL);
    for (ApiLinkItem link : links) {
      Map<String, String> params = paramsAsServerReads(link.getLink());
      assertEquals(CHARGED_SMILES, params.get("chemQuery"), link.getRel());
      assertEquals("EXACT", params.get("chemSearchType"), link.getRel());
    }
  }
}
