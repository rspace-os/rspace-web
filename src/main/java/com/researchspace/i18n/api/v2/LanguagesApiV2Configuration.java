package com.researchspace.i18n.api.v2;

import com.researchspace.api.v2.json.ApiV2JsonBodyTypes;
import com.researchspace.api.v2.resource.ApiV2EndpointSpec;
import com.researchspace.model.collection.AccessFunction;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The language controllers' JSON binding contracts and endpoint access. */
@Configuration(proxyBeanMethods = false)
public class LanguagesApiV2Configuration {

  @Bean
  public ApiV2JsonBodyTypes languagesStrictRequestBodyTypes() {
    return new ApiV2JsonBodyTypes(
        List.of(
            LanguagePreferenceController.Replacement.class,
            LanguageSettingsAdminController.SettingsPatch.class));
  }

  /** The preference controller stays unlisted, so any signed-in caller may use it. */
  @Bean
  public ApiV2EndpointSpec languageSettingsAdminEndpointSpec() {
    return new ApiV2EndpointSpec(LanguageSettingsAdminController.class, AccessFunction.sysadmin());
  }
}
