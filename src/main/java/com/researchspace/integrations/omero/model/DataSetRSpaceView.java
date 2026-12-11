package com.researchspace.integrations.omero.model;

import com.researchspace.webapp.integrations.omero.JSONClient;
import jakarta.json.JsonObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import lombok.Getter;

@Getter
public class DataSetRSpaceView implements OmeroRSpaceView {
  private static final String TYPE = "dataset";
  private final Long id;
  private final Long parentId;
  private int childCounts = 0;
  private final String name;
  private final String description;
  private List<String> annotations = new ArrayList<>();
  private String omeroConnectionKey;

  public DataSetRSpaceView(JsonObject jsonDataSet, JSONClient jsonClient, Long parentID) {
    this.name = nullSafeGetString(jsonDataSet, "name");
    this.description = nullSafeGetString(jsonDataSet, "Description");
    this.id = jsonDataSet.getJsonNumber("id").longValueExact();
    this.parentId = parentID;
    this.childCounts = nullSafeGetInt(jsonDataSet, "childCount");
  }

  @Override
  public void setOmeroConnectionKey(String omeroConnectionKey) {
    this.omeroConnectionKey = omeroConnectionKey;
  }

  @Override
  public List<OmeroRSpaceView> getChildren() {
    return Collections.EMPTY_LIST;
  }

  @Override
  public String getType() {
    return TYPE;
  }
}
