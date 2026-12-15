package com.arunmano.opspilot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class OpspilotApplication {

	public static void main(String[] args) {
		SpringApplication.run(OpspilotApplication.class, args);
	}

}
