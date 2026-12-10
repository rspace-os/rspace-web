package com.researchspace.dao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.researchspace.model.Community;
import com.researchspace.model.PropertyDescriptor;
import com.researchspace.model.User;
import com.researchspace.model.system.SystemProperty;
import com.researchspace.model.system.SystemPropertyValue;
import com.researchspace.testutils.SpringTransactionalTest;
import com.researchspace.testutils.SystemPropertyTestFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class SystemPropertyDAOTest extends SpringTransactionalTest {

  @Autowired private SystemPropertyDao dao;
  @Autowired private CommunityDao communityDao;

  @Test
  public void basicSaveLoad() {
    SystemProperty sysprop = createSystemProperty();
    SystemProperty sysprop2 = createSystemProperty();
    sysprop2.getDescriptor().setName("other");
    sysprop.setDependent(sysprop2);
    SystemPropertyValue value = new SystemPropertyValue(sysprop, "false");
    value = dao.save(value);
    SystemPropertyValue found = dao.get(value.getId());
    assertEquals(value, found);
    assertNotNull(found.getProperty());
    assertNotNull(found.getProperty().getDependent());
  }

  private SystemProperty createSystemProperty() {
    PropertyDescriptor prop = SystemPropertyTestFactory.createAPropertyDescriptor();
    prop = (PropertyDescriptor) sessionFactory.getCurrentSession().merge(prop);
    return new SystemProperty(prop);
  }

  @Test
  public void findByPropertyName() {
    assertNull(dao.findByPropertyName("unknown"));
    String KNOWN_PROPERTY = "box.available";
    SystemProperty sysprop = dao.findPropertyByPropertyName(KNOWN_PROPERTY);
    assertNotNull(sysprop);
    SystemPropertyValue syspropvalue = dao.findByPropertyName(KNOWN_PROPERTY);
    assertNotNull(syspropvalue);
  }

  @Test
  public void findByPropertyNameAndCommunityIdsReturnsValuesOfTheGivenCommunitiesOnly() {
    String property = "box.available";
    SystemProperty sysprop = dao.findPropertyByPropertyName(property);
    User admin = createAndSaveAdminUser();
    Community allowing = saveCommunity(admin);
    Community denying = saveCommunity(admin);
    Community other = saveCommunity(admin);
    dao.save(new SystemPropertyValue(sysprop, "ALLOWED", allowing));
    dao.save(new SystemPropertyValue(sysprop, "DENIED", denying));
    dao.save(new SystemPropertyValue(sysprop, "DENIED_BY_DEFAULT", other));

    assertThat(
            dao.findByPropertyNameAndCommunityIds(
                property, List.of(allowing.getId(), denying.getId())))
        .containsExactlyInAnyOrder("ALLOWED", "DENIED");
    assertThat(dao.findByPropertyNameAndCommunityIds("unknown", List.of(allowing.getId())))
        .isEmpty();
  }

  private Community saveCommunity(User admin) {
    Community community = new Community();
    community.addAdmin(admin);
    community.setUniqueName(getRandomAlphabeticString("c"));
    return communityDao.save(community);
  }
}
