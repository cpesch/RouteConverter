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
package slash.common.helpers;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import java.util.regex.Pattern;

import static java.lang.String.format;
import static java.util.Locale.ROOT;
import static slash.common.helpers.ExceptionHelper.getLocalizedMessage;
import static slash.common.helpers.PreferencesHelper.count;
import static slash.common.io.Transfer.trim;

/**
 * Manages API Keys via the preferences.
 *
 * @author Christian Pesch
 */

public class APIKeyRegistry {
    // deliberately a static utility, so the test seam is a setter rather than
    // constructor injection; tests must restore the default node in their teardown
    private static Preferences preferences = Preferences.userNodeForPackage(APIKeyRegistry.class);
    private static final Logger log = Logger.getLogger(APIKeyRegistry.class.getName());
    private static final String API_KEY_PREFERENCE = "ApiKey";
    private static final String API_USAGES = "ApiUsages";
    // characters that never occur in a plain API token but do occur in a pasted URL or template
    private static final Pattern NOT_A_PLAIN_API_KEY = Pattern.compile("[\\s/:?{}]");

    private final Set<String> warnedNonPlainAPIKeys = ConcurrentHashMap.newKeySet();
    private final AtomicReference<String> pendingProviderFocus = new AtomicReference<>();

    private APIKeyRegistry() {
    }

    private static class InstanceHolder {
        private static final APIKeyRegistry INSTANCE = new APIKeyRegistry();
    }

    public static APIKeyRegistry getInstance() {
        return InstanceHolder.INSTANCE;
    }

    // visible for testing
    static void setPreferences(Preferences preferences) {
        APIKeyRegistry.preferences = preferences;
    }

    private Set<String> determineServiceNames() throws BackingStoreException {
        Set<String> result = new HashSet<>();
        for (String key : preferences.keys()) {
            if(key.endsWith(API_KEY_PREFERENCE))
                result.add(key.substring(0, key.length() - API_KEY_PREFERENCE.length()));
        }
        return result;
    }

    public void logUsage() {
        try {
            for (String serviceName : determineServiceNames()) {

                StringBuilder builder = new StringBuilder();
                for (String key : preferences.keys()) {
                    if(!key.startsWith(serviceName))
                        continue;

                    int count = preferences.getInt(key, 0);
                    if (count > 0) {
                        int index = key.indexOf('-');
                        String action = index != -1 ? key.substring(index + 1) : key;
                        builder.append(format("%n%s, count: %d", action, count));
                    }
                }

                // the log ends up in error reports and forum posts, so name the source of the key, not the key
                String apiKey = getAPIKey(serviceName, "usage");
                if (apiKey != null)
                    log.info(serviceName + " API key: " + (apiKey.equals(trim(getAPIKeyPreference(serviceName))) ? "own" : "built-in") +
                            " usage:" + builder);
            }

        } catch (BackingStoreException e) {
            log.severe("Could not log API usages: " + getLocalizedMessage(e));
        }
    }

    public String getAPIKeyPreference(String serviceName) {
        return preferences.get(serviceName + API_KEY_PREFERENCE, "");
    }

    public void setAPIKeyPreference(String serviceName, String apiKey) {
        preferences.put(serviceName + API_KEY_PREFERENCE, apiKey != null ? apiKey : "");
    }

    // does not call getAPIKey, so checking for a key does not count as a usage
    public boolean hasAPIKey(String serviceName) {
        return trim(getAPIKeyPreference(serviceName)) != null || getDefaultAPIKey(serviceName) != null;
    }

    public static boolean isPlainAPIKey(String apiKey) {
        return apiKey == null || !NOT_A_PLAIN_API_KEY.matcher(apiKey).find();
    }

    public String getAPIKey(String serviceName, String apiType) {
        count(preferences, serviceName + API_USAGES + "-" + apiType);
        String apiKey = trim(getAPIKeyPreference(serviceName));
        // name the service, not the key: the log ends up in error reports
        if (!isPlainAPIKey(apiKey) && warnedNonPlainAPIKeys.add(serviceName))
            log.warning(serviceName + " API key is not a plain token; check it in the options");
        return apiKey != null ? apiKey : getDefaultAPIKey(serviceName);
    }

    /**
     * The key for a tile request: the user's key, else the bundled one. Unlike {@link #getAPIKey} it neither counts
     * a usage nor warns, since it runs for every tile.
     */
    public String peekAPIKey(String serviceName) {
        String apiKey = trim(getAPIKeyPreference(serviceName));
        return apiKey != null ? apiKey : getDefaultAPIKey(serviceName);
    }

    /**
     * Asks the next options dialog to open the API keys tab focused on this provider's key.
     */
    public void setPendingProviderFocus(String providerId) {
        pendingProviderFocus.set(providerId);
    }

    /**
     * @return the provider id set by {@link #setPendingProviderFocus}, or null; clears it
     */
    public String takePendingProviderFocus() {
        return pendingProviderFocus.getAndSet(null);
    }

    private String getDefaultAPIKey(String serviceName) {
        try (InputStream inputStream = APIKeyRegistry.class.getResourceAsStream("apikey.properties")) {
            Properties properties = new Properties();
            properties.load(inputStream);
            String property = properties.getProperty(serviceName + API_KEY_PREFERENCE);
            if(property != null && !property.toLowerCase(ROOT).contains((serviceName + API_KEY_PREFERENCE).toLowerCase(ROOT)))
                return property;
        }
        catch (IOException e) {
            log.severe("Could not read default Google API Key: " + getLocalizedMessage(e));
        }
        return null;
    }
}
