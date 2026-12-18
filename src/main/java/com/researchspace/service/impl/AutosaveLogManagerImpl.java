package com.researchspace.service.impl;

import com.researchspace.dao.FieldDao;
import com.researchspace.service.AutosaveLogManager;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service("autosaveLogManager")
public class AutosaveLogManagerImpl implements AutosaveLogManager {

  private final FieldDao fieldDao;

  @Autowired
  public AutosaveLogManagerImpl(FieldDao fieldDao) {
    this.fieldDao = fieldDao;
  }

  @Override
  public Long getLowestAutosaveLogId() {
    return fieldDao.getLowestAutosaveLogId();
  }

  @Override
  public Long getHighestAutosaveLogId() {
    return fieldDao.getHighestAutosaveLogId();
  }

  @Override
  public int deleteAutosaveLogsCreatedBefore(long fromId, long toIdExclusive, Instant cutoff) {
    return fieldDao.deleteAutosaveLogsCreatedBefore(fromId, toIdExclusive, cutoff);
  }
}
