package com.researchspace.service.inventory;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Request-scoped memo of the usernames that decide Inventory read access, so that a listing or
 * search checking many records resolves the current user's membership once instead of once per
 * record.
 *
 * <p>It holds only values derived from a user's community and group membership, lives for one HTTP
 * request (stored as a request attribute), and is never shared across requests or threads. {@link
 * #current()} is empty where no request is bound to the thread (background jobs, async threads,
 * plain service tests), and callers then load the membership on every check. A request that changes
 * membership sees the snapshot taken by its first check.
 *
 * <p>A loader that throws caches nothing; a loader that returns an empty set is cached for the
 * request.
 *
 * <p>Test harness: {@code MVCTestBase} is a {@code @WebAppConfiguration} test, which with Spring's
 * default listeners would bind one mock request for a whole test method. The base classes {@code
 * RealTransactionSpringTestBase} and {@code SpringTransactionalTest} replace the default listeners,
 * so no request is bound in a test body, and MockMvc binds a fresh request for each {@code
 * perform}.
 */
final class InventoryPermissionRequestMemo {

  private static final String ATTRIBUTE_NAME = InventoryPermissionRequestMemo.class.getName();

  private final Map<String, Set<String>> communityMemberUsernames = new HashMap<>();
  private final Map<String, Set<String>> groupMemberUsernames = new HashMap<>();
  private final Map<String, Set<String>> piOrLaGroupMemberUsernames = new HashMap<>();

  private InventoryPermissionRequestMemo() {}

  /**
   * @return the memo of the request bound to this thread, created on first use, or empty when no
   *     request is bound
   */
  static Optional<InventoryPermissionRequestMemo> current() {
    RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
    if (attributes == null) {
      return Optional.empty();
    }
    Object memo = attributes.getAttribute(ATTRIBUTE_NAME, RequestAttributes.SCOPE_REQUEST);
    if (memo instanceof InventoryPermissionRequestMemo) {
      return Optional.of((InventoryPermissionRequestMemo) memo);
    }
    InventoryPermissionRequestMemo created = new InventoryPermissionRequestMemo();
    attributes.setAttribute(ATTRIBUTE_NAME, created, RequestAttributes.SCOPE_REQUEST);
    return Optional.of(created);
  }

  /** The community admin plus all members of their community. */
  Set<String> communityMemberUsernames(String adminUsername, Supplier<Set<String>> loader) {
    return load(communityMemberUsernames, adminUsername, loader);
  }

  /** The user plus all members of the user's groups. */
  Set<String> groupMemberUsernames(String username, Supplier<Set<String>> loader) {
    return load(groupMemberUsernames, username, loader);
  }

  /** Members of groups where the user is PI, or lab admin with view-all enabled. */
  Set<String> piOrLaGroupMemberUsernames(String username, Supplier<Set<String>> loader) {
    return load(piOrLaGroupMemberUsernames, username, loader);
  }

  private static Set<String> load(
      Map<String, Set<String>> cache, String username, Supplier<Set<String>> loader) {
    return cache.computeIfAbsent(username, k -> Collections.unmodifiableSet(loader.get()));
  }
}
