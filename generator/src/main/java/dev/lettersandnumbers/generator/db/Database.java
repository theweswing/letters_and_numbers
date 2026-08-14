package dev.lettersandnumbers.generator.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * Plain JDBC connection for {@code schedule} and {@code verify} — no ORM, no connection pool; this
 * is a short-lived CLI process making a handful of statements, not a server. Same env vars as the
 * {@code api} module (docs/09-SCALING.md §3.3: config is entirely environmental); a system property
 * of the same name overrides the env var, which is what lets an integration test point this at a
 * Testcontainers Postgres without needing to fork a subprocess just to get a different environment.
 */
public final class Database {

  private Database() {}

  public static Connection connect() throws SQLException {
    String url = config("DB_URL", "jdbc:postgresql://localhost:5432/letters_and_numbers");
    String user = config("DB_USER", "letters_and_numbers");
    String password = config("DB_PASSWORD", "letters_and_numbers");
    Connection connection = DriverManager.getConnection(url, user, password);
    connection.setAutoCommit(false);
    return connection;
  }

  private static String config(String key, String fallback) {
    String systemProperty = System.getProperty(key);
    if (systemProperty != null) {
      return systemProperty;
    }
    return System.getenv().getOrDefault(key, fallback);
  }
}
