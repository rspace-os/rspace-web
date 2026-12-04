package com.researchspace.dataverse.rspaceadapter;

import static com.researchspace.core.util.TransformerUtils.toList;
import static com.researchspace.dataverse.rspaceadapter.DataverseRSpaceRepositoryTest.IGSN_ITEM_1;
import static com.researchspace.dataverse.rspaceadapter.DataverseRSpaceRepositoryTest.IGSN_ITEM_2;
import static com.researchspace.dataverse.rspaceadapter.DataverseRSpaceRepositoryTest.RAID_REFERENCE;
import static com.researchspace.repository.spi.SubmissionMetadata.IGSN_INVENTORY_LINKED_ITEMS;
import static com.researchspace.repository.spi.SubmissionMetadata.RAID_METADATA_PROPERTY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.dataverse.api.v1.DataverseAPI;
import com.researchspace.repository.spi.ControlledVocabularyTerm;
import com.researchspace.repository.spi.ExternalId;
import com.researchspace.repository.spi.IDepositor;
import com.researchspace.repository.spi.LicenseDefs;
import com.researchspace.repository.spi.RepositoryConfig;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.SubmissionMetadata;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import java.io.File;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.TestPropertySource;

@DataverseSpringTest
@EnabledIfSystemProperty(named = "dataverse.realConnectionTests", matches = "true")
@TestPropertySource(locations = "classpath:/deployments/dev/deployment.properties")
public class DataverseRSpaceRepositoryRealConnectionTest {

  final String validSubject = "Law";

  private @Autowired DataverseAPI dvAPI;
  private @Autowired DataverseRepoConfigurer configurer;
  DataverseRSpaceRepository adapter;

  // alias and server URL from dataverse-test.properties, API key from deployment.properties
  @Value("${dataverseAlias}")
  protected String dataverseAlias;

  @Value("${dataverseServerURL}")
  protected String serverURL;

  @Value("${dataverse.realConnectionTest.apiKey}")
  protected String apiKey;

  File toDeposit = new File("src/test/resources/anyfile.doc");

  @BeforeEach
  public void setUp() {
    adapter = new DataverseRSpaceRepository();
    adapter.setDvAPI(dvAPI);
    adapter.setConfigurer(configurer);
    adapter.setMessages(new MessageSourceUtils(new JsonMessageSource()));
  }

  @AfterEach
  public void tearDown() {}

  @Test
  public void testConnection() throws MalformedURLException {
    RepositoryConfig cfg = createRepoConnectionCfg();
    adapter.configure(cfg);
    assertTrue(adapter.testConnection().isSucceeded());
  }

  private RepositoryConfig createRepoConnectionCfg() throws MalformedURLException {
    return new RepositoryConfig(new URL(serverURL), apiKey, null, dataverseAlias);
  }

  @lombok.Value
  static class Depositor implements IDepositor {

    String email, uniqueName;
    List<ExternalId> externalIds;
  }

  @Test
  public void testDeposit() throws MalformedURLException, URISyntaxException {
    RepositoryConfig cfg = createRepoConnectionCfg();

    SubmissionMetadata md = new SubmissionMetadata();
    IDepositor auth = new Depositor("a@b.com", "any", Collections.emptyList());
    md.setAuthors(toList(auth));
    md.setContacts(toList(auth));
    md.setDescription("desc (from DataverseRSpaceRepositoryRealConnectionTest)");
    md.setPublish(false);
    md.setTitle("Title");
    Map<String, String> otherPropertiesMap = new HashMap<>();
    otherPropertiesMap.put(RAID_METADATA_PROPERTY, RAID_REFERENCE);
    otherPropertiesMap.put(IGSN_INVENTORY_LINKED_ITEMS, IGSN_ITEM_1 + "," + IGSN_ITEM_2);
    md.setOtherProperties(otherPropertiesMap);

    md.setSubjects(toList(validSubject));

    md.setTerms(
        toList(
            ControlledVocabularyTerm.builder()
                .value("foo")
                .vocabulary("bar")
                .uri(new URI("https://www.example.com/foo"))
                .build()));
    // if Hungarian option is supported in dataverse metadata languages, uncomment line below
    // md.addProperty("metadataLanguage", "hu");
    md.setLicense(Optional.of(LicenseDefs.CC_0.getUrl()));
    md.setLicenseName(Optional.of(LicenseDefs.CC_0.getName()));
    RepositoryOperationResult result = adapter.submitDeposit(auth, toDeposit, md, cfg);
    assertTrue(result.isSucceeded());
  }

  @Test
  public void testGetSubjects() {
    assertEquals(14, adapter.getConfigurer().getSubjects().size());
  }

  @Test
  public void testConnectionFailure() throws MalformedURLException {
    RepositoryConfig cfg = new RepositoryConfig(new URL(serverURL), apiKey, null, "unknownRepo");
    adapter.configure(cfg);
    assertFalse(adapter.testConnection().isSucceeded());
  }
}
