package com.researchspace.dao.hibernate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.model.FileProperty;
import com.researchspace.testutils.SpringTransactionalTest;
import java.util.List;
import org.hibernate.Session;
import org.junit.jupiter.api.Test;

public class SandboxTest extends SpringTransactionalTest {

  @Test
  public void testFilePropertyHqlWithSetParameterList() {
    Session session = sessionFactory.getCurrentSession();
    saveFileProperty(session, "a/b/c/12345.jpg");
    FileProperty backslashPath = saveFileProperty(session, "a\\b\\c\\12346.jpg");

    String pathWithoutBackslashes = backslashPath.getRelPath().replace("\\", "");
    FileProperty retrieved =
        session
            .createQuery(
                "from FileProperty where replace(replace(relPath, '/', ''),"
                    + " function('char', 92), '') in :paths",
                FileProperty.class)
            .setParameterList("paths", List.of(pathWithoutBackslashes))
            .uniqueResult();

    assertEquals(backslashPath, retrieved);
  }

  @Test
  public void testFilePropertyHqlWithLike() {
    Session session = sessionFactory.getCurrentSession();
    FileProperty forwardSlashPath = saveFileProperty(session, "a/b/c/12345.jpg");
    FileProperty backslashPath = saveFileProperty(session, "a\\b\\c\\12346.jpg");
    String query =
        "from FileProperty fileProperty where :value like concat('%',"
            + " replace(replace(fileProperty.relPath, '/', ''), function('char', 92), ''), '%')";

    FileProperty retrievedForwardSlashPath =
        session
            .createQuery(query, FileProperty.class)
            .setParameter("value", forwardSlashPath.getRelPath().replace("/", ""))
            .uniqueResult();
    assertEquals(forwardSlashPath, retrievedForwardSlashPath);

    String backslashPathWithoutSeparators = backslashPath.getRelPath().replace("\\", "");
    FileProperty retrievedBackslashPath =
        session
            .createQuery(query, FileProperty.class)
            .setParameter("value", backslashPathWithoutSeparators)
            .uniqueResult();
    assertEquals(backslashPath, retrievedBackslashPath);

    List<FileProperty> retrievedPaths =
        session
            .createQuery(
                "from FileProperty fileProperty where replace(replace(fileProperty.relPath, '/',"
                    + " ''), function('char', 92), '') in (:paths)",
                FileProperty.class)
            .setParameterList(
                "paths",
                List.of(
                    forwardSlashPath.getRelPath().replace("/", ""), backslashPathWithoutSeparators))
            .list();
    assertThat(retrievedPaths).hasSize(2);
  }

  private FileProperty saveFileProperty(Session session, String relativePath) {
    FileProperty fileProperty = new FileProperty();
    fileProperty.setRelPath(relativePath);
    return (FileProperty) session.merge(fileProperty);
  }
}
