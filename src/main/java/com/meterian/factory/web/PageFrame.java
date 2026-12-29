package com.meterian.factory.web;

/**
 * Writes the HTML document of a page: the head, the side bar, and the content. page.js reads the content again
 * from the address in data-source. The page has no inline script and no inline style.
 */
final class PageFrame {

    private final SideBar sideBar = new SideBar();

    String render(PageModel model, PageName page, String content) {
        return render(model, page, page.contentAddress(), content);
    }

    /** The board gives a content address with the parameter view, so that the live updates keep the view. */
    String render(PageModel model, PageName page, String contentAddress, String content) {
        return "<!DOCTYPE html>"
                + "<html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<meta name=\"color-scheme\" content=\"dark\">"
                + "<title>" + writeTitle(model, page) + "</title>"
                + "<link rel=\"stylesheet\" href=\"/page.css\">"
                + "<script src=\"/page.js\" defer></script>"
                + "</head><body><div class=\"frame\">" + sideBar.render(page)
                + "<div id=\"board\" data-source=\"" + Html.escape(contentAddress) + "\">" + content + "</div>"
                + "</div></body></html>";
    }

    /** The board keeps the title of earlier versions. The number tells the tabs of the feature factories apart. */
    private static String writeTitle(PageModel model, PageName page) {
        String pageName = page == PageName.BOARD ? "" : page.label() + ", ";
        return pageName + "Factory" + model.feature().map(feature -> ", feature #" + feature.issueNumber()).orElse("");
    }
}
