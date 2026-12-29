package com.researchspace.dao.hibernate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.dao.AuditDao;
import com.researchspace.dao.FormDao;
import com.researchspace.dao.hibernate.AuditDaoHibernateEnversImpl.FormRevisionKey;
import com.researchspace.model.User;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.RecordFactory;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.AopTestUtils;

/** Query C of {@link AuditDaoHibernateEnversImpl#getRevisionsForDocument}: exact form versions. */
class AuditDaoHibernateEnversImplIT extends RealTransactionSpringTestBase {

  private @Autowired AuditDao dao;
  private @Autowired FormDao formDao;

  private final RecordFactory recordFactory = new RecordFactory();
  private User user;
  private RSForm formA;
  private RSForm formB;
  private FormRevisionKey ax;
  private FormRevisionKey bx;
  private FormRevisionKey by;

  /*
   * Forms A and B renamed together in revision x, then B alone in revision y, so the audit table
   * holds (A,x), (B,x) and (B,y) but no (A,y).
   */
  @BeforeEach
  void createRenamedForms() throws Exception {
    user = createInitAndLoginAnyUser();
    formA = saveNewForm("formA");
    formB = saveNewForm("formB");
    doInTransaction(
        () -> {
          rename(formA, "formA-x");
          rename(formB, "formB-x");
        });
    int x = newestRevision(formA);
    assertEquals(x, newestRevision(formB));
    doInTransaction(() -> rename(formB, "formB-y"));
    int y = newestRevision(formB);

    ax = new FormRevisionKey(formA.getId(), x);
    bx = new FormRevisionKey(formB.getId(), x);
    by = new FormRevisionKey(formB.getId(), y);
  }

  @Test
  void twoFormsEditedInOneRevisionFetchExactPairs() throws Exception {
    doInTransaction(() -> assertExactPairs(enversDao().loadFormVersions(Set.of(ax, by))));
  }

  @Test
  void pairsSpanningTwoBatchesFetchExactPairs() throws Exception {
    doInTransaction(() -> assertExactPairs(enversDao().loadFormVersions(Set.of(ax, by), 1)));
  }

  private void assertExactPairs(Map<FormRevisionKey, RSForm> versions) {
    assertEquals(Set.of(ax, by), versions.keySet());
    assertThat(versions).doesNotContainKey(bx);
    assertEquals(formNameAt(ax), versions.get(ax).getName());
    assertEquals(formNameAt(by), versions.get(by).getName());
    assertEquals("formA-x", versions.get(ax).getName());
    assertEquals("formB-y", versions.get(by).getName());
  }

  private RSForm saveNewForm(String name) {
    openTransaction();
    RSForm saved = formDao.save(recordFactory.createFormForSeleniumTests(name, "", user));
    commitTransaction();
    return saved;
  }

  private void rename(RSForm form, String name) {
    sessionFactory.getCurrentSession().get(RSForm.class, form.getId()).setName(name);
  }

  private int newestRevision(RSForm form) {
    openTransaction();
    int revision =
        dao.getNewestRevisionForEntity(RSForm.class, form.getId()).getRevision().intValue();
    commitTransaction();
    return revision;
  }

  private String formNameAt(FormRevisionKey key) {
    return dao.getObjectForRevision(RSForm.class, key.formId(), key.revision())
        .getEntity()
        .getName();
  }

  private AuditDaoHibernateEnversImpl enversDao() {
    return AopTestUtils.getUltimateTargetObject(dao);
  }
}
