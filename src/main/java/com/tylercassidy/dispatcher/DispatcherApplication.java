package com.tylercassidy.dispatcher;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@ConfigurationPropertiesScan
@SpringBootApplication
public class DispatcherApplication {
	public static void main(String[] args) {
		SpringApplication.run(DispatcherApplication.class, args);
	}

	@Bean
	@SuppressWarnings("unused") // Called by Spring.
	Clock clock() {
		return Clock.systemUTC();
	}
}
