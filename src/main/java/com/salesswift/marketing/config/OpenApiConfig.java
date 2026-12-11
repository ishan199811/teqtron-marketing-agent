package com.salesswift.marketing.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

        @Bean
        public OpenAPI teqtronMarketingOpenApi() {
                return new OpenAPI()
                                .info(new Info()
                                                .title("Teqtron Marketing Agent API")
                                                .version("1.0.0")
                                                .description("Multi-agent B2B marketing platform (Orchestrator, Prospector, Researcher, Writer), "
                                                                + "Approval Desk, Knowledge Base & ICPs, HubSpot System of Record, and Backend-Only Gmail Sender."))
                                .addSecurityItem(new SecurityRequirement().addList("basicAuth"))
                                .components(new Components().addSecuritySchemes("basicAuth",
                                                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("basic")))
                                .servers(List.of(
                                                new Server().url("http://localhost:8080")
                                                                .description("Local Spring Boot server")));
        }
}
