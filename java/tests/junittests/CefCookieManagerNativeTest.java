// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package tests.junittests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.cef.CefRequestContextSettings;
import org.cef.browser.CefRequestContext;
import org.cef.network.CefCookie;
import org.cef.network.CefCookieManager;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@NativeCefTest
class CefCookieManagerNativeTest {
    private static final String TEST_URL = "https://cookie-manager.test/";
    private static final long TIMEOUT_SECONDS = 15;
    private static final long VISIT_TIMEOUT_MILLIS = 100;

    @Test
    void preservesCookieExpiryDates() throws Exception {
        // Millisecond timestamps of current dates need more than 32 bits, so this covers the full
        // width of the Java to native date conversion. CEF receives dates with second precision.
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Date nextWeek = Date.from(now.plus(7, ChronoUnit.DAYS));
        Date lastWeek = Date.from(now.minus(7, ChronoUnit.DAYS));

        CefRequestContext context = CefRequestContext.createContext(new CefRequestContextSettings(), null);
        assertNotNull(context);
        CefCookieManager cookieManager = null;
        try {
            CountDownLatch ready = new CountDownLatch(1);
            cookieManager = context.getCookieManager(ready::countDown);
            assertNotNull(cookieManager);
            assertTrue(ready.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "Timed out waiting for the cookie manager");

            assertTrue(cookieManager.setCookie(TEST_URL, createCookie("persistent", now, nextWeek)));
            assertTrue(cookieManager.setCookie(TEST_URL, createCookie("expired", now, lastWeek)));
            // CEF drops rejected cookies silently. Cookies are stored in call order, so the other
            // two are guaranteed to be processed once this last one is visible.
            assertTrue(cookieManager.setCookie(TEST_URL, createCookie("session", now, null)));

            Map<String, CefCookie> cookies = awaitCookies(cookieManager, "session");
            assertFalse(cookies.get("session").hasExpires);
            assertNull(cookies.get("session").expires);
            assertFalse(cookies.containsKey("expired"));
            CefCookie persistent = cookies.get("persistent");
            assertNotNull(persistent, "The cookie with a future expiry date was dropped");
            assertTrue(persistent.hasExpires);
            assertEquals(nextWeek, persistent.expires);
        } finally {
            if (cookieManager != null) cookieManager.dispose();
            context.dispose();
        }
    }

    private static CefCookie createCookie(String name, Instant now, Date expires) {
        return new CefCookie(name, "value", "", "/", true, false, Date.from(now), Date.from(now), expires != null, expires);
    }

    /** Visits repeatedly, because CEF never calls the visitor while the store is still empty. */
    private static Map<String, CefCookie> awaitCookies(CefCookieManager cookieManager, String lastCookieName) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (System.nanoTime() < deadline) {
            Map<String, CefCookie> cookies = new ConcurrentHashMap<String, CefCookie>();
            CountDownLatch visited = new CountDownLatch(1);
            assertTrue(cookieManager.visitUrlCookies(TEST_URL, true, (cookie, count, total, delete) -> {
                cookies.put(cookie.name, cookie);
                if (count == total - 1) visited.countDown();
                return true;
            }));
            if (visited.await(VISIT_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS) && cookies.containsKey(lastCookieName)) return cookies;
        }
        throw new AssertionError("Timed out waiting for the cookie '" + lastCookieName + "'");
    }
}
