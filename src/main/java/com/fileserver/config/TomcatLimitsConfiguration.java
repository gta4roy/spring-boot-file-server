package com.fileserver.config;

import org.apache.coyote.http11.AbstractHttp11Protocol;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Align Tomcat's POST size with {@code MAX_FILE_SIZE_MB} plus multipart overhead.
 */
@Configuration
public class TomcatLimitsConfiguration {

    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> tomcatSizeLimits(AppProperties properties) {
        return factory -> factory.addConnectorCustomizers(connector -> {
            int max = (int) Math.min(Integer.MAX_VALUE, properties.maxRequestSizeBytes());
            connector.setMaxPostSize(max);
            if (connector.getProtocolHandler() instanceof AbstractHttp11Protocol<?> protocol) {
                protocol.setMaxSwallowSize(-1);
            }
        });
    }
}
