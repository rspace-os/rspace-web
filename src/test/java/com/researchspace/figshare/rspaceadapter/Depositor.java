package com.researchspace.figshare.rspaceadapter;

import com.researchspace.repository.spi.ExternalId;
import com.researchspace.repository.spi.IDepositor;
import java.util.List;
import lombok.Value;

// simple implementation for testing purposes
@Value
public class Depositor implements IDepositor {

  private String email, uniqueName;
  private List<ExternalId> externalIds;
}
