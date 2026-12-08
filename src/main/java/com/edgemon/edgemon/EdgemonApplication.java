package com.edgemon.edgemon;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@ConfigurationPropertiesScan
@SpringBootApplication
public class EdgemonApplication {

	public static void main(String[] args) {
		SpringApplication.run(EdgemonApplication.class, args);
	}

}
