package com.researchspace.dao.customliquibaseupdates;

import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.StructuredDocument;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import liquibase.database.Database;
import org.hibernate.Session;
import org.hibernate.search.mapper.orm.Search;
import org.hibernate.search.mapper.orm.work.SearchIndexingPlan;

/**
 * Repairs tags that the document and notebook pages stored HTML-escaped before RSDEV-1871 (commit
 * 7a60e82244). The pages wrote JSP-escaped tags back on save, so each save could add one more
 * layer: {@code R&D} became {@code R&amp;D}, then {@code R&amp;amp;D}.
 *
 * <p>Only the entities that the JSP escaping ({@code EscapeXml}) produced for characters a tag may
 * hold are decoded: {@code &amp;}, {@code &#039;} and {@code &#034;}. {@code &lt;} and {@code &gt;}
 * stay as they are, because tags may not contain {@code <} or {@code >}. Each value is decoded
 * until it stops changing, at most {@link #MAX_PASSES} times; a value still changing after that is
 * left as it was and logged. Decoding can turn {@code R&D,R&amp;D} into two identical tags, so a
 * decoded value keeps only the first of each. Changed records are reindexed in batches, since
 * {@code docTag} is a full-text field.
 */
public class UnescapeStoredTags_RSDEV1931 extends AbstractCustomLiquibaseUpdater {

  static final int MAX_PASSES = 10;
  static final int REINDEX_BATCH_SIZE = 200;

  private static final Pattern ESCAPED = Pattern.compile("&(amp|#039|#034);");
  private static final Map<String, String> DECODED = Map.of("amp", "&", "#039", "'", "#034", "\"");

  private int documents;
  private int folders;
  private int overCap;

  @Override
  public String getConfirmationMessage() {
    return String.format(
        "Unescaped tags of %d documents and %d folders or notebooks; %d values left unchanged"
            + " after %d passes",
        documents, folders, overCap, MAX_PASSES);
  }

  @Override
  protected void doExecute(Database database) {
    Session session = sessionFactory.getCurrentSession();
    List<Long> documentIds = repair(session, "StructuredDocument");
    List<Long> folderIds = repair(session, "Folder");
    documents = documentIds.size();
    folders = folderIds.size();
    session.flush();
    session.clear();
    SearchIndexingPlan indexingPlan = Search.session(session).indexingPlan();
    // read-only by default, so neither the records nor what indexing loads through them (fields,
    // parents) are written back when the session flushes
    boolean defaultReadOnly = session.isDefaultReadOnly();
    session.setDefaultReadOnly(true);
    try {
      reindex(session, indexingPlan, StructuredDocument.class, documentIds);
      reindex(session, indexingPlan, Folder.class, folderIds);
    } finally {
      session.setDefaultReadOnly(defaultReadOnly);
    }
    logger.info(getConfirmationMessage());
  }

  private List<Long> repair(Session session, String table) {
    List<Object[]> rows =
        session
            .createNativeQuery(
                "select id, docTag, tagMetaData from "
                    + table
                    + " where docTag like '%&%' or tagMetaData like '%&%'",
                Object[].class)
            .list();
    List<Long> changed = new ArrayList<>();
    for (Object[] row : rows) {
      Long id = ((Number) row[0]).longValue();
      String docTag = unescape((String) row[1], table, id);
      String tagMetaData = unescape((String) row[2], table, id);
      if (Objects.equals(docTag, row[1]) && Objects.equals(tagMetaData, row[2])) {
        continue;
      }
      String[] deduplicated = withoutDuplicateTags(docTag, tagMetaData);
      docTag = deduplicated[0];
      tagMetaData = deduplicated[1];
      session
          .createNativeMutationQuery(
              "update "
                  + table
                  + " set docTag = :docTag, tagMetaData = :tagMetaData where id = :id")
          .setParameter("docTag", docTag)
          .setParameter("tagMetaData", tagMetaData)
          .setParameter("id", id)
          .executeUpdate();
      changed.add(id);
    }
    return changed;
  }

  private String unescape(String value, String table, Long id) {
    if (value == null) {
      return null;
    }
    String current = value;
    // one extra decode only confirms that the value is stable
    for (int pass = 0; pass <= MAX_PASSES; pass++) {
      String next = decodeOnce(current);
      if (next.equals(current)) {
        return current;
      }
      current = next;
    }
    logger.warn(
        "Tags of {} {} still escaped after {} passes; left unchanged", table, id, MAX_PASSES);
    overCap++;
    return value;
  }

  static String decodeOnce(String value) {
    Matcher m = ESCAPED.matcher(value);
    return m.replaceAll(r -> Matcher.quoteReplacement(DECODED.get(r.group(1))));
  }

  /**
   * Drops repeated tags, keeping the first. When both columns hold the same number of tags, the
   * N-th metadata entry belongs to the N-th tag, so a tag is dropped from both only when its tag
   * and its metadata entry both repeat an earlier pair; otherwise each column is handled alone. It
   * runs on every value the repair changes, so it also removes duplicates (including repeated empty
   * entries) that were already there before decoding.
   */
  static String[] withoutDuplicateTags(String docTag, String tagMetaData) {
    List<String> tags = splitTags(docTag);
    List<String> metaData = splitTags(tagMetaData);
    if (tags != null && metaData != null && tags.size() == metaData.size()) {
      Set<List<String>> seen = new HashSet<>();
      List<String> keptTags = new ArrayList<>();
      List<String> keptMetaData = new ArrayList<>();
      for (int i = 0; i < tags.size(); i++) {
        if (seen.add(List.of(tags.get(i), metaData.get(i)))) {
          keptTags.add(tags.get(i));
          keptMetaData.add(metaData.get(i));
        }
      }
      return new String[] {String.join(",", keptTags), String.join(",", keptMetaData)};
    }
    return new String[] {distinctTags(tags, docTag), distinctTags(metaData, tagMetaData)};
  }

  private static List<String> splitTags(String value) {
    return value == null ? null : Arrays.asList(value.split(",", -1));
  }

  private static String distinctTags(List<String> tags, String value) {
    return tags == null ? value : String.join(",", new LinkedHashSet<>(tags));
  }

  // the batches keep the session and Hibernate Search's document buffer small
  private static void reindex(
      Session session,
      SearchIndexingPlan indexingPlan,
      Class<? extends BaseRecord> type,
      List<Long> ids) {
    for (int start = 0; start < ids.size(); start += REINDEX_BATCH_SIZE) {
      for (Long id : ids.subList(start, Math.min(start + REINDEX_BATCH_SIZE, ids.size()))) {
        BaseRecord loaded = session.get(type, id);
        if (loaded != null) {
          indexingPlan.addOrUpdate(loaded);
        }
      }
      indexingPlan.execute();
      session.clear();
    }
  }
}
