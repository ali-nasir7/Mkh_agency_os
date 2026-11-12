package com.mkh.agencyos.search.internal;

import java.util.List;

public final class WiredSearch {
    private final SearchController c;
    public WiredSearch(org.springframework.jdbc.core.simple.JdbcClient jdbc) { c = new SearchController(jdbc); }
    public List<String> titles(String q) { return c.search(q).stream().map(SearchController.Hit::title).toList(); }
}
