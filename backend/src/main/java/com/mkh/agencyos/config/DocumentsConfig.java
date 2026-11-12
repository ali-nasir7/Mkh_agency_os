package com.mkh.agencyos.config;

import com.mkh.agencyos.documents.DocumentRenderer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Registers the framework-free PDF renderer as a bean (the documents package has no Spring dependency, so it can be unit-tested alone). */
@Configuration(proxyBeanMethods = false)
class DocumentsConfig {

    @Bean
    DocumentRenderer documentRenderer() {
        return new DocumentRenderer();
    }
}
