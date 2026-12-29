/*
    This file is part of RouteConverter.

    RouteConverter is free software; you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation; either version 2 of the License, or
    (at your option) any later version.

    RouteConverter is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with RouteConverter; if not, write to the Free Software
    Foundation, Inc., 51 Franklin St, Fifth Floor, Boston, MA  02110-1301  USA

    Copyright (C) 2007 Christian Pesch. All Rights Reserved.
*/

package slash.navigation.googlemaps;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.ParseException;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import slash.common.helpers.APIKeyRegistry;
import slash.navigation.rest.Get;
import slash.navigation.rest.Post;
import slash.navigation.rest.exception.ServiceUnavailableException;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.function.Function;

/**
 * Sends JSON requests to the newer Google APIs, which have a host per API, take the API key and the
 * requested fields as headers and report errors as HTTP status with a JSON body.
 *
 * @author Christian Pesch
 */

class GoogleJsonClient {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String API_KEY_HEADER = "X-Goog-Api-Key";
    private static final String FIELD_MASK_HEADER = "X-Goog-FieldMask";
    // snapping to a road blocks the user interface while it waits for the response
    private static final int GET_TIMEOUT_SECONDS = 5;

    record Response(int statusCode, String body) {
    }

    interface Transport {
        /**
         * @param fieldMask the requested fields, or null for an API without field masks
         * @param body      the JSON to post, or null for a GET request
         */
        Response execute(String url, String apiKey, String fieldMask, String body) throws IOException;
    }

    private final Transport transport;
    private final Function<String, String> apiKeySupplier;

    GoogleJsonClient() {
        this(GoogleJsonClient::send, apiType -> APIKeyRegistry.getInstance().getAPIKey("google", apiType));
    }

    GoogleJsonClient(Transport transport, Function<String, String> apiKeySupplier) {
        this.transport = transport;
        this.apiKeySupplier = apiKeySupplier;
    }

    // not executeAsString since that logs the body of errors, in which Google may quote the API key
    private static Response send(String url, String apiKey, String fieldMask, String body) throws IOException {
        if (body == null) {
            Get get = new Get(url);
            get.setHeader(API_KEY_HEADER, apiKey);
            if (fieldMask != null)
                get.setHeader(FIELD_MASK_HEADER, fieldMask);
            get.setResponseTimeoutSeconds(GET_TIMEOUT_SECONDS);
            return get.execute(GoogleJsonClient::toResponse);
        }

        Post post = new Post(url);
        post.setHeader(API_KEY_HEADER, apiKey);
        post.setHeader(FIELD_MASK_HEADER, fieldMask);
        post.setBody(body, ContentType.APPLICATION_JSON);
        return post.execute(GoogleJsonClient::toResponse);
    }

    static Response toResponse(ClassicHttpResponse response) throws IOException, ParseException {
        return new Response(response.getCode(), response.getEntity() != null ? EntityUtils.toString(response.getEntity(), Integer.MAX_VALUE) : "");
    }

    /**
     * Like {@link #post}, for the APIs that take their request as URL.
     *
     * @param fieldMask null for an API without field masks
     */
    JsonNode get(String apiType, String url, String fieldMask) throws IOException {
        return execute(apiType, url, fieldMask, null);
    }

    /**
     * @param apiType   the name under which the usage of the API key is counted
     * @param fieldMask the fields of the response; they also decide about the price of the request
     * @throws ServiceUnavailableException if Google rejects the API key or the quota is exceeded
     * @throws FileNotFoundException       if Google does not know what the URL names, for example a place
     * @throws IOException                 if the request fails otherwise
     */
    JsonNode post(String apiType, String url, String fieldMask, JsonNode request) throws IOException {
        return execute(apiType, url, fieldMask, OBJECT_MAPPER.writeValueAsString(request));
    }

    private JsonNode execute(String apiType, String url, String fieldMask, String request) throws IOException {
        Response response = transport.execute(url, apiKeySupplier.apply(apiType), fieldMask, request);
        JsonNode body = parse(response.body());
        if (response.statusCode() == 200 && body != null)
            return body;

        String reason = extractReason(response.statusCode(), body);
        if (isKeyOrQuotaProblem(response.statusCode(), reason))
            throw new ServiceUnavailableException(apiType, url, reason);
        if (response.statusCode() == 404)
            throw new FileNotFoundException("Google API " + apiType + " did not find it: " + reason);
        throw new IOException("Google API " + apiType + " failed: " + reason);
    }

    private static JsonNode parse(String body) {
        try {
            JsonNode node = OBJECT_MAPPER.readTree(body);
            return node != null && node.isObject() ? node : null;
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    // the reason, for example SERVICE_DISABLED, but never the message, which may quote the API key
    private static String extractReason(int statusCode, JsonNode body) {
        if (body != null) {
            JsonNode error = body.path("error");
            for (JsonNode detail : error.path("details")) {
                if (detail.path("reason").isTextual())
                    return detail.path("reason").asText();
            }
            if (error.path("status").isTextual())
                return error.path("status").asText();
        }
        return "HTTP " + statusCode;
    }

    // an invalid API key is reported as 400, like a malformed request
    private static boolean isKeyOrQuotaProblem(int statusCode, String reason) {
        return statusCode == 401 || statusCode == 403 || statusCode == 429 || reason.startsWith("API_KEY_");
    }
}
