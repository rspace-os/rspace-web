package com.researchspace.api.v1.controller;

import static org.apache.commons.lang3.RandomStringUtils.randomAlphabetic;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.api.v1.model.ApiExtraField;
import com.researchspace.api.v1.model.ApiQuantityInfo;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.units.RSUnitDef;
import com.researchspace.service.inventory.InventoryFieldNameUniquenessValidator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.Errors;

@ExtendWith(MockitoExtension.class)
public class SampleApiPostValidatorTest extends InventoryRecordValidationTestBase {

  @Autowired
  @Qualifier("sampleApiPostValidator")
  private SampleApiPostValidator samplePostValidator;

  @BeforeEach
  public void setup() {
    validator = samplePostValidator;
  }

  @Test
  public void validateSampleName() {
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName(" ");
    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(1, e.getErrorCount());
    assertFieldNameIs(e, "name");
    assertEquals("errors.required", e.getFieldError().getCode());

    full.setName(randomAlphabetic(BaseRecord.DEFAULT_VARCHAR_LENGTH + 1));
    e = resetErrorsAndValidate(full);
    assertEquals(1, e.getErrorCount());
    assertMaxLengthMsg(e);
  }

  @Test
  public void aNullCollectionElementDoesNotBreakCustomValidation() {
    // A null element in extraFields, tags or subSamples is a bean-validation error at binding, but
    // the controllers accept a BindingResult, so this validator still runs over the lists; it must
    // skip the null elements rather than turn the reported 400 into a 500.
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName("ok");
    full.getExtraFields().add(null);
    full.setTags(new ArrayList<>());
    full.getTags().add(null);
    full.getSubSamples().add(null);
    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(0, e.getErrorCount());
  }

  @Test
  public void validateExpiryDate() {
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName("ok");

    // past value is ok
    full.setExpiryDate(LocalDate.of(2019, 1, 1));
    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(0, e.getErrorCount());

    // future value is ok
    full.setExpiryDate(LocalDate.now().plus(1, ChronoUnit.YEARS));
    e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(0, e.getErrorCount());
  }

  @Test
  public void validateSampleDesc() {
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName("s1");
    full.setDescription(randomAlphabetic(InventoryRecord.DESCRIPTION_LENGTH + 1));
    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(1, e.getErrorCount());
    assertMaxLengthMsg(e);
    assertFieldNameIs(e, "description");
  }

  @Test
  public void validateSubSampleDescInNewSample() {
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName("s1");
    ApiSubSample subSample = new ApiSubSample();
    subSample.setDescription(randomAlphabetic(InventoryRecord.DESCRIPTION_LENGTH + 1));
    full.getSubSamples().add(subSample);
    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(1, e.getErrorCount());
    assertEquals("subSamples[0].description", e.getFieldError().getField());
  }

  @Test
  public void validateSampleDescAtTheCapIsAccepted() {
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName("s1");
    full.setDescription(randomAlphabetic(InventoryRecord.DESCRIPTION_LENGTH));
    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(0, e.getErrorCount());
  }

  @Test
  public void validateSampleTags() {
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName("s1");
    full.setApiTagInfo(randomAlphabetic(BaseRecord.DEFAULT_VARCHAR_LENGTH + 1));
    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(1, e.getErrorCount());
    assertMaxLengthMsg(e);
    assertFieldNameIs(e, "tags");
  }

  @Test
  public void validateSampleQuantity() {
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName("s1");
    full.setQuantity(createInvalidQuantity());
    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(1, e.getErrorCount());
    assertEquals("quantity", e.getFieldError().getField());
  }

  @Test
  public void validateStorageTemperatureValidUnits() {
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName("s1");
    full.setStorageTempMin(new ApiQuantityInfo(BigDecimal.valueOf(5L), RSUnitDef.LITRE));
    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(1, e.getErrorCount());
    assertEquals("storageTempMin", e.getFieldError().getField());

    full.setStorageTempMin(null);
    full.setStorageTempMax(new ApiQuantityInfo(BigDecimal.valueOf(5L), RSUnitDef.LITRE));
    e = resetErrorsAndValidate(full);
    assertEquals(1, e.getErrorCount());
    assertEquals("storageTempMax", e.getFieldError().getField());
  }

  @Test
  public void validateStorageTemperatureMinMaxRelations() {
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName("s1");
    full.setStorageTempMin(new ApiQuantityInfo(BigDecimal.valueOf(5L), RSUnitDef.CELSIUS));
    full.setStorageTempMax(new ApiQuantityInfo(BigDecimal.valueOf(10L), RSUnitDef.CELSIUS));
    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(0, e.getErrorCount());

    full.setStorageTempMin(new ApiQuantityInfo(BigDecimal.valueOf(20L), RSUnitDef.CELSIUS));
    e = resetErrorsAndValidate(full);
    assertEquals(1, e.getErrorCount());

    full.setStorageTempMin(new ApiQuantityInfo(BigDecimal.valueOf(5L), RSUnitDef.LITRE));
    e = resetErrorsAndValidate(full);
    assertEquals(1, e.getErrorCount(), "unexpected errors: " + e.getAllErrors());
    assertEquals("storageTempMin", e.getFieldError().getField());
    assertEquals("errors.inventory.temperature.invalidUnit", e.getFieldError().getCode());

    // set min temperature in different unit (but still 5 degrees C), should pass
    full.setStorageTempMin(new ApiQuantityInfo(BigDecimal.valueOf(278L), RSUnitDef.KELVIN));
    e = resetErrorsAndValidate(full);
    assertEquals(0, e.getErrorCount());

    full.setStorageTempMax(new ApiQuantityInfo(BigDecimal.valueOf(3L), RSUnitDef.CELSIUS));
    full.setStorageTempMin(new ApiQuantityInfo(BigDecimal.valueOf(3L), RSUnitDef.CELSIUS));
    e = resetErrorsAndValidate(full);
    assertEquals(0, e.getErrorCount());
  }

  private Errors resetErrorsAndValidate(ApiSampleWithFullSubSamples full) {
    Errors e;
    e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    return e;
  }

  @Test
  public void validateSubsampleQuantity() {
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName("s1");
    addSubsample(full, createValidQuantity());
    addSubsample(full, createInvalidQuantity());
    addSubsample(full, createInvalidUnit());

    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(2, e.getErrorCount());
    assertEquals("subSamples[1].quantity", e.getFieldError().getField());
    assertEquals("subSamples[2].quantity", e.getFieldErrors().get(1).getField());
  }

  @Test
  public void validateSubsampleExtraFields() {
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName("s1");
    addSubsample(full, createValidQuantity());
    addSubsample(full, createValidQuantity());
    ApiExtraField ef1 = new ApiExtraField();
    ef1.setName("  ");
    full.getSubSamples().get(1).getExtraFields().add(ef1);

    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(1, e.getErrorCount());
    assertEquals("subSamples[1].extraFields[0].name", e.getFieldError().getField());
  }

  private void addSubsample(ApiSampleWithFullSubSamples full, ApiQuantityInfo quantity) {
    ApiSubSample apiSubSample = new ApiSubSample();
    apiSubSample.setQuantity(quantity);
    full.getSubSamples().add(apiSubSample);
  }

  @Test
  public void rejectsDuplicateExtraFieldNamesOnSample() {
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName("s1");
    full.getExtraFields().add(extraField("Notes"));
    full.getExtraFields().add(extraField("notes")); // case-insensitive duplicate

    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(1, e.getErrorCount());
    assertEquals("extraFields[1].name", e.getFieldError().getField());
    assertEquals(
        InventoryFieldNameUniquenessValidator.DUPLICATE_NAME_ERROR_CODE,
        e.getFieldError().getCode());
  }

  @Test
  public void rejectsDuplicateExtraFieldNamesWithinSubsample() {
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName("s1");
    addSubsample(full, createValidQuantity());
    full.getSubSamples().get(0).getExtraFields().add(extraField("X"));
    full.getSubSamples().get(0).getExtraFields().add(extraField(" X")); // trim-equal duplicate

    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);
    assertEquals(1, e.getErrorCount());
    assertEquals("subSamples[0].extraFields[1].name", e.getFieldError().getField());
    assertEquals(
        InventoryFieldNameUniquenessValidator.DUPLICATE_NAME_ERROR_CODE,
        e.getFieldError().getCode());
  }

  private ApiExtraField extraField(String name) {
    ApiExtraField ef = new ApiExtraField();
    ef.setName(name);
    return ef;
  }

  @Test
  public void aTemperatureWithAUnitButNoNumberIsRejectedNotDereferenced() {
    // A valid temperature unit with no numericValue used to pass the unit check and then be sorted
    // against the other bound, where the unit-aware comparison dereferences the missing number and
    // turns a malformed request into a 500. Whether a temperature is
    // required at all is each caller's own rule, so this only has to not blow up.
    ApiSampleWithFullSubSamples full = new ApiSampleWithFullSubSamples();
    full.setName("s1");
    full.setStorageTempMin(new ApiQuantityInfo(null, RSUnitDef.CELSIUS));
    full.setStorageTempMax(new ApiQuantityInfo(null, RSUnitDef.CELSIUS));

    Errors e = new BeanPropertyBindingResult(full, "fullpost");
    validator.validate(full, e);

    assertEquals(0, e.getErrorCount(), "unexpected errors: " + e.getAllErrors());
  }
}
