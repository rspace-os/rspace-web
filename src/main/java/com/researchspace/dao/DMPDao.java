package com.researchspace.dao;

import com.researchspace.model.User;
import com.researchspace.model.dmps.DMPUser;
import java.util.List;

/** Crud methods for persisted DMP plans */
public interface DMPDao extends GenericDao<DMPUser, Long> {

  List<DMPUser> findDMPsForUser(User subject);

  /**
   * Get DMPs by the PDF attachment
   *
   * @param subject
   * @param ecatDocument_id
   * @return
   */
  List<DMPUser> findDMPsByFile(User subject, Long ecatDocument_id);

  /**
   * Finds the user's plans with this id, newest first. Older imports could save the same plan more
   * than once, so there may be several.
   *
   * @param dmpId the plan's id on its platform
   * @param user the plans' owner
   * @return the matching plans, newest first; empty if there are none
   */
  List<DMPUser> findAllByDmpId(String dmpId, User user);

  /**
   * Locks the user's row until the current transaction ends, so the user's plan imports run one at
   * a time.
   *
   * @param user the plans' owner
   */
  void lockPlansOf(User user);

  /**
   * Stops the current session tracking {@code plan}, so changes to it are not written.
   *
   * @param plan a plan loaded in the current session
   */
  void detach(DMPUser plan);
}
