package com.edgemon.edgemon;

import org.springframework.boot.SpringApplication;

public class TestEdgemonApplication {

	public static void main(String[] args) {
		SpringApplication.from(EdgemonApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
