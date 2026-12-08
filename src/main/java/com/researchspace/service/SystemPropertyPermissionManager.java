package com.researchspace.service;

import com.researchspace.model.Group;
import com.researchspace.model.User;

public interface SystemPropertyPermissionManager {

  /**
   * Returns whether this property is allowed to be used by this user. This method takes into
   * account system-wide settings and community settings.
   *
   * @param user user for which to check permissions (in case of null, just checks system wide
   *     permissions)
   * @param systemPropertyName
   * @return
   */
  boolean isPropertyAllowed(User user, String systemPropertyName);

  boolean isPropertyAllowed(User user, SystemPropertyName systemPropertyName);

  /**
   * Returns whether this property is allowed to be used by this lab group. This method takes into
   * account system-wide settings and community settings.
   *
   * @return
   */
  boolean isPropertyAllowed(Group group, String systemPropertyName);

  /**
   * Returns whether this property is allowed for at least some users: the system-wide value is
   * ALLOWED, or it is DENIED_BY_DEFAULT and a community allows it.
   */
  boolean isPropertyAllowedAnywhere(String systemPropertyName);

  /**
   * Returns which users this property is allowed for, by community, using the same rules as {@link
   * #isPropertyAllowed(User, String)}.
   */
  PropertyAudience getPropertyAudience(String systemPropertyName);
}
