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

package slash.navigation.base;

import slash.common.type.CompactCalendar;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * The context used during the parsing of the {@link NavigationFormatParser}.
 *
 * @author Christian Pesch
 */

public interface ParserContext<R extends BaseRoute<?, ?>> {
    void prependRoute(R route);
    void appendRoute(R route);
    void appendRoutes(List<R> routes);
    void removeRoutes();

    List<R> getRoutes();

    void addFormat(NavigationFormat<R> format);
    List<NavigationFormat<R>> getFormats();

    /**
     * @param warning why the source has been read, but not completely
     */
    void addWarning(String warning);
    List<String> getWarnings();

    /**
     * @return false if no format is known to use the extension, for example that of a video
     */
    boolean isKnownExtension(String extension);

    CompactCalendar getStartDate();
    File getFile();

    void parse(InputStream inputStream, CompactCalendar startDate, String preferredExtension) throws IOException;
    void parse(String url) throws IOException;
}