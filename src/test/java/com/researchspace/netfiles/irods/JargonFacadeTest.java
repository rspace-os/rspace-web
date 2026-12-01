package com.researchspace.netfiles.irods;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import org.irods.jargon.core.connection.IRODSAccount;
import org.irods.jargon.core.exception.JargonException;
import org.irods.jargon.core.pub.IRODSAccessObjectFactory;
import org.irods.jargon.core.pub.io.IRODSFile;
import org.irods.jargon.core.pub.io.IRODSFileFactory;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class JargonFacadeTest {

  private static final String HOME = "/tempZone/home/alice";

  @Mock private IRODSAccessObjectFactory accessObjectFactory;
  @Mock private IRODSFileFactory fileFactory;
  @Mock private IRODSFile file;
  @Mock private IRODSAccount account;

  @ParameterizedTest
  @ValueSource(strings = {"/data/raw", HOME + "/data/raw"})
  void isCollectionAsksAboutTheAbsolutePathADownloadReads(String path) throws JargonException {
    JargonFacade facade = new JargonFacade();
    ReflectionTestUtils.setField(facade, "accessObjectFactory", accessObjectFactory);
    when(account.getHomeDirectory()).thenReturn(HOME);
    when(accessObjectFactory.getIRODSFileFactory(account)).thenReturn(fileFactory);
    when(fileFactory.instanceIRODSFile(HOME + "/data/raw")).thenReturn(file);
    when(file.isDirectory()).thenReturn(true);

    assertTrue(facade.isCollection(path, account));
  }
}
