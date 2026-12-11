package com.researchspace.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.researchspace.model.Group;
import com.researchspace.model.User;
import com.researchspace.model.comms.CommunicationStatus;
import com.researchspace.model.comms.GroupMessageOrRequest;
import com.researchspace.model.comms.MessageOrRequest;
import com.researchspace.model.comms.MessageType;
import com.researchspace.model.record.Record;
import com.researchspace.service.impl.RequestNotificationMessageGenerator;
import com.researchspace.testutils.SpringTransactionalTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class RequestNotificationMessageGeneratorTest extends SpringTransactionalTest {

  @Autowired private RequestNotificationMessageGenerator msGenerator;

  @AfterEach
  public void tearDown() throws Exception {
    super.tearDown();
  }

  @Test
  public void testUpdateStatus() {
    User u = createAndSaveUserIfNotExists("anyuser");
    MessageOrRequest mor = new MessageOrRequest(MessageType.REQUEST_EXTERNAL_SHARE);

    assertNotNull(
        msGenerator.generateMsgOnRequestStatusUpdate(
            u, u, CommunicationStatus.COMPLETED, CommunicationStatus.NEW, mor));
    assertNotNull(
        msGenerator.generateMsgOnRequestStatusUpdate(
            u, u, CommunicationStatus.REJECTED, CommunicationStatus.NEW, mor));
  }

  @Test
  public void testUpdateStatusOfWitnessREquest() throws Exception {
    User u = createAndSaveUserIfNotExists("anyuser");
    initialiseContentWithEmptyContent(u);
    Record record = createBasicDocumentInRootFolderWithText(u, "any");

    MessageOrRequest mor = new MessageOrRequest(MessageType.REQUEST_RECORD_WITNESS);
    mor.setRecord(record);

    assertNotNull(
        msGenerator.generateMsgOnRequestStatusUpdate(
            u, u, CommunicationStatus.COMPLETED, CommunicationStatus.NEW, mor));
    assertNotNull(
        msGenerator.generateMsgOnRequestStatusUpdate(
            u, u, CommunicationStatus.REJECTED, CommunicationStatus.NEW, mor));
  }

  @Test
  public void witnessResponseShowsNamesAsText() throws Exception {
    User u = createAndSaveUserIfNotExists("anyuser");
    initialiseContentWithEmptyContent(u);
    Record record = createBasicDocumentInRootFolderWithText(u, "any");
    u.setFirstName("<img src=x onerror=alert(1)>");
    record.setName("<b>doc</b>");
    MessageOrRequest mor = new MessageOrRequest(MessageType.REQUEST_RECORD_WITNESS);
    mor.setRecord(record);

    String msg =
        msGenerator.generateMsgOnRequestStatusUpdate(
            u, u, CommunicationStatus.COMPLETED, CommunicationStatus.NEW, mor);

    assertThat(msg).doesNotContain("<img", "<b>").contains("&lt;img", "&lt;b&gt;doc");
  }

  @Test
  public void groupInvitationResponseShowsNamesAsText() {
    User u = createAndSaveUserIfNotExists("anyuser");
    u.setFirstName("<img src=x onerror=alert(1)>");
    Group group = new Group("anyGroup", u);
    group.setDisplayName("<b>lab</b>");
    GroupMessageOrRequest mor = new GroupMessageOrRequest(MessageType.REQUEST_JOIN_LAB_GROUP);
    mor.setGroup(group);

    String msg =
        msGenerator.generateMsgOnRequestStatusUpdate(
            u, u, CommunicationStatus.COMPLETED, CommunicationStatus.NEW, mor);

    assertThat(msg).doesNotContain("<img", "<b>").contains("&lt;img", "&lt;b&gt;lab");
  }

  @Test
  public void collabGroupResponseShowsNamesAsText() {
    User u = createAndSaveUserIfNotExists("anyuser");
    u.setFirstName("<img src=x onerror=alert(1)>");
    MessageOrRequest mor = new MessageOrRequest(MessageType.REQUEST_EXTERNAL_SHARE);

    String msg =
        msGenerator.generateMsgOnRequestStatusUpdate(
            u, u, CommunicationStatus.COMPLETED, CommunicationStatus.NEW, mor);

    assertThat(msg).doesNotContain("<img").contains("&lt;img");
  }

  @Test
  public void otherResponseShowsNameAsText() {
    User u = createAndSaveUserIfNotExists("anyuser");
    u.setFirstName("<img src=x onerror=alert(1)>");
    MessageOrRequest mor = new MessageOrRequest(MessageType.REQUEST_SHARE_RECORD);

    String msg =
        msGenerator.generateMsgOnRequestStatusUpdate(
            u, u, CommunicationStatus.COMPLETED, CommunicationStatus.NEW, mor);

    assertThat(msg).doesNotContain("<img").contains("&lt;img");
  }

  @Test
  public void testUpdateStatusOfLabGroup() throws Exception {
    User u = createAndSaveUserIfNotExists("anyuser");
    initialiseContentWithEmptyContent(u);

    MessageOrRequest mor = new MessageOrRequest(MessageType.REQUEST_JOIN_LAB_GROUP);

    assertNotNull(
        msGenerator.generateMsgOnRequestStatusUpdate(
            u, u, CommunicationStatus.COMPLETED, CommunicationStatus.NEW, mor));
    assertNotNull(
        msGenerator.generateMsgOnRequestStatusUpdate(
            u, u, CommunicationStatus.REJECTED, CommunicationStatus.NEW, mor));
  }
}
