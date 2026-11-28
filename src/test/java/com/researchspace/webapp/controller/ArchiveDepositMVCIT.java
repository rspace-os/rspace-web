package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.Constants;
import com.researchspace.model.User;
import com.researchspace.model.core.RecordType;
import com.researchspace.model.dtos.ExportSelection;
import com.researchspace.model.dtos.export.ExportArchiveDialogConfigDTO;
import com.researchspace.model.dtos.export.ExportArchiveDialogConfigDTO.ArchiveDialogConfig;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.repository.RepoDepositConfig;
import com.researchspace.model.repository.RepoDepositMeta;
import com.researchspace.model.repository.RepositoryTestFactory;
import java.util.Arrays;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

public class ArchiveDepositMVCIT extends MVCTestBase {

  ObjectMapper jsonWriter;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    jsonWriter = new ObjectMapper();
  }

  @AfterEach
  public void tearDown() throws Exception {
    super.tearDown();
  }

  @Test
  public void validateRepoConfig() throws Exception {
    User user = createAndSaveUser(getRandomAlphabeticString("user"), Constants.USER_ROLE);
    initUsers(user);
    logoutAndLoginAs(user);

    ExportSelection exportSelection = new ExportSelection();
    exportSelection.setExportIds(ids(2));
    exportSelection.setExportTypes(types(ExportController.maxIdsToProcess));
    exportSelection.setExportNames(names(ExportController.maxIdsToProcess));

    ArchiveDialogConfig archiveDialogConfig = new ArchiveDialogConfig();
    archiveDialogConfig.setArchiveType("html");
    archiveDialogConfig.setMaxLinkLevel(3);
    archiveDialogConfig.setDescription("abc");

    RepoDepositMeta meta = RepositoryTestFactory.createAValidRepoDepositMeta();
    RepoDepositConfig repoCfg = new RepoDepositConfig();
    repoCfg.setMeta(meta);
    meta.setDescription("xxxxxxxxxxxx");
    Long appSetId = 1L;
    repoCfg.setRepoCfg(appSetId);
    repoCfg.setDepositToRepository(true);

    ExportArchiveDialogConfigDTO exportArchiveConfig = new ExportArchiveDialogConfigDTO();
    exportArchiveConfig.setExportSelection(exportSelection);
    exportArchiveConfig.setExportConfig(archiveDialogConfig);
    exportArchiveConfig.setRepositoryConfig(repoCfg);

    // empty title will return error
    String json = jsonWriter.writeValueAsString(exportArchiveConfig);
    MvcResult result =
        mockMvc
            .perform(
                post("/export/ajax/exportArchive")
                    .content(json)
                    .contentType(APPLICATION_JSON)
                    .principal(user::getUsername))
            .andReturn();
    assertNotEquals(
        ExportController.SUBMITTED_SUCCESS_MSG, result.getResponse().getContentAsString());
  }

  /*
   * The export dialog builds this request from the Repository step's answers
   * (buildRepositoryConfig.ts). It must pass binding and validation, so the
   * first error is the unknown repository configuration.
   */
  @Test
  public void repositoryRequestBuiltByTheExportDialogPassesValidation() throws Exception {
    User user = createInitAndLoginAnyUser();
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(user, "any text");
    String json =
        """
        {
          "exportSelection": {
            "type": "selection",
            "exportTypes": ["NORMAL"],
            "exportNames": ["doc"],
            "exportIds": ["%d"]
          },
          "exportConfig": {
            "maxLinkLevel": 1, "archiveType": "xml", "description": "", "allVersions": false
          },
          "repositoryConfig": {
            "repoChoice": 1,
            "appName": "app.dataverse",
            "depositToRepository": true,
            "repoCfg": "999",
            "selectedDMPs": [],
            "meta": {
              "title": "Survey data",
              "description": "Survey description",
              "subject": "Chemistry",
              "licenseName": "CC-BY",
              "licenseUrl": "https://creativecommons.org/licenses/by/4.0/",
              "authors": [{"uniqueName": "Ada Lovelace", "email": "ada@example.com", "type": "Author"}],
              "contacts": [{"uniqueName": "Ada Lovelace", "email": "ada@example.com", "type": "Contact"}],
              "publish": false,
              "otherProperties": {"metadataLanguage": "fr"},
              "tags": [{
                "value": "BT-20 cell",
                "vocabulary": "test",
                "uri": "http://purl.obolibrary.org/obo/BTO_0001466",
                "version": "1"
              }]
            },
            "exportToRaid": false
          },
          "nfsConfig": {"excludedFileExtensions": "", "includeNfsFiles": false, "maxFileSizeInMB": 50}
        }
        """
            .formatted(doc.getId());

    MvcResult result =
        mockMvc
            .perform(
                post("/export/ajax/exportArchive")
                    .content(json)
                    .contentType(APPLICATION_JSON)
                    .principal(user::getUsername))
            .andExpect(status().isBadRequest())
            .andReturn();
    assertThat(result.getResponse().getContentAsString())
        .contains("Repository configuration with ID \"999\" could not be found.");
  }

  String[] names(int size) {
    String[] tooManyNames = new String[size];
    Arrays.fill(tooManyNames, "name");
    return tooManyNames;
  }

  String[] types(int size) {
    String[] tooManyTypes = new String[size];
    Arrays.fill(tooManyTypes, RecordType.NORMAL.name());
    return tooManyTypes;
  }

  Long[] ids(int size) {
    Long[] tooMany = new Long[size];
    Arrays.fill(tooMany, 1L);
    return tooMany;
  }
}
