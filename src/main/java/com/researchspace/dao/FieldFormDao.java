package com.researchspace.dao;

import com.researchspace.model.field.FieldForm;
import com.researchspace.model.record.AbstractForm;
import java.util.List;
import java.util.Map;

public interface FieldFormDao extends GenericDao<FieldForm, Long> {

  /**
   * The field keys of every field of a form, including soft-deleted fields, so that a new field's
   * key can be checked for uniqueness against all of them.
   *
   * @param formId the form's id
   * @return the non-null keys, in no particular order
   */
  List<String> getFieldKeysForForm(Long formId);

  /**
   * Locks a form's row for the rest of the transaction, then reads its active fields with a locking
   * read, which returns the latest committed rows rather than the transaction's snapshot. Saves
   * that call this first are serialized, and a save can tell whether the fields it read have
   * changed since. Flushes the session first.
   *
   * @param form a persisted form
   * @return each active field's id and modification time
   */
  Map<Long, Long> lockFormAndReadActiveFieldVersions(AbstractForm form);
}
