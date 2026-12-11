package com.salesswift.marketing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
public class MarketingAgentApplication {

	public static void main(String[] args) {
		SpringApplication.run(MarketingAgentApplication.class, args);
	}

	@Configuration
	@EnableScheduling
	@ConditionalOnProperty(name = "teqtron.schedule.enabled", havingValue = "true", matchIfMissing = true)
	static class SchedulingConfiguration {
	}
}
