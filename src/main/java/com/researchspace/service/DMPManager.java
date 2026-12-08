package com.researchspace.service;

import com.researchspace.model.User;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.dmps.DMPUser;
import java.util.List;
import java.util.Optional;

/** For CRUD methods on saved DMP Plans */
public interface DMPManager extends GenericManager<DMPUser, Long> {

  /**
   * Finds all associated DMPs for a given user
   *
   * @param subject the plans' owner
   * @return the user's plans
   */
  List<DMPUser> findDMPsForUser(User subject);

  /**
   * Finds the user's plans, reading the stored file of any plan with no recorded source to work out
   * its platform. A platform found this way is saved in a separate transaction. Neither step
   * throws.
   *
   * @param subject the plans' owner
   * @return the user's plans, carrying any detected platform
   */
  List<DMPUser> detectMissingSources(User subject);

  /**
   * Finds a DMPUsers for a given DMP ID aand user
   *
   * @param dmpId a DMP id (its external id, not RSpace internal database id)
   * @param user
   * @return
   */
  Optional<DMPUser> findByDmpId(String dmpId, User user);

  List<DMPUser> findDMPsByFile(User subject, Long ecatDocument_id);

  /**
   * Checks whether the user already has a plan with this id. Plan ids are only unique within a
   * platform, so an existing plan with no recorded source takes {@code platform} as its source only
   * when its stored file shows it came from that platform.
   *
   * @param dmpId the plan's id on its platform
   * @param user the plan's owner
   * @param platform the platform the plan is being imported from
   * @return true if the user has a plan with this id
   */
  boolean hasPlanAdoptingConfirmedSource(String dmpId, User user, DMPSource platform);
}
