package com.researchspace.service;

import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.netfiles.NfsClient;
import com.researchspace.netfiles.NfsExportPlan;
import com.researchspace.netfiles.NfsReadAccess;
import java.util.List;
import java.util.Map;

/** Methods supporting export of inistitutional filestore files. */
public interface NfsExportManager {

  /**
   * Generates export plan for document list by scanning the documents and extracting nfs links.
   *
   * <p>Also calculates the list of filesystems used by found nfs links, without actually connecting
   * to them.
   *
   * @param docsToExport list of record ids to export
   * @return export plan with foundNfsLinks and foundFileSystems properties set
   */
  NfsExportPlan generateQuickExportPlan(List<GlobalIdentifier> docsToExport);

  /**
   * Tries connecting to file systems found in export plan. Sets 'loggedAs' on every file system in
   * plan.foundFileSystems: the username for those the user is currently logged into, otherwise
   * null.
   *
   * <p>File systems the exporter cannot read are skipped: no login check and no auto-login runs for
   * them, and their 'loggedAs' is set to null.
   *
   * @param plan
   * @param nfsClients
   * @param readAccess the exporting user and the file systems they can currently read (it may be
   *     possible to auto-log-in into some of them)
   */
  void checkLoggedAsStatusForFileSystemsInExportPlan(
      NfsExportPlan plan, Map<Long, NfsClient> nfsClients, NfsReadAccess readAccess);
}
