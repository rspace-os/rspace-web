/** RSpace API Access your RSpace documents programmatically. */
package com.researchspace.api.v1.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.researchspace.core.util.jsonserialisers.ISO8601DateTimeDeserialiser;
import com.researchspace.core.util.jsonserialisers.ISO8601DateTimeSerialiser;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.record.Folder;
import java.util.Optional;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * An image, attachment or linked resource object, but without its binary data.
 *
 * <p>It is an API representation of an EcatMediaFile entity.
 *
 * <p>
 *
 * @implementation An unlinked ApiFile is cached. Callers receive a copy so that adding response
 *     links does not mutate the cached object. It is almost immutable apart from the <em>name</em>
 *     property. Renaming triggers eviction from the Spring cache using an event/listener mechanism.
 *     <br>
 *     If new mutable properties are added in future, they must be copied and a similar mechanism
 *     will need to be used to indicate that the cached ApiFile should be evicted.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@JsonPropertyOrder(
    value = {
      "id",
      "globalId",
      "name",
      "caption",
      "contentType",
      "created",
      "size",
      "version",
      "parentFolderId",
      "_links"
    })
public class ApiFile extends IdentifiableNameableApiObject {

  @JsonProperty("contentType")
  private String contentType;

  @JsonProperty("caption")
  private String caption;

  @JsonProperty("size")
  private Long size;

  @JsonProperty("version")
  private Integer version = 1;

  /** This is stored as millis and serialised/deserialized to IS0-8601 in UTC time. */
  @JsonProperty("created")
  @JsonSerialize(using = ISO8601DateTimeSerialiser.class)
  @JsonDeserialize(using = ISO8601DateTimeDeserialiser.class)
  private Long createdMillis;

  @JsonProperty("parentFolderId")
  private Long parentFolderId;

  public ApiFile(EcatMediaFile emf) {
    setId(emf.getId());
    setGlobalId(emf.getGlobalIdentifier());
    setName(emf.getName());
    setCaption(emf.getDescription());
    setContentType(emf.getContentType());
    setCreatedMillis(emf.getCreationDateMillis());
    setSize(emf.getSize());
    setVersion(Long.valueOf(emf.getVersion()).intValue());
    Optional<Folder> ownerParent = emf.getOwnerParent();
    ownerParent.ifPresent(folder -> setParentFolderId(folder.getId()));
  }

  /** Creates an unlinked copy suitable for a single API response. */
  public ApiFile(ApiFile source) {
    setId(source.getId());
    setGlobalId(source.getGlobalId());
    setName(source.getName());
    setContentType(source.getContentType());
    setCaption(source.getCaption());
    setSize(source.getSize());
    setVersion(source.getVersion());
    setCreatedMillis(source.getCreatedMillis());
    setParentFolderId(source.getParentFolderId());
  }
}
