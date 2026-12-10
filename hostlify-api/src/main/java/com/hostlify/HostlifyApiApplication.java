package com.hostlify;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class HostlifyApiApplication {

	public static void main(String[] args) {
		// All dates (due dates, late fees, curfews, scheduled jobs) are Indian dates, whatever the server's clock zone is
		java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Kolkata"));
		DatabaseBootstrap.ensureDatabaseExists();
		SpringApplication.run(HostlifyApiApplication.class, args);
	}

}
