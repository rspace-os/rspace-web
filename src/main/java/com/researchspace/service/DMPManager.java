package com.researchspace.service;

import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.User;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.dmps.DMPUser;
import com.researchspace.model.dmps.DmpDto;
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
   * Finds the user's newest plan with this id. Earlier imports may have saved the same plan more
   * than once; the newest copy is returned instead of failing.
   *
   * @param dmpId a DMP id (its external id, not RSpace internal database id)
   * @param user the plan's owner
   * @return the newest matching plan, or empty if there is none
   */
  Optional<DMPUser> findByDmpId(String dmpId, User user);

  List<DMPUser> findDMPsByFile(User subject, Long ecatDocument_id);

  /**
   * Saves an imported plan: updates the user's existing plan with this id, or adds a new one. The
   * user's imports run one at a time, so two concurrent imports of a new plan add it once.
   *
   * <p>It first takes a pessimistic write lock on the user's row, so call it outside any wider
   * transaction that has already read or changed the user's rows.
   *
   * @param user the plan's owner
   * @param imported the plan as the platform returned it; its source is the platform
   * @param file the plan's saved file, or null to keep the existing plan's file
   * @param formerIds ids older imports may have saved the plan under, tried in order when no plan
   *     has the imported id; a plan found by one of them takes the imported id
   * @return the saved plan
   */
  DMPUser saveImportedPlan(
      User user, DmpDto imported, EcatDocumentFile file, List<String> formerIds);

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
