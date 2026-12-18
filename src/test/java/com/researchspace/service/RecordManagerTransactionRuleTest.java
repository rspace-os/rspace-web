package com.researchspace.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.model.User;
import com.researchspace.service.impl.RecordManagerImpl;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.annotation.Transactional;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Pins the rollback rule of {@link RecordManager#saveFieldContentsAndDocument}: {@link
 * DocumentAlreadyEditedException} is checked, so without the rule a late edit-lock conflict would
 * commit every field written before it. Both transaction interceptors on the bean need it: the
 * {@code txAdvice} entry (bound by method name, so a rename drops it silently) and the
 * {@code @Transactional} attribute.
 */
class RecordManagerTransactionRuleTest {

  private static final String METHOD = "saveFieldContentsAndDocument";

  @ParameterizedTest
  @ValueSource(
      strings = {
        "src/main/resources/applicationContext-service.xml",
        "src/test/resources/applicationContext-test-service.xml"
      })
  void txAdviceRollsBackForAnEditConflict(String context) throws Exception {
    assertEquals(
        DocumentAlreadyEditedException.class.getName(),
        txAdviceRollbackRules(Path.of(context)).get(METHOD));
  }

  @Test
  void transactionalAttributeRollsBackForAnEditConflict() throws Exception {
    RecordManager.class.getMethod(METHOD, long.class, Map.class, User.class);
    Transactional transactional =
        RecordManagerImpl.class
            .getMethod(METHOD, long.class, Map.class, User.class)
            .getAnnotation(Transactional.class);

    assertArrayEquals(
        new Class<?>[] {DocumentAlreadyEditedException.class}, transactional.rollbackFor());
  }

  private static Map<String, String> txAdviceRollbackRules(Path context) throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    Document document = factory.newDocumentBuilder().parse(context.toFile());
    NodeList advices = document.getElementsByTagNameNS("*", "advice");
    Map<String, String> rules = new LinkedHashMap<>();
    for (int i = 0; i < advices.getLength(); i++) {
      Element advice = (Element) advices.item(i);
      if ("txAdvice".equals(advice.getAttribute("id"))) {
        NodeList methods = advice.getElementsByTagNameNS("*", "method");
        for (int j = 0; j < methods.getLength(); j++) {
          Element method = (Element) methods.item(j);
          rules.put(method.getAttribute("name"), method.getAttribute("rollback-for"));
        }
      }
    }
    return rules;
  }
}
