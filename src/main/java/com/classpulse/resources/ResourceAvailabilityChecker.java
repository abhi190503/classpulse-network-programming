package com.classpulse.resources;

import java.io.IOException;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Objects;
import javax.net.ssl.SSLException;

/** Performs a bounded HEAD request, with a GET fallback when HEAD is unsupported. */
public final class ResourceAvailabilityChecker {
    private final int connectTimeoutMillis;
    private final int readTimeoutMillis;

    public ResourceAvailabilityChecker() {
        this(Duration.ofSeconds(5), Duration.ofSeconds(5));
    }

    public ResourceAvailabilityChecker(Duration connectTimeout, Duration readTimeout) {
        this.connectTimeoutMillis = toTimeoutMillis(connectTimeout, "connectTimeout");
        this.readTimeoutMillis = toTimeoutMillis(readTimeout, "readTimeout");
    }

    public ResourceAvailability check(URL resourceUrl) {
        Objects.requireNonNull(resourceUrl, "resourceUrl");
        long startedAt = System.nanoTime();
        HttpURLConnection connection = null;
        String method = "HEAD";
        boolean connected = false;

        try {
            connection = open(resourceUrl, method);
            connection.connect();
            connected = true;
            int statusCode = connection.getResponseCode();

            if (statusCode == HttpURLConnection.HTTP_BAD_METHOD || statusCode == HttpURLConnection.HTTP_NOT_IMPLEMENTED) {
                connection.disconnect();
                method = "GET";
                connection = open(resourceUrl, method);
                connection.connect();
                connected = true;
                statusCode = connection.getResponseCode();
            }

            return response(resourceUrl, method, statusCode, safeResponseMessage(connection), startedAt);
        } catch (UnknownHostException exception) {
            return failure(resourceUrl, method, AvailabilityKind.DNS_FAILURE, exception, startedAt);
        } catch (SocketTimeoutException exception) {
            AvailabilityKind kind = connected ? AvailabilityKind.READ_TIMEOUT : AvailabilityKind.CONNECTION_TIMEOUT;
            return failure(resourceUrl, method, kind, exception, startedAt);
        } catch (SSLException exception) {
            return failure(resourceUrl, method, AvailabilityKind.TLS_FAILURE, exception, startedAt);
        } catch (ConnectException exception) {
            return failure(resourceUrl, method, AvailabilityKind.CONNECTION_FAILURE, exception, startedAt);
        } catch (IOException exception) {
            return failure(resourceUrl, method, AvailabilityKind.NETWORK_ERROR, exception, startedAt);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private HttpURLConnection open(URL resourceUrl, String method) throws IOException {
        if (!(resourceUrl.openConnection() instanceof HttpURLConnection connection)) {
            throw new IOException("Only HTTP and HTTPS connections are supported.");
        }
        connection.setRequestMethod(method);
        connection.setConnectTimeout(connectTimeoutMillis);
        connection.setReadTimeout(readTimeoutMillis);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        return connection;
    }

    private static ResourceAvailability response(URL resourceUrl, String method, int statusCode,
            String statusMessage, long startedAt) {
        return new ResourceAvailability(
                resourceUrl,
                method,
                statusCode,
                statusMessage,
                classifyStatus(statusCode),
                elapsedSince(startedAt),
                null);
    }

    private static ResourceAvailability failure(URL resourceUrl, String method, AvailabilityKind kind,
            IOException exception, long startedAt) {
        String message = exception.getMessage();
        String details = message == null || message.isBlank() ? kind.displayName() : message;
        return new ResourceAvailability(resourceUrl, method, null, null, kind, elapsedSince(startedAt), details);
    }

    private static String safeResponseMessage(HttpURLConnection connection) {
        try {
            return connection.getResponseMessage();
        } catch (IOException exception) {
            return null;
        }
    }

    private static AvailabilityKind classifyStatus(int statusCode) {
        if (statusCode >= 200 && statusCode < 300) {
            return AvailabilityKind.SUCCESS;
        }
        if (statusCode >= 300 && statusCode < 400) {
            return AvailabilityKind.REDIRECT;
        }
        if (statusCode >= 400 && statusCode < 500) {
            return AvailabilityKind.CLIENT_ERROR;
        }
        if (statusCode >= 500 && statusCode < 600) {
            return AvailabilityKind.SERVER_ERROR;
        }
        return AvailabilityKind.NETWORK_ERROR;
    }

    private static Duration elapsedSince(long startedAt) {
        return Duration.ofNanos(System.nanoTime() - startedAt);
    }

    private static int toTimeoutMillis(Duration timeout, String parameterName) {
        Objects.requireNonNull(timeout, parameterName);
        if (timeout.isZero() || timeout.isNegative() || timeout.toMillis() > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(parameterName + " must be a positive duration within integer milliseconds.");
        }
        return Math.toIntExact(timeout.toMillis());
    }
}
