package com.meterian.factory.web;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Gives the format of a date and a time on the pages, for example "2026-11-02 08:00". */
final class PageTime {

    private PageTime() {
    }

    static DateTimeFormatter createFormat(ZoneId zone) {
        return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone);
    }
}
