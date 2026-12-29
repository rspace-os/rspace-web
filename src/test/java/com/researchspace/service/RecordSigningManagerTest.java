package com.researchspace.service;

import static com.researchspace.model.comms.MessageType.REQUEST_RECORD_WITNESS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SecureStringUtils;
import com.researchspace.dao.SignatureDao;
import com.researchspace.model.FileProperty;
import com.researchspace.model.FileStoreRoot;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.Signature;
import com.researchspace.model.SignatureHash;
import com.researchspace.model.SignatureHashType;
import com.researchspace.model.User;
import com.researchspace.model.comms.CommunicationStatus;
import com.researchspace.model.comms.CommunicationTarget;
import com.researchspace.model.comms.MessageOrRequest;
import com.researchspace.model.comms.MessageType;
import com.researchspace.model.record.IllegalAddChildOperation;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.views.RecordCopyResult;
import com.researchspace.model.views.SigningResult;
import com.researchspace.properties.IMutablePropertyHolder;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.SpringTransactionalTest;
import com.researchspace.testutils.TestFactory;
import java.io.File;
import java.io.IOException;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class RecordSigningManagerTest extends SpringTransactionalTest {

  private @Autowired RecordSigningManager signingMgr;
  private @Autowired SignatureDao signingDao;
  private @Autowired IMutablePropertyHolder propertyHolder;
  private @Autowired RSpaceRequestManager requestMgr;
  private User user;

  @BeforeEach
  public void setUp() throws Exception {
    user = createAndSaveUserIfNotExists("newUser");
    initialiseContentWithEmptyContent(user);
    // sets up 'role' permissions for sending requests
    setUpPermissionsForUser(user);
    assertTrue(user.isContentInitialized());
    propertyHolder.setStandalone("true");
  }

  @AfterEach
  public void tearDown() throws Exception {
    RSpaceTestUtils.logout();
  }

  @Test
  public void testSignRecordWithWitness() throws Exception {
    User witnessUser = createWitness();
    logoutAndLoginAs(user);
    StructuredDocument sdoc = createBasicDocumentInRootFolderWithText(user, "any");
    assertFalse(sdoc.isSigned());
    assertFalse(signingMgr.isSigned(sdoc.getId()));

    SigningResult signResult =
        signingMgr.signRecord(
            sdoc.getId(), user, new String[] {witnessUser.getUsername()}, "statement");

    // ensure signature with content hash is immediately created
    assertThat(signResult.getSignature()).isPresent();
    Signature signature = signResult.getSignature().get();
    assertThat(signature.getHashes()).hasSize(1);
    SignatureHash signatureHash = signature.getHashes().iterator().next();
    String expectedHash = sdoc.getRecordContentHashForSigning().toHex();
    assertEquals(expectedHash, signatureHash.getHexValue());

    // reload record from DB and ensure it's signed
    StructuredDocument sdoc2 = (StructuredDocument) recordMgr.get(sdoc.getId());
    assertTrue(sdoc2.isSigned());
    assertTrue(signingMgr.isSigned(sdoc.getId()));

    // check witness has got the message:
    ISearchResults<MessageOrRequest> mesges =
        commsDao.getActiveRequestsAndMessagesForUser(
            witnessUser, PaginationCriteria.createDefaultForClass(CommunicationTarget.class));
    assertEquals(1, mesges.getTotalHits().intValue());
    assertEquals(MessageType.REQUEST_RECORD_WITNESS, mesges.getResults().get(0).getMessageType());
  }

  @Test
  public void testSignRecordAndCopy() throws Exception {
    // sign with no witnesses, record with media link
    StructuredDocument sdoc3 = createBasicDocumentInRootFolderWithText(user, "any2");
    addImageToField(sdoc3.getFields().get(0), user);
    signingMgr.signRecord(sdoc3.getId(), user, null, "statement");

    // reload record from DB, ensure it's signed
    sdoc3 = (StructuredDocument) recordMgr.get(sdoc3.getId());
    assertTrue(sdoc3.isSigned());

    // now copy signed record
    RecordCopyResult copied =
        recordMgr.copy(sdoc3.getId(), "copy", user, user.getRootFolder().getId());
    StructuredDocument copiedSDoc3 = copied.getUniqueCopy().asStrucDoc();
    // the copy should NOT be signed
    assertFalse(copiedSDoc3.isSigned());
  }

  @Test
  public void testWitnessRecord() throws Exception {
    User witnessUser = createWitness();
    logoutAndLoginAs(user);
    StructuredDocument sdoc = createBasicDocumentInRootFolderWithText(user, "any");
    assertFalse(sdoc.isSigned());
    assertFalse(signingMgr.isSigned(sdoc.getId()));

    signingMgr.signRecord(
        sdoc.getId(), user, new String[] {witnessUser.getUsername()}, "statement");
    // reload from DB
    StructuredDocument sdoc2 = (StructuredDocument) recordMgr.get(sdoc.getId());
    assertTrue(sdoc2.isSigned());
    assertTrue(signingMgr.isSigned(sdoc.getId()));

    // check witness has got the message:
    ISearchResults<MessageOrRequest> mesges =
        commsDao.getActiveRequestsAndMessagesForUser(
            witnessUser, PaginationCriteria.createDefaultForClass(CommunicationTarget.class));
    assertEquals(1, mesges.getTotalHits().intValue());
    assertEquals(REQUEST_RECORD_WITNESS, mesges.getResults().get(0).getMessageType());

    // check if witness has signed the document:
    logoutAndLoginAs(witnessUser);
    signingMgr.updateWitness(sdoc.getId(), witnessUser, true, "option");
    StructuredDocument witnessedDoc = (StructuredDocument) recordMgr.get(sdoc.getId());
    assertTrue(witnessedDoc.isSigned());
    assertTrue(signingMgr.isWitnessed(sdoc.getId()));
  }

  @Test
  public void witnessRequestStaysPendingForEachWitnessUntilThatWitnessAnswers() throws Exception {
    User rejecter = createWitness();
    User decliner = createAndSaveUserIfNotExists("witness2");
    initialiseContentWithEmptyContent(decliner);
    logoutAndLoginAs(user);
    StructuredDocument sdoc = createBasicDocumentInRootFolderWithText(user, "any");
    Long docId = sdoc.getId();
    signingMgr.signRecord(
        docId, user, new String[] {rejecter.getUsername(), decliner.getUsername()}, "statement");
    assertTrue(signingMgr.hasPendingWitnessRequest(docId, rejecter));
    assertFalse(signingMgr.hasPendingWitnessRequest(docId, user));

    // Messages and Requests updates only the recipient's status, not the Witness row
    Long requestId = signingMgr.getSignatureForRecord(docId).getWitnessRequest().getId();
    requestMgr.updateStatus(
        rejecter.getUsername(), CommunicationStatus.REJECTED, requestId, "not mine");
    assertFalse(signingMgr.hasPendingWitnessRequest(docId, rejecter));
    assertTrue(signingMgr.hasPendingWitnessRequest(docId, decliner));

    signingMgr.updateWitness(docId, decliner, false, "not mine either");
    assertFalse(signingMgr.hasPendingWitnessRequest(docId, decliner));
  }

  @Test
  public void cancelledWitnessRequestIsNotPending() throws Exception {
    User witnessUser = createWitness();
    logoutAndLoginAs(user);
    StructuredDocument sdoc = createBasicDocumentInRootFolderWithText(user, "any");
    signingMgr.signRecord(
        sdoc.getId(), user, new String[] {witnessUser.getUsername()}, "statement");
    MessageOrRequest request = signingMgr.getSignatureForRecord(sdoc.getId()).getWitnessRequest();
    request.setStatus(CommunicationStatus.CANCELLED);
    commsDao.save(request);

    assertFalse(signingMgr.hasPendingWitnessRequest(sdoc.getId(), witnessUser));
  }

  private User createWitness() throws IllegalAddChildOperation {
    User witness = createAndSaveUserIfNotExists("witness");
    initialiseContentWithEmptyContent(witness);
    return witness;
  }

  @Test
  public void testHasPermissionStringString() throws Exception {
    logoutAndLoginAs(user);
    assertEquals(
        ReauthenticationResult.WRONG,
        signingMgr.hasPermission(user.getUsername(), TESTPASSWD + "???"));
    assertEquals(
        ReauthenticationResult.OK, signingMgr.hasPermission(user.getUsername(), TESTPASSWD));
  }

  @Test
  public void testHasPermissionUserString() throws Exception {
    logoutAndLoginAs(user);
    assertEquals(
        ReauthenticationResult.WRONG, signingMgr.isReauthenticated(user, TESTPASSWD + "???"));
    assertEquals(
        ReauthenticationResult.OK, signingMgr.hasPermission(user.getUsername(), TESTPASSWD));
  }

  @Test
  public void testGetPotentialWitnesses() throws Exception {
    StructuredDocument sdoc = createBasicDocumentInRootFolderWithText(user, "any");
    // unless shared with a group
    assertThat(signingMgr.getPotentialWitnesses(sdoc, user)).isEmpty();
  }

  @Test
  public void testGetExportHashFileProperty() throws Exception {
    logoutAndLoginAs(user);
    StructuredDocument sdoc = createBasicDocumentInRootFolderWithText(user, "any");
    SigningResult signature = signingMgr.signRecord(sdoc.getId(), user, null, "statement");
    Signature sig = signature.getSignature().get();

    final Long NOT_EXISTING_FP = -1l;
    assertThat(signingMgr.getSignedExport(sig.getId(), user, NOT_EXISTING_FP)).isNotPresent();
    FileProperty fp = createAndSaveAFileProperty();
    sig.addHash(SecureStringUtils.getHashForSigning("anystring"), SignatureHashType.PDF_EXPORT, fp);
    signingDao.save(sig);

    assertThat(signingMgr.getSignedExport(sig.getId(), user, fp.getId())).isPresent();
    User other = createAndSaveRandomUser();

    // unauthorised access for other user.
    logoutAndLoginAs(other);
    Long signatureId = sig.getId();
    assertThrows(
        AuthorizationException.class,
        () -> signingMgr.getSignedExport(signatureId, other, NOT_EXISTING_FP));
  }

  private FileProperty createAndSaveAFileProperty() throws IOException {
    File anyFile = RSpaceTestUtils.getAnyPdf();
    FileStoreRoot fileRoot = fileStore.getCurrentFileStoreRoot();
    FileProperty fp = TestFactory.createAFileProperty(anyFile, user, fileRoot);
    fileStore.save(fp, anyFile, FileDuplicateStrategy.AS_NEW);
    return fp;
  }
}
