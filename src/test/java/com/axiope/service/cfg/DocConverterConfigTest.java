package com.axiope.service.cfg;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.document.importer.ExternalFileImporter;
import com.researchspace.document.importer.MSWordImporter;
import com.researchspace.document.importer.RSpaceDocumentCreator;
import com.researchspace.documentconversion.spi.CompositeDocumentConvertor;
import com.researchspace.documentconversion.spi.ConversionResult;
import com.researchspace.documentconversion.spi.ConvertibleFile;
import com.researchspace.documentconversion.spi.DocumentConversionService;
import com.researchspace.service.FolderManager;
import com.researchspace.service.LicenseService;
import com.researchspace.service.impl.DummyConversionService;
import com.researchspace.service.impl.license.NoCheckLicenseService;
import com.researchspace.testutils.WithSpringContext;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;

/**
 * This test class tests how different deployment property settings affect the connfiguration of
 * DocumentConverterService.
 *
 * <p>Nested classes give each scenario its own class-level Spring configuration.
 *
 * <p>When running these tests, although we're using 'prod' profile, the Aspose classes aren't
 * present on the classpath during a unit test run, so even if
 * cfg.embeddedAsposeDocumentConversionService() is called, we'll just get the DummyConverter back.
 * This is fine, we just want to test here the conditions under which it is called.
 */
public class DocConverterConfigTest {

  @Configuration
  @Profile(
      "docconverter") // needs to  define its own profile so that it doesn't pollute configuration
  // of other tests
  public static class DocConverterProdConfigTSS extends DocConverterProdConfig {
    // needed for Spring

    @Mock RSpaceDocumentCreator docCreator;
    @Mock FolderManager folderManager;

    public DocConverterProdConfigTSS() {}

    boolean isExecutable(String pathToAspose) {
      return true;
    }

    private void initMocks() {
      MockitoAnnotations.openMocks(this);
    }

    @Bean
    RSpaceDocumentCreator rSpaceDocumentCreator() {
      initMocks();
      return docCreator;
    }

    @Bean
    LicenseService licenseService() {
      return new NoCheckLicenseService();
    }

    @Bean
    FolderManager folderManager() {
      initMocks();
      return folderManager;
    }

    @Bean
    ExternalFileImporter externalWordFileImporter() {
      MSWordImporter msWordImporter = new MSWordImporter(compositeDocumentConverter());
      msWordImporter.setFolderMgr(folderManager());
      return msWordImporter;
    }

    // see http://blog.codeleak.pl/2015/09/placeholders-support-in-value.html, needed
    // so that unused properties are set to null.
    @Bean
    public static PropertySourcesPlaceholderConfigurer placeholderConfigurer() {
      PropertySourcesPlaceholderConfigurer props = new PropertySourcesPlaceholderConfigurer();
      props.setIgnoreUnresolvablePlaceholders(true);
      return props;
    }
  }

  /** This TSS makes sure that isExecutable is <code>false</code> for an aspose executable path */
  @Configuration
  @Profile("docconverter")
  public static class DocConverterProdConfigTSSNonExecutableAsposePathTSS
      extends DocConverterProdConfigTSS {
    // needed for Spring

    public DocConverterProdConfigTSSNonExecutableAsposePathTSS() {}

    boolean isExecutable(String pathToAspose) {
      return false;
    }
  }

  /*
   * Base test class for common class-level configuration.
   * We  configure 2 @Configuration classes, so we don't have to wire up the whole application
   * to test the logic in the configuration class.
   */
  @ContextConfiguration(classes = {DocConverterProdConfigTSS.class, DocConverterBaseConfig.class})
  @ActiveProfiles(profiles = {"prod", "docconverter"})
  @TestPropertySource(properties = {"aspose.app="})
  @WithSpringContext
  public static class TestBase {
    @Autowired DocConverterProdConfig cfg;

    List<DocumentConversionService> getConverterList() {
      CompositeDocumentConvertor docConverter =
          (CompositeDocumentConvertor) cfg.compositeDocumentConverter();
      List<DocumentConversionService> delegates = docConverter.getDelegates();
      return delegates;
    }
  }

  @Nested
  public class EmbeddedNotUsedTest extends TestBase {
    // no aspose.app application path property set by default, so null converter should be set.
    @Test
    public void testEmbeddedConfig() {
      List<DocumentConversionService> delegates = getConverterList();
      assertThat(delegates).hasSize(2);
      assertThat(delegates).contains(cfg.nullService());
    }
  }

  // any file that exists in project should work OK here.
  //  aspose.app application path property IS set , so application converter should be set.
  @Nested
  @TestPropertySource(
      properties = {
        "aspose.app=src/test/resources/TestResources/file.sh",
        "aspose.license=src/test/resources/TestResources/file.sh"
      })
  public class AppTest extends TestBase {
    @Test
    public void testAppConfig() {
      List<DocumentConversionService> delegates = getConverterList();
      assertThat(delegates).hasSize(2);
      assertNotNull(cfg, "cfg is null");
      assertThat(delegates).contains(cfg.asyncConverterService());
      assertThat(delegates).doesNotContain(cfg.nullService());
    }
  }

  // any file that exists in project should work OK here.
  //  aspose.app application path property IS set , so application converter should be set.
  @Nested
  @TestPropertySource(
      properties = {"aspose.app=src/test/resources/TestResources/file.sh", "aspose.license="})
  public class NoopAddedIfNoAsposeLicense extends TestBase {
    @Test
    public void testAppConfig() {
      List<DocumentConversionService> delegates = getConverterList();
      assertThat(delegates).hasSize(2);
      assertNotNull(cfg, "cfg is null");
      assertThat(delegates).doesNotContain(cfg.asyncConverterService());
      assertThat(delegates).contains(cfg.nullService());
    }
  }

  // if web app url is set, this overrides aspose-app properties
  @Nested
  @TestPropertySource(
      properties = {
        "aspose.app=src/test/resources/TestResources/file.sh",
        "aspose.license=src/test/resources/TestResources/file.sh",
        "aspose.web.url=http://something.com"
      })
  public class WebappConverterIfURLSet extends TestBase {
    @Test
    public void testAppConfig() {
      List<DocumentConversionService> delegates = getConverterList();
      assertThat(delegates).hasSize(2);
      assertNotNull(cfg, "cfg is null");

      assertThat(delegates).doesNotContain(cfg.asyncConverterService());
      assertThat(delegates).doesNotContain(cfg.nullService());
      assertThat(delegates).contains(cfg.asposeWebAppService());
    }
  }

  @Nested
  @TestPropertySource(
      properties = {
        "aspose.use.dummy.converter=true",
        "sample.pdf=src/test/resources/exampleDoc.pdf",
        "sample.png=src/test/resources/Picture1.png"
      })
  public class DummyConverterReturnsSampleFiles extends TestBase {
    @Test
    public void testDummyConfig() throws IOException {
      List<DocumentConversionService> delegates = getConverterList();
      assertThat(delegates).hasSize(2);
      DocumentConversionService dummy = delegates.get(1);
      assertInstanceOf(DummyConversionService.class, dummy);
      assertTrue(dummy.convert(null, "html").isSuccessful());
      assertTrue(dummy.convert(null, "png").isSuccessful());
      assertTrue(dummy.supportsConversion(new ConvertibleFile(new File("export.html")), "docx"));
      ConversionResult docx = dummy.convert(null, "docx");
      assertTrue(docx.isSuccessful());
      try (ZipFile zip = new ZipFile(docx.getConverted())) {
        assertNotNull(zip.getEntry("word/document.xml"));
      }
    }
  }

  @Nested
  @TestPropertySource(
      properties = {
        "aspose.use.dummy.converter=true",
        "sample.pdf=src/test/resources/exampleDoc.pdf"
      })
  public class NoopAddedIfDummyConverterSamplesMissing extends TestBase {
    @Test
    public void testDummyConfig() {
      List<DocumentConversionService> delegates = getConverterList();
      assertThat(delegates).hasSize(2);
      assertThat(delegates).contains(cfg.nullService());
    }
  }

  // here we simulate the aspose jar not being executable
  @TestPropertySource(properties = {"aspose.app=somepathToApp.jar"})
  @ContextConfiguration(
      inheritLocations = false,
      classes = {
        DocConverterProdConfigTSSNonExecutableAsposePathTSS.class,
        DocConverterBaseConfig.class
      })
  @Nested
  @ActiveProfiles(profiles = "prod")
  public class AppConverterNotSetIfNoExecutableFileFound extends TestBase {
    @Test
    public void testAppConfig() {
      List<DocumentConversionService> delegates = getConverterList();
      assertThat(delegates).hasSize(2);
      assertNotNull(cfg, "cfg is null");
      // is not added, embedded is used as a fallback
      assertThat(delegates).doesNotContain(cfg.asyncConverterService());
    }
  }
}
