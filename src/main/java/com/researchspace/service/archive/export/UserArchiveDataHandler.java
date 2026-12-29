package com.researchspace.service.archive.export;

import com.researchspace.archive.model.ArchiveUsers;
import com.researchspace.archive.model.IArchiveExportConfig;
import com.researchspace.core.util.TransformerUtils;
import com.researchspace.core.util.XMLReadWriteUtils;
import com.researchspace.model.Group;
import com.researchspace.model.User;
import com.researchspace.model.UserPreference;
import com.researchspace.model.preference.Preference;
import com.researchspace.service.archive.ExportImport;
import jakarta.xml.bind.JAXBException;
import java.io.File;
import java.io.IOException;
import java.util.Set;
import java.util.stream.Collectors;

/** Archive handler for exporting User and Group data */
public class UserArchiveDataHandler extends AbstractDataHandler implements ArchiveDataHandler {

  @Override
  public void archiveData(IArchiveExportConfig aconfig, File archiveAssmblyFlder)
      throws JAXBException, IOException {
    if (aconfig.isUserScope()) {
      ArchiveUsers users = new ArchiveUsers();
      Long id = getDBId(aconfig);
      User toExport = userDao.get(id);
      users.setUsers(TransformerUtils.toSet(toExport));
      users.setUserPreferences(languageChoices(users.getUsers()));
      writeUserXML(archiveAssmblyFlder, users);
    } else if (aconfig.isGroupScope()) {
      ArchiveUsers users = new ArchiveUsers();
      Long id = getDBId(aconfig);
      Group toExport = grpDao.get(id);
      users.setGroups(TransformerUtils.toSet(toExport));
      users.setUsers(toExport.getMembers());
      users.setUserGroups(toExport.getUserGroups());
      users.setUserPreferences(languageChoices(users.getUsers()));
      writeUserXML(archiveAssmblyFlder, users);
    }
  }

  /** The UI languages these users chose; users on Automatic have none. Import restores them. */
  private Set<UserPreference> languageChoices(Set<User> users) {
    return users.stream()
        .flatMap(user -> user.getUserPreferences().stream())
        .filter(preference -> Preference.UI_LANGUAGE.equals(preference.getPreference()))
        .filter(preference -> !preference.getValue().isEmpty())
        .collect(Collectors.toSet());
  }

  private void writeUserXML(File archiveAssmblyFlder, ArchiveUsers users)
      throws JAXBException, IOException {
    File usersXML = new File(archiveAssmblyFlder, ExportImport.USERS);
    try {
      XMLReadWriteUtils.toXML(usersXML, users, ArchiveUsers.class);
    } catch (Exception e) {
      throw new ExportFailureException("Failure writing " + ExportImport.USERS);
    }
    File usersXSD = new File(archiveAssmblyFlder, ExportImport.USERS_SCHEMA);
    XMLReadWriteUtils.generateSchemaFromXML(usersXSD, ArchiveUsers.class);
  }
}
