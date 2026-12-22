// Developed with funding from the Digital Research Alliance of Canada
package com.researchspace.api.v1.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import com.researchspace.api.v1.model.NfsUserFileSystem;
import com.researchspace.model.User;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.netfiles.ApiNfsCredentials;
import com.researchspace.netfiles.NfsAuthentication;
import org.junit.jupiter.api.Test;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;

class GalleryFilestoresCredentialsStoreTest {

  @Test
  void forgettingAFileSystemsLoginsKeepsThoseOfOtherFileSystems() {
    GalleryFilestoresCredentialsStore store =
        new GalleryFilestoresCredentialsStore(mock(NfsAuthentication.class));
    User alice = new User("alice");
    User bob = new User("bob");
    store
        .getCredentialsMapCache()
        .put(new NfsUserFileSystem(alice, 7L), new ApiNfsCredentials(alice, "a", "p"));
    store
        .getCredentialsMapCache()
        .put(new NfsUserFileSystem(bob, 7L), new ApiNfsCredentials(bob, "b", "p"));
    store
        .getCredentialsMapCache()
        .put(new NfsUserFileSystem(alice, 8L), new ApiNfsCredentials(alice, "a", "p"));

    store.removeCredentialsForFilesystem(7L);

    assertThat(store.getCredentialsMapCache()).containsOnlyKeys(new NfsUserFileSystem(alice, 8L));
  }

  @Test
  void aUserWithNoLoginIsToldToLogInFirst() {
    GalleryFilestoresCredentialsStore store =
        new GalleryFilestoresCredentialsStore(mock(NfsAuthentication.class));
    NfsFileSystem fileSystem = new NfsFileSystem();
    fileSystem.setId(7L);
    fileSystem.setName("zone");
    BindingResult errors = new BeanPropertyBindingResult(new Object(), "credentials");

    ExternalApiAuthorizationException refused =
        assertThrows(
            ExternalApiAuthorizationException.class,
            () ->
                store.validateCredentialsAndLoginNfs(null, errors, new User("alice"), fileSystem));

    // the Gallery opens its login dialog on this text (useGalleryListing.tsx)
    assertThat(refused.getMessage()).contains("Call '/login' endpoint first?");
  }
}
