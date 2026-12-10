package com.researchspace.service.inventory.impl;

import com.researchspace.api.v1.model.ApiQuantityInfo;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Configure subsample creation. <br> */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class SubSampleApiPostConfig {

  /** The id of the sample to which new subsamples should be added */
  @Min(1)
  private long sampleId;

  /** The total number of new subsamples desired, from 1 to 100. */
  @Min(1)
  @Max(100)
  private int numSubSamples;

  /** A quantity of each of the newly added subsamples. */
  private ApiQuantityInfo singleSubSampleQuantity;
}
