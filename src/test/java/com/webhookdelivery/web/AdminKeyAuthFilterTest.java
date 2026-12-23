package com.webhookdelivery.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.webhookdelivery.web.filter.AdminKeyAuthFilter;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import org.apache.catalina.Context;
import org.apache.catalina.Wrapper;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

// Runs in a real Tomcat, because decoding the path is the server's job and a mock request would not do it.
class AdminKeyAuthFilterTest {

    private static final String KEY = "test-admin-key";

    private final Tomcat tomcat = new Tomcat();
    private int port;

    @BeforeEach
    void start(@TempDir Path directory) throws Exception {
        tomcat.setBaseDir(directory.toString());
        tomcat.setPort(0);
        tomcat.getConnector();
        Context context = tomcat.addContext("", null);

        FilterDef filter = new FilterDef();
        filter.setFilterName("admin");
        filter.setFilter(new AdminKeyAuthFilter(KEY));
        context.addFilterDef(filter);
        FilterMap everyPath = new FilterMap();
        everyPath.setFilterName("admin");
        everyPath.addURLPattern("/*");
        context.addFilterMap(everyPath);

        Wrapper servlet = Tomcat.addServlet(context, "ok", new HttpServlet() {
            @Override
            protected void service(HttpServletRequest request, HttpServletResponse response) {
                response.setStatus(200);
            }
        });
        servlet.addMapping("/");
        tomcat.start();
        port = tomcat.getConnector().getLocalPort();
    }

    @AfterEach
    void stop() throws Exception {
        tomcat.stop();
        tomcat.destroy();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/admin/tenants/ACME/rotate-key",
                "/%61dmin/tenants/ACME/rotate-key",
                "/admi%6E/tenants/ACME/rotate-key",
                "/%61%64%6d%69%6e/tenants/ACME/rotate-key"
            })
    void adminPathNeedsTheKeyHoweverItIsWritten(String path) throws Exception {
        assertEquals(401, post(path, "wrong"));
        assertEquals(200, post(path, KEY));
    }

    @Test
    void otherPathsAreNotChecked() throws Exception {
        assertEquals(200, post("/webhooks", "wrong"));
    }

    private int post(String path, String adminKey) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("X-Admin-Key", adminKey)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        }
    }
}
