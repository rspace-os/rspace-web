package com.researchspace.dao.hibernate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.researchspace.dao.hibernate.AuditDaoHibernateEnversImpl.FormAssignment;
import com.researchspace.dao.hibernate.AuditDaoHibernateEnversImpl.FormRevisionKey;
import com.researchspace.dao.hibernate.AuditDaoHibernateEnversImpl.FormRow;
import com.researchspace.model.record.RSForm;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class AuditDaoHibernateEnversImplTest {

  private static final int DEL = 2;

  @Test
  void pairMissingFromQueryCGoesToFallback() {
    RSForm found = new RSForm();
    Map<Integer, FormRow> formRows =
        Map.of(
            10, new FormRow(1L, 5, 0),
            11, new FormRow(1L, 6, 1),
            12, new FormRow(1L, 7, DEL),
            13, new FormRow(1L, null, null),
            14, new FormRow(null, null, null));

    FormAssignment assignment =
        AuditDaoHibernateEnversImpl.assignFormVersions(
            List.of(10, 11, 12, 13, 14, 15), formRows, Map.of(new FormRevisionKey(1L, 5), found));

    assertEquals(Map.of(10, found), assignment.bulk());
    assertSame(found, assignment.bulk().get(10));
    assertEquals(List.of(11, 12, 13, 14, 15), assignment.fallback());
  }

  @Test
  void queryBRevisionsChunkedAt1000() {
    List<Integer> unpaged = IntStream.range(0, 2500).boxed().toList();
    List<Integer> page = IntStream.range(0, 10).boxed().toList();

    assertEquals(
        List.of(1000, 1000, 500),
        AuditDaoHibernateEnversImpl.chunkRevisions(unpaged).stream().map(List::size).toList());
    assertEquals(List.of(page), AuditDaoHibernateEnversImpl.chunkRevisions(page));
  }
}
