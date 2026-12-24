/**
 * RSpace Inventory API Access your RSpace Inventory programmatically. All requests require
 * authentication.
 */
package com.researchspace.api.v1;

import com.researchspace.api.v1.controller.InventoryIdentifiersApiController.ApiInventoryIdentifierPost;
import com.researchspace.api.v1.model.ApiInventoryDOI;
import com.researchspace.model.User;
import com.researchspace.model.inventory.DigitalObjectIdentifier.IdentifierType;
import java.util.List;
import javax.naming.InvalidNameException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * @since 1.91
 */
@RequestMapping("/api/inventory/v1/identifiers")
public interface InventoryIdentifiersApi {

  @GetMapping
  @ResponseStatus(HttpStatus.OK)
  List<ApiInventoryDOI> getUserIdentifiers(
      String state, Boolean isAssociated, String identifier, User user) throws InvalidNameException;

  /** Register new IGSN identifier for record with given globalId */
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  ApiInventoryDOI registerNewIdentifier(ApiInventoryIdentifierPost parentGlobalId, User user);

  /** Allocate a number of IGSN not associated with any globalId */
  @PostMapping(value = "/bulk/{count}")
  @ResponseStatus(HttpStatus.CREATED)
  List<ApiInventoryDOI> bulkAllocateIdentifiers(Integer count, User user);

  /**
   * Assign an existing IGSN (identifierId) to a specific inventory item (parentGlobalId)
   *
   * @param identifierId
   * @param parentGlobalId
   * @param user
   * @return
   */
  @PostMapping(value = "/{identifierId}/assign")
  ApiInventoryDOI assignIdentifier(
      Long identifierId, ApiInventoryIdentifierPost parentGlobalId, User user);

  @DeleteMapping(value = "/{identifierId}")
  boolean deleteIdentifier(Long identifierId, User user);

  /** Publish IGSN identifier of record with given globalId */
  @PostMapping(value = "/{identifierId}/publish")
  ApiInventoryDOI publishIdentifier(Long identifierId, User user);

  /** Retract IGSN identifier of record with given globalId */
  @PostMapping(value = "/{identifierId}/retract")
  ApiInventoryDOI retractIdentifier(Long identifierId, User user);

  /**
   * Refresh identifier of record with given internal id, pulling the current status from the
   * external provider and persisting it.
   */
  @PostMapping(value = "/{identifierId}/refresh")
  ApiInventoryDOI refreshIdentifier(Long identifierId, User user);

  /** Test the connection to the DataCite IGSN identifier service. */
  @GetMapping(value = "/testIgsnConnection")
  boolean testIgsnConnection(User user);

  /**
   * Test the connection to a PIDINST identifier service.
   *
   * @param provider the provider to test, {@code PIDINST_DATACITE} or {@code PIDINST_B2INST}. When
   *     it is given, the result is {@code false} if that provider is not configured and enabled.
   *     When it is omitted, the enabled provider is tested, falling back to DataCite.
   * @throws IllegalArgumentException if {@code provider} is not a PIDINST provider
   */
  @GetMapping(value = "/testPidinstConnection")
  boolean testPidinstConnection(IdentifierType provider, User user);

  /**
   * Returns whether PIDINST identifier registration is configured and enabled for the current user.
   * Accessible to any authenticated Inventory user, not sysadmin-only.
   */
  @GetMapping(value = "/pidinstEnabled")
  boolean pidinstEnabled(User user);
}
