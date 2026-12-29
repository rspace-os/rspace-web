package com.researchspace.maintenance.service.impl;

import com.researchspace.maintenance.dao.MaintenanceDao;
import com.researchspace.maintenance.model.ScheduledMaintenance;
import com.researchspace.maintenance.service.MaintenanceManager;
import com.researchspace.model.Role;
import com.researchspace.model.User;
import com.researchspace.service.MessageSourceUtils;
import java.util.List;
import org.apache.shiro.authz.AuthorizationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.orm.ObjectRetrievalFailureException;
import org.springframework.stereotype.Service;

/**
 * Next scheduled maintenance is cached by Spring. <br>
 * Any operation that updates or creates a new ScheduledMaintenance should:
 *
 * <ul>
 *   <li>Ensure subject is a sysadmin
 *   <li>add a CacheEvict annotation
 * </ul>
 */
@Service("maintenanceManager")
@CacheConfig(cacheNames = "com.researchspace.maintenance.service.impl.Maintenance")
public class MaintenanceManagerImpl implements MaintenanceManager {

  private @Autowired MaintenanceDao maintenanceDao;
  private @Autowired MessageSourceUtils messages;

  @Override
  public ScheduledMaintenance getScheduledMaintenance(Long id) {
    return maintenanceDao.get(id);
  }

  @Override
  public List<ScheduledMaintenance> getAllFutureMaintenances() {
    return maintenanceDao.getAllFutureMaintenances();
  }

  @Override
  public List<ScheduledMaintenance> getOldMaintenances() {
    return maintenanceDao.getOldMaintenances();
  }

  @Override
  @CacheEvict(allEntries = true)
  public ScheduledMaintenance saveScheduledMaintenance(
      ScheduledMaintenance maintenance, User user) {
    verifySysadminUser(user);
    if (ScheduledMaintenance.NULL.equals(maintenance)) {
      throw new IllegalArgumentException("The no-maintenance placeholder cannot be saved");
    }
    return maintenanceDao.save(maintenance);
  }

  @Override
  @CacheEvict(allEntries = true)
  public ScheduledMaintenance updateScheduledMaintenance(
      ScheduledMaintenance maintenance, User user) {
    verifySysadminUser(user);
    if (maintenance.getId() == null) {
      throw new ObjectRetrievalFailureException(ScheduledMaintenance.class, null);
    }
    ScheduledMaintenance existing = maintenanceDao.get(maintenance.getId());
    existing.setStartDate(maintenance.getStartDate());
    existing.setEndDate(maintenance.getEndDate());
    existing.setStopUserLoginDate(maintenance.getStopUserLoginDate());
    existing.setMessage(maintenance.getMessage());
    return existing;
  }

  @Override
  @CacheEvict(allEntries = true)
  public void removeScheduledMaintenance(Long id, User user) {
    verifySysadminUser(user);
    maintenanceDao.remove(id);
  }

  @Override
  @Cacheable() // the key for this is the 'SimpleKey.EMPTY' as there is no key to use here
  public ScheduledMaintenance getNextScheduledMaintenance() {
    return maintenanceDao.getNextScheduledMaintenance().orElse(ScheduledMaintenance.NULL);
  }

  private void verifySysadminUser(User user) {
    if (!user.hasRole(Role.SYSTEM_ROLE)) {
      throw new AuthorizationException(
          messages.getMessage("errors.authorization.maintenanceSysadminOnly"));
    }
  }
}
