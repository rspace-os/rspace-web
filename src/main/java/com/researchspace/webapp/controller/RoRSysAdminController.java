package com.researchspace.webapp.controller;

import static com.researchspace.api.v1.model.ValidRoRID.RSPACE_ROR_FORWARD_SLASH_DELIM;

import com.fasterxml.jackson.databind.JsonNode;
import com.researchspace.api.v1.model.ValidRoR;
import com.researchspace.model.User;
import com.researchspace.service.RoRService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.client.HttpClientErrorException;

/** Controller for managing RoR identfiers, restricted to Sysadmin. */
@Controller
@RequestMapping("/system/ror")
@Validated
public class RoRSysAdminController extends BaseController {

  @Autowired private RoRService roRService;

  @GetMapping("/existingGlobalRoRID")
  public @ResponseBody String getExistingRoR() {
    return roRService.getSystemRoRValue();
  }

  @GetMapping("/existingGlobalRoRName")
  public @ResponseBody String getExistingRoRName() {
    return roRService.getRorNameForSystemRoRValue();
  }

  @GetMapping("/rorForID/{rorID}")
  public @ResponseBody JsonNode getSystemRoRForID(@ValidRoR @PathVariable("rorID") String rorID) {
    String searchTerm =
        rorID.replaceAll(RSPACE_ROR_FORWARD_SLASH_DELIM, "/").replaceAll("https://", "");
    return roRService.getSystemRoRDetailsForID(searchTerm);
  }

  @PostMapping("/rorForID/{rorID}")
  public @ResponseBody AjaxReturnObject<Boolean> updateSystemRoRID(
      @ValidRoR @PathVariable("rorID") String rorID) {
    assertIsSysAdmin();
    User subject = userManager.getAuthenticatedUserInSession();
    String actualRoR = rorID.replaceAll(RSPACE_ROR_FORWARD_SLASH_DELIM, "/");
    roRService.updateSystemRoRValue(actualRoR, subject);
    return new AjaxReturnObject<>(true, null);
  }

  @DeleteMapping("/rorForID")
  public @ResponseBody AjaxReturnObject<Boolean> deleteSystemRoRID() {
    assertIsSysAdmin();
    User subject = userManager.getAuthenticatedUserInSession();
    roRService.updateSystemRoRValue("", subject);
    return new AjaxReturnObject<>(true, null);
  }

  /** A malformed ROR ID is a client error, not a server failure. */
  @ExceptionHandler(ConstraintViolationException.class)
  public ResponseEntity<ProblemDetail> handleInvalidRoR(ConstraintViolationException e) {
    String detail =
        e.getConstraintViolations().stream()
            .map(ConstraintViolation::getMessage)
            .findFirst()
            .orElse(e.getMessage());
    log.warn("Rejected ROR ID: {}", detail);
    return problem(HttpStatus.BAD_REQUEST, detail);
  }

  /** The ROR registry has no organisation with a well-formed ID. */
  @ExceptionHandler(HttpClientErrorException.NotFound.class)
  public ResponseEntity<ProblemDetail> handleUnknownRoR(HttpClientErrorException.NotFound e) {
    log.warn("ROR registry did not find the ROR ID: {}", e.getMessage());
    return problem(HttpStatus.NOT_FOUND, null);
  }

  private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
    return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
  }

  private void assertIsSysAdmin() {
    User subject = userManager.getAuthenticatedUserInSession();
    assertUserIsSysAdmin(subject);
  }
}
