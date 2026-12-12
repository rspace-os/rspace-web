package com.researchspace.service;

import com.researchspace.model.EcatComment;
import com.researchspace.model.EcatCommentItem;
import com.researchspace.model.User;
import java.util.List;
import java.util.Optional;

/** EcatComment methods moved from RecordManager */
public interface EcatCommentManager {

  /**
   * adds a new transient {@link EcatComment}.
   *
   * @param cm A transient {@link EcatComment}
   * @return the persisted comment
   * @see MediaManager#insertEcatComment(String, String, User) which handles authorisation
   */
  EcatComment addComment(EcatComment cm);

  /**
   * adds a new transient {@link EcatCommentItem} to a nexisting {@link EcatComment}.
   *
   * @param cm
   * @see MediaManager#addEcatComment(String, String, User) which handles authorisation
   */
  void addCommentItem(EcatComment cm, EcatCommentItem itm);

  List<EcatComment> getCommentAll(Long parentId);

  /**
   * Gets an {@link EcatComment} with the give id belonging to the given field
   *
   * @param comId
   * @param parentId A Field id
   * @param user subject
   * @return
   */
  EcatComment getEcatComment(Long comId, Long parentId, User user);

  /**
   * Finds a comment for a read, such as a permission check, without loading or replacing its items:
   * {@link #getEcatComment(Long, Long, User)} rewrites the item links when its transaction commits.
   *
   * @return the comment, or empty if there is none with this id
   */
  Optional<EcatComment> findComment(Long comId);

  List<EcatCommentItem> getCommentItems(Long comId);
}
