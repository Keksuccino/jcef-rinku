// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefBrowserOsr;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Closes off-screen browsers before CEF has left its creation call stack. CEF still uses the
 * browser after OnAfterCreated returns, so a close that destroys it from inside that callback
 * takes down the whole test JVM with a native access violation instead of failing an assertion.
 */
@NativeCefTest
class CefBrowserPendingCloseNativeTest {
    private static final long CLOSE_TIMEOUT_SECONDS = 10;

    @Test
    void forcedCloseWhileCreationIsPending() throws Exception {
        assertBrowserCloses(browser -> browser.close(true), browser -> {});
    }

    @Test
    void clientDisposalWhileCreationIsPending() throws Exception {
        assertBrowserCloses(browser -> browser.getClient().dispose(), browser -> {});
    }

    @Test
    void forcedCloseFromAfterCreatedHandler() throws Exception {
        assertBrowserCloses(browser -> {}, browser -> browser.close(true));
    }

    @Test
    void unforcedCloseFromAfterCreatedHandler() throws Exception {
        assertBrowserCloses(browser -> {}, browser -> browser.close(false));
    }

    private static void assertBrowserCloses(Consumer<CefBrowser> whilePending, Consumer<CefBrowser> afterCreated) throws Exception {
        CefClient client = CefApp.getInstance().createClient();
        try {
            CompletableFuture<Boolean> closedInsideAfterCreated = new CompletableFuture<Boolean>();
            ClosableBrowser browser = new ClosableBrowser(client);
            client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
                @Override
                public void onAfterCreated(CefBrowser created) {
                    afterCreated.accept(created);
                    closedInsideAfterCreated.complete(browser.closed_.isDone());
                }
            });

            browser.createImmediately();
            whilePending.accept(browser);

            assertFalse(closedInsideAfterCreated.get(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS), "The browser must outlive its own OnAfterCreated callback");
            browser.closed_.get(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            client.dispose();
        }
    }

    private static final class ClosableBrowser extends CefBrowserOsr {
        private final CompletableFuture<Void> closed_ = new CompletableFuture<Void>();

        private ClosableBrowser(CefClient client) {
            super(client, "about:blank", false, null);
        }

        @Override
        public void onBeforeClose() {
            super.onBeforeClose();
            closed_.complete(null);
        }
    }
}
