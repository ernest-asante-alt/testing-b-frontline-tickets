package com.frontline.tickets;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@OpenAPIDefinition(
        info = @Info(
                title = "Frontline Tickets API",
                version = "1.0.0",
                description = "Events, ticket types, retry-safe ticket claiming, claim history, and live availability."
        )
)
@SpringBootApplication
public class TicketsApiApplication {
    public static void main(String[] args) {
        SpringApplication.run(TicketsApiApplication.class, args);
    }
}
