package com.researchspace.service;

import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.User;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.dmps.DMPUser;
import com.researchspace.model.dmps.DmpDto;
import java.util.List;
import java.util.function.Consumer;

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

  List<DMPUser> findDMPsByFile(User subject, Long ecatDocument_id);

  /**
   * Saves a plan imported from its platform ({@code imported}'s source): updates the user's plan
   * that the import matches, or adds a new one. The user's imports run one at a time, so two
   * concurrent imports of a new plan add it once.
   *
   * <p>Plan ids are only unique within a platform, so a plan from another platform never matches.
   * The newest of the platform's plans with the id matches first. Failing that, the newest plan
   * with no recorded source matches unless its stored file shows it came from another platform, and
   * takes the importing platform as its source.
   *
   * <p>It first takes a pessimistic write lock on the user's row, so call it outside any wider
   * transaction that has already read or changed the user's rows.
   *
   * @param user the plan's owner
   * @param imported the plan as the platform returned it; its source is the platform
   * @param file the plan's saved file, or null to keep the existing plan's file
   * @param formerIds ids older imports may have saved the plan under, tried in order when no plan
   *     matches the imported id; a plan found by one of them takes the imported id
   * @param updateExisting further changes to make to a matched plan before it is saved
   * @return the saved plan
   */
  DMPUser saveImportedPlan(
      User user,
      DmpDto imported,
      EcatDocumentFile file,
      List<String> formerIds,
      Consumer<DMPUser> updateExisting);

  /**
   * Saves an imported plan with no former ids and no further changes to a matched plan; see {@link
   * #saveImportedPlan(User, DmpDto, EcatDocumentFile, List, Consumer)}.
   *
   * @param user the plan's owner
   * @param imported the plan as the platform returned it; its source is the platform
   * @param file the plan's saved file, or null to keep the existing plan's file
   * @return the saved plan
   */
  DMPUser saveImportedPlan(User user, DmpDto imported, EcatDocumentFile file);

  /**
   * Checks whether the user already has a plan with this id from {@code platform}, matching as
   * {@link #saveImportedPlan(User, DmpDto, EcatDocumentFile)} does. An existing plan with no
   * recorded source takes {@code platform} as its source only when its stored file shows it came
   * from that platform.
   *
   * @param dmpId the plan's id on its platform
   * @param user the plan's owner
   * @param platform the platform the plan is being imported from
   * @return true if the user has a plan with this id from {@code platform}
   */
  boolean hasPlanAdoptingConfirmedSource(String dmpId, User user, DMPSource platform);
}
