package com.researchspace.webapp.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.researchspace.model.User;
import com.researchspace.model.field.ErrorList;
import com.researchspace.service.ChemistryService;
import java.security.Principal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * Predicted bond strengths for chemical elements. Kept apart from {@link RSChemController}, which
 * also answers on the public document view, because only signed-in users use this.
 */
@Controller
@RequestMapping("/chemical")
public class BondStrengthsController extends BaseController {

  @Autowired private ChemistryService chemistryService;

  /**
   * Predicted bond strengths for a chemical element. Unsupported structures come back as a normal
   * result with {@code supported: false}.
   */
  @GetMapping("ajax/bondStrengths")
  @ResponseBody
  public ResponseEntity<AjaxReturnObject<JsonNode>> getBondStrengths(
      @RequestParam("chemId") long chemId,
      @RequestParam(value = "revision", required = false) Integer revision,
      Principal principal) {
    if (!properties.isBondStrengthsEnabled()) {
      return ResponseEntity.notFound().build();
    }
    User subject = getUserByUsername(principal.getName());
    JsonNode bondStrengths = chemistryService.getBondStrengths(chemId, revision, subject);
    if (bondStrengths == null) {
      log.info("No chem element found for id {} and revision {}", chemId, revision);
      return ResponseEntity.ok(
          new AjaxReturnObject<>(
              ErrorList.of(getText("chem.errors.elementNotFound", new Object[] {chemId}))));
    }
    return ResponseEntity.ok(new AjaxReturnObject<>(bondStrengths));
  }
}
