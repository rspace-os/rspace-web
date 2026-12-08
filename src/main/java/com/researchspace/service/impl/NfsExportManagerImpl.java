package com.researchspace.service.impl;

import com.researchspace.dao.NfsDao;
import com.researchspace.dao.RecordDao;
import com.researchspace.linkedelements.FieldContents;
import com.researchspace.linkedelements.FieldElementLinkPair;
import com.researchspace.linkedelements.FieldElementLinkPairs;
import com.researchspace.linkedelements.FieldParser;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.netfiles.NfsElement;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.model.netfiles.NfsFileSystemInfo;
import com.researchspace.model.record.Record;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.netfiles.NfsClient;
import com.researchspace.netfiles.NfsExportPlan;
import com.researchspace.netfiles.NfsReadAccess;
import com.researchspace.service.NfsExportManager;
import com.researchspace.service.NfsManager;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component("nfsExportManager")
public class NfsExportManagerImpl implements NfsExportManager {

  @Autowired private FieldParser fieldParser;

  @Autowired private NfsDao nfsDao;

  @Autowired private RecordDao recordDao;

  @Autowired private NfsManager nfsManager;

  @Override
  public NfsExportPlan generateQuickExportPlan(List<GlobalIdentifier> recordsToExport) {

    NfsExportPlan plan = new NfsExportPlan();

    Set<NfsElement> foundElements = new HashSet<>();
    Set<Long> foundFileStoreIds = new HashSet<>();

    for (GlobalIdentifier recordOid : recordsToExport) {
      Record record = recordDao.get(recordOid.getDbId());
      if (record.isStructuredDocument()) {
        StructuredDocument doc = record.asStrucDoc();
        FieldContents fieldContents =
            fieldParser.findFieldElementsInContent(doc.getConcatenatedFieldContent());
        FieldElementLinkPairs<NfsElement> nfsLinks = fieldContents.getElements(NfsElement.class);
        for (FieldElementLinkPair<NfsElement> nfsElemPair : nfsLinks.getPairs()) {
          NfsElement nfsElem = nfsElemPair.getElement();
          foundElements.add(nfsElem);
          foundFileStoreIds.add(nfsElem.getFileStoreId());
        }
      }
    }

    for (Long fileStoreId : foundFileStoreIds) {
      NfsFileStore nfsFileStore = nfsDao.getNfsFileStore(fileStoreId);
      plan.addFoundFileStore(nfsFileStore);
      NfsFileSystem fileSystem = nfsFileStore.getFileSystem();
      plan.addFoundFileSystem(fileSystem.toFileSystemInfo());
    }

    for (NfsElement elem : foundElements) {
      NfsFileStore fileStoreForLink = plan.getFoundFileStoresByIdMap().get(elem.getFileStoreId());
      plan.addFoundNfsLink(
          fileStoreForLink.getFileSystem().getId(),
          fileStoreForLink.getAbsolutePath(elem.getPath()),
          elem);
    }

    return plan;
  }

  @Override
  public void checkLoggedAsStatusForFileSystemsInExportPlan(
      NfsExportPlan plan, Map<Long, NfsClient> nfsClients, NfsReadAccess readAccess) {
    // for each found filesystem the exporter can read, check if they are logged in
    for (NfsFileSystemInfo fileSystemInfo : plan.getFoundFileSystems()) {
      String fsUsername = null;
      if (readAccess.canRead(fileSystemInfo.getId())) {
        fsUsername =
            nfsManager.getLoggedAsUsernameIfUserLoggedIn(
                fileSystemInfo.getId(), nfsClients, readAccess.getExporter());
      }
      // overwrite any earlier value, which may predate a revocation or an expired login
      fileSystemInfo.setLoggedAs(fsUsername);
    }
  }
}
