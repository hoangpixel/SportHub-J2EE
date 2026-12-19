import java.io.Console;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import com.mysql.cj.jdbc.MysqlDataSource;
import org.flywaydb.core.Flyway;

/** Owner-only launcher. Never invoked by Spring or the sandbox. */
public final class OwnerFlywayV4 {
    private static final String DB = "sporthub_j2ee_rank_parity_test_20261123";
    private static final String URL = "jdbc:mysql://127.0.0.1:3306/" + DB
        + "?allowMultiQueries=false&allowLoadLocalInfile=false&allowUrlInLocalInfile=false"
        + "&createDatabaseIfNotExist=false&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true";
    private static final String[] NAMES = {"V1__core_schema.sql", "V2__password_reset.sql",
        "V3__venue_court_schedule.sql", "V4__court_reservations.sql"};
    private static final String[] HASHES = {
        "4fab3c5795909fde576d00e75f5d48a3807cf56daa69ae91b5c3d75714eb63b0",
        "055d560069d87927fd0b9be650e6f4d5d1fa7b33a131aa01007443361a6353a5",
        "24b6e87e058963193b2dc0af4ef3c871ecc5d9af8fc0ae9ba2076483b9bf8120",
        "a29a47116162a914b92bf4e5392f3d341303d416d1335129ea1be314983c9a4e"};
    public static void main(String[] args) {
        try { run(args); }
        catch (Throwable failure) {
            // No exception messages/stack traces: credentials must not enter reports.
            System.err.println("STOP: " + failure.getClass().getSimpleName()
                + "; preserve schema and evidence; no retry/repair/clean.");
            for (Throwable t = failure; t != null; t = t.getCause()) {
                if (t instanceof SQLException e)
                    System.err.println("SQLState=" + e.getSQLState() + " vendorCode=" + e.getErrorCode());
            }
            System.exit(1);
        }
    }
    private static void require(boolean ok, String label) {
        if (!ok) { System.err.println("Preflight rejected: " + label); throw new IllegalStateException(); }
    }
    private static void run(String[] args) throws Exception {
        require(args.length == 1, "one migration directory argument required");
        Path dir = Path.of(args[0]).toRealPath();
        try (var entries = Files.list(dir)) { require(entries.count() == 4, "exactly V1-V4 files"); }
        for (int i = 0; i < NAMES.length; i++) {
            String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(Files.readAllBytes(dir.resolve(NAMES[i]))));
            require(sha.equals(HASHES[i]), NAMES[i] + " byte checksum");
            System.out.println("SOURCE PASS " + NAMES[i] + " SHA256=" + sha);
        }
        Console console = System.console();
        require(console != null, "interactive Windows console required; no redirected password input");
        char[] password = console.readPassword("Root password for 127.0.0.1:3306/%s: ", DB);
        require(password != null, "password input cancelled");
        MysqlDataSource ds = new MysqlDataSource();
        ds.setURL(URL); ds.setUser("root");
        ds.setPassword(new String(password));
        Arrays.fill(password, '\0');
        try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
            try (ResultSet r = s.executeQuery("SELECT DATABASE(),@@port,VERSION(),@@foreign_key_checks,@@unique_checks,@@default_storage_engine,@@hostname")) {
                require(r.next() && DB.equals(r.getString(1)) && r.getInt(2) == 3306
                    && "8.0.46".equals(r.getString(3)) && r.getInt(4) == 1 && r.getInt(5) == 1
                    && "InnoDB".equalsIgnoreCase(r.getString(6)), "target/version/checks/engine");
                System.out.println("TARGET PASS 127.0.0.1:3306/" + DB + " MySQL=" + r.getString(3) + " server=" + r.getString(7));
            }
            for (String type : List.of("TABLES", "TRIGGERS", "ROUTINES", "EVENTS")) {
                String column = type.equals("TABLES") ? "TABLE_SCHEMA" : type.equals("TRIGGERS")
                    ? "TRIGGER_SCHEMA" : type.equals("ROUTINES") ? "ROUTINE_SCHEMA" : "EVENT_SCHEMA";
                try (ResultSet r = s.executeQuery("SELECT COUNT(*) FROM information_schema." + type
                        + " WHERE " + column + "='" + DB + "'")) {
                    require(r.next() && r.getLong(1) == 0, "target must be empty: " + type);
                }
            }
        }
        require("MIGRATE V1-V4".equals(console.readLine("Type MIGRATE V1-V4 to apply to %s: ", DB)), "confirmation");
        Flyway flyway = Flyway.configure().dataSource(ds)
            .locations("filesystem:" + dir.toString().replace('\\', '/'))
            .schemas(DB).defaultSchema(DB).createSchemas(false).table("flyway_schema_history")
            .cleanDisabled(true).validateOnMigrate(true).baselineOnMigrate(false).outOfOrder(false)
            .target("4").failOnMissingLocations(true).placeholderReplacement(false)
            .skipDefaultCallbacks(true).load();
        require(flyway.info().pending().length == 4, "exactly four pending migrations");
        var result = flyway.migrate();
        flyway.validate();
        require(result.migrationsExecuted == 4 && "4".equals(flyway.info().current().getVersion().toString()), "V4 applied");
        try (Connection c = ds.getConnection(); Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT installed_rank,version,script,checksum,success FROM flyway_schema_history ORDER BY installed_rank")) {
            while (r.next()) System.out.printf("HISTORY %d | %s | %s | %s | %s%n", r.getInt(1), r.getString(2), r.getString(3), r.getString(4), r.getBoolean(5));
        }
        System.out.println("PASS V1-V4 only; V5/V6 NOT RUN; no fixtures created.");
    }
}
