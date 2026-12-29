package com.researchspace.webapp.controller;

import com.researchspace.archive.ImmutableExportRecordList;
import com.researchspace.archive.model.ArchiveExportConfig;
import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.dtos.ExportSelection;
import com.researchspace.model.dtos.export.ExportArchiveDialogConfigDTO;
import com.researchspace.netfiles.NfsClient;
import com.researchspace.netfiles.NfsExportLinkScanner;
import com.researchspace.netfiles.NfsExportPlan;
import com.researchspace.netfiles.NfsReadAccess;
import com.researchspace.service.NfsExportManager;
import com.researchspace.service.archive.ExportImport;
import com.researchspace.service.archive.export.ArchiveExportPlanner;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.io.IOException;
import java.net.URISyntaxException;
import java.security.Principal;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.util.WebUtils;

/** Handles requests dealing with nfs file export */
@Controller
@RequestMapping("/nfsExport")
public class NfsExportController extends BaseController {

  protected static final String SESSION_NFS_EXPORT_PLANS = "SESSION_NFS_EXPORT_PLANS";

  @Autowired private ExportImport exportManager;

  @Autowired private NfsExportManager nfsExportManager;

  @Autowired private NfsExportLinkScanner nfsExportLinkScanner;

  private @Autowired ArchiveExportPlanner archivePlanner;

  @Autowired private NfsController nfsController;

  @PostMapping("/ajax/createQuickExportPlan")
  @ResponseBody
  public NfsExportPlan createQuickExportPlan(
      @Valid @RequestBody ExportArchiveDialogConfigDTO exportDialogConfig,
      HttpServletRequest request,
      Principal principal)
      throws IOException, URISyntaxException {

    ExportSelection exportSelection = exportDialogConfig.getExportSelection();
    User exporter = getUserByUsername(principal.getName());
    ArchiveExportConfig exportCfg = exportDialogConfig.toArchiveExportConfig();
    exportCfg.setExporter(exporter);
    ImmutableExportRecordList exportRecordList =
        archivePlanner.createExportRecordList(exportCfg, exportSelection);

    List<GlobalIdentifier> recordsToExport = exportRecordList.getRecordsToExport();
    log.info("generating plan for records: [{}]", StringUtils.join(recordsToExport, ","));

    NfsExportPlan plan = nfsExportManager.generateQuickExportPlan(recordsToExport);
    log.info(
        "found [{}] link(s) from [{}] file system(s)",
        plan.getFoundNfsLinks().size(),
        plan.getFoundFileSystems().size());

    updatePlanWithFileSystemRequiringLogin(request, exporter, plan);
    log.info("[{}] file system(s) require login", plan.countFileSystemsRequiringLogin());

    plan.setPlanId("" + (new Date()).getTime());
    Map<String, NfsExportPlan> plansFromSession = getNfsExportPlansFromSession(request);
    synchronized (plansFromSession) {
      plansFromSession.put(plan.getPlanId(), plan);
    }

    return plan;
  }

  private NfsReadAccess updatePlanWithFileSystemRequiringLogin(
      HttpServletRequest request, User exporter, NfsExportPlan plan) {
    NfsReadAccess readAccess = nfsExportLinkScanner.loadCurrentReadAccess(plan, exporter);
    Map<Long, NfsClient> nfsClients = nfsController.retrieveNfsClientsMapFromSession(request);
    nfsExportManager.checkLoggedAsStatusForFileSystemsInExportPlan(plan, nfsClients, readAccess);
    return readAccess;
  }

  @PostMapping("/ajax/createFullExportPlan")
  @ResponseBody
  public ResponseEntity<?> createFullExportPlan(
      @RequestParam(value = "planId") String quickPlanId,
      @Valid @RequestBody ExportArchiveDialogConfigDTO exportDialogConfig,
      HttpServletRequest request,
      Principal principal) {

    Map<String, NfsExportPlan> plansFromSession = getNfsExportPlansFromSession(request);
    NfsExportPlan quickPlan;
    synchronized (plansFromSession) {
      quickPlan = plansFromSession.get(quickPlanId);
    }
    if (quickPlan == null) {
      // evicted by newer plans in this session, or never created: the client needs a new plan
      log.info("export plan [{}] not found in session", quickPlanId);
      return ResponseEntity.status(HttpStatus.GONE)
          .body(
              messages.getResourceNotFoundMessage(
                  messages.getMessage("resourceType.exportPlan"), quickPlanId));
    }

    // Scan a request-local copy: the session keeps the quick plan only, so overlapping requests
    // for the same plan id, with different access decisions, never share scan results.
    NfsExportPlan plan = quickPlan.copyWithoutScanResults();

    // let's refresh list of system to login, as it could have changed since plan was generated
    User exporter = getUserByUsername(principal.getName());
    NfsReadAccess readAccess = updatePlanWithFileSystemRequiringLogin(request, exporter, plan);
    log.info("[{}] file system(s) require login", plan.countFileSystemsRequiringLogin());

    Map<Long, NfsClient> nfsClients = nfsController.retrieveNfsClientsMapFromSession(request);
    ArchiveExportConfig archiveExportConfig = exportDialogConfig.toArchiveExportConfig();
    archiveExportConfig.setExporter(exporter);
    nfsExportLinkScanner.scanFileSystemsForFoundNfsLinks(
        plan, nfsClients, archiveExportConfig, readAccess);

    return ResponseEntity.ok(plan);
  }

  protected Map<String, NfsExportPlan> getNfsExportPlansFromSession(HttpServletRequest request) {
    HttpSession session = request.getSession();
    synchronized (WebUtils.getSessionMutex(session)) {
      if (session.getAttribute(SESSION_NFS_EXPORT_PLANS) instanceof NfsExportPlans exportPlans) {
        return exportPlans;
      }
      // Missing, or a map of an older type restored from a persisted session: start afresh.
      NfsExportPlans exportPlans = new NfsExportPlans();
      session.setAttribute(SESSION_NFS_EXPORT_PLANS, exportPlans);
      return exportPlans;
    }
  }

  /** Session-scoped export plans, keeping only the most recently created ones. */
  static class NfsExportPlans extends LinkedHashMap<String, NfsExportPlan> {
    private static final long serialVersionUID = 1L;
    static final int MAX_PLANS_PER_SESSION = 5;

    @Override
    protected boolean removeEldestEntry(Map.Entry<String, NfsExportPlan> eldest) {
      return size() > MAX_PLANS_PER_SESSION;
    }
  }

  /*
   * ===============
   *  for tests
   * ===============
   */

  protected void setNfsController(NfsController nfsController) {
    this.nfsController = nfsController;
  }
}
