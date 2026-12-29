package com.researchspace.netfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.researchspace.model.netfiles.NfsElement;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.netfiles.NfsFileSystemInfo;
import org.junit.jupiter.api.Test;

class NfsExportPlanTest {

  private static final long FS_ID = 11L;
  private static final long FILESTORE_ID = 21L;

  @Test
  void copyWithoutScanResultsKeepsFoundLinksAndIsolatesScanResults() {
    NfsFileSystemInfo fileSystem = new NfsFileSystemInfo();
    fileSystem.setId(FS_ID);
    fileSystem.setName("fs");
    NfsFileStore fileStore = new NfsFileStore();
    fileStore.setId(FILESTORE_ID);
    NfsElement link = new NfsElement(FILESTORE_ID, "/a.txt");

    NfsExportPlan original = new NfsExportPlan();
    original.setPlanId("plan");
    original.addFoundFileStore(fileStore);
    original.addFoundFileSystem(fileSystem);
    original.addFoundNfsLink(FS_ID, "/a.txt", link);
    original.addCheckedNfsLinkMsg(FS_ID, "/b.txt", "earlier result");

    NfsExportPlan copy = original.copyWithoutScanResults();

    assertEquals("plan", copy.getPlanId());
    assertThat(copy.getFoundNfsLinks()).containsExactlyEntriesOf(original.getFoundNfsLinks());
    assertThat(copy.getFoundFileStoresByIdMap()).containsEntry(FILESTORE_ID, fileStore);
    assertThat(copy.getCheckedNfsLinkMessages()).isEmpty();
    NfsFileSystemWithLinks fileSystemCopy = copy.getFoundFileSystems().get(0);
    NfsFileSystemWithLinks originalFileSystem = original.getFoundFileSystems().get(0);
    assertNotSame(originalFileSystem, fileSystemCopy);
    assertEquals("fs", fileSystemCopy.getName());
    assertThat(fileSystemCopy.getFoundNfsLinks()).containsExactly(link);
    assertThat(fileSystemCopy.getCheckedNfsLinkMessages()).isEmpty();

    copy.addCheckedNfsLink(FS_ID, "/a.txt", new NfsFileDetails("a.txt"));
    copy.addCheckedNfsLinkMsg(FS_ID, "/c.txt", "copy result");
    fileSystemCopy.setLoggedAs("someone");

    assertThat(original.getCheckedNfsLinks()).isEmpty();
    assertThat(originalFileSystem.getCheckedNfsLinks()).isEmpty();
    assertThat(original.getCheckedNfsLinkMessages()).containsOnlyKeys(FS_ID + "_/b.txt");
    assertThat(originalFileSystem.getCheckedNfsLinkMessages()).containsOnlyKeys("/b.txt");
    assertNull(originalFileSystem.getLoggedAs());
  }
}
