package com.researchspace.webapp.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** The shipped JavaMelody settings keep monitoring off and closed until an admin opts in. */
public class RSpaceMonitoringWebXmlTest {

  private static final Path WEB_XML = Path.of("src/main/webapp/WEB-INF/web.xml");

  private Element javamelodyFilter;
  private Map<String, String> initParams;

  @BeforeEach
  void setUp() throws Exception {
    Document webXml;
    try (InputStream in = Files.newInputStream(WEB_XML)) {
      webXml = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in);
    }
    NodeList filters = webXml.getElementsByTagName("filter");
    for (int i = 0; i < filters.getLength(); i++) {
      Element filter = (Element) filters.item(i);
      if ("javamelody".equals(childText(filter, "filter-name"))) {
        javamelodyFilter = filter;
      }
    }
    initParams = new HashMap<>();
    NodeList params = javamelodyFilter.getElementsByTagName("init-param");
    for (int i = 0; i < params.getLength(); i++) {
      Element param = (Element) params.item(i);
      initParams.put(childText(param, "param-name"), childText(param, "param-value"));
    }
  }

  @Test
  void javamelodyUsesTheFilterThatRefusesThePageWithoutALogin() {
    assertEquals(
        RSpaceMonitoringFilter.class.getName(), childText(javamelodyFilter, "filter-class"));
  }

  @Test
  void monitoringIsOffByDefault() {
    assertEquals("true", initParams.get("disabled"));
  }

  @Test
  void systemActionsAreOffByDefault() {
    assertEquals("false", initParams.get("system-actions-enabled"));
  }

  @Test
  void noLoginIsShipped() {
    assertFalse(initParams.containsKey("authorized-users"));
  }

  private static String childText(Element parent, String tag) {
    return parent.getElementsByTagName(tag).item(0).getTextContent().trim();
  }
}
