package com.researchspace.model.comms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public class HTMLCleanerTest {

  HTMLCleaner rtu;

  @BeforeEach
  public void setUp() throws Exception {
    rtu = new HTMLCleaner();
  }

  @AfterEach
  public void tearDown() throws Exception {}

  @Test
  public void testCleanHTMLStrict() {

    String plain = "Plain text with no html";
    assertEquals(plain, rtu.cleanHTMLStrict(plain, true));
    String plainWithNewline = "Plain text \n with newline";
    assertThat(rtu.cleanHTMLStrict(plainWithNewline, true))
        .as(rtu.cleanHTMLStrict(plainWithNewline, true))
        .contains("<br>");

    String basicHTML = "Simple html <a href='http://www.google.com'>Google</a>";
    assertTrue(
        rtu.cleanHTMLStrict(basicHTML, true).contains("href=\"http://www.google.com\"")
            && rtu.cleanHTMLStrict(basicHTML, true).contains("Google")
            && rtu.cleanHTMLStrict(basicHTML, true).contains("rel=\"nofollow\""),
        rtu.cleanHTMLStrict(basicHTML, true));

    basicHTML = "Simple html <a href='http://www.google.com' target='_blank'>Google</a>";
    assertTrue(
        rtu.cleanHTMLStrict(basicHTML, true).contains("href=\"http://www.google.com\"")
            && rtu.cleanHTMLStrict(basicHTML, true).contains("Google")
            && rtu.cleanHTMLStrict(basicHTML, true).contains("rel=\"nofollow\"")
            && rtu.cleanHTMLStrict(basicHTML, true).contains("target=\"_blank\""),
        rtu.cleanHTMLStrict(basicHTML, true));

    String scriptHTML = "Simple html <script>alert(1);</script>";
    String processedscriptHTML = rtu.cleanHTMLStrict(scriptHTML, true);
    assertFalse(
        processedscriptHTML.contains("<script>") || processedscriptHTML.contains("alert(1)"),
        processedscriptHTML);

    String basicLink = "Simple link \nhttp://www.google.com ";
    String taggedhttp = rtu.cleanHTMLStrict(basicLink, true);
    String EXPECTED =
        "<a href='http://www.google.com' rel='nofollow' class='word-wrap' target='_blank'>";
    assertThat(taggedhttp).as(taggedhttp).contains(EXPECTED);

    String basicLink2 = "http://www.google.com google";
    String taggedhttp2 = rtu.cleanHTMLStrict(basicLink2, true);
    String EXPECTED2 =
        "<a href='http://www.google.com' rel='nofollow' class='word-wrap' target='_blank'>";
    assertThat(taggedhttp2).as(taggedhttp2).contains(EXPECTED2);

    String twoLinks = "http://www.google.com google http://www.bbc.co.uk bbc";
    String taggedtwoLinks = rtu.cleanHTMLStrict(twoLinks, true);
    String EXPECTED3 =
        "<a href='http://www.google.com' rel='nofollow' class='word-wrap' target='_blank'>";
    String EXPECTED4 =
        "<a href='http://www.bbc.co.uk' rel='nofollow' class='word-wrap' target='_blank'>";
    assertTrue(
        taggedtwoLinks.contains(EXPECTED3) && taggedtwoLinks.contains(EXPECTED4), taggedtwoLinks);

    String httpsLink = "Simple link https://www.google.com ";
    String taggedhttps = rtu.cleanHTMLStrict(httpsLink, true);
    EXPECTED = "<a href='https://www.google.com' rel='nofollow' class='word-wrap' target='_blank'>";
    assertThat(taggedhttps).as(taggedhttps).contains(EXPECTED);

    taggedhttps = rtu.cleanHTMLStrict(httpsLink, false);
    assertThat(taggedhttps).as(taggedhttps).doesNotContain(EXPECTED);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "see "})
  public void linkifiedUrlCannotAddAttributes(String prefix) {
    String msg =
        prefix + "http://x.org/'onmouseover='alert(1)'style='position:fixed;inset:0' please";
    String cleaned = rtu.cleanHTMLStrict(msg, true);

    for (Element el : Jsoup.parseBodyFragment(cleaned).body().select("*")) {
      for (Attribute attr : el.attributes()) {
        assertFalse(attr.getKey().startsWith("on"), cleaned);
        assertFalse(attr.getKey().equals("style"), cleaned);
      }
    }
  }
}
