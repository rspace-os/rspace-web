package com.researchspace.webapp.controller;

import com.researchspace.core.util.ListFormatUtils;
import com.researchspace.maintenance.model.ScheduledMaintenance;
import com.researchspace.maintenance.service.MaintenanceManager;
import com.researchspace.model.User;
import com.researchspace.model.field.ErrorList;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.Date;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectRetrievalFailureException;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.ModelAndView;

/** Controller for managing scheduled maintenances. */
@Controller
@RequestMapping("/system/maintenance")
public class ScheduledMaintenanceController extends BaseController {

  private static final String OK_RESPONSE = "OK";
  private static final String NO_ACTION_RESPONSE = "NO_ACTION";

  private @Autowired MaintenanceManager maintenanceManager;

  /**
   * Returns maintenance page view (from JSP). Doesn't set any model properties.
   *
   * @return maintenance page view
   */
  @GetMapping("/ajax/view")
  public ModelAndView getMaintenanceView() {
    return new ModelAndView("system/maintenance_ajax");
  }

  /**
   * Returns next scheduled maintenance (may be already active), if there is any.
   *
   * @return {@link ScheduledMaintenance}
   */
  @GetMapping("/ajax/nextMaintenance")
  @ResponseBody
  @IgnoreInLoggingInterceptor(ignoreAll = true)
  public ScheduledMaintenance getNextScheduledMaintenance(HttpServletResponse response) {
    ScheduledMaintenance next = maintenanceManager.getNextScheduledMaintenance();
    // this is returned from cache when there is no scheduled maintenance.
    if (ScheduledMaintenance.NULL.equals(next)) {
      response.setStatus(HttpStatus.NO_CONTENT.value());
      return null;
    }
    return next;
  }

  /**
   * Returns list current or incoming maintenances, ordered by startDate.
   *
   * @return
   */
  @GetMapping("/ajax/list")
  @ResponseBody
  public List<ScheduledMaintenance> getScheduledMaintenanceList() {
    return maintenanceManager.getAllFutureMaintenances();
  }

  /**
   * Returns list of old maintenances, ordered by startDate.
   *
   * @return
   */
  @GetMapping("/ajax/expired/list")
  @ResponseBody
  public List<ScheduledMaintenance> getExpiredMaintenanceList() {
    return maintenanceManager.getOldMaintenances();
  }

  @PostMapping("/ajax/create")
  @ResponseBody
  public Long createScheduledMaintenance(
      @Valid @RequestBody ScheduledMaintenance newMaintenance, BindingResult errors) {
    handleInvalidRequest(errors, "system.maintenance.errors.create");
    User user = userManager.getAuthenticatedUserInSession();
    newMaintenance.setId(null);
    ScheduledMaintenance savedMaintenance =
        maintenanceManager.saveScheduledMaintenance(newMaintenance, user);
    return savedMaintenance.getId();
  }

  private void handleInvalidRequest(BindingResult errors, String messageKey) {
    if (errors.hasErrors()) {
      ErrorList el = new ErrorList();
      inputValidator.populateErrorList(errors, el);
      throw new IllegalArgumentException(
          getText(
              "errors.operation.failed.message",
              new String[] {
                getText(messageKey), ListFormatUtils.formatList(el.getErrorMessages())
              }));
    }
  }

  @PostMapping("/ajax/update")
  @ResponseBody
  public String updateScheduledMaintenance(
      @Valid @RequestBody ScheduledMaintenance updatedMaintenance,
      BindingResult errors,
      HttpServletResponse response) {
    handleInvalidRequest(errors, "system.maintenance.errors.update");
    User user = userManager.getAuthenticatedUserInSession();
    try {
      maintenanceManager.updateScheduledMaintenance(updatedMaintenance, user);
    } catch (ObjectRetrievalFailureException e) {
      log.warn("Scheduled maintenance {} no longer exists", updatedMaintenance.getId(), e);
      response.setStatus(HttpStatus.NOT_FOUND.value());
      return null;
    }
    return OK_RESPONSE;
  }

  @PostMapping("/ajax/delete")
  @ResponseBody
  public String removeScheduledMaintenance(@RequestParam("id") Long id) {
    User user = userManager.getAuthenticatedUserInSession();
    maintenanceManager.removeScheduledMaintenance(id, user);
    return OK_RESPONSE;
  }

  @PostMapping("/ajax/stopUserLogin")
  @ResponseBody
  public String stopUserLogin() {
    ScheduledMaintenance scheduledMaintenance = maintenanceManager.getNextScheduledMaintenance();
    if (isNoMaintenance(scheduledMaintenance)) {
      return NO_ACTION_RESPONSE;
    }

    User user = userManager.getAuthenticatedUserInSession();
    scheduledMaintenance.setStopUserLoginDate(new Date());
    maintenanceManager.saveScheduledMaintenance(scheduledMaintenance, user);
    return OK_RESPONSE;
  }

  @PostMapping("/ajax/finishNow")
  @ResponseBody
  public String finishMaintenance() {
    ScheduledMaintenance scheduledMaintenance = maintenanceManager.getNextScheduledMaintenance();
    if (isNoMaintenance(scheduledMaintenance) || !scheduledMaintenance.isActiveNow()) {
      return NO_ACTION_RESPONSE;
    }

    User user = userManager.getAuthenticatedUserInSession();
    scheduledMaintenance.setEndDate(new Date());
    maintenanceManager.saveScheduledMaintenance(scheduledMaintenance, user);
    return OK_RESPONSE;
  }

  private boolean isNoMaintenance(ScheduledMaintenance maintenance) {
    return maintenance == null || ScheduledMaintenance.NULL.equals(maintenance);
  }
}
