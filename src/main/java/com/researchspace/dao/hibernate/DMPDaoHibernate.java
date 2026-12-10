package com.researchspace.dao.hibernate;

import com.researchspace.dao.DMPDao;
import com.researchspace.dao.GenericDaoHibernate;
import com.researchspace.model.User;
import com.researchspace.model.dmps.DMPUser;
import jakarta.persistence.LockModeType;
import java.util.List;
import org.springframework.stereotype.Repository;

@Repository
public class DMPDaoHibernate extends GenericDaoHibernate<DMPUser, Long> implements DMPDao {
  public DMPDaoHibernate() {
    super(DMPUser.class);
  }

  @Override
  public List<DMPUser> findDMPsForUser(User subject) {
    return getSession()
        .createQuery("from DMPUser du where du.user = :user", DMPUser.class)
        .setParameter("user", subject)
        .list();
  }

  @Override
  public List<DMPUser> findDMPsByFile(User subject, Long ecatDocument_id) {
    return getSession()
        .createQuery(
            "from DMPUser du where du.user = :user and du.dmpDownloadFile.id=:fileId ",
            DMPUser.class)
        .setParameter("user", subject)
        .setParameter("fileId", ecatDocument_id)
        .list();
  }

  @Override
  public List<DMPUser> findAllByDmpId(String dmpId, User subject) {
    return getSession()
        .createQuery(
            "from DMPUser du where du.user = :user and du.dmpId = :dmpId order by du.id desc",
            DMPUser.class)
        .setParameter("user", subject)
        .setParameter("dmpId", dmpId)
        .list();
  }

  @Override
  public void lockPlansOf(User user) {
    getSession()
        .createQuery("from User u where u.id = :id", User.class)
        .setParameter("id", user.getId())
        .setLockMode(LockModeType.PESSIMISTIC_WRITE)
        .uniqueResult();
  }

  @Override
  public void detach(DMPUser plan) {
    getSession().detach(plan);
  }
}
