package database;

import java.sql.Connection;

/** Test-only JDBC transport. Never connects to the configured/live database. */
public class SQL {
    private static final SQL INSTANCE = new SQL();
    public static Connection connection;
    public static SQL gI() { return INSTANCE; }
    public Connection getCon() { return connection; }
}
