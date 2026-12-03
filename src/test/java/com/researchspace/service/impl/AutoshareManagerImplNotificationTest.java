package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.model.Group;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.model.comms.NotificationType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.LocalizedIllegalAddChildOperation;
import com.researchspace.model.views.ServiceOperationResultCollection;
import com.researchspace.service.CommunicationManager;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.SharingHandler;
import java.lang.reflect.Field;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
public class AutoshareManagerImplNotificationTest {

  @Mock private SharingHandler sharingHandler;
  @Mock private CommunicationManager communicationManager;
  @Mock private Group group;

  private AutoshareManagerImpl manager;

  @BeforeEach
  public void setUp() throws Exception {
    manager = new AutoshareManagerImpl();
    setField("messages", new MessageSourceUtils(new JsonMessageSource()));
    setField("sharingHandler", sharingHandler);
    setField("communicationManager", communicationManager);
  }

  @Test
  public void groupMemberNoticeShowsNamesAsText() {
    User subject = new User("subject");
    subject.setId(1L);
    subject.setFirstName("<img src=x onerror=alert(1)>");
    User member = new User("member");
    when(group.getMembers()).thenReturn(Set.of(subject, member));
    when(group.getDisplayName()).thenReturn("<b>lab</b>");
    when(sharingHandler.unshareAllWithGroup(subject, group, false))
        .thenReturn(allSucceededResult());

    manager.bulkUnshareAllRecords(subject, group);

    ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
    verify(communicationManager)
        .systemNotify(
            eq(NotificationType.PROCESS_COMPLETED), message.capture(), eq("member"), eq(true));
    assertThat(message.getValue())
        .doesNotContain("<img", "<b>")
        .contains("&lt;img", "&lt;b&gt;lab");
  }

  @Test
  public void allSucceededEnabled() {
    ServiceOperationResultCollection<RecordGroupSharing, RecordGroupSharing> result =
        allSucceededResult();
    assertEquals(
        "Automatic sharing is now enabled. All your previously unshared work is now shared.",
        manager.createNotificationMessage(true, result));
  }

  @Test
  public void allSucceededDisabled() {
    ServiceOperationResultCollection<RecordGroupSharing, RecordGroupSharing> result =
        allSucceededResult();
    assertEquals(
        "Automatic sharing is now disabled. All your previously shared work is now unshared.",
        manager.createNotificationMessage(false, result));
  }

  @Test
  public void partialFailureEnabledIncludesFailureList() {
    RecordGroupSharing failure = mockFailure("doc1", "SD1");
    ServiceOperationResultCollection<RecordGroupSharing, RecordGroupSharing> result =
        new ServiceOperationResultCollection<>();
    result.addResult(null);
    result.addFailure(failure);

    String message = manager.createNotificationMessage(true, result);
    assertEquals(
        "Automatic sharing is now enabled. There was a problem, some of your previously unshared"
            + " work is still unshared - doc1 - SD1.",
        message);
  }

  @Test
  public void partialFailureShowsRecordNamesAsText() {
    ServiceOperationResultCollection<RecordGroupSharing, RecordGroupSharing> result =
        new ServiceOperationResultCollection<>();
    result.addFailure(mockFailure("<img src=x onerror=alert(1)>", "SD1"));

    String message = manager.createNotificationMessage(true, result);
    assertThat(message).contains("&lt;img src=x onerror=alert(1)&gt; - SD1");
  }

  @Test
  public void mayHaveFailedDisabledIncludesExceptionMessage() {
    ServiceOperationResultCollection<RecordGroupSharing, RecordGroupSharing> result =
        new ServiceOperationResultCollection<>();
    result.addException(new RuntimeException("boom"));

    String message = manager.createNotificationMessage(false, result);
    assertEquals(
        "Setting automatic sharing to disabled may have failed. Some of your previously shared"
            + " work is still shared - boom.",
        message);
  }

  @Test
  public void mayHaveFailedDisabledResolvesLocalizedException() {
    ServiceOperationResultCollection<RecordGroupSharing, RecordGroupSharing> result =
        new ServiceOperationResultCollection<>();
    result.addException(
        new LocalizedIllegalAddChildOperation("folder.addChild.errors.cycle", "A", "B"));

    String message = manager.createNotificationMessage(false, result);

    assertEquals(
        "Setting automatic sharing to disabled may have failed. Some of your previously shared"
            + " work is still shared - Addition of [A] to  folder[B]  would produce a cycle in the"
            + " folder tree, which currently is not permitted..",
        message);
  }

  @Test
  public void mayHaveFailedShowsFolderNamesAsText() {
    ServiceOperationResultCollection<RecordGroupSharing, RecordGroupSharing> result =
        new ServiceOperationResultCollection<>();
    result.addException(
        new LocalizedIllegalAddChildOperation(
            "folder.addChild.errors.cycle", "<img src=x onerror=alert(1)>", "B"));

    String message = manager.createNotificationMessage(true, result);

    assertThat(message).doesNotContain("<img").contains("[&lt;img src=x onerror=alert(1)&gt;]");
  }

  private void setField(String name, Object value) throws Exception {
    Field field = AutoshareManagerImpl.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(manager, value);
  }

  private ServiceOperationResultCollection<RecordGroupSharing, RecordGroupSharing>
      allSucceededResult() {
    ServiceOperationResultCollection<RecordGroupSharing, RecordGroupSharing> result =
        new ServiceOperationResultCollection<>();
    result.addResult(null);
    return result;
  }

  private RecordGroupSharing mockFailure(String name, String globalId) {
    RecordGroupSharing failure = Mockito.mock(RecordGroupSharing.class);
    BaseRecord shared = Mockito.mock(BaseRecord.class);
    when(shared.getName()).thenReturn(name);
    when(shared.getGlobalIdentifier()).thenReturn(globalId);
    when(failure.getShared()).thenReturn(shared);
    return failure;
  }
}
