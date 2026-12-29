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
package slash.navigation.maps.mapsforge.impl;

import slash.navigation.maps.mapsforge.LocalMap;

import java.io.File;
import java.io.IOException;
import java.util.Objects;

/**
 * The base for a {@link LocalMap} that is rendered from a single locally stored file.
 *
 * @author Christian Pesch
 */

public abstract class LocalFileMap extends LocaleResourceImpl implements LocalMap {
    private final File file;
    private final String provider;
    private final long lastModified;
    private final long length;

    LocalFileMap(String description, String url, File file, String provider, String copyrightText) {
        super(description, url, copyrightText);
        this.file = file;
        this.provider = provider;
        this.lastModified = file != null ? file.lastModified() : 0;
        this.length = file != null ? file.length() : 0;
    }

    File getFile() {
        return file;
    }

    public String getProvider() {
        return provider;
    }

    /**
     * @return true if the other map shows the same file under the same name and the file hasn't changed in between
     */
    public boolean isSameFile(LocalFileMap other) {
        return getClass() == other.getClass() && getUrl().equals(other.getUrl()) &&
                description().equals(other.description()) && Objects.equals(provider, other.provider) &&
                lastModified == other.lastModified && length == other.length;
    }

    public void delete() throws IOException {
        close();
        if (!file.delete())
            throw new IOException("Cannot delete " + file);
    }
}
