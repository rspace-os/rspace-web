package com.researchspace.dao;

import com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.model.FileProperty;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.Container.ContainerType;
import java.util.Collection;
import java.util.List;

/** For DAO operations on Inventory Container. */
public interface ContainerDao extends GenericDao<Container, Long> {

  /**
   * Get top-level non-deleted containers visible to the current user.
   *
   * @param pgCrit pagination details
   * @param ownedBy (optional) limits results to containers belonging to particular owner
   * @param deletedItemsOption (optional) specifies if deleted containers should be listed
   * @param type (optional) limits results to containers belonging of a particular type. if not
   *     used, all non-workbench containers are returned
   * @param user current user
   */
  ISearchResults<Container> getTopContainersForUser(
      PaginationCriteria<Container> pgCrit,
      String ownedBy,
      InventorySearchDeletedOption deletedItemsOption,
      ContainerType type,
      User user);

  /**
   * Gets all containers visible to the particular user.
   *
   * @param pgCrit
   * @param ownedBy (optional) limits results to samples belonging to particular owner
   * @param deletedItemsOption (optional) decide about including deleted samples (excluded by
   *     default)
   * @param user
   * @return
   */
  ISearchResults<Container> getAllContainersForUser(
      PaginationCriteria<Container> pgCrit,
      String ownedBy,
      InventorySearchDeletedOption deletedItemsOption,
      User user);

  /** Get container for given location id. */
  Container getContainerByLocationId(Long id);

  /**
   * Get user's workbench. This method will also create a workbench if none exists yet.
   *
   * @param user
   * @return workbench belonging to the user
   */
  Container getWorkbenchForUser(User user);

  /**
   * Find id of user's workbench. This method will also create a workbench if none exists yet.
   *
   * @param user
   * @return
   */
  Long getWorkbenchIdForUser(User user);

  /**
   * Takes a write lock on the user's workbench row, so that creates placing new items on it wait
   * for each other instead of deadlocking on its content counts. Must be the first statement of the
   * transaction (see ADR 0012 D10): later plain reads then see the content committed by any create
   * that held the lock before, so the recounted totals stay exact.
   *
   * <p>The lock goes through the non-unique (owner_id, containerType) index, so under REPEATABLE
   * READ it also holds the gaps next to the workbench's index record: a container insert by a user
   * whose index entries are adjacent may wait until this transaction ends. When the user has no
   * workbench yet, nothing is returned and only a gap is locked, so two parallel first creates for
   * that user can end in a deadlock (1213) instead of creating two workbenches.
   *
   * @return the workbench id, or null if the user has no workbench yet
   */
  Long lockWorkbenchForUser(User user);

  /**
   * The highest {@code coordX} among the container's locations, read without loading the {@code
   * locations} collection. An HQL query, so locations added earlier in the transaction are flushed
   * first and counted.
   *
   * @return the highest coordX, or 0 if the container has no locations
   */
  int getMaxLocationCoordX(Long containerId);

  List<Container> getAllUsingImage(FileProperty fileProperty);

  /**
   * Loads the barcodes of the given containers in one query, skipping containers whose barcodes are
   * already loaded. Listings that load every candidate before slicing the page call this for the
   * page's containers, so that a barcode batch does not also load off-page containers.
   */
  void loadBarcodes(Collection<Container> containers);
}
