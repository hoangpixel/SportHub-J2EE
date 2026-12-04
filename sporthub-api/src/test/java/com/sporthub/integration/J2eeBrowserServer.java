package com.sporthub.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.SporthubApiApplication;
import com.sporthub.service.BookingTime;
import org.springframework.boot.SpringApplication;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

public class J2eeBrowserServer {
    public static void main(String[] args) throws Exception {
        var context =
                SpringApplication.run(
                        SporthubApiApplication.class,
                        "--spring.config.location=classpath:/application.properties",
                        "--spring.config.import=",
                        "--spring.datasource.url=jdbc:h2:mem:j2ee_browser;MODE=MySQL;DB_CLOSE_DELAY=-1",
                        "--spring.datasource.driver-class-name=org.h2.Driver",
                        "--spring.datasource.username=sa",
                        "--spring.datasource.password=",
                        "--spring.jpa.hibernate.ddl-auto=create-drop",
                        "--sporthub.seed.enabled=false",
                        "--sporthub.payment.mock-enabled=true",
                        "--server.address=127.0.0.1",
                        "--server.port=18086");
        if (!context.getEnvironment()
                .getProperty("spring.datasource.url", "")
                .startsWith("jdbc:h2:mem:")) {
            context.close();
            throw new IllegalStateException(
                    "Browser fixtures require an isolated H2 memory database");
        }
        var fixture = J2eeBookingFixtures.create(context, context.getBean(BookingTime.class).now());
        long reviewBookingId =
                J2eeBookingFixtures.completedReviewBooking(
                        context, fixture, context.getBean(BookingTime.class).now());
        Path file = Path.of("target/j2ee-browser-fixture.json");
        Files.createDirectories(file.getParent());
        var mapper = context.getBean(ObjectMapper.class);
        mapper.writeValue(
                file.toFile(),
                Map.of(
                        "database",
                        "jdbc:h2:mem:j2ee_browser",
                        "fixture",
                        fixture,
                        "reviewBookingId",
                        reviewBookingId,
                        "api",
                        "http://127.0.0.1:18086/api"));
        System.out.println("J2EE_BROWSER_H2_READY");
    }
}
