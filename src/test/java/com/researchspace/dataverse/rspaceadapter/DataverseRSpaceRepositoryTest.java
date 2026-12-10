package com.researchspace.dataverse.rspaceadapter;

import static com.researchspace.core.util.TransformerUtils.toList;
import static com.researchspace.repository.spi.SubmissionMetadata.IGSN_INVENTORY_LINKED_ITEMS;
import static com.researchspace.repository.spi.SubmissionMetadata.RAID_METADATA_PROPERTY;
import static org.apache.commons.io.FileUtils.listFiles;
import static org.apache.commons.io.filefilter.FileFilterUtils.directoryFileFilter;
import static org.apache.commons.io.filefilter.FileFilterUtils.fileFileFilter;
import static org.apache.commons.io.filefilter.FileFilterUtils.suffixFileFilter;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.core.util.ZipUtils;
import com.researchspace.dataverse.api.v1.DatasetOperations;
import com.researchspace.dataverse.api.v1.DataverseAPI;
import com.researchspace.dataverse.api.v1.DataverseOperations;
import com.researchspace.dataverse.entities.Dataset;
import com.researchspace.dataverse.entities.Identifier;
import com.researchspace.dataverse.entities.facade.DatasetAuthor;
import com.researchspace.dataverse.entities.facade.DatasetFacade;
import com.researchspace.dataverse.http.DataverseAPIImpl;
import com.researchspace.repository.spi.ExternalId;
import com.researchspace.repository.spi.IDepositor;
import com.researchspace.repository.spi.IdentifierScheme;
import com.researchspace.repository.spi.RepositoryConfig;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.SubmissionMetadata;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

@ExtendWith(MockitoExtension.class)
public class DataverseRSpaceRepositoryTest {

  private static final String ORCIDID = "orcidid1";
  protected static final String RAID_REFERENCE = "https://raid.org/10.12345/NICO26";
  protected static final String IGSN_ITEM_1 = "https://doi.org/10.82316/kfwc-xd82";
  protected static final String IGSN_ITEM_2 = "https://doi.org/10.82316/3fz7-mr43";
  DataverseRSpaceRepository adaptor;
  @Mock DataverseAPI api;
  @Mock DataverseOperations dvOps;
  @Mock DatasetOperations dsOps;
  @Mock IDepositor depositor;
  @Mock IDepositor author;
  @TempDir File tempFolder;
  File file = null;

  @BeforeEach
  public void setUp() {

    adaptor = new DataverseRSpaceRepository();
    adaptor.setDvAPI(api);
    adaptor.setMessages(new MessageSourceUtils(new JsonMessageSource()));
    file = new File("src/test/resources/anyfile.doc");
  }

  @AfterEach
  public void tearDown() {}

  @Test
  public void testSubmitDeposit() throws MalformedURLException {
    SubmissionMetadata metaData = createAMetaDataWithOrcidId();
    RepositoryConfig repoCfg = createARepConfig();
    when(api.getDataverseOperations()).thenReturn(dvOps);
    when(dvOps.createDataset(Mockito.any(DatasetFacade.class), Mockito.anyString()))
        .thenReturn(new Identifier());
    when(api.getDatasetOperations()).thenReturn(dsOps);
    Dataset ds = new Dataset();
    ds.setPersistentUrl(new URL("https://hdl.handle.net/21.T15999/DSDDEV/7ZYZT6"));

    when(dsOps.getDataset(Mockito.any(Identifier.class))).thenReturn(ds);
    RepositoryOperationResult result = adaptor.submitDeposit(depositor, file, metaData, repoCfg);
    assertTrue(result.isSucceeded());
  }

  @Test
  public void failedFileUploadFailsTheDeposit() throws MalformedURLException {
    stubDatasetCreation();
    when(dsOps.uploadNativeFile(
            Mockito.any(InputStream.class),
            Mockito.anyLong(),
            Mockito.any(),
            Mockito.any(Identifier.class),
            Mockito.anyString()))
        .thenThrow(
            new RestClientException("Error code returned 400 with message [upload refused]"));

    RepositoryOperationResult result =
        adaptor.submitDeposit(depositor, file, createAMetaDataWithOrcidId(), createARepConfig());

    assertFalse(result.isSucceeded());
    assertEquals(
        "Deposit to Dataverse failed: Error code returned 400 with message [upload refused]",
        result.getMessage());
    assertEquals(
        URIUtils.persistentIDToWebUrl(
            createARepConfig().getServerURL(),
            new URL("https://hdl.handle.net/21.T15999/DSDDEV/7ZYZT6"),
            null),
        result.getUrl());
  }

  @Test
  public void doubleZipIsDeletedAfterUpload() throws MalformedURLException {
    stubDatasetCreation();
    File export = new File("src/test/resources/HTMLExportWithAttachments.zip");

    RepositoryOperationResult result =
        adaptor.submitDeposit(depositor, export, createAMetaDataWithOrcidId(), createARepConfig());

    assertTrue(result.isSucceeded());
    ArgumentCaptor<String> uploadName = ArgumentCaptor.forClass(String.class);
    verify(dsOps)
        .uploadNativeFile(
            Mockito.any(InputStream.class),
            Mockito.anyLong(),
            Mockito.any(),
            Mockito.any(Identifier.class),
            uploadName.capture());
    assertThat(new File(FileUtils.getTempDirectory(), uploadName.getValue())).doesNotExist();
    assertThat(export).exists();
  }

  private void stubDatasetCreation() throws MalformedURLException {
    when(api.getDataverseOperations()).thenReturn(dvOps);
    when(dvOps.createDataset(Mockito.any(DatasetFacade.class), Mockito.anyString()))
        .thenReturn(new Identifier());
    when(api.getDatasetOperations()).thenReturn(dsOps);
    Dataset ds = new Dataset();
    ds.setPersistentUrl(new URL("https://hdl.handle.net/21.T15999/DSDDEV/7ZYZT6"));
    when(dsOps.getDataset(Mockito.any(Identifier.class))).thenReturn(ds);
  }

  @Test
  void rejectedRequestWithoutBodyExplainsTheLikelyCause() throws IOException {
    HttpServer dataverse = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    dataverse.createContext(
        "/",
        exchange -> {
          exchange.getRequestBody().readAllBytes();
          exchange.sendResponseHeaders(HttpStatus.UNAUTHORIZED.value(), -1);
          exchange.close();
        });
    dataverse.start();
    try {
      adaptor.setDvAPI(new DataverseAPIImpl());
      RepositoryConfig repoCfg =
          new RepositoryConfig(
              new URL("http://localhost:" + dataverse.getAddress().getPort()),
              "rejected-key",
              null,
              "repoName");

      RepositoryOperationResult result =
          adaptor.submitDeposit(depositor, file, createAMetaDataWithOrcidId(), repoCfg);

      assertFalse(result.isSucceeded());
      assertEquals(
          "Deposit to Dataverse failed: Dataverse refused the request without giving a reason."
              + " Check that the API key is valid and can add datasets to the dataverse.",
          result.getMessage());
    } finally {
      dataverse.stop(0);
    }
  }

  @Test
  void createDatasetNpeWithoutStackTraceIsTreatedAsRejection() throws MalformedURLException {
    NullPointerException withoutTrace = new NullPointerException();
    withoutTrace.setStackTrace(new StackTraceElement[0]);
    when(api.getDataverseOperations()).thenReturn(dvOps);
    // thenThrow would refill the stack trace; the JVM's preallocated NPE has none
    when(dvOps.createDataset(Mockito.any(DatasetFacade.class), Mockito.anyString()))
        .thenAnswer(
            invocation -> {
              throw withoutTrace;
            });

    RepositoryOperationResult result =
        adaptor.submitDeposit(depositor, file, createAMetaDataWithOrcidId(), createARepConfig());

    assertFalse(result.isSucceeded());
    assertThat(result.getMessage())
        .contains("Dataverse refused the request without giving a reason");
  }

  @Test
  void otherNullPointerExceptionsFromCreateDatasetAreRethrown() throws MalformedURLException {
    when(api.getDataverseOperations()).thenReturn(dvOps);
    when(dvOps.createDataset(Mockito.any(DatasetFacade.class), Mockito.anyString()))
        .thenThrow(new NullPointerException("not from handleError"));
    SubmissionMetadata metadata = createAMetaDataWithOrcidId();
    RepositoryConfig repoCfg = createARepConfig();

    assertThrows(
        NullPointerException.class,
        () -> adaptor.submitDeposit(depositor, file, metadata, repoCfg));
  }

  @Test
  void connectionFailureReasonIsNotShownToTheUser() throws MalformedURLException {
    adaptor.configure(createARepConfig());
    when(api.getDataverseOperations()).thenReturn(dvOps);
    when(dvOps.getDataverseById("repoName"))
        .thenThrow(
            new ResourceAccessException(
                "I/O error on GET request for \"https://internal.example\"",
                new IOException("refused")));

    RepositoryOperationResult result = adaptor.testConnection();

    assertFalse(result.isSucceeded());
    assertThat(result.getMessage())
        .contains("Ask your administrator")
        .doesNotContain("internal.example");
  }

  @Test
  public void buildDataset() {
    // check ORcid ID is set properly
    SubmissionMetadata metadata = createAMetaDataWithOrcidId();
    DatasetFacade facade = adaptor.buildDatasetToSubmit(metadata, "depositor");
    assertThat(facade.getAuthors())
        .extracting(DatasetAuthor::getAuthorIdentifier, DatasetAuthor::getAuthorIdentifierScheme)
        .containsExactly(tuple(ORCIDID, IdentifierScheme.ORCID.name()));
    assertEquals(RAID_REFERENCE, facade.getOtherReferences().get(0));
    assertEquals(IGSN_ITEM_1, facade.getRelatedMaterial().get(0));
    assertEquals(IGSN_ITEM_2, facade.getRelatedMaterial().get(1));
    assertEquals("depositor", facade.getDepositor());
  }

  @Test
  void planLinksFollowTheRaidInOtherReferences() {
    SubmissionMetadata metadata = createAMetaDataWithOrcidId();
    metadata.setDmpIdentifiers(
        List.of("https://doi.org/10.48321/D1X", "https://dmponline.dcc.ac.uk/api/v1/plans/12"));

    DatasetFacade facade = adaptor.buildDatasetToSubmit(metadata, "depositor");

    assertEquals(
        List.of(
            RAID_REFERENCE,
            "https://doi.org/10.48321/D1X",
            "https://dmponline.dcc.ac.uk/api/v1/plans/12"),
        facade.getOtherReferences());
  }

  @Test
  void planLinksAloneFillOtherReferences() {
    SubmissionMetadata metadata = createAMetaDataWithOrcidId();
    metadata.getOtherProperties().remove(RAID_METADATA_PROPERTY);
    metadata.setDmpIdentifiers(List.of("https://doi.org/10.48321/D1X"));

    DatasetFacade facade = adaptor.buildDatasetToSubmit(metadata, "depositor");

    assertEquals(List.of("https://doi.org/10.48321/D1X"), facade.getOtherReferences());
  }

  @Test
  void noPlanLinksLeavesOtherReferencesAsBefore() {
    SubmissionMetadata metadata = createAMetaDataWithOrcidId();
    metadata.getOtherProperties().remove(RAID_METADATA_PROPERTY);

    DatasetFacade facade = adaptor.buildDatasetToSubmit(metadata, "depositor");

    assertThat(facade.getOtherReferences()).isEmpty();
  }

  private RepositoryConfig createARepConfig() throws MalformedURLException {
    return new RepositoryConfig(new URL("https://any.com"), "id", null, "repoName");
  }

  private SubmissionMetadata createAMetaDataWithOrcidId() {
    List<ExternalId> ids = new ArrayList<>();
    ids.add(new ExternalId(IdentifierScheme.ORCID, ORCIDID));
    SubmissionMetadata md = new SubmissionMetadata();
    when(author.getEmail()).thenReturn("email@somewhere.com");
    when(author.getUniqueName()).thenReturn("anyone");
    when(author.getExternalIds()).thenReturn(ids);

    md.setAuthors(List.of(author));
    md.setContacts(List.of(author));
    md.setDescription("desc");
    md.setPublish(false);
    md.setSubjects(toList("subject"));
    md.setTitle("title");

    Map<String, String> otherPropertiesMap = new HashMap<>();
    otherPropertiesMap.put(RAID_METADATA_PROPERTY, RAID_REFERENCE);
    otherPropertiesMap.put(IGSN_INVENTORY_LINKED_ITEMS, IGSN_ITEM_1 + "," + IGSN_ITEM_2);
    md.setOtherProperties(otherPropertiesMap);
    return md;
  }

  @Test
  public void testDoubleZip() throws Exception {
    File originalZip = new File("src/test/resources/HTMLExportWithAttachments.zip");
    File dblZip = adaptor.generateDoubleZip(originalZip);
    assertEquals(
        PosixFilePermissions.fromString("rw-------"),
        Files.getPosixFilePermissions(dblZip.toPath()));
    ZipUtils.extractZip(dblZip, tempFolder);
    assertZipIsFlatListWithNoFolders();
    assertDoubleZipContainsInternalOriginalZip();
    final int expectedFileCountInOriginalExport = 10;
    assertEquals(
        expectedFileCountInOriginalExport, listFiles(tempFolder, fileFileFilter(), null).size());
  }

  private void assertDoubleZipContainsInternalOriginalZip() {
    assertEquals(1, listFiles(tempFolder, suffixFileFilter("zip"), null).size());
  }

  private void assertZipIsFlatListWithNoFolders() {
    assertEquals(0, listFiles(tempFolder, directoryFileFilter(), null).size());
  }
}
