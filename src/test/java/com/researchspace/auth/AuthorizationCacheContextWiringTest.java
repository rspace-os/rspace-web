package com.researchspace.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.researchspace.testutils.SpringTransactionalTest;
import java.util.Map;
import org.apache.shiro.mgt.RealmSecurityManager;
import org.apache.shiro.mgt.SecurityManager;
import org.apache.shiro.realm.Realm;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.orm.hibernate5.HibernateTransactionManager;
import org.springframework.test.util.AopTestUtils;

/** The authorisation cache is wired into every realm and the transaction manager. */
class AuthorizationCacheContextWiringTest extends SpringTransactionalTest {

  @Autowired private ApplicationContext context;
  @Autowired private AuthorizationCacheVersions versions;
  @Autowired private HibernateTransactionManager transactionManager;

  @Test
  void everyRealmUsesTheVersionService() {
    Map<String, Realm> realms = context.getBeansOfType(Realm.class);
    assertThat(realms).hasSizeGreaterThanOrEqualTo(10);
    realms.forEach((name, realm) -> assertSame(versions, target(realm).getCacheVersions(), name));
  }

  @Test
  void everyRealmInUseHasAnAuthorizationCache() {
    for (SecurityManager manager : context.getBeansOfType(SecurityManager.class).values()) {
      if (manager instanceof RealmSecurityManager realmManager) {
        for (Realm realm : realmManager.getRealms()) {
          assertNotNull(target(realm).sharedAuthorizationCache(), realm.getName());
        }
      }
    }
  }

  /** Realm beans are JDK proxies (Spring AOP). */
  private static RSpaceRealm target(Realm realm) {
    return (RSpaceRealm) AopTestUtils.getUltimateTargetObject(realm);
  }

  @Test
  void transactionManagerNotifiesTheVersionService() {
    assertThat(transactionManager.getTransactionExecutionListeners()).containsOnlyOnce(versions);
  }
}
