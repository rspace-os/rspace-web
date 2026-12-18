package com.researchspace.dao;

import com.researchspace.model.system.SystemProperty;
import com.researchspace.model.system.SystemPropertyValue;
import java.util.Collection;
import java.util.List;

/** For CRUD operations on SystemProperty (RSPAC-862) */
public interface SystemPropertyDao extends GenericDao<SystemPropertyValue, Long> {

  /**
   * Retrieves a {@link SystemPropertyValue} with the given systemPropertyName, or <code>null</code>
   * if no such property exists
   *
   * @param systemPropertyName the {@link SystemProperty}'s unique name
   * @return a SystemPropertyValue or <code>null</code> if not found
   */
  SystemPropertyValue findByPropertyName(String systemPropertyName);

  /**
   * Retrieves a {@link SystemPropertyValue} with the given systemPropertyName and community ID, or
   * <code>null</code> if no such property exists
   *
   * @param systemPropertyName the {@link SystemProperty}'s unique name
   * @param communityId ID of the community
   * @return a SystemPropertyValue or <code>null</code> if not found
   */
  SystemPropertyValue findByPropertyNameAndCommunity(String systemPropertyName, Long communityId);

  /**
   * Retrieves the values set for the given property by any of the given communities. Loads no
   * entities.
   *
   * @param systemPropertyName the {@link SystemProperty}'s unique name
   * @param communityIds ids of the communities; must not be empty
   * @return the raw values, one per community that sets the property, in no particular order
   * @throws org.hibernate.NonUniqueResultException if a community has more than one value for the
   *     property, as {@link #findByPropertyNameAndCommunity} does
   */
  List<String> findByPropertyNameAndCommunityIds(
      String systemPropertyName, Collection<Long> communityIds);

  /**
   * Retrieves a {@link SystemProperty} with the given systemPropertyName, or <code>null</code> if
   * no such property exists
   *
   * @param systemPropertyName the {@link SystemProperty}'s unique name
   * @return a SystemProperty or <code>null</code> if not found
   */
  SystemProperty findPropertyByPropertyName(String systemPropertyName);

  List<SystemProperty> listProperties();

  /**
   * Retrieves every {@link SystemPropertyValue} set by system admin
   *
   * @return
   */
  List<SystemPropertyValue> getAllSysadminProperties();

  /**
   * Retrieves every {@link SystemPropertyValue} about the specified community
   *
   * @param communityId ID of the community
   * @return
   */
  List<SystemPropertyValue> getAllByCommunity(Long communityId);

  /**
   * Retrieves every community's {@link SystemPropertyValue} for the given property
   *
   * @param systemPropertyName the {@link SystemProperty}'s unique name
   */
  List<SystemPropertyValue> getAllCommunityValues(String systemPropertyName);

  /**
   * Deletes {@link SystemPropertyValue} with foreign key to Community
   *
   * @param communityId
   * @return the number of deleted rows
   */
  int deleteSystemPropertyValueByCommunityId(Long communityId);
}
