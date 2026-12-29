package com.researchspace.dao.hibernate;

import com.researchspace.dao.FieldFormDao;
import com.researchspace.dao.GenericDaoHibernate;
import com.researchspace.model.field.FieldForm;
import com.researchspace.model.record.AbstractForm;
import jakarta.persistence.LockModeType;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.hibernate.LockMode;
import org.hibernate.Session;
import org.springframework.stereotype.Repository;

@Repository("fieldFormDao")
public class FieldFormHibernateDao extends GenericDaoHibernate<FieldForm, Long>
    implements FieldFormDao {

  public FieldFormHibernateDao() {
    super(FieldForm.class);
  }

  @Override
  public List<String> getFieldKeysForForm(Long formId) {
    return getSession()
        .createQuery(
            "select ff.fieldKey from FieldForm ff where ff.form.id = :formId"
                + " and ff.fieldKey is not null",
            String.class)
        .setParameter("formId", formId)
        .list();
  }

  @Override
  public Map<Long, FieldVersion> lockFormAndReadActiveFieldVersions(AbstractForm form) {
    Session session = getSession();
    session.flush();
    session.lock(form, LockMode.PESSIMISTIC_WRITE);
    List<Object[]> rows =
        session
            .createQuery(
                "select ff.id, ff.modificationDate, ff.columnIndex from FieldForm ff"
                    + " where ff.form.id = :formId and ff.deleted = false",
                Object[].class)
            .setParameter("formId", form.getId())
            .setLockMode(LockModeType.PESSIMISTIC_WRITE)
            .list();
    Map<Long, FieldVersion> versions = new HashMap<>();
    for (Object[] row : rows) {
      versions.put((Long) row[0], new FieldVersion((Long) row[1], (Integer) row[2]));
    }
    return versions;
  }
}
