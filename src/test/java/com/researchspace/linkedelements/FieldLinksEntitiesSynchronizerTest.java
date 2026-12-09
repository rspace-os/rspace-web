package com.researchspace.linkedelements;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.dao.EcatImageDao;
import com.researchspace.dao.FieldDao;
import com.researchspace.dao.InternalLinkDao;
import com.researchspace.model.EcatImage;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.User;
import com.researchspace.model.field.Field;
import com.researchspace.model.field.TextField;
import com.researchspace.model.field.TextFieldForm;
import com.researchspace.model.netfiles.NfsElement;
import com.researchspace.model.record.RecordInformation;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.FieldManager;
import com.researchspace.service.NfsFieldLinkManager;
import com.researchspace.service.impl.FieldLinksEntitySyncImpl;
import com.researchspace.testutils.TestFactory;
import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
public class FieldLinksEntitiesSynchronizerTest {
  @Mock FieldParser parser;
  @Mock FieldDao fieldDao;
  @Mock FieldManager fieldMgr;
  @Mock InternalLinkDao internalLinkDao;
  @Mock EcatImageDao ecatimagedao;
  @Mock NfsFieldLinkManager nfsFieldLinkManager;

  User anyUser = TestFactory.createAnyUser("any");
  FieldContents emptyContent = new FieldContents();
  FieldContents contentsWithLink = new FieldContents();

  String link = "/globalId/SD1234";
  String emflink = "/globalId/GL1234";
  Long sourceId = 123L;
  Long targetId = 1234L;

  StructuredDocument sourceDoc, targetDoc;
  Field f1;
  @InjectMocks FieldLinksEntitySyncImpl sync;

  @BeforeEach
  public void setup() {
    sourceDoc = TestFactory.createAnySD();
    targetDoc = TestFactory.createAnySD();
    f1 = sourceDoc.getFields().get(0);
    sourceDoc.setId(sourceId);
    targetDoc.setId(targetId);
  }

  @Test
  public void testSyncTextLinkWithEntities() throws IOException {
    final Field permanentField1 = TestFactory.createTextFieldForm().createNewFieldFromForm();
    final Field tempField1 = (Field) permanentField1.shallowCopy();
    String incomingData = tempField1.getFieldData();
    final Field f2 = TestFactory.createTextFieldForm().createNewFieldFromForm();
    final FieldContentDelta noChangedelta =
        new FieldContentDelta(new FieldContents(), new FieldContents());
    when(parser.findFieldElementChanges(tempField1.getFieldData(), incomingData))
        .thenReturn(noChangedelta);
    // no change in content - nothing saved
    sync.syncFieldWithEntitiesOnautosave(permanentField1, tempField1, incomingData, anyUser);
    verify(internalLinkDao, Mockito.never()).saveInternalLink(Mockito.anyLong(), Mockito.anyLong());
    verify(fieldDao, never()).save(permanentField1);

    // now set a removed element:
    EcatImage el = TestFactory.createEcatImage(2L);
    FieldContents removed = new FieldContents();
    removed.getElements(EcatImage.class).add(new FieldElementLinkPair<EcatImage>(el, ""));
    // f1 has an image. we'll simulate that the text link has been
    // removed....
    permanentField1.addMediaFileLink(el);
    assertThat(permanentField1.getLinkedMediaFiles()).as(" media link was not added!").hasSize(1);
    // we'll simulate that the text link has been removed....
    final FieldContentDelta removedDelta = new FieldContentDelta(new FieldContents(), removed);
    Mockito.when(parser.findFieldElementChanges(permanentField1.getFieldData(), incomingData))
        .thenReturn(removedDelta);
    Mockito.when(parser.findFieldElementsInContent(Mockito.anyString()))
        .thenReturn(new FieldContents());
    sync.syncFieldWithEntitiesOnautosave(permanentField1, tempField1, incomingData, anyUser);
    assertTrue(
        permanentField1.getLinkedMediaFiles().iterator().next().isDeleted(),
        "media link was not marked deleted!");
    verify(fieldDao).save(permanentField1);
  }

  @Test
  public void testSyncInternalLinkAddAndRemove() throws IOException {

    RecordInformation targetRecordInfo = new RecordInformation(targetDoc);
    contentsWithLink.addElement(targetRecordInfo, link, RecordInformation.class);

    //  adds a link when it's in delta
    final FieldContentDelta addedLinkDelta = new FieldContentDelta(contentsWithLink, emptyContent);
    when(parser.findFieldElementChanges(f1.getFieldData(), link)).thenReturn(addedLinkDelta);
    sync.syncFieldWithEntitiesOnautosave(f1, (Field) f1.shallowCopy(), link, anyUser);
    verify(internalLinkDao).saveInternalLink(sourceId, targetId);

    //  tries to remove  a link when it's in delta
    final FieldContentDelta removedLinkDelta =
        new FieldContentDelta(emptyContent, contentsWithLink);
    when(parser.findFieldElementChanges(f1.getFieldData(), "")).thenReturn(removedLinkDelta);
    when(parser.findFieldElementsInContent(Mockito.anyString())).thenReturn(contentsWithLink);
    sync.syncFieldWithEntitiesOnautosave(f1, (Field) f1.shallowCopy(), "", anyUser);
    assertInternalLinkDeleted();
  }

  @Test
  public void syncInternalLinkDoesntRemoveLinkIfExistsInOtherField() throws IOException {
    RecordInformation targetRecordInfo = new RecordInformation(targetDoc);
    contentsWithLink.addElement(targetRecordInfo, link, RecordInformation.class);
    final FieldContentDelta removedLinkDelta =
        new FieldContentDelta(emptyContent, contentsWithLink);
    when(parser.findFieldElementsInContent(Mockito.anyString())).thenReturn(contentsWithLink);
    when(parser.findFieldElementChanges(f1.getFieldData(), "")).thenReturn(removedLinkDelta);
    Field extraTextField = new TextField(new TextFieldForm());
    extraTextField.setData("extraFieldContent");
    sourceDoc.addField(extraTextField);
    sync.syncFieldWithEntitiesOnautosave(f1, (Field) f1.shallowCopy(), "", anyUser);
    assertInternalLinkNotDeleted();
  }

  @Test
  public void syncEMFDoesntRemoveIfExistsMultipleTimesInField() throws IOException {
    // removing 1 emf in field
    EcatImage targetRecordInfo = TestFactory.createEcatImage(2L);
    contentsWithLink
        .getElements(EcatImage.class)
        .add(new FieldElementLinkPair<EcatImage>(targetRecordInfo, ""));
    // but there are 2 emf in field
    FieldContents remainingemf = new FieldContents();
    remainingemf
        .getElements(EcatImage.class)
        .add(new FieldElementLinkPair<EcatImage>(targetRecordInfo, ""));
    remainingemf
        .getElements(EcatImage.class)
        .add(new FieldElementLinkPair<EcatImage>(targetRecordInfo, ""));
    f1.addMediaFileLink(targetRecordInfo);
    final FieldContentDelta removedemfDelta = new FieldContentDelta(emptyContent, contentsWithLink);
    when(parser.findFieldElementChanges(f1.getFieldData(), "")).thenReturn(removedemfDelta);
    when(parser.findFieldElementsInContent(Mockito.anyString())).thenReturn(remainingemf);

    sync.syncFieldWithEntitiesOnautosave(f1, (Field) f1.shallowCopy(), "", anyUser);

    assertEMFNotDeleted(targetRecordInfo);
    f1.removeMediaFileLink(targetRecordInfo);
  }

  @Test
  public void syncInternalLinkDoesntRemoveLinkIfExistsMultipleTimesInField() throws IOException {
    // removing 1 link in text
    RecordInformation targetRecordInfo = new RecordInformation(targetDoc);
    contentsWithLink.addElement(targetRecordInfo, link, RecordInformation.class);
    // but there are 2 links in text
    FieldContents remainingLinks = new FieldContents();
    remainingLinks.addElement(targetRecordInfo, link, RecordInformation.class);
    remainingLinks.addElement(targetRecordInfo, link, RecordInformation.class);

    final FieldContentDelta removedLinkDelta =
        new FieldContentDelta(emptyContent, contentsWithLink);
    when(parser.findFieldElementChanges(f1.getFieldData(), "")).thenReturn(removedLinkDelta);
    when(parser.findFieldElementsInContent(Mockito.anyString())).thenReturn(remainingLinks);

    sync.syncFieldWithEntitiesOnautosave(f1, (Field) f1.shallowCopy(), "", anyUser);
    assertInternalLinkNotDeleted();
  }

  private void assertInternalLinkNotDeleted() {
    verify(internalLinkDao, never()).deleteInternalLink(sourceId, targetId);
    Mockito.verifyNoInteractions(internalLinkDao);
  }

  private void assertInternalLinkDeleted() {
    verify(internalLinkDao).deleteInternalLink(sourceId, targetId);
  }

  private void assertEMFNotDeleted(EcatMediaFile emf) {

    assertFalse(f1.getLinkedMediaFiles().iterator().next().isDeleted());
  }

  @Test
  public void syncInternalLinkremovingMultipleLinksToSameTargetAtOnce() throws IOException {
    // removing 2 links in text in 1 go
    RecordInformation targetRecordInfo = new RecordInformation(targetDoc);
    contentsWithLink.addElement(targetRecordInfo, link, RecordInformation.class);
    contentsWithLink.addElement(targetRecordInfo, link, RecordInformation.class);
    // but there are 2 links in text - we are removing both
    FieldContents remainingLinks = new FieldContents();
    remainingLinks.addElement(targetRecordInfo, link, RecordInformation.class);
    remainingLinks.addElement(targetRecordInfo, link, RecordInformation.class);

    final FieldContentDelta removedLinkDelta =
        new FieldContentDelta(emptyContent, contentsWithLink);
    when(parser.findFieldElementChanges(f1.getFieldData(), "")).thenReturn(removedLinkDelta);
    when(parser.findFieldElementsInContent(Mockito.anyString())).thenReturn(remainingLinks);

    sync.syncFieldWithEntitiesOnautosave(f1, (Field) f1.shallowCopy(), "", anyUser);
    assertInternalLinkDeleted();
  }

  private FieldContents nfsContents() {
    FieldContents contents = new FieldContents();
    NfsElement nfs = new NfsElement(1L, "/a.dat");
    contents.addElement(nfs, nfs.toString(), NfsElement.class);
    return contents;
  }

  @Test
  public void autosaveReindexesFilestoreLinksWhenElementsChanged() {
    Field permanent = TestFactory.createTextFieldForm().createNewFieldFromForm();
    Field temp = (Field) permanent.shallowCopy();
    FieldContentDelta added = new FieldContentDelta(nfsContents(), new FieldContents());
    when(parser.findFieldElementChanges(temp.getFieldData(), "new")).thenReturn(added);

    sync.syncFieldWithEntitiesOnautosave(permanent, temp, "new", anyUser);

    verify(nfsFieldLinkManager).reindex(permanent, "new");
  }

  @Test
  public void autosaveLeavesTheIndexAloneWhenNothingChanged() {
    Field permanent = TestFactory.createTextFieldForm().createNewFieldFromForm();
    Field temp = (Field) permanent.shallowCopy();
    when(parser.findFieldElementChanges(temp.getFieldData(), "same"))
        .thenReturn(new FieldContentDelta(new FieldContents(), new FieldContents()));

    sync.syncFieldWithEntitiesOnautosave(permanent, temp, "same", anyUser);

    verifyNoInteractions(nfsFieldLinkManager);
  }

  @Test
  public void cancelReindexesFromTheSavedContent() {
    Field permanent = TestFactory.createTextFieldForm().createNewFieldFromForm();
    Field temp = (Field) permanent.shallowCopy();
    when(parser.findFieldElementChanges(permanent, temp))
        .thenReturn(new FieldContentDelta(nfsContents(), new FieldContents()));

    sync.revertSyncFieldWithEntitiesOnCancel(permanent, temp);

    verify(nfsFieldLinkManager).reindex(permanent, permanent.getFieldData());
  }

  @Test
  public void cancelUndeletesRemovedLinksButCreatesNoNewOnes() {
    Field permanent = TestFactory.createTextFieldForm().createNewFieldFromForm();
    Field temp = (Field) permanent.shallowCopy();
    EcatImage linked = TestFactory.createEcatImage(2L);
    EcatImage neverLinked = TestFactory.createEcatImage(3L);
    permanent.addMediaFileLink(linked);
    permanent.setMediaFileLinkDeleted(linked, true);
    FieldContents removed = new FieldContents();
    removed.getElements(EcatImage.class).add(new FieldElementLinkPair<>(linked, ""));
    removed.getElements(EcatImage.class).add(new FieldElementLinkPair<>(neverLinked, ""));
    when(parser.findFieldElementChanges(permanent, temp))
        .thenReturn(new FieldContentDelta(new FieldContents(), removed));

    sync.revertSyncFieldWithEntitiesOnCancel(permanent, temp);

    assertThat(permanent.getLinkedMediaFiles())
        .singleElement()
        .satisfies(
            fa -> {
              assertEquals(linked, fa.getMediaFile());
              assertFalse(fa.isDeleted());
            });
    verify(fieldDao).save(permanent);
    verifyNoInteractions(fieldMgr);
  }
}
