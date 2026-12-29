package com.researchspace.dao.customliquibaseupdates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.model.User;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.testutils.SpringTransactionalTest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class UnescapeStoredTags_RSDEV1931Test extends SpringTransactionalTest {

  private static final String COUNT_QUERY =
      "src/main/resources/sqlUpdates/sql/rsdev-1931-count-escaped-tags.sql";

  @Test
  void decodesEscapedAndMultiplyEscapedTagsOnly() throws Exception {
    User user = createInitAndLoginAnyUser();
    StructuredDocument escaped = createBasicDocumentInRootFolderWithText(user, "a");
    StructuredDocument multiply = createBasicDocumentInRootFolderWithText(user, "b");
    StructuredDocument literal = createBasicDocumentInRootFolderWithText(user, "c");
    StructuredDocument overCap = createBasicDocumentInRootFolderWithText(user, "d");
    Notebook notebook =
        createNotebookWithNEntries(folderDao.getRootRecordForUser(user).getId(), "nb", 0, user);
    storeTags("StructuredDocument", escaped.getId(), "R&amp;D,it&#039;s", "R&amp;D,it&#039;s");
    storeTags(
        "StructuredDocument",
        multiply.getId(),
        "R&amp;amp;amp;D,&amp;#034;q&amp;#034;",
        "R&amp;amp;amp;D__RSP_EXTONT_URL_DELIM__https://x.org/?a=1&amp;amp;b=2");
    storeTags("StructuredDocument", literal.getId(), "&lt;b&gt;,&quot;q&quot;", "&lt;b&gt;");
    String tooDeep = "R&" + "amp;".repeat(UnescapeStoredTags_RSDEV1931.MAX_PASSES + 1) + "D";
    storeTags("StructuredDocument", overCap.getId(), tooDeep, tooDeep);
    storeTags("Folder", notebook.getId(), "R&amp;D", null);

    String message = runChange().getConfirmationMessage();

    assertEquals("R&D,it's", column("StructuredDocument", "docTag", escaped.getId()));
    assertEquals("R&D,it's", column("StructuredDocument", "tagMetaData", escaped.getId()));
    assertEquals("R&D,\"q\"", column("StructuredDocument", "docTag", multiply.getId()));
    assertEquals(
        "R&D__RSP_EXTONT_URL_DELIM__https://x.org/?a=1&b=2",
        column("StructuredDocument", "tagMetaData", multiply.getId()));
    assertEquals(
        "&lt;b&gt;,&quot;q&quot;", column("StructuredDocument", "docTag", literal.getId()));
    assertEquals(tooDeep, column("StructuredDocument", "docTag", overCap.getId()));
    assertEquals("R&D", column("Folder", "docTag", notebook.getId()));
    assertTrue(
        message.startsWith("Unescaped tags of 2 documents and 1 folders or notebooks; 2 values"),
        message);

    assertTrue(
        runChange().getConfirmationMessage().startsWith("Unescaped tags of 0 documents and 0 "));
  }

  @Test
  void decodesNestedQuoteEntitiesNextToANullColumnAndDropsDuplicateTags() throws Exception {
    User user = createInitAndLoginAnyUser();
    StructuredDocument nested = createBasicDocumentInRootFolderWithText(user, "a");
    StructuredDocument duplicated = createBasicDocumentInRootFolderWithText(user, "b");
    storeTags("StructuredDocument", nested.getId(), "&amp;#039;q&amp;#034;", null);
    storeTags("StructuredDocument", duplicated.getId(), "R&D,R&amp;D,x", "R&D,R&amp;D,x");

    runChange();

    assertEquals("'q\"", column("StructuredDocument", "docTag", nested.getId()));
    assertNull(column("StructuredDocument", "tagMetaData", nested.getId()));
    assertEquals("R&D,x", column("StructuredDocument", "docTag", duplicated.getId()));
    assertEquals("R&D,x", column("StructuredDocument", "tagMetaData", duplicated.getId()));
  }

  @Test
  void countQueryCountsNestedEntitiesInEitherColumn() throws Exception {
    User user = createInitAndLoginAnyUser();
    StructuredDocument nestedTag = createBasicDocumentInRootFolderWithText(user, "a");
    StructuredDocument nestedMetaData = createBasicDocumentInRootFolderWithText(user, "b");
    StructuredDocument once = createBasicDocumentInRootFolderWithText(user, "c");
    Map<String, long[]> before = countEscapedTags();
    storeTags("StructuredDocument", nestedTag.getId(), "&amp;#039;q", null);
    storeTags("StructuredDocument", nestedMetaData.getId(), null, "&amp;#034;q");
    storeTags("StructuredDocument", once.getId(), "R&amp;D", "R&amp;D");

    Map<String, long[]> after = countEscapedTags();

    long[] documentsBefore = before.get("StructuredDocument");
    long[] documentsAfter = after.get("StructuredDocument");
    assertEquals(3, documentsAfter[0] - documentsBefore[0]);
    assertEquals(2, documentsAfter[1] - documentsBefore[1]);
    assertEquals(before.get("Folder")[1], after.get("Folder")[1]);
  }

  // source -> {escaped, multiply escaped}; null counts would fail the unboxing
  private Map<String, long[]> countEscapedTags() throws Exception {
    String sql =
        Files.readAllLines(Path.of(COUNT_QUERY)).stream()
            .filter(line -> !line.startsWith("--"))
            .collect(Collectors.joining("\n"))
            .trim()
            .replaceAll(";$", "");
    sessionFactory.getCurrentSession().flush();
    List<Object[]> rows =
        sessionFactory.getCurrentSession().createNativeQuery(sql, Object[].class).list();
    Map<String, long[]> counts = new HashMap<>();
    for (Object[] row : rows) {
      counts.put(
          (String) row[0],
          new long[] {((Number) row[1]).longValue(), ((Number) row[2]).longValue()});
    }
    return counts;
  }

  private UnescapeStoredTags_RSDEV1931 runChange() {
    UnescapeStoredTags_RSDEV1931 change = new UnescapeStoredTags_RSDEV1931();
    change.context = applicationContext;
    change.sessionFactory = sessionFactory;
    change.addBeans();
    change.doExecute(null);
    return change;
  }

  private void storeTags(String table, Long id, String docTag, String tagMetaData) {
    sessionFactory.getCurrentSession().flush();
    sessionFactory
        .getCurrentSession()
        .createNativeMutationQuery(
            "update " + table + " set docTag = :docTag, tagMetaData = :meta where id = :id")
        .setParameter("docTag", docTag)
        .setParameter("meta", tagMetaData)
        .setParameter("id", id)
        .executeUpdate();
  }

  private Object column(String table, String name, Long id) {
    return sessionFactory
        .getCurrentSession()
        .createNativeQuery("select " + name + " from " + table + " where id = :id", Object.class)
        .setParameter("id", id)
        .uniqueResult();
  }
}
