package com.kibootia.backend;

import java.util.Arrays;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BackendApplication {

	public static void main(String[] args) {
		if (Arrays.asList(args).contains(DatabaseMigration.COMMAND)) {
			DatabaseMigration.runAndExit(args);
		}
		SpringApplication.run(BackendApplication.class, args);
	}

}
