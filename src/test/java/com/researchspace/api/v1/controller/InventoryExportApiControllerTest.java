package com.researchspace.api.v1.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import com.researchspace.api.v1.auth.ApiRuntimeException;
import com.researchspace.api.v1.controller.InventoryExportApiController.ApiInventoryExportSettingsPost;
import com.researchspace.api.v1.model.ApiExportJobResult;
import com.researchspace.api.v1.model.ApiJob;
import com.researchspace.api.v1.service.impl.ApiExportJobResultFactory;
import com.researchspace.model.User;
import com.researchspace.model.dtos.IControllerInputValidator;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.archive.IExportUtils;
import com.researchspace.service.archive.export.ArchiveNamingStrategy;
import com.researchspace.service.inventory.InventoryExportManager;
import com.researchspace.service.inventory.csvexport.CsvExportMode;
import com.researchspace.service.inventory.csvexport.InventoryExportFileCreator;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.JobExecution;
import org.springframework.test.util.ReflectionTestUtils;

/** The per-request staging folder for section files never outlives the request. */
@ExtendWith(MockitoExtension.class)
class InventoryExportApiControllerTest {

  private static final String ASSEMBLY_FOLDER = "RSpace-assembly";
  private static final String SINGLE_CSV_NAME = "RSpace-single";

  @Mock private InventoryExportManager exportManager;
  @Mock private ApiExportJobResultFactory exportJobResultFactory;
  @Mock private ArchiveNamingStrategy archiveNamingStrategy;
  @Mock private IExportUtils exportUtils;
  @Mock private IControllerInputValidator inputValidator;
  @Mock private IPropertyHolder properties;
  @InjectMocks private InventoryExportApiController controller;

  @TempDir private Path exportFolder;

  private final User user = new User("exporter");

  @BeforeEach
  void setUp() throws IOException {
    InventoryExportFileCreator fileCreator = new InventoryExportFileCreator();
    fileCreator.setArchiveNamingStrategy(archiveNamingStrategy);
    fileCreator.setExportUtils(exportUtils);
    fileCreator.setExportFolderLocation(exportFolder.toString());
    ReflectionTestUtils.setField(controller, "exportFileCreator", fileCreator);

    when(archiveNamingStrategy.generateArchiveName("CSV", "INVENTORY"))
        .thenReturn(ASSEMBLY_FOLDER, SINGLE_CSV_NAME);
    doAnswer(inv -> ((File) inv.getArgument(0)).mkdirs())
        .when(exportUtils)
        .createFolder(any(File.class));
  }

  private ApiInventoryExportSettingsPost settings(String resultFileType) {
    ApiInventoryExportSettingsPost settings = new ApiInventoryExportSettingsPost();
    settings.setUsernamesToExport(List.of("owner"));
    settings.setResultFileType(resultFileType);
    return settings;
  }

  private void managerWritesSections(String... contents) throws IOException {
    when(exportManager.exportUserItemsToCsvFiles(
            anyList(), eq(CsvExportMode.FULL), anyBoolean(), any(), anyString(), eq(user)))
        .thenAnswer(
            inv -> {
              File folder = inv.getArgument(3);
              String prefix = inv.getArgument(4);
              List<File> files = new ArrayList<>();
              for (int i = 0; i < contents.length; i++) {
                File section = new File(folder, prefix + "_section" + i + ".csv");
                Files.writeString(section.toPath(), contents[i], StandardCharsets.UTF_8);
                files.add(section);
              }
              return files;
            });
  }

  private void resultFactoryReturnsResult() {
    when(exportJobResultFactory.createResult(any(JobExecution.class), any(ApiJob.class)))
        .thenReturn(new ApiExportJobResult());
  }

  private List<String> exportFolderListing() throws IOException {
    try (var files = Files.list(exportFolder)) {
      return files.map(p -> p.getFileName().toString()).sorted().toList();
    }
  }

  @Test
  void managerFailureAfterOneSectionRemovesAssemblyFolder() throws Exception {
    when(exportManager.exportUserItemsToCsvFiles(
            anyList(), eq(CsvExportMode.FULL), anyBoolean(), any(), anyString(), eq(user)))
        .thenAnswer(
            inv -> {
              File folder = inv.getArgument(3);
              Files.writeString(new File(folder, "written.csv").toPath(), "partial");
              throw new IOException("disk full");
            });

    IOException thrown =
        assertThrows(
            IOException.class, () -> controller.exportToCsv(settings("SINGLE_CSV"), user, null));

    assertEquals("disk full", thrown.getMessage());
    assertThat(exportFolderListing()).isEmpty();
  }

  @Test
  void failedJoinRemovesPartialCsvAndAssemblyFolder() throws Exception {
    when(exportManager.exportUserItemsToCsvFiles(
            anyList(), eq(CsvExportMode.FULL), anyBoolean(), any(), anyString(), eq(user)))
        .thenAnswer(
            inv -> {
              File folder = inv.getArgument(3);
              File written = new File(folder, "written.csv");
              Files.writeString(written.toPath(), "a,b\n1,2\n");
              return List.of(written, new File(folder, "never-written.csv"));
            });

    assertThrows(
        NoSuchFileException.class,
        () -> controller.exportToCsv(settings("SINGLE_CSV"), user, null));

    assertThat(exportFolderListing()).isEmpty();
  }

  @Test
  void managerValidationFailureLeavesNoFolder() throws Exception {
    when(exportManager.exportUserItemsToCsvFiles(
            anyList(), eq(CsvExportMode.FULL), anyBoolean(), any(), anyString(), eq(user)))
        .thenThrow(new ApiRuntimeException("errors.inventory.export.unexportableUsers", "owner"));

    assertThrows(
        ApiRuntimeException.class, () -> controller.exportToCsv(settings(null), user, null));

    assertThat(exportFolderListing()).isEmpty();
  }

  @Test
  void singleCsvExportKeepsOnlyTheJoinedFile() throws Exception {
    managerWritesSections("a,b\n1,2\n", "c\n3\n");
    resultFactoryReturnsResult();

    ApiJob job = controller.exportToCsv(settings("SINGLE_CSV"), user, null);

    assertThat(exportFolderListing()).containsExactly(SINGLE_CSV_NAME + ".csv");
    Path joined = exportFolder.resolve(SINGLE_CSV_NAME + ".csv");
    assertEquals("a,b\n1,2\n\nc\n3\n", Files.readString(joined, StandardCharsets.UTF_8));
    assertEquals(Files.size(joined), ((ApiExportJobResult) job.getResult()).getSize());
  }

  @Test
  void zipExportKeepsOnlyTheZip() throws Exception {
    managerWritesSections("a,b\n1,2\n");
    resultFactoryReturnsResult();

    controller.exportToCsv(settings("ZIP"), user, null);

    assertThat(exportFolderListing()).containsExactly(ASSEMBLY_FOLDER + ".zip");
  }
}
