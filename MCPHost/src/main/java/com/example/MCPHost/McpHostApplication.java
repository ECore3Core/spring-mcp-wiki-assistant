package com.example.MCPHost;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class McpHostApplication {

	public static void main(String[] args) {
		SpringApplication.run(McpHostApplication.class, args);
	}

}
