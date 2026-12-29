package com.researchspace.dao;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.model.User;
import com.researchspace.model.field.Field;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.testutils.SpringTransactionalTest;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;

class FieldListsOfMaterialsBatchFetchTest extends SpringTransactionalTest {

  @Test
  void loadingOneFieldsListsOfMaterialsLoadsThoseOfOtherFieldsInTheSession() {
    User user = createInitAndLoginAnyUser();
    Long doc1Id = createBasicDocumentInRootFolderWithText(user, "one").getId();
    Long doc2Id = createBasicDocumentInRootFolderWithText(user, "two").getId();
    flushDatabaseState();
    clearSessionAndEvictAll();

    Field doc1Field = ((StructuredDocument) recordMgr.get(doc1Id)).getFields().get(0);
    Field doc2Field = ((StructuredDocument) recordMgr.get(doc2Id)).getFields().get(0);
    assertFalse(Hibernate.isInitialized(doc2Field.getListsOfMaterials()));

    doc1Field.getListsOfMaterials().size();

    assertTrue(Hibernate.isInitialized(doc2Field.getListsOfMaterials()));
  }
}
