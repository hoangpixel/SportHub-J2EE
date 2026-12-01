import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

public class SharedDatabaseReadOnlyProbe {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Pass source and target repository paths");
        for (int index = 0; index < args.length; index++) {
            Path root = Path.of(args[index]).toAbsolutePath().normalize();
            Properties config = load(root.resolve("sporthub-api/src/main/resources/application.properties"));
            Properties local = load(root.resolve("sporthub-api/.env"));
            String url = resolve(config.getProperty("spring.datasource.url"), local);
            String username = resolve(config.getProperty("spring.datasource.username"), local);
            String password = resolve(config.getProperty("spring.datasource.password"), local);
            System.out.println(index == 0 ? "SOURCE declared local configuration (not proof of running profile)" : "TARGET declared local configuration");
            if (url == null || !url.startsWith("jdbc:mysql://")) {
                System.out.println("Skipped: expected an explicit MySQL URL");
                continue;
            }
            Properties credentials = new Properties();
            credentials.setProperty("user", username == null ? "" : username);
            credentials.setProperty("password", password == null ? "" : password);
            credentials.setProperty("connectTimeout", "5000");
            credentials.setProperty("socketTimeout", "5000");
            credentials.setProperty("readOnlyPropagatesToServer", "true");
            try (Connection connection = DriverManager.getConnection(url, credentials)) {
                connection.setReadOnly(true);
                connection.setAutoCommit(false);
                try (Statement statement = connection.createStatement()) {
                    statement.setQueryTimeout(5);
                    try (ResultSet rows = statement.executeQuery("SELECT @@server_uuid, DATABASE(), @@hostname, @@port, @@session.time_zone")) {
                        while (rows.next()) System.out.printf("server_uuid=%s schema=%s host=%s port=%s session_timezone=%s%n",
                                rows.getString(1), rows.getString(2), rows.getString(3), rows.getString(4), rows.getString(5));
                    }
                    try (ResultSet rows = statement.executeQuery("SELECT table_name,column_name,column_type,is_nullable FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name IN ('bookings','booking_details','payments','vouchers','voucher_usages','reviews','matches','team_members','tournament_team_members','user_sport_ranks') ORDER BY table_name,ordinal_position")) {
                        while (rows.next()) System.out.printf("column %s.%s %s nullable=%s%n", rows.getString(1), rows.getString(2), rows.getString(3), rows.getString(4));
                    }
                    try (ResultSet rows = statement.executeQuery("SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() ORDER BY table_name")) {
                        while (rows.next()) System.out.println("table " + rows.getString(1));
                    }
                    try (ResultSet rows = statement.executeQuery("SELECT table_name,index_name,non_unique,GROUP_CONCAT(column_name ORDER BY seq_in_index) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name IN ('bookings','booking_details','payments','vouchers','voucher_usages','reviews') GROUP BY table_name,index_name,non_unique ORDER BY table_name,index_name")) {
                        while (rows.next()) System.out.printf("index %s.%s non_unique=%s columns=%s%n", rows.getString(1), rows.getString(2), rows.getString(3), rows.getString(4));
                    }
                } finally {
                    connection.rollback();
                }
            } catch (SQLException failure) {
                System.out.println("Read-only probe failed; SQLState=" + failure.getSQLState() + " code=" + failure.getErrorCode());
            }
        }
    }

    private static Properties load(Path path) throws Exception {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }

    private static String resolve(String value, Properties local) {
        if (value == null || !value.startsWith("${") || !value.endsWith("}")) return value;
        String[] parts = value.substring(2, value.length() - 1).split(":", 2);
        String environment = System.getenv(parts[0]);
        return environment != null ? environment : local.getProperty(parts[0], parts.length == 2 ? parts[1] : null);
    }
}
