package com.researchspace.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.model.Group;
import com.researchspace.model.Role;
import com.researchspace.model.User;
import com.researchspace.model.UserGroup;
import java.lang.reflect.AnnotatedElement;
import org.hibernate.annotations.Cache;
import org.hibernate.annotations.CacheConcurrencyStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The realm's loader reads these entities and collections, possibly from the Hibernate second-level
 * cache. {@link AuthorizationCacheVersions} relies on READ_WRITE semantics there: an older session
 * can never put a stale item back after a change, so a load after a publication never sees the old
 * data. NONSTRICT_READ_WRITE does not guarantee that.
 */
class AuthorizationCacheEntityStrategyTest {

  @ParameterizedTest
  @ValueSource(classes = {User.class, Group.class, UserGroup.class, Role.class})
  void entitiesTheLoaderReadsUseReadWrite(Class<?> entity) {
    assertEquals(CacheConcurrencyStrategy.READ_WRITE, strategy(cacheDeclaringClass(entity)));
  }

  @Test
  void collectionsTheLoaderReadsUseReadWrite() throws Exception {
    assertEquals(CacheConcurrencyStrategy.READ_WRITE, strategy(User.class.getMethod("getRoles")));
    assertEquals(
        CacheConcurrencyStrategy.READ_WRITE,
        strategy(Role.class.getDeclaredMethod("getPermissionStrings")));
  }

  private static Class<?> cacheDeclaringClass(Class<?> entity) {
    Class<?> type = entity;
    while (type.getAnnotation(Cache.class) == null && type.getSuperclass() != null) {
      type = type.getSuperclass();
    }
    return type;
  }

  private static CacheConcurrencyStrategy strategy(AnnotatedElement element) {
    Cache cache = element.getAnnotation(Cache.class);
    return cache == null ? null : cache.usage();
  }
}
