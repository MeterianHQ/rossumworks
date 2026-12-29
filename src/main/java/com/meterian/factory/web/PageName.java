package com.meterian.factory.web;

/** The pages of the side bar. Each page has its address, and the address of its content for page.js. */
enum PageName {

    BOARD("Board", "/", "/board"),
    CONSOLE("Console", "/console", "/console/content"),
    SETTINGS("Settings", "/settings", "/settings/content");

    private final String label;
    private final String address;
    private final String contentAddress;

    PageName(String label, String address, String contentAddress) {
        this.label = label;
        this.address = address;
        this.contentAddress = contentAddress;
    }

    String label() {
        return label;
    }

    String address() {
        return address;
    }

    String contentAddress() {
        return contentAddress;
    }
}
