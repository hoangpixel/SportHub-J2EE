package com.sporthub.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.SporthubApiApplication;
import com.sporthub.service.BookingTime;
import org.springframework.boot.SpringApplication;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Map;

public final class J2eeMysqlBrowserServer {
    public static void main(String[] args) throws Exception {
        var options = new ArrayList<String>();
        options.add("--spring.config.location=classpath:/application.properties");
        options.add("--spring.config.import=");
        options.add("--server.address=127.0.0.1");
        options.add("--server.port=18086");
        options.add("--logging.level.org.springframework.web=INFO");
        options.add("--logging.level.org.hibernate.SQL=INFO");
        MysqlTestEnvironment.verifiedProperties()
                .forEach((key, value) -> options.add("--" + key + "=" + value));
        var context =
                SpringApplication.run(SporthubApiApplication.class, options.toArray(String[]::new));
        var fixture = J2eeBookingFixtures.create(context, context.getBean(BookingTime.class).now());
        long reviewId =
                J2eeBookingFixtures.completedReviewBooking(
                        context, fixture, context.getBean(BookingTime.class).now());
        Path file = Path.of("target/j2ee-browser-fixture.json");
        Files.createDirectories(file.getParent());
        context.getBean(ObjectMapper.class)
                .writeValue(
                        file.toFile(),
                        Map.of(
                                "database",
                                context.getEnvironment()
                                        .getRequiredProperty("spring.datasource.url"),
                                "fixture",
                                fixture,
                                "reviewBookingId",
                                reviewId,
                                "reviewSetup",
                                "synthetic-completed-fixture",
                                "api",
                                "http://127.0.0.1:18086/api"));
        System.out.println("J2EE_BROWSER_MYSQL_READY");
    }
}
