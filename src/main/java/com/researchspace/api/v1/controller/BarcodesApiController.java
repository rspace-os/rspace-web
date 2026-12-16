package com.researchspace.api.v1.controller;

import com.researchspace.api.v1.BarcodesApi;
import com.researchspace.api.v1.model.ApiBarcodeRequest;
import com.researchspace.core.util.imageutils.BarcodeUtils;
import com.researchspace.model.User;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.RequestAttribute;

@ApiController
public class BarcodesApiController extends BaseApiInventoryController implements BarcodesApi {

  @Override
  public void generateBarcode(
      @Valid ApiBarcodeRequest barcodeRequest,
      BindingResult errors,
      @RequestAttribute(name = "user") User user,
      HttpServletResponse response)
      throws Exception {

    throwBindExceptionIfErrors(errors);

    String requestedCodeType = "BARCODE";
    if (barcodeRequest.getBarcodeType() != null) {
      requestedCodeType = barcodeRequest.getBarcodeType();
    }
    if (requestedCodeType.equals("BARCODE")
        && !BarcodeUtils.barcodeFitsWithinMaximumWidth(barcodeRequest.getContent())) {
      errors.rejectValue(
          "content",
          "errors.inventory.barcode.contentTooLong",
          new Object[] {BarcodeUtils.MAX_IMAGE_DIMENSION},
          null);
      throwBindExceptionIfErrors(errors);
    }

    BufferedImage codeImage = null;
    if (requestedCodeType.equals("BARCODE")) {
      codeImage =
          BarcodeUtils.generateBarcodeImage(
              barcodeRequest.getContent(),
              barcodeRequest.getImageWidth(),
              barcodeRequest.getImageHeight());
    } else if (requestedCodeType.equals("QR")) {
      codeImage =
          BarcodeUtils.generateQRCodeImage(
              barcodeRequest.getContent(),
              barcodeRequest.getImageWidth(),
              barcodeRequest.getImageHeight());
    } else {
      throw new IllegalArgumentException(
          getMessage(
              "errors.inventory.barcode.unsupportedCodeType", new Object[] {requestedCodeType}));
    }
    response.setContentType("image/png");
    ImageIO.write(codeImage, "png", response.getOutputStream());
  }
}
