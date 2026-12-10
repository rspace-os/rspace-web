package com.researchspace.service.archive;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * RSDEV-2011: {@code <tx:method name="importArchive" propagation="SUPPORTS"/>} binds by method name
 * on every bean the shared {@code txAdvice} advises. Only {@link ArchiveImporterManager} may have
 * an {@code importArchive} method, or another bean would silently lose its transaction.
 */
class ArchiveImportTransactionRuleTest {

  private static final String RULE = "importArchive";

  /** The type patterns of the advisors that use txAdvice in applicationContext-service.xml. */
  private static final Pattern TX_ADVISED_TYPE =
      Pattern.compile(
          "(.*\\.)?service(\\.archive|\\.inventory|\\.fieldmark)?\\.[^.$]*Manager"
              + "|(.*\\.)?search\\.SearchManager"
              + "|(.*\\.)?service\\.[^.$]*Validator"
              + "|(.*\\.)?BaseRecordAdapter");

  @Test
  void onlyArchiveImporterManagerHasAMethodTheSupportsRuleMatches() throws Exception {
    MetadataReaderFactory readers = new CachingMetadataReaderFactory();
    Set<String> matched = new TreeSet<>();
    for (Resource resource :
        new PathMatchingResourcePatternResolver()
            .getResources("classpath*:com/researchspace/**/*.class")) {
      String className = readers.getMetadataReader(resource).getClassMetadata().getClassName();
      if (TX_ADVISED_TYPE.matcher(className).matches()
          && hasMethodNamed(Class.forName(className, false, getClass().getClassLoader()), RULE)) {
        matched.add(className);
      }
    }
    assertEquals(Set.of(ArchiveImporterManager.class.getName()), matched);
  }

  @Test
  void productionAndTestContextsDeclareTheRule() throws Exception {
    for (Path context :
        Set.of(
            Path.of("src/main/resources/applicationContext-service.xml"),
            Path.of("src/test/resources/applicationContext-test-service.xml"))) {
      assertEquals("SUPPORTS", txAdvicePropagation(context, RULE), context.toString());
    }
  }

  private static boolean hasMethodNamed(Class<?> type, String name) {
    return Arrays.stream(type.getMethods()).map(Method::getName).anyMatch(name::equals);
  }

  private static String txAdvicePropagation(Path context, String methodName) throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    NodeList advices =
        factory.newDocumentBuilder().parse(context.toFile()).getElementsByTagNameNS("*", "advice");
    for (int i = 0; i < advices.getLength(); i++) {
      Element advice = (Element) advices.item(i);
      if ("txAdvice".equals(advice.getAttribute("id"))) {
        NodeList methods = advice.getElementsByTagNameNS("*", "method");
        for (int j = 0; j < methods.getLength(); j++) {
          Element method = (Element) methods.item(j);
          if (methodName.equals(method.getAttribute("name"))) {
            return method.getAttribute("propagation");
          }
        }
      }
    }
    return null;
  }
}
