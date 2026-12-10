package com.researchspace.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * The authorisation cache rules depend on wiring that no Spring test can see for production: the
 * test context never loads {@code applicationContext-service.xml}. Without the listener every
 * transaction would load privately, and without the injections a realm or publisher would fail at
 * the first check instead of at startup.
 */
class AuthorizationCacheWiringTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "src/main/resources/applicationContext-service.xml",
        "src/test/resources/applicationContext-test-service.xml"
      })
  void transactionManagerNotifiesTheAuthorizationCache(String context) throws Exception {
    // other listeners may be registered alongside it
    assertThat(transactionExecutionListeners(Path.of(context)))
        .containsOnlyOnce("authorizationCacheVersions");
  }

  private static List<String> transactionExecutionListeners(Path context) throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    Document document = factory.newDocumentBuilder().parse(context.toFile());
    NodeList beans = document.getElementsByTagNameNS("*", "bean");
    List<String> listeners = new ArrayList<>();
    for (int i = 0; i < beans.getLength(); i++) {
      Element bean = (Element) beans.item(i);
      if (!"transactionManager".equals(bean.getAttribute("id"))) {
        continue;
      }
      NodeList properties = bean.getElementsByTagNameNS("*", "property");
      for (int j = 0; j < properties.getLength(); j++) {
        Element property = (Element) properties.item(j);
        if ("transactionExecutionListeners".equals(property.getAttribute("name"))) {
          NodeList refs = property.getElementsByTagNameNS("*", "ref");
          for (int k = 0; k < refs.getLength(); k++) {
            listeners.add(((Element) refs.item(k)).getAttribute("bean"));
          }
        }
      }
    }
    return listeners;
  }

  @Test
  void realmsAndPublisherRequireTheVersionService() throws Exception {
    assertTrue(
        RSpaceRealm.class
            .getDeclaredField("cacheVersions")
            .getAnnotation(Autowired.class)
            .required());
    assertTrue(
        PermissionUtils.class
            .getDeclaredMethod("setCacheVersions", AuthorizationCacheVersions.class)
            .getAnnotation(Autowired.class)
            .required());
  }
}
