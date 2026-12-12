package com.researchspace.service.impl;

import com.researchspace.core.util.FieldParserConstants;
import com.researchspace.dao.NfsDao;
import com.researchspace.linkedelements.FieldContents;
import com.researchspace.linkedelements.FieldParser;
import com.researchspace.model.User;
import com.researchspace.model.field.Field;
import com.researchspace.model.netfiles.LeadingSlashes;
import com.researchspace.model.netfiles.NfsAuthenticationType;
import com.researchspace.model.netfiles.NfsElement;
import com.researchspace.model.netfiles.NfsFieldLink;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.RecordInformation;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.netfiles.NfsFactory;
import com.researchspace.service.FilestoreAclChecker;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.NfsFieldLinkManager;
import jakarta.ws.rs.NotFoundException;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.ListUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.tuple.Triple;
import org.springframework.stereotype.Service;

@Service("nfsFieldLinkManager")
@AllArgsConstructor
@Slf4j
public class NfsFieldLinkManagerImpl implements NfsFieldLinkManager {

  private static final int PATH_BATCH_SIZE = 1000;

  private final NfsDao nfsDao;
  private final FieldParser fieldParser;
  private final IPermissionUtils permUtils;
  private final FilestoreAclChecker aclChecker;
  private final MessageSourceUtils messages;
  private final NfsFactory nfsFactory;

  @Override
  public void reindex(Field field, String content) {
    Set<Triple<Long, String, Long>> wanted = linksIn(content);
    for (NfsFieldLink row : nfsDao.getFieldLinks(field.getId())) {
      if (!wanted.remove(Triple.of(row.getFileStore().getId(), row.getRelPath(), row.getNfsId()))) {
        nfsDao.deleteFieldLink(row);
      }
    }
    for (Triple<Long, String, Long> link : wanted) {
      NfsFileStore store = nfsDao.getNfsFileStore(link.getLeft());
      if (store == null) {
        log.debug("Not indexing link to unknown filestore {} in field {}", link, field.getId());
        continue;
      }
      NfsFieldLink row = new NfsFieldLink(field, store, link.getMiddle(), link.getRight());
      if (row.getRelPath().length() > NfsFieldLink.MAX_PATH_LENGTH
          || row.getAbsolutePath().length() > NfsFieldLink.MAX_PATH_LENGTH) {
        log.warn("Not indexing link {} in field {}: path too long", link, field.getId());
        continue;
      }
      nfsDao.saveFieldLink(row);
    }
  }

  private Set<Triple<Long, String, Long>> linksIn(String content) {
    Set<Triple<Long, String, Long>> links = new HashSet<>();
    if (StringUtils.isBlank(content)) {
      return links;
    }
    FieldContents contents =
        fieldParser.findFieldElementsInContentForCssClass(
            new FieldContents(), content, FieldParserConstants.NET_FS_CLASSNAME);
    for (NfsElement element : contents.getElements(NfsElement.class).getElements()) {
      links.add(Triple.of(element.getFileStoreId(), element.getPath(), element.getNfsId()));
    }
    return links;
  }

  @Override
  public List<RecordInformation> getLinkedDocuments(
      Long filestoreId, String remotePath, User user) {
    NfsFileStore filestore = nfsDao.getNfsFileStore(filestoreId);
    if (filestore == null) {
      throw new NotFoundException(
          messages.getMessage(
              "netFileStores.errors.fileStoreNotFound", new Object[] {filestoreId}));
    }
    return getLinkedDocuments(
        filestore.getFileSystem(), List.of(filestore.getAbsolutePath(remotePath)), user);
  }

  @Override
  public List<RecordInformation> getLinkedDocuments(
      NfsFileSystem fileSystem, Collection<String> absolutePaths, User user) {
    aclChecker.assertCanRead(user, fileSystem);
    List<String> paths =
        absolutePaths.stream()
            .flatMap(path -> NfsFactory.pathsOfTheSameFile(fileSystem, path).stream())
            .distinct()
            .toList();
    Stream<StructuredDocument> linking;
    if (NfsAuthenticationType.NONE.equals(fileSystem.getAuthType())) {
      linking = documentsLinking(fileSystem, paths, null, null);
    } else {
      // two logins can see different files at one path (ADR 0015 point 2), and the client can
      // read paths with the same normalised form as different files, by their leading slashes
      linking =
          paths.stream()
              .collect(
                  Collectors.groupingBy(
                      path -> nfsFactory.spellingsOfTheSameFile(fileSystem, path)))
              .entrySet()
              .stream()
              .flatMap(
                  bySpellings ->
                      documentsLinking(
                          fileSystem, bySpellings.getValue(), user, bySpellings.getKey()));
    }
    return linking
        .collect(
            Collectors.toMap(
                StructuredDocument::getId, doc -> doc, (first, duplicate) -> first, TreeMap::new))
        .values()
        .stream()
        .map(doc -> toRecordInfoOrPlaceholder(doc, user))
        .toList();
  }

  private Stream<StructuredDocument> documentsLinking(
      NfsFileSystem fileSystem,
      Collection<String> absolutePaths,
      User filestoreOwner,
      Set<LeadingSlashes> spellings) {
    List<String> paths = absolutePaths.stream().map(NfsFieldLink::normalisePath).toList();
    // a whole S3 folder listing in one IN list can exceed the database's packet size
    return ListUtils.partition(paths, PATH_BATCH_SIZE).stream()
        .flatMap(
            batch ->
                nfsDao
                    .getDocumentsLinkingTo(fileSystem.getId(), batch, filestoreOwner, spellings)
                    .stream());
  }

  private RecordInformation toRecordInfoOrPlaceholder(StructuredDocument doc, User user) {
    if (permUtils.isPermitted(doc, PermissionType.READ, user)) {
      return doc.toRecordInfo();
    }
    RecordInformation placeholder = new RecordInformation();
    placeholder.setOwnerFullName(doc.getOwner().getFullName());
    return placeholder;
  }
}
