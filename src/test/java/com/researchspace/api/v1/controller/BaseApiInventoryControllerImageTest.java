package com.researchspace.api.v1.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

import com.researchspace.files.service.FileStore;
import com.researchspace.model.FileProperty;
import jakarta.ws.rs.NotFoundException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
class BaseApiInventoryControllerImageTest {

  @Mock FileStore fileStore;
  @InjectMocks BaseApiInventoryController controller;

  private final FileProperty imageFileProp = createImageFileProperty();

  @Test
  void missingImageFileThrowsNotFound() {
    when(fileStore.retrieve(imageFileProp)).thenReturn(Optional.empty());

    assertThrows(
        NotFoundException.class, () -> controller.doImageResponse(null, () -> imageFileProp));
  }

  @Test
  void imageStreamIsClosedAfterRead() throws IOException {
    File image = new File("src/test/resources/Picture1.png");
    FileInputStream fis = new FileInputStream(image);
    when(fileStore.retrieve(imageFileProp)).thenReturn(Optional.of(fis));

    ResponseEntity<byte[]> response = controller.doImageResponse(null, () -> imageFileProp);

    assertEquals(image.length(), response.getBody().length);
    assertFalse(fis.getChannel().isOpen());
  }

  private static FileProperty createImageFileProperty() {
    FileProperty fileProperty = new FileProperty();
    fileProperty.setFileName("Picture1.png");
    return fileProperty;
  }
}
