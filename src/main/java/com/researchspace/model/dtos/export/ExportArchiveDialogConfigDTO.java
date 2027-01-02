package com.researchspace.model.dtos.export;

import com.researchspace.archive.ExportScope;
import com.researchspace.archive.model.ArchiveExportConfig;
import com.researchspace.model.dtos.NfsExportConfig;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.HashSet;
import java.util.Set;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;

@Data
@NoArgsConstructor
public class ExportArchiveDialogConfigDTO extends AbstractExportDialog {

  @Data
  @NoArgsConstructor
  public static class ArchiveDialogConfig {
    @NotNull(message = "{validation.errors.maxLinkLevelRequired}")
    Integer maxLinkLevel;

    @NotNull(message = "{validation.errors.archiveTypeRequired}")
    @Pattern(regexp = "xml|html|eln", message = "{validation.errors.archiveTypeInvalid}")
    String archiveType;

    @Size(max = 500, message = "{validation.errors.descriptionStringMax}")
    @NotNull(message = "{validation.errors.descriptionRequired}")
    String description;

    @NotNull(message = "{validation.errors.allVersionsRequired}")
    Boolean allVersions;
  }

  @Valid private ArchiveDialogConfig exportConfig;
  @Valid private NfsExportConfig nfsConfig;

  public ArchiveExportConfig toArchiveExportConfig() {
    ArchiveExportConfig archiveExportCfg = new ArchiveExportConfig();
    archiveExportCfg.setMaxLinkLevel(exportConfig.getMaxLinkLevel());
    if (exportConfig.getArchiveType().equals("eln")) {
      archiveExportCfg.setArchiveType(ArchiveExportConfig.XML);
      archiveExportCfg.setELNArchive(true);
    } else {
      archiveExportCfg.setArchiveType(exportConfig.getArchiveType());
    }
    archiveExportCfg.setDescription(exportConfig.getDescription());
    archiveExportCfg.setHasAllVersion(exportConfig.getAllVersions());
    archiveExportCfg.setExportScope(ExportScope.valueOf(super.exportSelection.getType().name()));
    archiveExportCfg.setRaidGroupAssociated(this.getRaidAssociated());

    if (repositoryConfig != null) {
      archiveExportCfg.setDeposit(repositoryConfig.isDepositToRepository());
    }
    if (nfsConfig != null && nfsConfig.getIncludeNfsFiles()) {
      archiveExportCfg.setIncludeNfsLinks(true);
      if (nfsConfig.getMaxFileSizeInMB() != null) {
        archiveExportCfg.setMaxNfsFileSize(nfsConfig.getMaxFileSizeInMB() * FileUtils.ONE_MB);
      }
      if (!StringUtils.isEmpty(nfsConfig.getExcludedFileExtensions())) {
        Set<String> excludedExts = new HashSet<>();
        for (String ext : nfsConfig.getExcludedFileExtensions().trim().split(",")) {
          // handle user inputs with dots, e.g. '.txt, .pdf'
          String extToAdd = ext.trim().startsWith(".") ? ext.substring(1) : ext;
          excludedExts.add(extToAdd.toLowerCase());
        }
        archiveExportCfg.setExcludedNfsFileExtensions(excludedExts);
      }
    }
    return archiveExportCfg;
  }
}
