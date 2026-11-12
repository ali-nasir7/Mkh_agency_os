package com.mkh.agencyos.files.internal;
public final class WiredFiles {
    public static com.mkh.agencyos.files.FileStore create(org.springframework.jdbc.core.simple.JdbcClient jdbc, com.mkh.agencyos.config.AppProperties p) throws java.io.IOException {
        return new LocalFileStore(jdbc, p);
    }
}
