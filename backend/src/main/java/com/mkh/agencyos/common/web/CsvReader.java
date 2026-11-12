package com.mkh.agencyos.common.web;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

/** RFC 4180 CSV reader (quoted fields, escaped quotes, newlines inside quotes). */
public final class CsvReader {
    private CsvReader() { }

    public static List<List<String>> read(Reader in, int maxRows) throws IOException {
        List<List<String>> rows = new ArrayList<>();
        BufferedReader r = new BufferedReader(in);
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        int c;
        boolean first = true;
        while ((c = r.read()) != -1) {
            char ch = (char) c;
            if (first) { first = false; if (ch == '﻿') continue; }
            if (quoted) {
                if (ch == '"') {
                    r.mark(1);
                    int next = r.read();
                    if (next == '"') cell.append('"');
                    else { quoted = false; if (next != -1) r.reset(); }
                } else cell.append(ch);
            } else if (ch == '"' && cell.isEmpty()) {
                quoted = true;
            } else if (ch == ',') {
                row.add(cell.toString().trim()); cell.setLength(0);
            } else if (ch == '\n' || ch == '\r') {
                if (ch == '\r') { r.mark(1); if (r.read() != '\n') r.reset(); }
                row.add(cell.toString().trim()); cell.setLength(0);
                if (!(row.size() == 1 && row.getFirst().isEmpty())) rows.add(row);
                row = new ArrayList<>();
                if (rows.size() > maxRows) throw new IllegalArgumentException("Too many rows (max " + maxRows + ")");
            } else cell.append(ch);
        }
        if (!cell.isEmpty() || !row.isEmpty()) { row.add(cell.toString().trim()); rows.add(row); }
        return rows;
    }
}
