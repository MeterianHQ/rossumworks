package com.meterian.factory.web;

import java.util.List;

/**
 * Writes the content of one view of the board. Each view has its own HTML, styles, and scripts, so a change of one
 * view does not change another view.
 */
public interface BoardViewContent {

    /** The main element of the board page. Its attribute data-view has the value of the view. */
    String render(PageModel model, BoardViewSelection selection);

    /** The addresses of the styles that only this view needs. */
    List<String> styles();

    /** The addresses of the scripts that only this view needs, in the order of their load. */
    List<String> scripts();
}
