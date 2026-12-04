package com.researchspace.figshare.rspaceadapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.figshare.api.Figshare;
import com.researchspace.repository.spi.IDepositor;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.SubmissionMetadata;
import com.researchspace.testutils.WithSpringContext;
import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;

@WithSpringContext
@ContextConfiguration(classes = {SpringTestConfig.class})
@ActiveProfiles("figshare-test")
@TestPropertySource(locations = "classpath:/deployments/dev/deployment.properties")
@EnabledIfSystemProperty(named = "figshare.realConnectionTests", matches = "true")
@Slf4j
public class FigshareRSpaceRepositoryRealConnectionTest {

  @Autowired FigshareRSpaceRepository repo;
  @Autowired private Figshare figshare;

  File zip = new File("src/test/resources/HTMLExportWithAttachments.zip");

  @BeforeEach
  public void setUp() throws Exception {}

  @AfterEach
  public void tearDown() throws Exception {}

  @Test
  public void testGetConfigurer() {
    assertNotNull(repo.getConfigurer());
    assertThat(repo.getConfigurer().getSubjects()).size().isGreaterThan(20);
  }

  @Test
  public void testAccount() {
    log.info(figshare.account().toString());
  }

  @Test
  public void testUploadZipHTMLArchive() {
    IDepositor depositor = new Depositor("x@y.com", "xxxxxx", Collections.emptyList());
    SubmissionMetadata metadata = new SubmissionMetadata();
    metadata.setAuthors(List.of(depositor));
    metadata.setContacts(List.of(depositor));
    metadata.setDescription("desc");
    metadata.setPublish(false);
    metadata.setSubjects(List.of("Algebra"));
    metadata.setTitle("title");
    metadata.setLicense(Optional.of(licenseUrl()));
    RepositoryOperationResult result = repo.submitDeposit(depositor, zip, metadata, null);
    assertTrue(result.isSucceeded());
    // this is the URL of the new deposit in Figshare
    assertNotNull(result.getUrl());
  }

  private URL licenseUrl() {
    try {
      return new URL("https://www.gnu.org/licenses/gpl-3.0.html");
    } catch (MalformedURLException e) {
      return null;
    }
  }
}
