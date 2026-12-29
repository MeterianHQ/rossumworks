package com.meterian.factory.web;

/** Writes the side bar: the logo, and one link for each page. The link of the open page is the current page. */
final class SideBar {

    private static final String ICON_START = "<svg aria-hidden=\"true\" viewBox=\"0 0 24 24\" fill=\"none\" "
            + "stroke=\"currentColor\" stroke-width=\"1.8\" stroke-linecap=\"round\" stroke-linejoin=\"round\">";
    /** A robot head, the worker of the factory. The name comes from the play R.U.R. of Karel Čapek. */
    private static final String LOGO = "<div class=\"logo\" title=\"RossumWorks\"><svg role=\"img\" "
            + "aria-label=\"RossumWorks\" viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"currentColor\" stroke-width=\"1.6\" "
            + "stroke-linecap=\"round\" stroke-linejoin=\"round\"><title>RossumWorks</title>"
            + "<path d=\"M12 6V3.2\"></path><circle cx=\"12\" cy=\"2.4\" r=\"0.9\" fill=\"currentColor\"></circle>"
            + "<path d=\"M6 6h12l2.5 3v8.5L18 21H6l-2.5-3.5V9z\"></path>"
            + "<path d=\"M7.5 10.5h3.5v3h-3.5z\" fill=\"currentColor\"></path>"
            + "<path d=\"M13 10.5h3.5v3h-3.5z\" fill=\"currentColor\"></path>"
            + "<path d=\"M8.5 17.5h7\"></path><path d=\"M10.5 16.5v2\"></path><path d=\"M13.5 16.5v2\"></path>"
            + "</svg></div>";

    String render(PageName openPage) {
        StringBuilder html = new StringBuilder("<nav class=\"side-bar\" aria-label=\"Pages\">").append(LOGO);
        for (PageName page : PageName.values()) {
            appendLink(html, page, page == openPage);
        }
        return html.append("</nav>").toString();
    }

    private void appendLink(StringBuilder html, PageName page, boolean isOpen) {
        html.append("<a class=\"side-link\" href=\"").append(page.address()).append("\" title=\"")
                .append(page.label()).append("\" aria-label=\"").append(page.label()).append("\"");
        if (isOpen) {
            html.append(" aria-current=\"page\"");
        }
        html.append(">").append(ICON_START).append(drawIcon(page)).append("</svg></a>");
    }

    private String drawIcon(PageName page) {
        return switch (page) {
            case BOARD -> "<rect x=\"3\" y=\"4\" width=\"5\" height=\"16\" rx=\"1.5\"></rect>"
                    + "<rect x=\"10\" y=\"4\" width=\"5\" height=\"11\" rx=\"1.5\"></rect>"
                    + "<rect x=\"17\" y=\"4\" width=\"4\" height=\"7\" rx=\"1.5\"></rect>";
            case CONSOLE -> "<rect x=\"3\" y=\"4\" width=\"18\" height=\"16\" rx=\"2\"></rect>"
                    + "<path d=\"M7 9l3 3-3 3\"></path><path d=\"M12 15h5\"></path>";
            case SETTINGS -> "<path d=\"M4 6h10\"></path><path d=\"M18 6h2\"></path>"
                    + "<circle cx=\"16\" cy=\"6\" r=\"2\"></circle><path d=\"M4 12h3\"></path>"
                    + "<path d=\"M11 12h9\"></path><circle cx=\"9\" cy=\"12\" r=\"2\"></circle>"
                    + "<path d=\"M4 18h11\"></path><path d=\"M19 18h1\"></path>"
                    + "<circle cx=\"17\" cy=\"18\" r=\"2\"></circle>";
        };
    }
}
