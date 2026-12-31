package com.meterian.factory.web;

import com.meterian.factory.account.FactoryAccount;
import com.meterian.factory.board.BoardState;
import com.meterian.factory.configuration.WebSettings;
import com.meterian.factory.reviews.ReviewResultsStore;
import com.sun.net.httpserver.HttpContext;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The web server of the page. Each request runs in a virtual thread, so an open event stream costs little.
 * Every answer has the security headers, and every POST from another origin gets 403 before the login check.
 */
public final class WebServer {

    private final WebSettings settings;
    private final SecurityHeaders securityHeaders = new SecurityHeaders();
    private final SameOriginCheck sameOriginCheck = new SameOriginCheck();
    private final HttpHandler pageHandler;
    private final HttpHandler loginHandler;
    private final HttpHandler eventsHandler;
    private final HttpHandler actionHandler;
    private final HttpHandler switchHandler;
    private final HttpHandler boardViewHandler;
    private final HttpHandler liveHandler;
    private final HttpHandler consoleHandler;
    private final HttpHandler reviewResultsHandler;
    private final HttpHandler avatarHandler;
    private HttpServer server;
    private ExecutorService executor;

    public WebServer(WebSettings settings, PageLogin login, PageModelSource models, WebPages pages,
            BoardState board, PageActions actions, ConsoleRenderer console,
            ReviewResultsStore reviewResults, ReviewResultsPage reviewResultsPage, FactoryAccount account) {
        this.settings = settings;
        this.pageHandler = new PageHandler(login, models, pages);
        this.loginHandler = new LoginHandler(login);
        this.eventsHandler = new EventsHandler(login, board);
        this.actionHandler = new ActionHandler(login, actions);
        this.switchHandler = new SwitchHandler(login, actions);
        this.boardViewHandler = new BoardViewHandler(login);
        this.liveHandler = new LiveHandler(login, board);
        this.consoleHandler = new ConsoleHandler(login, console);
        this.reviewResultsHandler = new ReviewResultsHandler(login, reviewResults, reviewResultsPage);
        this.avatarHandler = new AvatarHandler(login, account.avatar());
    }

    public synchronized void start() throws IOException {
        if (server != null) {
            throw new IllegalStateException("The web server runs already.");
        }
        server = HttpServer.create(new InetSocketAddress(settings.address(), settings.port()), 0);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        addContext("/", pageHandler);
        addContext("/login", loginHandler);
        addContext("/events", eventsHandler);
        addContext(ConsoleHandler.LINES_ADDRESS, consoleHandler);
        addContext("/reviews/", reviewResultsHandler);
        addContext("/issues/", actionHandler);
        addContext("/factory/", switchHandler);
        addContext("/collection/", switchHandler);
        addContext(BoardViewHandler.ADDRESS, boardViewHandler);
        addContext("/live/", liveHandler);
        addContext(AvatarHandler.ADDRESS, avatarHandler);
        addContext("/page.css", new ResourceHandler("page.css", "text/css; charset=utf-8"));
        addContext("/page.js", new ResourceHandler("page.js", "text/javascript; charset=utf-8"));
        addContext("/live.js", new ResourceHandler("live.js", "text/javascript; charset=utf-8"));
        addContext("/floor.css", new ResourceHandler("floor.css", "text/css; charset=utf-8"));
        addContext("/floor-belt.js", new ResourceHandler("floor-belt.js", "text/javascript; charset=utf-8"));
        addContext("/floor.js", new ResourceHandler("floor.js", "text/javascript; charset=utf-8"));
        server.start();
    }

    public synchronized int port() {
        if (server == null) {
            throw new IllegalStateException("The web server does not run.");
        }
        return server.getAddress().getPort();
    }

    /** Stops the server and interrupts the open event streams. A second call does nothing. */
    public synchronized void stop() {
        if (server == null) {
            return;
        }
        server.stop(0);
        executor.shutdownNow();
        server = null;
        executor = null;
    }

    private void addContext(String path, HttpHandler handler) {
        HttpContext context = server.createContext(path, handler);
        context.getFilters().add(securityHeaders);
        context.getFilters().add(sameOriginCheck);
    }
}
